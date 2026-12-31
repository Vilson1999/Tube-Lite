package com.example
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ThemeMode
import com.example.service.BackgroundAudioHolder
import com.example.service.MediaPlaybackBus
import com.example.ui.TubeFlowScreen
import com.example.ui.theme.TubeFlowTheme
import com.example.util.MediaNotificationHelper
import com.example.viewmodel.TubeFlowViewModel
import com.example.webview.JsScriptLoader
import com.example.webview.SonTubeWebView
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy

class MainActivity : ComponentActivity() {

  private val viewModel: TubeFlowViewModel by viewModels()
  private var isAppInBackground by mutableStateOf(false)
  private var trimPreloadSignal by androidx.compose.runtime.mutableIntStateOf(0)
  private var sonTubeWebView: SonTubeWebView? = null
  private var screenReceiverRegistered = false

  private val screenStateReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
          Intent.ACTION_SCREEN_OFF -> {
            isAppInBackground = true
            val state = viewModel.uiState.value
            val keepAlive = viewModel.shouldKeepAliveInBackground()
            sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(true), null)
            sonTubeWebView?.syncPlaybackLifecycle(
              backgrounded = true,
              playing = state.isVideoPlaying,
              bgPlaybackAllowed = keepAlive,
            )
            if (!keepAlive || !state.isVideoPlaying) {
              viewModel.autoCleanCacheIfNeeded(aggressive = false)
            }
          }
          Intent.ACTION_SCREEN_ON -> {
            if (!isChangingConfigurations) {
              val pm = getSystemService(PowerManager::class.java)
              if (pm?.isInteractive == true && !isStopped) {
                isAppInBackground = false
                sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(false), null)
              }
            }
          }
        }
      }
    }

  private var isStopped = false
  private var mediaActionReceiverRegistered = false

  private val mediaActionReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        val action =
          when (intent?.action) {
            MediaNotificationHelper.ACTION_PREV -> "prev"
            MediaNotificationHelper.ACTION_PLAY_PAUSE -> "toggle"
            MediaNotificationHelper.ACTION_NEXT -> "next"
            else -> return
          }
        sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildMediaActionScript(action), null)
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    JsScriptLoader.init(this)
    Thread {
      android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
      JsScriptLoader.preloadAll(isLite = !BuildConfig.IS_W_BASE)
    }.apply {
      name = "sontube-js-preload"
      isDaemon = true
      start()
    }
    MediaPlaybackBus.setListener { action ->
      runOnUiThread {
        sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildMediaActionScript(action), null)
      }
    }
    MediaPlaybackBus.setFocusStateListener { pausedForCall ->
      runOnUiThread {
        viewModel.onFocusPausedChanged(pausedForCall)
        sonTubeWebView?.pausedForFocusLoss = pausedForCall
      }
    }
    runCatching { android.webkit.WebView.setWebContentsDebuggingEnabled(false) }
    registerAppShortcuts()
    WindowCompat.setDecorFitsSystemWindows(window, false)
    enableEdgeToEdge(
      statusBarStyle =
        androidx.activity.SystemBarStyle.auto(
          android.graphics.Color.TRANSPARENT,
          android.graphics.Color.TRANSPARENT,
        ),
      navigationBarStyle =
        androidx.activity.SystemBarStyle.auto(
          android.graphics.Color.TRANSPARENT,
          android.graphics.Color.TRANSPARENT,
        ),
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      window.isNavigationBarContrastEnforced = false
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        @Suppress("DEPRECATION")
        window.isStatusBarContrastEnforced = false
      }
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)

    registerScreenReceiver()
    registerMediaActionReceiver()
    handleIncomingIntent(intent)

    setContent {
      val state by viewModel.uiState.collectAsStateWithLifecycle()
      val systemDark = isSystemInDarkTheme()
      val effectiveDark =
        when (state.settings.themeMode) {
          ThemeMode.AUTO -> systemDark
          ThemeMode.DARK -> true
          ThemeMode.LIGHT -> false
        }

      // Keep ViewModel theme state & YouTube server PREF cookie synced immediately with system theme
      LaunchedEffect(systemDark) {
        viewModel.onSystemThemeChanged(systemDark)
      }
      LaunchedEffect(effectiveDark) {
        withContext(Dispatchers.IO) {
          YouTubeEnginePolicy.syncYouTubeThemeCookie(effectiveDark)
        }
      }

      // Sync foreground MediaSession service & notification only on state/track changes or seeks >5s
      // (MediaSession extrapolates elapsed position automatically, avoiding 60 redundant IPCs/min)
      val keepAliveInBg = viewModel.shouldKeepAliveInBackground()
      var lastNotifKey by remember { mutableStateOf("") }
      var lastNotifPosMs by remember { mutableLongStateOf(-1L) }
      LaunchedEffect(
        state.isVideoPlaying,
        state.isPausedForFocusLoss,
        state.mediaTitle,
        state.mediaThumbUrl,
        state.mediaDurationSec.toLong(),
        keepAliveInBg,
        state.mediaPositionSec.toLong() / 5L,
      ) {
        val posMs = (state.mediaPositionSec * 1000f).toLong().coerceAtLeast(0L)
        val durMs = (state.mediaDurationSec * 1000f).toLong().coerceAtLeast(0L)
        val mediaActive = state.isVideoPlaying || state.isPausedForFocusLoss
        val useFgs = mediaActive && keepAliveInBg
        val notifKey = "${state.isVideoPlaying}|${state.isPausedForFocusLoss}|${state.mediaTitle}|${state.mediaThumbUrl}|$durMs|$useFgs"
        val jumped = lastNotifPosMs < 0L || kotlin.math.abs(posMs - lastNotifPosMs) >= 5_000L
        if (notifKey != lastNotifKey || (state.isVideoPlaying && jumped)) {
          lastNotifKey = notifKey
          lastNotifPosMs = posMs
          MediaNotificationHelper.updatePlaybackNotification(
            context = this@MainActivity,
            isPlaying = state.isVideoPlaying,
            title = state.mediaTitle,
            thumbUrl = state.mediaThumbUrl,
            positionMs = posMs,
            durationMs = durMs,
            useForegroundService = useFgs,
          )
        }
      }

      TubeFlowTheme(darkTheme = effectiveDark) {
        TubeFlowScreen(
          state = state,
          viewModel = viewModel,
          effectiveDarkTheme = effectiveDark,
          isAppInBackground = isAppInBackground,
          onWebViewChanged = { sonTubeWebView = it },
          onExitApp = {
            viewModel.saveAllBeforeExit()
            if (viewModel.isMediaActiveForBackground() && viewModel.shouldKeepAliveInBackground()) {
              moveTaskToBack(true)
            } else {
              finish()
            }
          },
          trimPreloadSignal = trimPreloadSignal,
        )
      }
    }
  }

  override fun onStart() {
    super.onStart()
    isStopped = false
    isAppInBackground = false
  }

  override fun onResume() {
    super.onResume()
    isStopped = false
    isAppInBackground = false
    val state = viewModel.uiState.value
    sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(false), null)
    sonTubeWebView?.syncPlaybackLifecycle(
      backgrounded = false,
      playing = state.isVideoPlaying,
      bgPlaybackAllowed = viewModel.shouldKeepAliveInBackground(),
    )
  }

  override fun onMultiWindowModeChanged(
    isInMultiWindowMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
    val state = viewModel.uiState.value
    sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(false), null)
    sonTubeWebView?.syncPlaybackLifecycle(
      backgrounded = false,
      playing = state.isVideoPlaying,
      bgPlaybackAllowed = viewModel.shouldKeepAliveInBackground(),
    )
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  override fun onPause() {
    super.onPause()
    viewModel.saveAllBeforeExit()
  }

  override fun onStop() {
    super.onStop()
    isStopped = true
    isAppInBackground = true
    val state = viewModel.uiState.value
    val keepAlive = viewModel.shouldKeepAliveInBackground()
    sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(true), null)
    sonTubeWebView?.syncPlaybackLifecycle(
      backgrounded = true,
      playing = state.isVideoPlaying,
      bgPlaybackAllowed = keepAlive,
    )
    if (!keepAlive || !state.isVideoPlaying) {
      viewModel.autoCleanCacheIfNeeded(aggressive = false)
    }
    viewModel.saveAllBeforeExit()
  }

  @Suppress("DEPRECATION")
  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    val state = viewModel.uiState.value
    if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
      trimPreloadSignal += 1
      JsScriptLoader.trimMemory()
      com.example.ui.components.releaseMiniPlayerCaches()
      if (!state.isVideoPlaying) MediaNotificationHelper.releaseThumbnailCache()
      viewModel.autoCleanCacheIfNeeded(aggressive = true)
    } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && !state.isVideoPlaying) {
      // Release idle warm preload slot and cached thumbnails on both variants; prune aggressively only on Lite
      trimPreloadSignal += 1
      com.example.ui.components.releaseMiniPlayerCaches()
      MediaNotificationHelper.releaseThumbnailCache()
      viewModel.autoCleanCacheIfNeeded(aggressive = !BuildConfig.IS_W_BASE)
    } else if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !state.isVideoPlaying) {
      // Keep warm caches up to 100 MB on both variants while trimming extra notification bitmaps
      MediaNotificationHelper.evictIdleThumbnails()
      viewModel.autoCleanCacheIfNeeded(aggressive = false)
    }
  }

  override fun onDestroy() {
    unregisterScreenReceiver()
    unregisterMediaActionReceiver()
    val state = viewModel.uiState.value
    val preserveMedia = viewModel.isMediaActiveForBackground() && viewModel.shouldKeepAliveInBackground()
    val activeWv = sonTubeWebView
    if (preserveMedia && activeWv != null) {
      // Keep media playing continuously across Activity destruction (e.g. swipe from Recents)
      BackgroundAudioHolder.preserve(
        slotId = 0,
        webView = activeWv,
        currentUrl = state.currentUrl,
        isPlaying = state.isVideoPlaying,
      )
      MediaPlaybackBus.setFocusStateListener(null)
    } else {
      MediaPlaybackBus.setListener(null)
      MediaPlaybackBus.setFocusStateListener(null)
      BackgroundAudioHolder.release()
      MediaNotificationHelper.hide(this)
      MediaNotificationHelper.releaseThumbnailCache()
      com.example.ui.components.releaseMiniPlayerCaches()
      if (!state.isVideoPlaying && state.settings.autoCleanCache) {
        viewModel.autoCleanCacheIfNeeded(aggressive = false)
      }
    }
    viewModel.saveAllBeforeExit()
    sonTubeWebView = null
    super.onDestroy()
  }

  private fun registerMediaActionReceiver() {
    if (mediaActionReceiverRegistered) return
    val filter =
      IntentFilter().apply {
        addAction(MediaNotificationHelper.ACTION_PREV)
        addAction(MediaNotificationHelper.ACTION_PLAY_PAUSE)
        addAction(MediaNotificationHelper.ACTION_NEXT)
      }
    ContextCompat.registerReceiver(
      this,
      mediaActionReceiver,
      filter,
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    mediaActionReceiverRegistered = true
  }

  private fun unregisterMediaActionReceiver() {
    if (!mediaActionReceiverRegistered) return
    runCatching { unregisterReceiver(mediaActionReceiver) }
    mediaActionReceiverRegistered = false
  }

  private fun registerScreenReceiver() {
    if (screenReceiverRegistered) return
    val filter =
      IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_SCREEN_ON)
      }
    ContextCompat.registerReceiver(
      this,
      screenStateReceiver,
      filter,
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    screenReceiverRegistered = true
  }

  private fun unregisterScreenReceiver() {
    if (!screenReceiverRegistered) return
    runCatching { unregisterReceiver(screenStateReceiver) }
    screenReceiverRegistered = false
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent == null) return
    when (intent.action) {
      ACTION_OPEN_BOOKMARKS -> viewModel.openBookmarks()
      ACTION_GO_HOME -> viewModel.requestHome()
      Intent.ACTION_VIEW -> viewModel.onExternalIntentUrl(intent.dataString)
      Intent.ACTION_SEND -> {
        val sharedText =
          runCatching { intent.getStringExtra(Intent.EXTRA_TEXT) }.getOrNull()
            ?: runCatching { intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { item -> item.text?.toString() ?: item.uri?.toString() } }.getOrNull()
            ?: runCatching { intent.getStringExtra(Intent.EXTRA_SUBJECT) }.getOrNull()
        viewModel.onExternalIntentUrl(sharedText)
      }
    }
  }

  private fun registerAppShortcuts() {
    runCatching {
      val sm = getSystemService(ShortcutManager::class.java) ?: return
      val bookmarksIntent =
        Intent(this, MainActivity::class.java).apply {
          action = ACTION_OPEN_BOOKMARKS
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      val homeIntent =
        Intent(this, MainActivity::class.java).apply {
          action = ACTION_GO_HOME
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      val shortcuts =
        listOf(
          ShortcutInfo.Builder(this, "open_bookmarks")
            .setShortLabel(getString(R.string.shortcut_bookmarks_short))
            .setLongLabel(getString(R.string.shortcut_bookmarks_long))
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(bookmarksIntent)
            .build(),
          ShortcutInfo.Builder(this, "open_home")
            .setShortLabel(getString(R.string.shortcut_home_short))
            .setLongLabel(getString(R.string.shortcut_home_long))
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(homeIntent)
            .build(),
        )
      sm.dynamicShortcuts = shortcuts
    }
  }

  companion object {
    const val ACTION_OPEN_BOOKMARKS = "${BuildConfig.APPLICATION_ID}.ACTION_OPEN_BOOKMARKS"
    const val ACTION_GO_HOME = "${BuildConfig.APPLICATION_ID}.ACTION_GO_HOME"
  }
}

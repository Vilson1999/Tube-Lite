package com.example
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Rational
import android.view.WindowManager
import kotlin.math.roundToInt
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
  private var isInPipMode by mutableStateOf(false)
  private var trimPreloadSignal by androidx.compose.runtime.mutableIntStateOf(0)
  private var sonTubeWebView: SonTubeWebView? = null
  @Volatile private var lastKnownPlayingAtMs: Long = 0L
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
        if (action == "pause" || (action == "toggle" && viewModel.uiState.value.isVideoPlaying)) {
          lastKnownPlayingAtMs = 0L
        }
        sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildMediaActionScript(action), null)
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    JsScriptLoader.init(this)
    Thread { JsScriptLoader.preloadAll() }.apply {
      name = "sontube-js-preload"
      isDaemon = true
      start()
    }
    MediaPlaybackBus.setListener { action ->
      runOnUiThread {
        if (action == "pause" || (action == "toggle" && viewModel.uiState.value.isVideoPlaying)) {
          lastKnownPlayingAtMs = 0L
        }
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

      // Keep PiP actions, aspect ratio, seamless resize, and optional auto-enter synced (normal SonTube only)
      LaunchedEffect(state.isVideoPlaying) {
        if (state.isVideoPlaying) {
          lastKnownPlayingAtMs = System.currentTimeMillis()
        }
      }
      var lastPipParamsKey by remember { mutableStateOf("") }
      LaunchedEffect(
        isInPipMode,
        state.isVideoPlaying,
        state.settings.autoEnterPip,
        state.currentUrl,
        state.isPopupMode,
        state.videoWidth,
        state.videoHeight,
      ) {
        if (BuildConfig.IS_W_BASE) {
          sonTubeWebView?.isInPipMode = isInPipMode
          val canAutoEnter =
            state.settings.autoEnterPip &&
              state.isVideoPlaying &&
              !state.isPopupMode &&
              viewModel.isMediaPageUrl(state.currentUrl) &&
              !viewModel.isShortsUrl(state.currentUrl)
          sonTubeWebView?.autoEnterPipArmed = canAutoEnter
          if (isInPipMode || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nextKey =
              "$isInPipMode|${state.isVideoPlaying}|${state.videoWidth}x${state.videoHeight}|$canAutoEnter"
            if (nextKey != lastPipParamsKey) {
              val prevWasPipSameSize =
                isInPipMode &&
                  lastPipParamsKey.startsWith("true|") &&
                  lastPipParamsKey.contains("|${state.videoWidth}x${state.videoHeight}|")
              if (prevWasPipSameSize) {
                kotlinx.coroutines.delay(PIP_STATE_DEBOUNCE_MS)
              }
              lastPipParamsKey = nextKey
              runCatching {
                setPictureInPictureParams(
                  buildPipParams(
                    isPlaying = state.isVideoPlaying,
                    videoWidth = state.videoWidth,
                    videoHeight = state.videoHeight,
                    autoEnterEnabled = canAutoEnter,
                  ),
                )
              }
            }
          }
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
          isInPipMode = isInPipMode,
          onEnterPipRequested = ::enterVideoPipMode,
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

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    val pm = getSystemService(PowerManager::class.java)
    val screenInteractive = pm?.isInteractive ?: true
    if (!screenInteractive) {
      isAppInBackground = true
      return
    }
    if (!BuildConfig.IS_W_BASE || isInPipMode) return
    val state = viewModel.uiState.value
    if (state.isVideoPlaying) {
      lastKnownPlayingAtMs = System.currentTimeMillis()
    }
    val canAutoEnter = canAutoEnterPipNow()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // Proactively keep WebView awake and arm PiP pause guard before blur/visibilitychange fire
      if (canAutoEnter) {
        sonTubeWebView?.isInPipMode = true
        sonTubeWebView?.autoEnterPipArmed = true
        sonTubeWebView?.syncPlaybackLifecycle(
          backgrounded = false,
          playing = true,
          bgPlaybackAllowed = true,
        )
        sonTubeWebView?.evaluateJavascript(
          WatchModeScripts.buildPopupModeScript(true, wasPlayingHint = true),
          null,
        )
      }
      return
    }
    if (canAutoEnter) {
      enterVideoPipMode()
    }
  }

  override fun onPictureInPictureModeChanged(
    isInPictureInPictureMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    isInPipMode = isInPictureInPictureMode
    sonTubeWebView?.isInPipMode = isInPictureInPictureMode
    if (isInPictureInPictureMode) {
      isAppInBackground = false
      val shouldStayPlaying = wasRecentlyPlaying()
      sonTubeWebView?.syncPlaybackLifecycle(
        backgrounded = false,
        playing = shouldStayPlaying,
        bgPlaybackAllowed = true,
      )
      sonTubeWebView?.resumeTimers()
      sonTubeWebView?.onResume()
      sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(false), null)
      sonTubeWebView?.evaluateJavascript(
        WatchModeScripts.buildPopupModeScript(true, wasPlayingHint = shouldStayPlaying),
        null,
      )
      if (shouldStayPlaying) {
        val state = viewModel.uiState.value
        val posMs = (state.mediaPositionSec * 1000f).toLong().coerceAtLeast(0L)
        val durMs = (state.mediaDurationSec * 1000f).toLong().coerceAtLeast(0L)
        MediaNotificationHelper.updatePlaybackNotification(
          context = this,
          isPlaying = true,
          title = state.mediaTitle,
          thumbUrl = state.mediaThumbUrl,
          positionMs = posMs,
          durationMs = durMs,
          useForegroundService = true,
        )
      }
    } else {
      sonTubeWebView?.autoEnterPipArmed = false
      sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildPopupModeScript(false), null)
      if (!isStopped) {
        val state = viewModel.uiState.value
        sonTubeWebView?.syncPlaybackLifecycle(
          backgrounded = false,
          playing = state.isVideoPlaying,
          bgPlaybackAllowed = viewModel.shouldKeepAliveInBackground(),
        )
      }
    }
  }

  override fun onPause() {
    super.onPause()
    val state = viewModel.uiState.value
    if (state.isVideoPlaying) {
      lastKnownPlayingAtMs = System.currentTimeMillis()
    }
    if (isInPipMode || (BuildConfig.IS_W_BASE && canAutoEnterPipNow())) {
      sonTubeWebView?.resumeTimers()
      sonTubeWebView?.onResume()
    }
    viewModel.saveAllBeforeExit()
  }

  override fun onStop() {
    super.onStop()
    if (isInPipMode) return
    val pm = getSystemService(PowerManager::class.java)
    val screenInteractive = pm?.isInteractive ?: true
    if (
      BuildConfig.IS_W_BASE &&
        screenInteractive &&
        sonTubeWebView?.autoEnterPipArmed == true &&
        wasRecentlyPlaying()
    ) {
      sonTubeWebView?.resumeTimers()
      sonTubeWebView?.onResume()
      return
    }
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
      viewModel.autoCleanCacheIfNeeded(aggressive = true)
    } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && !state.isVideoPlaying) {
      // Release idle warm preload slot on both variants; prune aggressively only on Lite
      trimPreloadSignal += 1
      viewModel.autoCleanCacheIfNeeded(aggressive = !BuildConfig.IS_W_BASE)
    } else if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !state.isVideoPlaying) {
      // Keep warm caches up to 100 MB on both variants so cold opens and back navigation stay fast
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

  private fun wasRecentlyPlaying(nowMs: Long = System.currentTimeMillis()): Boolean {
    val state = viewModel.uiState.value
    if (state.isPausedForFocusLoss) return false
    if (state.isVideoPlaying) {
      lastKnownPlayingAtMs = nowMs
      return true
    }
    return lastKnownPlayingAtMs > 0L && (nowMs - lastKnownPlayingAtMs) <= RECENTLY_PLAYING_WINDOW_MS
  }

  private fun canAutoEnterPipNow(): Boolean {
    if (!BuildConfig.IS_W_BASE) return false
    val state = viewModel.uiState.value
    return state.settings.autoEnterPip &&
      wasRecentlyPlaying() &&
      !state.isPopupMode &&
      viewModel.isMediaPageUrl(state.currentUrl) &&
      !viewModel.isShortsUrl(state.currentUrl)
  }

  private fun enterVideoPipMode() {
    if (!BuildConfig.IS_W_BASE || isInPipMode) return
    if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
    val state = viewModel.uiState.value
    if (
      state.isPopupMode ||
        !viewModel.isMediaPageUrl(state.currentUrl) ||
        viewModel.isShortsUrl(state.currentUrl)
    ) {
      return
    }
    val shouldStayPlaying = wasRecentlyPlaying()
    viewModel.flushWatchProgressNow()
    val params =
      buildPipParams(
        isPlaying = shouldStayPlaying,
        videoWidth = state.videoWidth,
        videoHeight = state.videoHeight,
        autoEnterEnabled = state.settings.autoEnterPip,
      )
    sonTubeWebView?.isInPipMode = true
    sonTubeWebView?.syncPlaybackLifecycle(
      backgrounded = false,
      playing = shouldStayPlaying,
      bgPlaybackAllowed = true,
    )
    sonTubeWebView?.evaluateJavascript(
      WatchModeScripts.buildPopupModeScript(true, wasPlayingHint = shouldStayPlaying),
      null,
    )
    val entered = runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
    if (!entered) {
      sonTubeWebView?.isInPipMode = false
      sonTubeWebView?.evaluateJavascript(WatchModeScripts.buildPopupModeScript(false), null)
    }
  }

  private fun buildPipRemoteAction(
    action: String,
    requestCode: Int,
    iconRes: Int,
    labelRes: Int,
  ): RemoteAction {
    val intent = Intent(action).apply { setPackage(packageName) }
    val pendingIntent =
      PendingIntent.getBroadcast(
        this,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val label = getString(labelRes)
    return RemoteAction(Icon.createWithResource(this, iconRes), label, label, pendingIntent)
  }

  private fun buildPipParams(
    isPlaying: Boolean,
    videoWidth: Int,
    videoHeight: Int,
    autoEnterEnabled: Boolean = false,
  ): PictureInPictureParams {
    val prevAction =
      buildPipRemoteAction(
        action = MediaNotificationHelper.ACTION_PREV,
        requestCode = PIP_REQUEST_CODE_PREV,
        iconRes = android.R.drawable.ic_media_previous,
        labelRes = R.string.pip_action_prev,
      )
    val playPauseAction =
      buildPipRemoteAction(
        action = MediaNotificationHelper.ACTION_PLAY_PAUSE,
        requestCode = PIP_REQUEST_CODE_PLAY_PAUSE,
        iconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        labelRes = if (isPlaying) R.string.pip_action_pause else R.string.pip_action_play,
      )
    val nextAction =
      buildPipRemoteAction(
        action = MediaNotificationHelper.ACTION_NEXT,
        requestCode = PIP_REQUEST_CODE_NEXT,
        iconRes = android.R.drawable.ic_media_next,
        labelRes = R.string.pip_action_next,
      )

    val builder =
      PictureInPictureParams.Builder()
        .setAspectRatio(computePipAspectRatio(videoWidth, videoHeight))
        .setActions(listOf(prevAction, playPauseAction, nextAction))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      builder.setSeamlessResizeEnabled(true)
      builder.setAutoEnterEnabled(autoEnterEnabled)
    }
    return builder.build()
  }

  companion object {
    const val ACTION_OPEN_BOOKMARKS = "${BuildConfig.APPLICATION_ID}.ACTION_OPEN_BOOKMARKS"
    const val ACTION_GO_HOME = "${BuildConfig.APPLICATION_ID}.ACTION_GO_HOME"
    private const val PIP_REQUEST_CODE_PREV = 4200
    private const val PIP_REQUEST_CODE_PLAY_PAUSE = 4201
    private const val PIP_REQUEST_CODE_NEXT = 4202
    private const val RECENTLY_PLAYING_WINDOW_MS = 3_500L
    private const val PIP_STATE_DEBOUNCE_MS = 250L
    private const val MIN_PIP_RATIO = 0.4184f
    private const val MAX_PIP_RATIO = 2.39f

    internal fun computePipAspectRatio(videoWidth: Int, videoHeight: Int): Rational {
      if (videoWidth <= 1 && videoHeight <= 1) return Rational(16, 9)
      val safeW = videoWidth.coerceAtLeast(1).toFloat()
      val safeH = videoHeight.coerceAtLeast(1).toFloat()
      val clamped = (safeW / safeH).coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)
      return Rational((clamped * 1000f).roundToInt(), 1000)
    }
  }
}

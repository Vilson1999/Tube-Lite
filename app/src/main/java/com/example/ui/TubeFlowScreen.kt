package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.BuildConfig
import com.example.R
import com.example.adblock.YouTubeAdBlocker
import com.example.data.AppSettings
import com.example.ui.components.AppSettingsModal
import com.example.ui.components.BookmarksSheet
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.SonTubeSlotWebView
import com.example.ui.components.WebSlotRole
import com.example.util.MediaNotificationHelper
import com.example.util.WebViewVersionHelper
import com.example.viewmodel.TubeFlowUiState
import com.example.viewmodel.TubeFlowViewModel
import com.example.viewmodel.WebCommand
import com.example.webview.SonTubeWebView
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy
import com.example.webview.YouTubeUrlGuard
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TubeFlowScreen(
  state: TubeFlowUiState,
  viewModel: TubeFlowViewModel,
  effectiveDarkTheme: Boolean,
  isAppInBackground: Boolean,
  onWebViewChanged: (SonTubeWebView?) -> Unit,
  onExitApp: () -> Unit,
  trimPreloadSignal: Int = 0,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val view = LocalView.current
  val activity = context as? Activity

  val latestSettings by rememberUpdatedState(state.settings)
  val latestDark by rememberUpdatedState(effectiveDarkTheme)
  val adBlockEnabledRef = remember { AtomicBoolean(state.settings.adBlockEnabled) }

  LaunchedEffect(state.settings.adBlockEnabled) {
    adBlockEnabledRef.set(state.settings.adBlockEnabled)
  }

  val snackbarHostState = remember { SnackbarHostState() }

  // Persistent 2-slot WebView pool with 1 warm preloaded browse slot so Back while playing is instant
  var mediaSlotId by remember { mutableIntStateOf(0) }
  var browseSlotId by remember { mutableStateOf<Int?>(null) }
  var preloadSlotId by remember { mutableStateOf<Int?>(null) }
  val mediaSlotIdRef = remember { AtomicInteger(0) }
  val browseSlotIdRef = remember { AtomicInteger(-1) }
  val preloadSlotIdRef = remember { AtomicInteger(-1) }
  val slotWebViews = remember { arrayOfNulls<SonTubeWebView>(2) }
  var slot0Gen by remember { mutableIntStateOf(0) }
  var slot1Gen by remember { mutableIntStateOf(0) }
  var slot0RecoveryUrl by remember { mutableStateOf<String?>(null) }
  var slot1RecoveryUrl by remember { mutableStateOf<String?>(null) }
  val isAnyBrowseSlot: (Int) -> Boolean = { id ->
    id == browseSlotIdRef.get() || id == preloadSlotIdRef.get()
  }
  var webViewRef by remember { mutableStateOf<SonTubeWebView?>(null) }
  var latestBrowseUrlInPopup by remember { mutableStateOf<String?>(null) }
  var browseLoadProgress by remember { mutableIntStateOf(0) }
  var customFullscreenView by remember { mutableStateOf<View?>(null) }
  var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
  var askedNotifPermission by remember { mutableStateOf(false) }

  // Lightweight fade-only forward/back navigation transition (zero horizontal shift, disabled in fullscreen)
  val navScope = rememberCoroutineScope()
  val navAnimProgress = remember { Animatable(1f) }
  var navAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
  val isNavAnimating by remember { derivedStateOf { navAnimProgress.value < 0.999f } }
  val navAnimDurationMs = if (BuildConfig.IS_W_BASE) 160 else 110
  val triggerNavTransition: (Int) -> Unit = { _ ->
    if (customFullscreenView == null) {
      navAnimJob?.cancel()
      navAnimJob =
        navScope.launch {
          navAnimProgress.snapTo(0f)
          navAnimProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = navAnimDurationMs, easing = FastOutSlowInEasing),
          )
        }
    }
  }
  val stopNavTransition: () -> Unit = {
    navAnimJob?.cancel()
    navAnimJob = null
    if (navAnimProgress.value < 0.999f) {
      navScope.launch { navAnimProgress.snapTo(1f) }
    }
  }

  val updateSlotWebView: (Int, SonTubeWebView?) -> Unit = { slotId, wv ->
    slotWebViews[slotId] = wv
    if (slotId == mediaSlotIdRef.get()) {
      webViewRef = wv
      onWebViewChanged(wv)
    }
  }

  val promoteBrowseSlotToFullscreen: (String?) -> Boolean = { videoUrlToLoad ->
    val bId = browseSlotIdRef.get()
    val promoted = if (bId in 0..1) slotWebViews[bId] else null
    if (promoted != null) {
      val oldMediaId = mediaSlotIdRef.get()
      val oldMediaWv = if (oldMediaId in 0..1) slotWebViews[oldMediaId] else null
      runCatching {
        oldMediaWv?.evaluateJavascript(WatchModeScripts.buildPauseScript(), null)
        oldMediaWv?.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
      }
      mediaSlotIdRef.set(bId)
      browseSlotIdRef.set(-1)
      preloadSlotIdRef.set(-1)
      mediaSlotId = bId
      browseSlotId = null
      preloadSlotId = null
      browseLoadProgress = 0
      webViewRef = promoted
      onWebViewChanged(promoted)
      runCatching {
        promoted.unfreezeSlot()
        promoted.evaluateJavascript("window.__tfInBg=false;", null)
        promoted.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(false), null)
        if (!videoUrlToLoad.isNullOrBlank()) {
          promoted.evaluateJavascript("window.__stUserPaused=false;", null)
          promoted.loadUrl(videoUrlToLoad)
        }
        promoted.postInvalidate()
      }
      true
    } else {
      false
    }
  }

  val enterInAppPopup: () -> Unit = {
    val activeId = mediaSlotIdRef.get()
    val nextBrowseId = 1 - activeId
    val targetBrowseUrl =
      state.lastBrowseUrl.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) && !viewModel.isMediaPageUrl(it) }
        ?: YouTubeUrlGuard.normalizeToYouTubeTarget(null)
    // Save current video progress immediately before switching to audio-only MiniPlayerBar
    viewModel.flushWatchProgressNow()
    runCatching {
      webViewRef?.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(true), null)
    }
    latestBrowseUrlInPopup = targetBrowseUrl
    val wasPreloaded = preloadSlotIdRef.get() == nextBrowseId
    val targetBrowseWv = slotWebViews[nextBrowseId]
    if (!wasPreloaded || targetBrowseWv?.url.isNullOrBlank()) {
      browseLoadProgress = 10
      if (targetBrowseWv != null && targetBrowseWv.url.isNullOrBlank()) {
        runCatching {
          targetBrowseWv.unfreezeSlot()
          targetBrowseWv.loadUrl(targetBrowseUrl)
        }
      }
    } else {
      browseLoadProgress = 100
      runCatching {
        targetBrowseWv.unfreezeSlot()
      }
    }
    preloadSlotIdRef.set(-1)
    preloadSlotId = null
    browseSlotIdRef.set(nextBrowseId)
    browseSlotId = nextBrowseId
    stopNavTransition()
    viewModel.enterPopupMode()
  }

  val expandPopupToPortraitFullscreen: () -> Unit = {
    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    if (customFullscreenView != null) {
      customViewCallback?.onCustomViewHidden()
      customFullscreenView = null
      customViewCallback = null
      viewModel.onCustomFullscreenChanged(false)
    }
    // Restore video immediately without reloading the active playing screen
    runCatching {
      webViewRef?.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
    }
    // Keep the warm browse slot saved as PRELOAD on both variants so pressing Back returns without reloading YouTube
    val existingBrowse = browseSlotIdRef.get()
    if (existingBrowse in 0..1) {
      runCatching {
        slotWebViews[existingBrowse]?.freezeAsIdleSlot()
        slotWebViews[existingBrowse]?.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
        slotWebViews[existingBrowse]?.evaluateJavascript("window.__tfInBg=true;", null)
      }
      preloadSlotIdRef.set(existingBrowse)
      preloadSlotId = existingBrowse
    } else {
      preloadSlotIdRef.set(-1)
      preloadSlotId = null
    }
    browseSlotIdRef.set(-1)
    browseSlotId = null
    browseLoadProgress = 0
    triggerNavTransition(1)
    viewModel.expandPopupToFullscreen()
  }

  val closeInAppPopup: () -> Unit = {
    val targetUrl =
      latestBrowseUrlInPopup?.takeIf {
        YouTubeUrlGuard.isYouTubeUrl(it) && !viewModel.isMediaPageUrl(it)
      } ?: state.lastBrowseUrl
    if (promoteBrowseSlotToFullscreen(null)) {
      // Zero-reload instant swap: promoted browse slot already holds the exact YouTube page & scroll position
      stopNavTransition()
      viewModel.closePopupMode(targetUrl)
    } else {
      runCatching {
        webViewRef?.evaluateJavascript(WatchModeScripts.buildPauseScript(), null)
        webViewRef?.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
      }
      browseSlotIdRef.set(-1)
      preloadSlotIdRef.set(-1)
      browseSlotId = null
      preloadSlotId = null
      browseLoadProgress = 0
      stopNavTransition()
      viewModel.closePopupMode(targetUrl)
      val wv = webViewRef
      if (wv != null) {
        runCatching {
          wv.unfreezeSlot()
          wv.evaluateJavascript("window.__tfInBg=false;", null)
        }
        val history = runCatching { wv.copyBackForwardList() }.getOrNull()
        var targetSteps = 0
        if (history != null) {
          for (i in history.currentIndex - 1 downTo 0) {
            val entryUrl = history.getItemAtIndex(i)?.url
            if (YouTubeUrlGuard.isYouTubeUrl(entryUrl) && !viewModel.isMediaPageUrl(entryUrl)) {
              targetSteps = i - history.currentIndex
              break
            }
          }
        }
        if (targetSteps < 0 && wv.canGoBackOrForward(targetSteps)) {
          wv.goBackOrForward(targetSteps)
        } else {
          wv.loadUrl(targetUrl)
        }
      }
    }
  }

  val openVideoFromBrowse: (String) -> Unit = { videoUrl ->
    val bId = browseSlotIdRef.get()
    val bWv = if (bId in 0..1) slotWebViews[bId] else null
    val mediaWv = webViewRef ?: slotWebViews[mediaSlotIdRef.get()]
    val canReuseWatchSlot =
      bId in 0..1 &&
        mediaWv != null &&
        YouTubeUrlGuard.isYouTubeUrl(mediaWv.url) &&
        !YouTubeUrlGuard.isAuthUrl(mediaWv.url) &&
        YouTubeUrlGuard.isYouTubeUrl(videoUrl)

    if (canReuseWatchSlot) {
      // Preserve the live Browse/Home slot untouched (exact DOM + scroll position + images)
      if (bWv != null) {
        runCatching {
          if (viewModel.isMediaPageUrl(bWv.url) && bWv.canGoBack()) {
            bWv.goBack()
          }
          bWv.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(true), null)
          bWv.freezeAsIdleSlot()
        }
      }
      preloadSlotIdRef.set(bId)
      preloadSlotId = bId
      browseSlotIdRef.set(-1)
      browseSlotId = null
      browseLoadProgress = 0
      triggerNavTransition(1)
      viewModel.expandPopupToFullscreen()

      // Reuse the existing Watch WebView shell via safe in-place SPA navigation
      val quotedUrl = org.json.JSONObject.quote(videoUrl)
      runCatching {
        mediaWv.unfreezeSlot()
        mediaWv.evaluateJavascript("window.__tfInBg=false;window.__stUserPaused=false;", null)
        mediaWv.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
        mediaWv.evaluateJavascript(
          "(function(){return window.__stOpenVideoSpa?window.__stOpenVideoSpa($quotedUrl):false;})();",
        ) { result ->
          if (result != "true") {
            mediaWv.post { runCatching { mediaWv.loadUrl(videoUrl) } }
          }
        }
      }
    } else if (promoteBrowseSlotToFullscreen(videoUrl)) {
      viewModel.expandPopupToFullscreen()
    } else {
      runCatching {
        webViewRef?.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
      }
      browseSlotIdRef.set(-1)
      browseSlotId = null
      browseLoadProgress = 0
      viewModel.expandPopupToFullscreen()
      runCatching { webViewRef?.loadUrl(videoUrl) }
    }
  }

  val notifPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted && state.isVideoPlaying) {
        MediaNotificationHelper.updatePlaybackNotification(
          context = context,
          isPlaying = true,
          title = state.mediaTitle,
          thumbUrl = state.mediaThumbUrl,
          positionMs = (state.mediaPositionSec * 1000f).toLong().coerceAtLeast(0L),
          durationMs = (state.mediaDurationSec * 1000f).toLong().coerceAtLeast(0L),
          useForegroundService = viewModel.shouldKeepAliveInBackground(),
        )
      }
    }

  LaunchedEffect(state.isVideoPlaying) {
    if (
      state.isVideoPlaying &&
        !askedNotifPermission &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !MediaNotificationHelper.hasNotificationPermission(context)
    ) {
      askedNotifPermission = true
      notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  // Match status (notification) bar to YouTube's actual topbar color (especially on player screen),
  // while keeping nav bar & WebView base backgrounds synced to the active page theme.
  val isShortsScreen = !state.isPopupMode && viewModel.isShortsUrl(state.currentUrl)
  val baseThemeColor =
    if (effectiveDarkTheme) Color(0xFF0F0F0F) else Color(0xFFFFFFFF)
  val useSyncedTopBar =
    state.settings.syncSystemBars && state.hasWebThemeReported && !state.isPopupMode
  val statusBarColor =
    when {
      isShortsScreen -> Color.Black
      useSyncedTopBar -> state.pageColor
      else -> baseThemeColor
    }
  val lightStatusBarIcons =
    when {
      isShortsScreen -> false
      useSyncedTopBar -> !state.pageIsDark
      else -> !effectiveDarkTheme
    }
  val barColor = if (isShortsScreen) Color(0xFF0F0F0F) else baseThemeColor
  val lightNavBarIcons = if (isShortsScreen) false else !effectiveDarkTheme

  // Dynamically sync status (notification) bar & navigation bar colors only when target values actually change (avoid Binder/repaint flicker)
  var lastStatusBarIcons by remember { mutableStateOf<Boolean?>(null) }
  var lastNavBarIcons by remember { mutableStateOf<Boolean?>(null) }
  var lastDecorBgArgb by remember { mutableStateOf<Int?>(null) }
  var lastStatusBgArgb by remember { mutableStateOf<Int?>(null) }
  var lastNavBgArgb by remember { mutableStateOf<Int?>(null) }
  var lastBarsHidden by remember { mutableStateOf<Boolean?>(null) }
  val lastSlotBgArgb = remember { arrayOfNulls<Int>(2) }
  LaunchedEffect(statusBarColor, lightStatusBarIcons, barColor, lightNavBarIcons, state.isCustomFullscreen, webViewRef) {
    val window = activity?.window ?: return@LaunchedEffect
    val controller = WindowCompat.getInsetsController(window, view)
    if (lastStatusBarIcons != lightStatusBarIcons) {
      lastStatusBarIcons = lightStatusBarIcons
      controller.isAppearanceLightStatusBars = lightStatusBarIcons
    }
    if (lastNavBarIcons != lightNavBarIcons) {
      lastNavBarIcons = lightNavBarIcons
      controller.isAppearanceLightNavigationBars = lightNavBarIcons
    }

    val statusArgb = statusBarColor.toArgb()
    val navArgb = barColor.toArgb()
    val decorArgb = if (state.isCustomFullscreen) Color.Black.toArgb() else navArgb
    if (lastDecorBgArgb != decorArgb) {
      lastDecorBgArgb = decorArgb
      window.decorView.setBackgroundColor(decorArgb)
    }
    for (idx in slotWebViews.indices) {
      val slot = slotWebViews[idx]
      if (slot == null) {
        lastSlotBgArgb[idx] = null
      } else if (lastSlotBgArgb[idx] != navArgb) {
        lastSlotBgArgb[idx] = navArgb
        slot.setBackgroundColor(navArgb)
      }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      window.isNavigationBarContrastEnforced = false
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      @Suppress("DEPRECATION")
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isStatusBarContrastEnforced = false
      }
      if (lastStatusBgArgb != statusArgb) {
        lastStatusBgArgb = statusArgb
        @Suppress("DEPRECATION")
        window.statusBarColor = statusArgb
      }
      if (lastNavBgArgb != navArgb) {
        lastNavBgArgb = navArgb
        @Suppress("DEPRECATION")
        window.navigationBarColor = navArgb
      }
    }

    if (lastBarsHidden != state.isCustomFullscreen) {
      lastBarsHidden = state.isCustomFullscreen
      if (state.isCustomFullscreen) {
        controller.systemBarsBehavior =
          WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
      } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  // Handle back presses cleanly: close overlays -> exit fullscreen -> return to YouTube Home (with Mini Player for playing regular video) -> exit only from Home
  BackHandler(enabled = true) {
    val homeUrl = YouTubeUrlGuard.normalizeToYouTubeTarget(null)
    val navigateBackOrHome: (SonTubeWebView?) -> Unit = { wv ->
      if (wv == null) {
        onExitApp()
      } else {
        runCatching {
          wv.unfreezeSlot()
          wv.evaluateJavascript("window.__tfInBg=false;", null)
        }
        val history = runCatching { wv.copyBackForwardList() }.getOrNull()
        val prevUrl =
          if (history != null && history.currentIndex > 0) {
            history.getItemAtIndex(history.currentIndex - 1)?.url
          } else {
            null
          }
        if (
          prevUrl != null &&
            YouTubeUrlGuard.isYouTubeUrl(prevUrl) &&
            !YouTubeUrlGuard.isAuthUrl(prevUrl) &&
            wv.canGoBack()
        ) {
          if (YouTubeUrlGuard.isYouTubeHomeUrl(prevUrl) || viewModel.isMediaPageUrl(wv.url.orEmpty())) {
            stopNavTransition()
          } else {
            triggerNavTransition(-1)
          }
          wv.goBack()
        } else {
          stopNavTransition()
          wv.loadUrl(homeUrl)
        }
      }
    }

    when {
      state.showSettingsSheet -> viewModel.closeSettings()
      state.showBookmarksSheet -> viewModel.closeBookmarks()
      customFullscreenView != null -> {
        customViewCallback?.onCustomViewHidden()
        customFullscreenView = null
        customViewCallback = null
        viewModel.onCustomFullscreenChanged(false)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      }
      state.isPopupMode -> {
        val bId = browseSlotIdRef.get()
        val bWv = if (bId in 0..1) slotWebViews[bId] else null
        val browseUrl = bWv?.url ?: latestBrowseUrlInPopup ?: state.lastBrowseUrl
        if (!YouTubeUrlGuard.isYouTubeHomeUrl(browseUrl)) {
          navigateBackOrHome(bWv)
        } else {
          onExitApp()
        }
      }
      viewModel.canEnterPopupMode() -> enterInAppPopup()
      !YouTubeUrlGuard.isYouTubeHomeUrl(webViewRef?.url ?: state.currentUrl) -> {
        val wv = webViewRef
        if (viewModel.isShortsUrl(wv?.url ?: state.currentUrl)) {
          runCatching { wv?.evaluateJavascript(WatchModeScripts.buildPauseScript(), null) }
        }
        navigateBackOrHome(wv)
      }
      else -> onExitApp()
    }
  }

  // Show subtle snackbar notices
  LaunchedEffect(state.noticeMessageResId) {
    val msgRes = state.noticeMessageResId ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(resources.getString(msgRes))
    viewModel.consumeNotice()
  }

  // One-time gentle warning if the device's Android System WebView is older than recommended
  var warnedOutdatedWebView by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    if (!warnedOutdatedWebView && WebViewVersionHelper.isWebViewOutdated(context)) {
      warnedOutdatedWebView = true
      snackbarHostState.showSnackbar(resources.getString(R.string.webview_outdated_notice))
    }
  }

  // Consume shared/deep-linked YouTube URLs immediately once WebView is ready (cold or warm launch)
  LaunchedEffect(state.pendingExternalUrl, state.isLoaded, webViewRef) {
    val target = state.pendingExternalUrl ?: return@LaunchedEffect
    if (!state.isLoaded) return@LaunchedEffect
    val wv = webViewRef ?: return@LaunchedEffect
    val currentLoaded = wv.url.orEmpty()
    if (!currentLoaded.equals(target, ignoreCase = true)) {
      viewModel.clearPageError()
      triggerNavTransition(1)
      wv.loadUrl(target)
    }
    viewModel.consumePendingExternalUrl(target)
  }

  // Execute commands dispatched by ViewModel
  LaunchedEffect(viewModel) {
    viewModel.webCommands.collect { command ->
      val wv = webViewRef ?: return@collect
      when (command) {
        is WebCommand.LoadUrl -> {
          viewModel.clearPageError()
          triggerNavTransition(1)
          wv.loadUrl(command.url)
          if (viewModel.uiState.value.pendingExternalUrl == command.url) {
            viewModel.consumePendingExternalUrl(command.url)
          }
        }
        WebCommand.Reload -> {
          viewModel.clearPageError()
          wv.reload()
        }
        WebCommand.GoBack -> if (wv.canGoBack()) {
          triggerNavTransition(-1)
          wv.goBack()
        }
        WebCommand.GoHome -> {
          viewModel.clearPageError()
          wv.loadUrl(AppSettings.DEFAULT_YOUTUBE_URL)
        }
        WebCommand.ClearCache -> {
          wv.clearCache(true)
          viewModel.showNotice(R.string.cache_cleared_notice)
        }
        WebCommand.ClearCookies -> {
          CookieManager.getInstance().removeAllCookies(null)
          CookieManager.getInstance().flush()
          viewModel.showNotice(R.string.cookies_cleared_notice)
          wv.reload()
        }
        WebCommand.RefreshInjection -> {
          val script = YouTubeAdBlocker.buildUpdateConfigScript(latestSettings, latestDark)
          wv.evaluateJavascript(script, null)
        }
        is WebCommand.RetryPlayback -> {
          val resumeSec = command.resumeSec.coerceAtLeast(0f)
          val fallbackUrl =
            viewModel.buildResumeUrl(
              rawUrl = wv.url ?: viewModel.uiState.value.currentUrl,
              positionSec = resumeSec,
              durationSec = viewModel.uiState.value.mediaDurationSec,
            )
          wv.evaluateJavascript(
            "(function(){return window.__stRetryPlayback?window.__stRetryPlayback($resumeSec):false;})();",
          ) { result ->
            if (result != "true") {
              wv.post {
                if (YouTubeUrlGuard.isYouTubeUrl(fallbackUrl)) {
                  wv.loadUrl(fallbackUrl)
                } else {
                  wv.reload()
                }
              }
            }
          }
        }
      }
    }
  }

  // Quietly keep the 1 saved browse slot warm & frozen shortly after opening a watch page on both
  // Lite and Standard so pressing Back returns instantly without a single WebView juggling video + Home.
  LaunchedEffect(
    state.isLoaded,
    state.currentUrl,
    state.isPopupMode,
    state.lastBrowseUrl,
    preloadSlotId,
    isAppInBackground,
  ) {
    if (
      state.isLoaded &&
        !isAppInBackground &&
        !state.isPopupMode &&
        viewModel.isMediaPageUrl(state.currentUrl) &&
        !viewModel.isShortsUrl(state.currentUrl)
    ) {
      kotlinx.coroutines.delay(if (BuildConfig.IS_W_BASE) 400L else 600L)
      val targetPreloadId = 1 - mediaSlotIdRef.get()
      val targetBrowseUrl =
        state.lastBrowseUrl.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) && !viewModel.isMediaPageUrl(it) }
          ?: YouTubeUrlGuard.normalizeToYouTubeTarget(null)
      if (preloadSlotIdRef.get() != targetPreloadId) {
        preloadSlotIdRef.set(targetPreloadId)
        preloadSlotId = targetPreloadId
      } else {
        val preloadWv = slotWebViews[targetPreloadId]
        val loadedUrl = preloadWv?.url
        if (
          preloadWv != null &&
            (loadedUrl.isNullOrBlank() || viewModel.isMediaPageUrl(loadedUrl))
        ) {
          runCatching {
            preloadWv.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(true), null)
            preloadWv.freezeAsIdleSlot()
            preloadWv.loadUrl(targetBrowseUrl)
          }
        } else {
          runCatching {
            preloadWv?.freezeAsIdleSlot()
          }
        }
      }
    }
  }

  // Release idle warm preload slot on low-memory signal or after extended background idle
  LaunchedEffect(trimPreloadSignal) {
    if (trimPreloadSignal > 0 && preloadSlotIdRef.get() != -1) {
      preloadSlotIdRef.set(-1)
      preloadSlotId = null
    }
  }
  LaunchedEffect(isAppInBackground, state.isVideoPlaying, preloadSlotId) {
    if (isAppInBackground && !state.isVideoPlaying && preloadSlotId != null) {
      kotlinx.coroutines.delay(if (BuildConfig.IS_W_BASE) 180_000L else 10_000L)
      if (preloadSlotIdRef.get() != -1) {
        preloadSlotIdRef.set(-1)
        preloadSlotId = null
      }
    }
  }

  // Non-aggressive periodic cache cap during long sessions on both variants (throttled to every 10 min)
  LaunchedEffect(state.currentUrl, state.isLoaded) {
    if (state.isLoaded) {
      viewModel.maybePeriodicCacheCap()
    }
  }

  // Sync theme, Autoplay Next, Data Saver, and Default Video Quality live into ALL WebView slots without reloading
  val lastSyncedSlotScripts = remember { arrayOfNulls<String>(2) }
  var lastSyncedCookieDark by remember { mutableStateOf<Boolean?>(null) }
  LaunchedEffect(
    effectiveDarkTheme,
    state.settings.themeMode,
    state.settings.autoPlayNext,
    state.settings.dataSaverMode,
    state.settings.defaultVideoQuality,
    webViewRef,
    browseSlotId,
    preloadSlotId,
  ) {
    val argb = (if (effectiveDarkTheme) Color(0xFF0F0F0F) else Color(0xFFFFFFFF)).toArgb()
    val script = YouTubeAdBlocker.buildUpdateConfigScript(latestSettings, effectiveDarkTheme)
    for (idx in slotWebViews.indices) {
      val slot = slotWebViews[idx]
      if (slot == null) {
        lastSyncedSlotScripts[idx] = null
        lastSlotBgArgb[idx] = null
        continue
      }
      if (lastSlotBgArgb[idx] != argb) {
        lastSlotBgArgb[idx] = argb
        slot.setBackgroundColor(argb)
      }
      if (lastSyncedSlotScripts[idx] != script) {
        lastSyncedSlotScripts[idx] = script
        runCatching { slot.evaluateJavascript(script, null) }
      }
    }
    if (lastSyncedCookieDark != effectiveDarkTheme) {
      lastSyncedCookieDark = effectiveDarkTheme
      withContext(Dispatchers.IO) {
        YouTubeEnginePolicy.syncYouTubeThemeCookie(effectiveDarkTheme)
      }
    }
  }

  // Keep saved bookmark IDs synchronized only when the patch or active watch slot changes
  var hadBookmarksSynced by remember { mutableStateOf(false) }
  val lastSyncedBookmarkKeys = remember { arrayOfNulls<String>(2) }
  LaunchedEffect(state.bookmarks, state.currentUrl, webViewRef, browseSlotId) {
    if (state.bookmarks.isEmpty() && !hadBookmarksSynced) return@LaunchedEffect
    hadBookmarksSynced = state.bookmarks.isNotEmpty()
    val patch = WatchModeScripts.buildBookmarkIdsPatch(state.bookmarks.map { it.videoId })
    val activeSlot = mediaSlotIdRef.get()
    for (idx in slotWebViews.indices) {
      val slot = slotWebViews[idx]
      if (slot == null) {
        lastSyncedBookmarkKeys[idx] = null
        continue
      }
      val slotKey = if (idx == activeSlot) "$patch|${state.currentUrl}" else patch
      if (lastSyncedBookmarkKeys[idx] != slotKey) {
        lastSyncedBookmarkKeys[idx] = slotKey
        runCatching { slot.evaluateJavascript(patch, null) }
      }
    }
  }

  // Keep SonTubeWebView background playback & low-RAM idle suspension synchronized (avoid foreground churn)
  LaunchedEffect(
    webViewRef,
    isAppInBackground,
    state.settings.audioMode,
    state.settings.backgroundPlayback,
    state.settings.closeWhenIdleInBackground,
  ) {
    val wv = webViewRef ?: return@LaunchedEffect
    val playingNow = viewModel.uiState.value.isVideoPlaying
    val keepAlive = viewModel.shouldKeepAliveInBackground()

    if (isAppInBackground) {
      wv.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(true), null)
    } else {
      wv.evaluateJavascript(WatchModeScripts.buildBackgroundTransition(false), null)
    }
    wv.syncPlaybackLifecycle(
      backgrounded = isAppInBackground,
      playing = playingNow,
      bgPlaybackAllowed = keepAlive,
    )
    if (isAppInBackground && !playingNow) {
      viewModel.autoCleanCacheIfNeeded(aggressive = false)
    }
  }

  // Persist non-blockingly and clear host reference when leaving screen
  DisposableEffect(Unit) {
    onDispose {
      if (customFullscreenView != null) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      }
      onWebViewChanged(null)
      viewModel.saveAllBeforeExit()
    }
  }

  val rootBgColor = if (state.isCustomFullscreen) Color.Black else barColor
  Box(
    modifier = Modifier.fillMaxSize().background(rootBgColor).testTag("tubeflow_root"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Status (notification) bar background colored to match YouTube's actual topbar (incl. player screen)
      if (!state.isCustomFullscreen) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .windowInsetsTopHeight(WindowInsets.statusBars)
              .background(statusBarColor)
              .testTag("synced_status_bar_bg"),
        )
      }

      // Full-screen WebView container (ZERO address bar, ZERO toolbar) with classic 55dp bottom audio mini player bar
      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        // Fixed 2-slot persistent WebView pool (active media + 1 warm preloaded browse slot for 0ms Back)
        val slotBgArgb = barColor.toArgb()
        for (slotId in 0..1) {
          val slotRole =
            when {
              slotId == mediaSlotId && state.isPopupMode -> WebSlotRole.POPUP
              slotId == mediaSlotId -> WebSlotRole.FULLSCREEN
              slotId == browseSlotId && state.isPopupMode -> WebSlotRole.BROWSE
              slotId == preloadSlotId -> WebSlotRole.PRELOAD
              else -> WebSlotRole.NONE
            }

          if (slotRole != WebSlotRole.NONE && state.isLoaded) {
            val slotGen = if (slotId == 0) slot0Gen else slot1Gen
            val recoveryUrl = if (slotId == 0) slot0RecoveryUrl else slot1RecoveryUrl
            key("youtube_slot_${slotId}_$slotGen") {
              // Keep hidden POPUP audio slot and PRELOAD browse slot at full size so YouTube
              // never fires a resize pause or drops its rendered DOM/audio pipeline.
              val containerMod =
                when (slotRole) {
                  WebSlotRole.PRELOAD ->
                    Modifier.fillMaxSize().zIndex(-2f)
                  WebSlotRole.POPUP ->
                    Modifier.fillMaxSize().zIndex(-1f)
                  WebSlotRole.BROWSE ->
                    Modifier.fillMaxSize().zIndex(0f).background(barColor)
                  else ->
                    Modifier.fillMaxSize().zIndex(1f)
                      .then(if (state.isCustomFullscreen) Modifier else Modifier.background(barColor))
                      .then(
                        if (isNavAnimating && customFullscreenView == null) {
                          Modifier.graphicsLayer {
                            val p = navAnimProgress.value
                            alpha = 0.92f + (0.08f * p)
                          }
                        } else {
                          Modifier
                        },
                      )
                }

              val slotInitialUrl =
                remember(slotId, slotGen) {
                  when {
                    !recoveryUrl.isNullOrBlank() && YouTubeUrlGuard.isYouTubeUrl(recoveryUrl) -> recoveryUrl
                    slotRole == WebSlotRole.BROWSE || slotRole == WebSlotRole.PRELOAD -> state.lastBrowseUrl
                    else -> state.pendingExternalUrl ?: state.currentUrl
                  }
                }

              Box(modifier = containerMod) {
                SonTubeSlotWebView(
                  slotId = slotId,
                  role = slotRole,
                  initialUrl = slotInitialUrl,
                  settings = latestSettings,
                  isDark = latestDark,
                  bgColorArgb = slotBgArgb,
                  adBlockEnabledRef = adBlockEnabledRef,
                  isMediaSlot = { id -> id == mediaSlotIdRef.get() },
                  isBrowseSlot = isAnyBrowseSlot,
                  isMediaPageUrl = viewModel::isMediaPageUrl,
                  onSlotWebViewChanged = updateSlotWebView,
                  onThemeDetected = viewModel::onWebThemeDetected,
                  onAdBlocked = viewModel::onAdBlocked,
                  onPlaybackChanged = viewModel::onPlaybackChanged,
                  onAudioModeToggled = viewModel::setAudioModeFromWeb,
                  onMediaInfo = viewModel::onMediaInfoChanged,
                  onPlaybackProgress = viewModel::onPlaybackProgressChanged,
                  onPageUrlChanged = viewModel::onPageUrlChanged,
                  onBrowseUrlUpdated = { latestBrowseUrlInPopup = it },
                  onBrowseProgressChanged = { browseLoadProgress = it },
                  onLoadProgressChanged = viewModel::onLoadProgressChanged,
                  onFirstPaint = viewModel::onFirstPaint,
                  onPageError = viewModel::onPageError,
                  onClearPageError = viewModel::clearPageError,
                  onRefreshAuthState = viewModel::refreshYouTubeAuthState,
                  onBlockedExternalNotice = { viewModel.showNotice(R.string.blocked_external_notice) },
                  onOpenVideoFromBrowse = openVideoFromBrowse,
                  onRequestSavedProgress = viewModel::getSavedProgressFor,
                  onDataSaverToggled = viewModel::setDataSaverFromWeb,
                  onBookmarkToggled = viewModel::toggleBookmark,
                  onOpenBookmarksRequested = viewModel::openBookmarks,
                  onOpenSettingsRequested = viewModel::openSettings,
                  onPlaybackError = viewModel::onPlaybackError,
                  onShowCustomView = { fsView, callback ->
                    if (customFullscreenView != null) {
                      callback?.onCustomViewHidden()
                    } else {
                      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                      val wasPlaying = viewModel.uiState.value.isVideoPlaying
                      runCatching {
                        webViewRef?.onResume()
                        webViewRef?.resumeTimers()
                        webViewRef?.evaluateJavascript(
                          "if(window.__stKeepPlayingOnFs)window.__stKeepPlayingOnFs(true,$wasPlaying);",
                          null,
                        )
                      }
                      fsView?.visibility = View.VISIBLE
                      customFullscreenView = fsView
                      customViewCallback = callback
                      viewModel.onCustomFullscreenChanged(true)
                    }
                  },
                  onHideCustomView = {
                    val wasPlaying = viewModel.uiState.value.isVideoPlaying
                    customFullscreenView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    viewModel.onCustomFullscreenChanged(false)
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    runCatching {
                      webViewRef?.onResume()
                      webViewRef?.resumeTimers()
                      webViewRef?.evaluateJavascript(
                        "if(window.__stKeepPlayingOnFs)window.__stKeepPlayingOnFs(false,$wasPlaying);",
                        null,
                      )
                    }
                  },
                  onBrowseRenderCrash = expandPopupToPortraitFullscreen,
                  onMediaRenderCrash = { crashedSlotId, recoverUrl ->
                    viewModel.clearPageError()
                    val safeUrl =
                      recoverUrl?.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) }
                        ?: viewModel.uiState.value.currentUrl
                    if (crashedSlotId == 0) {
                      slot0RecoveryUrl = safeUrl
                      slot0Gen += 1
                    } else {
                      slot1RecoveryUrl = safeUrl
                      slot1Gen += 1
                    }
                  },
                  modifier =
                    Modifier.fillMaxSize().testTag(
                      if (slotRole == WebSlotRole.BROWSE) {
                        "popup_browse_webview"
                      } else {
                        "youtube_fullscreen_webview"
                      },
                    ),
                )
              }
            }
          }
        }

        // App opens directly into WebView without a splash/loading screen overlay or top loading bar

        // Offline / Error state with automatic retry when internet returns
        if (state.hasError) {
          com.example.ui.components.OfflineOverlay(
            onRetry = viewModel::requestReload,
            modifier = Modifier.fillMaxSize().zIndex(5f),
          )
        }

        // Solid opaque inline playback error recovery bar (no blur or transparency)
        val playbackErr = state.playbackErrorCode
        if (playbackErr != null && !state.hasError) {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = RoundedCornerShape(16.dp),
            modifier =
              Modifier.align(Alignment.BottomCenter)
                .zIndex(4.5f)
                .fillMaxWidth()
                .padding(
                  start = 12.dp,
                  end = 12.dp,
                  bottom = if (state.isPopupMode && !state.isCustomFullscreen) 68.dp else 12.dp,
                )
                .testTag("playback_error_bar"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text(
                text =
                  stringResource(
                    if (playbackErr == 0) R.string.playback_error_stalled
                    else R.string.playback_error_title,
                  ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = viewModel::dismissPlaybackError,
                modifier = Modifier.heightIn(min = 48.dp).testTag("playback_error_dismiss"),
              ) {
                Text(stringResource(R.string.action_dismiss))
              }
              Button(
                onClick = viewModel::retryPlayback,
                modifier = Modifier.heightIn(min = 48.dp).testTag("playback_error_retry"),
              ) {
                Text(stringResource(R.string.action_retry))
              }
            }
          }
        }


        // Floating 56.dp audio mini player bar sitting flush over YouTube's bottom bar (same solid color)
        if (state.isPopupMode && !state.isCustomFullscreen) {
          MiniPlayerBar(
            title = state.mediaTitle,
            thumbUrl = state.mediaThumbUrl,
            isPlaying = state.isVideoPlaying,
            positionSec = state.mediaPositionSec,
            durationSec = state.mediaDurationSec,
            isDarkTheme = effectiveDarkTheme,
            useThumbnailBackdrop = BuildConfig.IS_W_BASE,
            useThumbnailColor = !BuildConfig.IS_W_BASE,
            onOpenPlayingScreen = expandPopupToPortraitFullscreen,
            onTogglePlayPause = {
              webViewRef?.evaluateJavascript(WatchModeScripts.buildMediaActionScript("toggle"), null)
            },
            onNext = {
              webViewRef?.evaluateJavascript(WatchModeScripts.buildMediaActionScript("next"), null)
            },
            onDismiss = closeInAppPopup,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(3f),
          )
        }

        // Snackbar notices anchored cleanly above nav bar (and above docked MiniPlayerBar when active)
        SnackbarHost(
          hostState = snackbarHostState,
          modifier =
            Modifier.align(Alignment.BottomCenter)
              .zIndex(4f)
              .windowInsetsPadding(WindowInsets.navigationBars)
              .padding(
                bottom = if (state.isPopupMode) 68.dp else 12.dp,
                start = 16.dp,
                end = 16.dp,
              ),
        )
      }

      // Navigation bar background colored to match webpage theme
      if (!state.isCustomFullscreen) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .windowInsetsBottomHeight(WindowInsets.navigationBars)
              .background(barColor)
              .testTag("synced_navigation_bar_bg"),
        )
      }
    }

    // Fullscreen HTML5 video layer rendered above the entire root Column so rotation and system-bar hide never resize/flicker it
    customFullscreenView?.let { fsView ->
      com.example.ui.components.FullscreenVideoOverlay(
        fsView = fsView,
        activity = activity,
        onSeekRelative = { deltaSec ->
          webViewRef?.evaluateJavascript(
            WatchModeScripts.buildMediaActionScript("seek_rel:$deltaSec"),
            null,
          )
        },
        getDurationSec = { viewModel.uiState.value.mediaDurationSec },
        showSeekPreview = BuildConfig.IS_W_BASE,
        modifier = Modifier.fillMaxSize().zIndex(10f),
      )
    }
  }

  if (state.showBookmarksSheet) {
    BookmarksSheet(
      bookmarks = state.bookmarks,
      onDismiss = viewModel::closeBookmarks,
      onPlayBookmark = viewModel::playBookmark,
      onRemoveBookmark = viewModel::removeBookmark,
      onClearAll = viewModel::clearBookmarks,
      showEnhancedTabs = BuildConfig.IS_W_BASE,
      watchHistory = state.watchHistory,
      onPlayHistory = viewModel::playHistoryItem,
      onRemoveHistory = viewModel::removeHistoryItem,
      onClearHistory = viewModel::clearWatchHistory,
    )
  }

  if (state.showSettingsSheet) {
    AppSettingsModal(
      settings = state.settings,
      sessionAdsBlocked = state.sessionAdsBlocked,
      isSignedInToYouTube = state.isSignedInToYouTube,
      onDismiss = viewModel::closeSettings,
      onThemeModeChanged = viewModel::setThemeMode,
      onSyncSystemBarsChanged = viewModel::setSyncSystemBars,
      onDataSaverChanged = viewModel::setDataSaverMode,
      onAudioModeChanged = viewModel::setAudioMode,
      onAutoPlayNextChanged = viewModel::setAutoPlayNext,
      onDefaultVideoQualityChanged = viewModel::setDefaultVideoQuality,
      onCloseWhenIdleChanged = viewModel::setCloseWhenIdleInBackground,
      onAdBlockEnabledChanged = viewModel::setAdBlockEnabled,
      onSkipVideoAdsChanged = viewModel::setSkipVideoAds,
      onHideCosmeticAdsChanged = viewModel::setHideCosmeticAds,
      onBlockShortsAdsChanged = viewModel::setBlockShortsAds,
      onResetAdStats = viewModel::resetAdStats,
      onSaveOnExitChanged = viewModel::setSaveOnExit,
      onAutoCleanCacheChanged = viewModel::setAutoCleanCache,
      onStrictYouTubeLockChanged = viewModel::setStrictYouTubeLock,
      onClearCache = viewModel::requestClearCache,
      onClearCookies = viewModel::requestClearCookies,
      onSignIn = { viewModel.requestYouTubeSignIn() },
      onSignOut = viewModel::requestSignOutYouTube,
      showEnhancedOptions = BuildConfig.IS_W_BASE,
    )
  }
}

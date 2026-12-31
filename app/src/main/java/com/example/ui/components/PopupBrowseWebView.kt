package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import android.content.MutableContextWrapper
import androidx.compose.ui.viewinterop.AndroidView
import com.example.adblock.YouTubeAdBlocker
import com.example.data.AppSettings
import com.example.service.BackgroundAudioHolder
import com.example.webview.JsScriptLoader
import com.example.webview.SonTubeWebView
import com.example.webview.TubeFlowJsBridge
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy
import com.example.webview.YouTubeUrlGuard
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Role assigned to a persistent [SonTubeWebView] slot so opening/closing/switching from the
 * in-app 16:10 popup player never destroys or reloads the live YouTube page behind it.
 */
enum class WebSlotRole {
  NONE,
  FULLSCREEN,
  POPUP,
  BROWSE,
  PRELOAD,
}

/**
 * Crash-safe persistent [SonTubeWebView] slot usable in FULLSCREEN, POPUP, or BROWSE role.
 * When promoted from BROWSE -> FULLSCREEN on popup close or video tap, the exact DOM, scroll
 * position, cookies, ad blocker, and WatchMode scripts remain warm with zero reload.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SonTubeSlotWebView(
  slotId: Int,
  role: WebSlotRole,
  initialUrl: String,
  settings: AppSettings,
  isDark: Boolean,
  bgColorArgb: Int,
  adBlockEnabledRef: AtomicBoolean,
  isMediaSlot: (Int) -> Boolean,
  isBrowseSlot: (Int) -> Boolean,
  isMediaPageUrl: (String) -> Boolean,
  onSlotWebViewChanged: (Int, SonTubeWebView?) -> Unit,
  onThemeDetected: (String, Boolean) -> Unit,
  onAdBlocked: (Int) -> Unit,
  onPlaybackChanged: (Boolean, Int, Int) -> Unit,
  onAudioModeToggled: (Boolean) -> Unit,
  onMediaInfo: (String, String, String) -> Unit,
  onPlaybackProgress: (Float, Float) -> Unit,
  onPageUrlChanged: (String?, Boolean) -> Unit,
  onBrowseUrlUpdated: (String) -> Unit,
  onBrowseProgressChanged: (Int) -> Unit,
  onLoadProgressChanged: (Int) -> Unit,
  onFirstPaint: () -> Unit,
  onPageError: () -> Unit,
  onClearPageError: () -> Unit,
  onRefreshAuthState: () -> Unit,
  onBlockedExternalNotice: () -> Unit,
  onOpenVideoFromBrowse: (String) -> Unit,
  onShowCustomView: (View?, WebChromeClient.CustomViewCallback?) -> Unit,
  onHideCustomView: () -> Unit,
  onBrowseRenderCrash: () -> Unit,
  modifier: Modifier = Modifier,
  onMediaRenderCrash: (Int, String?) -> Unit = { _, _ -> },
  onRequestSavedProgress: (String) -> Float = { 0f },
  onDataSaverToggled: (Boolean) -> Unit = {},
  onBookmarkToggled: (String, String, String, String) -> Unit = { _, _, _, _ -> },
  onOpenBookmarksRequested: () -> Unit = {},
  onOpenSettingsRequested: () -> Unit = {},
  onPlaybackError: (Int) -> Unit = {},
) {
  val latestSettingsRef = rememberUpdatedState(settings)
  val latestDarkRef = rememberUpdatedState(isDark)
  val latestRoleRef = rememberUpdatedState(role)
  val slotPageUrlRef = remember(slotId) { AtomicReference(initialUrl) }
  val startedLoad = remember(slotId) { AtomicBoolean(false) }
  val lastAppliedRole = remember(slotId) { AtomicReference(WebSlotRole.NONE) }
  val lastBgColorArgb = remember(slotId) { java.util.concurrent.atomic.AtomicInteger(bgColorArgb) }

  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      JsScriptLoader.init(ctx)
      val startUrl =
        initialUrl.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) }
          ?: YouTubeUrlGuard.normalizeToYouTubeTarget(null)
      val startedAsBrowse =
        latestRoleRef.value == WebSlotRole.BROWSE || latestRoleRef.value == WebSlotRole.PRELOAD
      val switchTriggered = AtomicBoolean(false)

      runCatching {
        val reclaimed =
          if (!startedAsBrowse && isMediaSlot(slotId)) {
            BackgroundAudioHolder.reclaim(slotId, ctx)
          } else {
            null
          }
        val isReclaimed = reclaimed != null
        if (isReclaimed) {
          startedLoad.set(true)
          reclaimed.url?.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) }?.let { slotPageUrlRef.set(it) }
        }
        (reclaimed ?: SonTubeWebView(MutableContextWrapper(ctx))).apply {
          layoutParams =
            ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
          setBackgroundColor(bgColorArgb)
          if (isReclaimed) {
            isAppInBackground = false
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            onResume()
            resumeTimers()
            runCatching { removeJavascriptInterface("TubeFlowBridge") }
          } else if (startedAsBrowse) {
            // Lower priority while muted browse slot sits behind active popup video decoder
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
          }

          if (!isReclaimed) {
            YouTubeEnginePolicy.configureForYouTube(
              webView = this,
              isDark = latestDarkRef.value,
            )
          }

          val jsBridge =
            TubeFlowJsBridge(
              onThemeDetected = { hex, dark ->
                if (isMediaSlot(slotId)) post { onThemeDetected(hex, dark) }
              },
              onAdBlockedCount = { count ->
                post { onAdBlocked(count) }
              },
              onPlaybackChanged = { playing, w, h ->
                if (isMediaSlot(slotId)) post { onPlaybackChanged(playing, w, h) }
              },
              onAudioModeToggled = { enabled ->
                if (isMediaSlot(slotId)) post { onAudioModeToggled(enabled) }
              },
              onMediaInfo = { vid, title, thumb ->
                if (isMediaSlot(slotId)) post { onMediaInfo(vid, title, thumb) }
              },
              onPlaybackProgress = { curSec, durSec ->
                if (isMediaSlot(slotId)) post { onPlaybackProgress(curSec, durSec) }
              },
              onDataSaverToggled = { enabled ->
                post { onDataSaverToggled(enabled) }
              },
              onBookmarkToggle = { vid, title, url, thumb ->
                post { onBookmarkToggled(vid, title, url, thumb) }
              },
              onBookmarksOpenRequested = {
                post { onOpenBookmarksRequested() }
              },
              onSettingsOpenRequested = {
                post { onOpenSettingsRequested() }
              },
              onPlaybackErrorReported = { code ->
                if (isMediaSlot(slotId)) post { onPlaybackError(code) }
              },
              isBridgeAllowed = { !YouTubeUrlGuard.isAuthUrl(slotPageUrlRef.get()) },
            )
          var bridgeAttached = false
          val syncBridgeForUrl: (WebView?, String?) -> Unit = { target, pageUrl ->
            if (target != null) {
              val shouldAttach = !YouTubeUrlGuard.isAuthUrl(pageUrl)
              if (shouldAttach && !bridgeAttached) {
                runCatching { target.addJavascriptInterface(jsBridge, "TubeFlowBridge") }
                bridgeAttached = true
              } else if (!shouldAttach && bridgeAttached) {
                runCatching { target.removeJavascriptInterface("TubeFlowBridge") }
                bridgeAttached = false
              }
            }
          }
          if (!YouTubeUrlGuard.isAuthUrl(startUrl)) {
            addJavascriptInterface(jsBridge, "TubeFlowBridge")
            bridgeAttached = true
          }

          webViewClient =
            object : WebViewClient() {
              private var coreInjectedForLoad: Boolean = false
              private var commitSyncDoneForLoad: Boolean = false
              private val pendingBlockedCount = java.util.concurrent.atomic.AtomicInteger(0)
              private val flushBlockedRunnable = Runnable {
                val delta = pendingBlockedCount.getAndSet(0)
                if (delta > 0) onAdBlocked(delta)
              }

              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
              ): Boolean {
                val targetUrl = request?.url?.toString() ?: return true
                val resolvedDeepLink = YouTubeUrlGuard.resolveYouTubeDeepLink(targetUrl)
                val candidate = resolvedDeepLink ?: targetUrl

                if (isBrowseSlot(slotId) && YouTubeUrlGuard.isYouTubeUrl(candidate) && isMediaPageUrl(candidate)) {
                  if (switchTriggered.compareAndSet(false, true)) {
                    post {
                      if (isBrowseSlot(slotId)) onOpenVideoFromBrowse(candidate)
                      switchTriggered.set(false)
                    }
                  }
                  return true
                }

                if (resolvedDeepLink != null) {
                  view?.loadUrl(resolvedDeepLink)
                  return true
                }

                val allowed =
                  YouTubeUrlGuard.isAllowedUrl(targetUrl, latestSettingsRef.value.strictYouTubeLock)
                if (!allowed) {
                  if (isMediaSlot(slotId)) view?.post { onBlockedExternalNotice() }
                  return true
                }
                return false
              }

              override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
              ): WebResourceResponse? {
                return runCatching {
                  val reqUrl = request?.url?.toString() ?: return@runCatching null
                  if (
                    YouTubeAdBlocker.shouldBlockRequest(
                      requestUrl = reqUrl,
                      pageUrl = slotPageUrlRef.get(),
                      enabled = adBlockEnabledRef.get(),
                    )
                  ) {
                    if (isMediaSlot(slotId) && pendingBlockedCount.getAndIncrement() == 0) {
                      view?.postDelayed(flushBlockedRunnable, 400L)
                    }
                    return@runCatching YouTubeAdBlocker.createBlockedResponse(reqUrl)
                  }
                  if (
                    YouTubeEnginePolicy.shouldDropNonYouTubeResource(
                      requestUrl = reqUrl,
                      strictLock = latestSettingsRef.value.strictYouTubeLock,
                    )
                  ) {
                    return@runCatching YouTubeEnginePolicy.createEmptyDropResponse()
                  }
                  super.shouldInterceptRequest(view, request)
                }.getOrNull()
              }

              override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank()) slotPageUrlRef.set(url)
                syncBridgeForUrl(view, url)
                val isAuthPage = YouTubeUrlGuard.isAuthUrl(url)
                coreInjectedForLoad = !isAuthPage
                commitSyncDoneForLoad = false

                if (isAuthPage) {
                  if (isMediaSlot(slotId)) {
                    onClearPageError()
                    onPageUrlChanged(url, view?.canGoBack() == true)
                  }
                  return
                }

                if (isBrowseSlot(slotId)) {
                  if (!url.isNullOrBlank() && YouTubeUrlGuard.isYouTubeUrl(url) && !isMediaPageUrl(url)) {
                    onBrowseUrlUpdated(url)
                  }
                  runCatching {
                    view?.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(true), null)
                    view?.evaluateJavascript(
                      YouTubeAdBlocker.buildCoreInjectionScript(latestSettingsRef.value, latestDarkRef.value),
                      null,
                    )
                    if (latestRoleRef.value == WebSlotRole.PRELOAD) {
                      (view as? SonTubeWebView)?.reapplyFreezeIfFrozen()
                    }
                  }
                } else if (isMediaSlot(slotId)) {
                  onClearPageError()
                  onPageUrlChanged(url, view?.canGoBack() == true)
                  runCatching {
                    view?.evaluateJavascript(
                      YouTubeAdBlocker.buildCoreInjectionScript(latestSettingsRef.value, latestDarkRef.value),
                      null,
                    )
                  }
                }
              }

              override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (isBrowseSlot(slotId)) {
                  runCatching {
                    view?.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(true), null)
                    if (latestRoleRef.value == WebSlotRole.PRELOAD) {
                      (view as? SonTubeWebView)?.reapplyFreezeIfFrozen()
                    }
                  }
                } else if (isMediaSlot(slotId)) {
                  onFirstPaint()
                  if (!commitSyncDoneForLoad && !coreInjectedForLoad) {
                    commitSyncDoneForLoad = true
                    runCatching {
                      view?.evaluateJavascript(
                        YouTubeAdBlocker.buildUpdateConfigScript(latestSettingsRef.value, latestDarkRef.value),
                        null,
                      )
                    }
                  }
                }
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) slotPageUrlRef.set(url)
                syncBridgeForUrl(view, url)
                if (YouTubeUrlGuard.isAuthUrl(url)) {
                  runCatching { CookieManager.getInstance().flush() }
                  if (isMediaSlot(slotId)) {
                    onFirstPaint()
                    onPageUrlChanged(url, view?.canGoBack() == true)
                    onRefreshAuthState()
                  }
                  return
                } else if (YouTubeUrlGuard.isYouTubeUrl(url) && isMediaSlot(slotId)) {
                  onRefreshAuthState()
                }
                if (isBrowseSlot(slotId)) {
                  val isHiddenPreload = latestRoleRef.value == WebSlotRole.PRELOAD
                  runCatching {
                    view?.evaluateJavascript(WatchModeScripts.buildBrowseMuteScript(true), null)
                    view?.evaluateJavascript(
                      YouTubeAdBlocker.buildUpdateConfigScript(latestSettingsRef.value, latestDarkRef.value),
                      null,
                    )
                    if (isHiddenPreload) {
                      view?.evaluateJavascript("window.__tfInBg=true;", null)
                      (view as? SonTubeWebView)?.reapplyFreezeIfFrozen()
                    }
                  }
                } else if (isMediaSlot(slotId)) {
                  onFirstPaint()
                  onPageUrlChanged(url, view?.canGoBack() == true)
                  if (coreInjectedForLoad) {
                    runCatching {
                      view?.evaluateJavascript(
                        YouTubeAdBlocker.buildUpdateConfigScript(latestSettingsRef.value, latestDarkRef.value),
                        null,
                      )
                    }
                  } else {
                    coreInjectedForLoad = true
                    runCatching {
                      view?.evaluateJavascript(
                        YouTubeAdBlocker.buildCoreInjectionScript(latestSettingsRef.value, latestDarkRef.value),
                        null,
                      )
                    }
                  }
                  maybeResumeWatchProgress(view, url, onRequestSavedProgress)
                }
              }

              override fun doUpdateVisitedHistory(
                view: WebView?,
                url: String?,
                isReload: Boolean,
              ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (!url.isNullOrBlank()) slotPageUrlRef.set(url)
                if (isBrowseSlot(slotId)) {
                  if (url.isNullOrBlank() || !YouTubeUrlGuard.isYouTubeUrl(url)) return
                  if (isMediaPageUrl(url)) {
                    if (switchTriggered.compareAndSet(false, true)) {
                      post {
                        if (isBrowseSlot(slotId)) onOpenVideoFromBrowse(url)
                        switchTriggered.set(false)
                      }
                    }
                  } else {
                    onBrowseUrlUpdated(url)
                  }
                } else if (isMediaSlot(slotId)) {
                  onPageUrlChanged(url, view?.canGoBack() == true)
                  onRefreshAuthState()
                  runCatching {
                    view?.evaluateJavascript(
                      YouTubeAdBlocker.buildUpdateConfigScript(latestSettingsRef.value, latestDarkRef.value),
                      null,
                    )
                  }
                  maybeResumeWatchProgress(view, url, onRequestSavedProgress)
                }
              }

              override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
              ) {
                super.onReceivedError(view, request, error)
                if (isMediaSlot(slotId) && request?.isForMainFrame == true) {
                  onPageError()
                }
              }

              override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
              ) {
                handler?.cancel()
              }

              override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
              ): Boolean {
                val recoverUrl = slotPageUrlRef.get()
                post {
                  if (isBrowseSlot(slotId)) {
                    onBrowseRenderCrash()
                  } else if (isMediaSlot(slotId)) {
                    onMediaRenderCrash(slotId, recoverUrl)
                  }
                }
                return true
              }
            }

          webChromeClient =
            object : WebChromeClient() {
              override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (isBrowseSlot(slotId)) {
                  onBrowseProgressChanged(newProgress)
                } else if (isMediaSlot(slotId)) {
                  onLoadProgressChanged(newProgress)
                }
              }

              override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (isMediaSlot(slotId)) onShowCustomView(view, callback)
                else callback?.onCustomViewHidden()
              }

              override fun onHideCustomView() {
                if (isMediaSlot(slotId)) onHideCustomView()
              }

              override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?,
              ) {
                callback?.invoke(origin, false, false)
              }
            }

          onSlotWebViewChanged(slotId, this)
          if (startedAsBrowse) {
            post {
              if (isBrowseSlot(slotId) && startedLoad.compareAndSet(false, true) && url.isNullOrBlank()) {
                YouTubeEnginePolicy.syncYouTubeThemeCookie(latestDarkRef.value)
                runCatching { loadUrl(startUrl) }
              }
            }
          }
        }
      }.getOrElse {
        // Safe fallback if a very low-RAM device refuses a second WebView instance
        FrameLayout(ctx).apply {
          setBackgroundColor(if (bgColorArgb != 0) bgColorArgb else AndroidColor.rgb(15, 15, 15))
          layoutParams =
            ViewGroup.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
      }
    },
    update = { view ->
      val wv = view as? SonTubeWebView ?: return@AndroidView
      if (lastBgColorArgb.getAndSet(bgColorArgb) != bgColorArgb) {
        wv.setBackgroundColor(bgColorArgb)
      }
      val prevRole = lastAppliedRole.getAndSet(role)
      if (prevRole != role) {
        when (role) {
          WebSlotRole.FULLSCREEN,
          WebSlotRole.BROWSE,
          -> {
            runCatching {
              wv.unfreezeSlot()
            }
          }
          WebSlotRole.POPUP -> {
            runCatching {
              wv.isFrozenSlot = false
              wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
          }
          WebSlotRole.PRELOAD -> {
            runCatching {
              wv.freezeAsIdleSlot()
              wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
              wv.evaluateJavascript("window.__tfInBg=true;", null)
            }
          }
          WebSlotRole.NONE -> Unit
        }
      }
      if (role == WebSlotRole.PRELOAD || role == WebSlotRole.BROWSE) {
        if (!startedLoad.get() && wv.url.isNullOrBlank()) {
          val target =
            initialUrl.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) }
              ?: YouTubeUrlGuard.normalizeToYouTubeTarget(null)
          wv.post {
            if (isBrowseSlot(slotId) && wv.url.isNullOrBlank() && startedLoad.compareAndSet(false, true)) {
              YouTubeEnginePolicy.syncYouTubeThemeCookie(latestDarkRef.value)
              runCatching { wv.loadUrl(target) }
            }
          }
        }
      } else if (wv.url.isNullOrBlank() && startedLoad.compareAndSet(false, true)) {
        YouTubeEnginePolicy.syncYouTubeThemeCookie(latestDarkRef.value)
        runCatching { wv.loadUrl(initialUrl) }
      }
    },
    onRelease = { view: View ->
      val wv = view as? SonTubeWebView ?: return@AndroidView
      onSlotWebViewChanged(slotId, null)
      if (BackgroundAudioHolder.isPreserved(wv)) {
        // Keep the playing audio WebView alive in BackgroundAudioHolder without pausing or destroying it
        runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
        return@AndroidView
      }
      runCatching {
        wv.removeJavascriptInterface("TubeFlowBridge")
        wv.evaluateJavascript(WatchModeScripts.buildPauseScript(), null)
        wv.evaluateJavascript(WatchModeScripts.buildMiniBarAudioScript(false), null)
        wv.webViewClient = WebViewClient()
        wv.webChromeClient = null
        wv.stopLoading()
        wv.clearFocus()
        // Never call global wv.onPause() here — it can pause the promoted sibling WebView!
        wv.post { runCatching { wv.destroy() } }
      }
    },
  )
}

private val WATCH_VID_REGEX = Regex("""[?&]v=([A-Za-z0-9_-]{4,24})""")

private fun maybeResumeWatchProgress(
  view: WebView?,
  url: String?,
  onRequestSavedProgress: (String) -> Float,
) {
  if (view == null || url.isNullOrBlank() || !url.contains("/watch")) return
  val vid = WATCH_VID_REGEX.find(url)?.groupValues?.getOrNull(1) ?: return
  val savedSec = onRequestSavedProgress(vid)
  if (savedSec < 5f) return
  runCatching {
    view.evaluateJavascript(
      "if(window.__stSeekToSaved)window.__stSeekToSaved('$vid',$savedSec);",
      null,
    )
  }
}

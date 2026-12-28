package com.example.service

import android.content.Context
import android.content.MutableContextWrapper
import android.view.ViewGroup
import com.example.webview.SonTubeWebView
import com.example.webview.WatchModeScripts

/**
 * Holds the active playing [SonTubeWebView] across Activity destruction (e.g. swiping the app
 * from Recents) so background audio continues uninterrupted until manually stopped.
 * Uses a [MutableContextWrapper] switched to `applicationContext` while detached to prevent
 * leaking Activity references.
 */
object BackgroundAudioHolder {

  @Volatile private var preservedWebView: SonTubeWebView? = null
  @Volatile private var preservedSlotId: Int = -1
  @Volatile private var preservedUrl: String? = null
  @Volatile private var preservedVideoPlaying: Boolean = false

  fun isHolding(): Boolean = preservedWebView != null

  fun isPreserved(webView: SonTubeWebView?): Boolean =
    webView != null && webView === preservedWebView

  fun preserve(
    slotId: Int,
    webView: SonTubeWebView,
    currentUrl: String?,
    isPlaying: Boolean,
  ) {
    val existing = preservedWebView
    if (existing != null && existing !== webView) {
      destroyWebView(existing)
    }
    (webView.context as? MutableContextWrapper)?.baseContext = webView.context.applicationContext
    (webView.parent as? ViewGroup)?.removeView(webView)
    webView.isAppInBackground = true
    webView.isMediaPlaying = isPlaying
    webView.allowBackgroundPlayback = true
    preservedWebView = webView
    preservedSlotId = slotId
    preservedUrl = currentUrl
    preservedVideoPlaying = isPlaying

    MediaPlaybackBus.setListener { action ->
      webView.post {
        webView.evaluateJavascript(WatchModeScripts.buildMediaActionScript(action), null)
      }
    }
  }

  /**
   * Reclaims the preserved [SonTubeWebView] when the Activity reopens so playback continues
   * smoothly with zero reload. Rebinds its [MutableContextWrapper] back to the new Activity.
   */
  fun reclaim(targetSlotId: Int, activityContext: Context): SonTubeWebView? {
    val wv = preservedWebView ?: return null
    preservedWebView = null
    preservedSlotId = -1
    preservedUrl = null
    preservedVideoPlaying = false
    (wv.parent as? ViewGroup)?.removeView(wv)
    (wv.context as? MutableContextWrapper)?.baseContext = activityContext
    return wv
  }

  fun peekUrl(): String? = preservedUrl

  fun wasPlaying(): Boolean = preservedVideoPlaying

  fun updatePlayingState(isPlaying: Boolean) {
    preservedVideoPlaying = isPlaying
    preservedWebView?.isMediaPlaying = isPlaying
  }

  fun dispatchMediaAction(action: String): Boolean {
    val wv = preservedWebView ?: return false
    wv.post {
      wv.evaluateJavascript(WatchModeScripts.buildMediaActionScript(action), null)
    }
    return true
  }

  fun release() {
    val wv = preservedWebView ?: return
    preservedWebView = null
    preservedSlotId = -1
    preservedUrl = null
    preservedVideoPlaying = false
    destroyWebView(wv)
  }

  private fun destroyWebView(wv: SonTubeWebView) {
    wv.post {
      runCatching {
        wv.removeJavascriptInterface("TubeFlowBridge")
        wv.evaluateJavascript(WatchModeScripts.buildPauseScript(), null)
        wv.stopLoading()
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.destroy()
      }
    }
  }
}

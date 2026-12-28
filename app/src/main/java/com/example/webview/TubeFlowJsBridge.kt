package com.example.webview

import android.webkit.JavascriptInterface

class TubeFlowJsBridge(
  private val onThemeDetected: (hexColor: String, isDark: Boolean) -> Unit,
  private val onAdBlockedCount: (count: Int) -> Unit,
  private val onPlaybackChanged: (isPlaying: Boolean, videoWidth: Int, videoHeight: Int) -> Unit,
  private val onAudioModeToggled: (enabled: Boolean) -> Unit,
  private val onBPlayToggled: (enabled: Boolean) -> Unit,
  private val onMediaInfo: (videoId: String, title: String, thumbUrl: String) -> Unit,
  private val onPlaybackProgress: (currentSec: Float, durationSec: Float) -> Unit = { _, _ -> },
  private val onDataSaverToggled: (enabled: Boolean) -> Unit = {},
  private val onBookmarkToggle: (videoId: String, title: String, url: String, thumbUrl: String) -> Unit = { _, _, _, _ -> },
  private val onBookmarksOpenRequested: () -> Unit = {},
  private val onSettingsOpenRequested: () -> Unit = {},
  private val onPlaybackErrorReported: (code: Int) -> Unit = {},
  private val isBridgeAllowed: () -> Boolean = { true },
) {

  @JavascriptInterface
  fun onThemeChanged(hexColor: String, isDark: Boolean) {
    if (!isBridgeAllowed()) return
    if (HEX_COLOR_REGEX.matches(hexColor)) {
      onThemeDetected(hexColor, isDark)
    }
  }

  @JavascriptInterface
  fun onAdBlocked(count: Int) {
    if (!isBridgeAllowed()) return
    if (count in 1..200) {
      onAdBlockedCount(count)
    }
  }

  @JavascriptInterface
  fun onPlaybackStateChanged(isPlaying: Boolean, videoWidth: Int, videoHeight: Int) {
    if (!isBridgeAllowed()) return
    onPlaybackChanged(isPlaying, videoWidth.coerceAtLeast(1), videoHeight.coerceAtLeast(1))
  }

  @JavascriptInterface
  fun onAudioModeChanged(enabled: Boolean) {
    if (!isBridgeAllowed()) return
    onAudioModeToggled(enabled)
  }

  @JavascriptInterface
  fun onBPlayChanged(enabled: Boolean) {
    if (!isBridgeAllowed()) return
    onBPlayToggled(enabled)
  }

  @JavascriptInterface
  fun onDataSaverChanged(enabled: Boolean) {
    if (!isBridgeAllowed()) return
    onDataSaverToggled(enabled)
  }

  @JavascriptInterface
  fun onBookmarkToggled(videoId: String, title: String, url: String, thumbUrl: String) {
    if (!isBridgeAllowed()) return
    val safeId = videoId.trim().take(24)
    if (!VALID_ID_REGEX.matches(safeId)) return
    val safeUrl = url.trim().take(400)
    if (!YouTubeUrlGuard.isYouTubeUrl(safeUrl)) return
    val safeThumb = if (thumbUrl.startsWith("https://")) thumbUrl.take(260) else ""
    onBookmarkToggle(safeId, title.trim().take(180), safeUrl, safeThumb)
  }

  @JavascriptInterface
  fun onOpenBookmarks() {
    if (!isBridgeAllowed()) return
    onBookmarksOpenRequested()
  }

  @JavascriptInterface
  fun onOpenSettings() {
    if (!isBridgeAllowed()) return
    onSettingsOpenRequested()
  }

  @JavascriptInterface
  fun onMediaInfoChanged(videoId: String, title: String, thumbUrl: String) {
    if (!isBridgeAllowed()) return
    val safeThumb = if (thumbUrl.startsWith("https://")) thumbUrl.take(260) else ""
    onMediaInfo(videoId.take(32), title.take(180), safeThumb)
  }

  @JavascriptInterface
  fun onPlaybackProgressChanged(currentSec: Float, durationSec: Float) {
    if (!isBridgeAllowed()) return
    val safeCur = if (currentSec.isFinite() && currentSec >= 0f) currentSec else 0f
    val safeDur = if (durationSec.isFinite() && durationSec >= 0f) durationSec else 0f
    onPlaybackProgress(safeCur, safeDur)
  }

  @JavascriptInterface
  fun onPlaybackError(code: Int) {
    if (!isBridgeAllowed()) return
    val safeCode = if (code in 0..10) code else 1
    onPlaybackErrorReported(safeCode)
  }

  companion object {
    private val HEX_COLOR_REGEX = Regex("^#[0-9a-fA-F]{6}$")
    private val VALID_ID_REGEX = Regex("^[A-Za-z0-9_-]{4,24}$")
  }
}

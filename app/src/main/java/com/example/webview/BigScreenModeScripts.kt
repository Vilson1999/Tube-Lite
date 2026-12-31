package com.example.webview

import com.example.data.LayoutMode

/**
 * Single Poster View, Shorts Single-Row, and Portrait/Landscape orientation spoofing wrapper:
 * Loads the full DOM/CSS implementation from `assets/js/youtube_bigscreen.js`.
 */
object BigScreenModeScripts {

  fun sanitizeLayoutMode(mode: LayoutMode?): LayoutMode = mode ?: LayoutMode.PORTRAIT

  fun isLandscape(mode: LayoutMode?): Boolean = sanitizeLayoutMode(mode) == LayoutMode.LANDSCAPE

  fun buildStatePatch(mode: LayoutMode): String {
    val landscape = isLandscape(mode)
    return """(function(){window.__stLandscapeMode=$landscape;if(window.__stSyncBigScreen)window.__stSyncBigScreen();})();"""
  }

  fun buildLayoutScript(mode: LayoutMode = LayoutMode.PORTRAIT): String {
    val landscape = isLandscape(mode)
    return JsScriptLoader.loadWithReplacements(
      "youtube_bigscreen.js",
      mapOf("__INIT_LANDSCAPE__" to landscape.toString()),
    )
  }
}

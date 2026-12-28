package com.example.webview

/**
 * Single Poster View & Shorts Single-Row layout script wrapper:
 * Loads the full DOM/CSS implementation from `assets/js/youtube_bigscreen.js`.
 */
object BigScreenModeScripts {

  fun sanitizeGridColumns(columns: Int): Int =
    if (columns in 1..3) columns else 1

  fun tierForColumns(columns: Int): String =
    when (sanitizeGridColumns(columns)) {
      3 -> "big_tablet"
      2 -> "small_tablet"
      else -> "mobile"
    }

  fun buildStatePatch(columns: Int): String {
    val safeCols = sanitizeGridColumns(columns)
    return """(function(){window.__stGridCols=$safeCols;if(window.__stSyncBigScreen)window.__stSyncBigScreen();})();"""
  }

  fun buildGridScript(initialColumns: Int = 1): String {
    val safeCols = sanitizeGridColumns(initialColumns)
    return JsScriptLoader.loadWithReplacements(
      "youtube_bigscreen.js",
      mapOf("__INIT_GRID_COLS__" to safeCols.toString()),
    )
  }
}

package com.example.webview

/**
 * Single Poster View & Shorts Single-Row layout script wrapper:
 * Loads the full DOM/CSS implementation from `assets/js/youtube_bigscreen.js`.
 */
object BigScreenModeScripts {

  const val BREAKPOINT_2_COL_PX = 490
  const val BREAKPOINT_3_COL_PX = 600

  enum class DeviceTier(val attrValue: String, val columns: Int) {
    MOBILE("mobile", 1),
    SMALL_TABLET("small_tablet", 2),
    BIG_TABLET("big_tablet", 3),
  }

  fun computeDeviceTier(viewportWidthDp: Int): DeviceTier =
    when {
      viewportWidthDp >= BREAKPOINT_3_COL_PX -> DeviceTier.BIG_TABLET
      viewportWidthDp >= BREAKPOINT_2_COL_PX -> DeviceTier.SMALL_TABLET
      else -> DeviceTier.MOBILE
    }

  fun computeGridColumns(
    viewportWidthDp: Int,
    @Suppress("UNUSED_PARAMETER") viewportHeightDp: Int = 0,
  ): Int = computeDeviceTier(viewportWidthDp).columns

  fun buildStatePatch(enabled: Boolean): String =
    """(function(){window.__stBigScreen=$enabled;if(window.__stSyncBigScreen)window.__stSyncBigScreen();})();"""

  fun buildBigScreenGridScript(initialEnabled: Boolean): String =
    JsScriptLoader.loadWithReplacements(
      "youtube_bigscreen.js",
      mapOf(
        "__INIT_BIGSCREEN__" to initialEnabled.toString(),
        "__BP_2_COL__" to BREAKPOINT_2_COL_PX.toString(),
        "__BP_3_COL__" to BREAKPOINT_3_COL_PX.toString(),
      ),
    )
}

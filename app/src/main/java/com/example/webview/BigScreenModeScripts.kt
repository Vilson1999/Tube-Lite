package com.example.webview

/**
 * Single Poster View and Shorts Single-Row wrapper:
 * Loads the full DOM/CSS implementation from `assets/js/youtube_bigscreen.js`.
 */
object BigScreenModeScripts {

  fun buildLayoutScript(): String = JsScriptLoader.load("youtube_bigscreen.js")
}

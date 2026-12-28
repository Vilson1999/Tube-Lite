package com.example.webview

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads modular YouTube WebView JavaScript files from `app/src/main/assets/js/`
 * and caches them in memory so scripts are editable, readable, and fast to inject.
 * Falls back to direct asset file lookup when invoked from JVM unit tests.
 */
object JsScriptLoader {

  @Volatile private var appContext: Context? = null
  private val cache = ConcurrentHashMap<String, String>()

  fun init(context: Context) {
    appContext = context.applicationContext
  }

  fun preloadAll() {
    for (name in PRELOAD_FILES) {
      runCatching { load(name) }
    }
  }

  private val PRELOAD_FILES =
    arrayOf(
      "youtube_core.js",
      "youtube_watch.js",
      "youtube_watch_unstick.js",
      "youtube_bigscreen.js",
      "youtube_lite.js",
      "youtube_hints.js",
      "youtube_skeleton.js",
    )

  fun load(fileName: String): String {
    cache[fileName]?.let { return it }
    val loaded =
      readFromAndroidAssets(fileName)
        ?: readFromClassLoader(fileName)
        ?: readFromWorkspaceAssets(fileName)
        ?: error("Missing JS asset: js/$fileName")
    cache[fileName] = loaded
    return loaded
  }

  fun loadWithReplacements(fileName: String, replacements: Map<String, String>): String {
    var script = load(fileName)
    for ((token, value) in replacements) {
      script = script.replace(token, value)
    }
    return script
  }

  private fun readFromAndroidAssets(fileName: String): String? {
    val ctx = appContext ?: return null
    return runCatching {
      ctx.assets.open("js/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()
  }

  private fun readFromClassLoader(fileName: String): String? {
    val stream =
      JsScriptLoader::class.java.classLoader?.getResourceAsStream("assets/js/$fileName")
        ?: JsScriptLoader::class.java.classLoader?.getResourceAsStream("js/$fileName")
        ?: return null
    return runCatching {
      stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()
  }

  private fun readFromWorkspaceAssets(fileName: String): String? {
    val candidates =
      listOf(
        File("src/main/assets/js/$fileName"),
        File("app/src/main/assets/js/$fileName"),
      )
    val file = candidates.firstOrNull { it.isFile } ?: return null
    return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
  }
}

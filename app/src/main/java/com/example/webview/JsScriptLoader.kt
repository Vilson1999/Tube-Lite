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

  fun preloadAll(isLite: Boolean = false) {
    for (name in PRELOAD_FILES) {
      if (isLite && name == "youtube_skeleton.js") continue
      runCatching { load(name) }
    }
  }

  fun trimMemory() {
    cache.clear()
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
    val raw =
      readFromAndroidAssets(fileName)
        ?: readFromClassLoader(fileName)
        ?: readFromWorkspaceAssets(fileName)
        ?: error("Missing JS asset: js/$fileName")
    val loaded = minifyJs(raw)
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

  /**
   * Compactly trims JS comments, indentation, blank lines, and redundant horizontal whitespace
   * while preserving string literals, regex literals, ASI line breaks, and /*__TOKEN__*/ placeholders.
   */
  internal fun minifyJs(source: String): String {
    val n = source.length
    val out = StringBuilder(n)
    var i = 0
    var atLineStart = true
    var pendingSpace = false
    var prevSigChar = '\u0000'
    val lastWord = StringBuilder()

    fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

    fun flushSpaceIfNeeded(nextChar: Char) {
      if (!pendingSpace) return
      pendingSpace = false
      if (atLineStart || nextChar == '\n') return
      val prev = if (out.isNotEmpty()) out[out.length - 1] else '\u0000'
      if (prev == '\n' || prev == '\u0000') return
      // Keep space only when needed between identifier/number tokens, regex/operator edges, or keywords
      val dropBefore = nextChar == ',' || nextChar == ';' || nextChar == ')' || nextChar == ']' || nextChar == '}'
      val dropAfter = prev == '(' || prev == '[' || prev == '{' || prev == ';' || prev == ','
      if (!dropBefore && !dropAfter) {
        out.append(' ')
      }
    }

    fun isRegexStart(): Boolean {
      if (prevSigChar == '\u0000') return true
      if (prevSigChar in "([{,;=!&|?:+-*%~^<>") return true
      if (lastWord.isNotEmpty() && isIdentPart(prevSigChar)) {
        return when (lastWord.toString()) {
          "return", "throw", "case", "typeof", "void", "delete", "in", "instanceof", "new", "of", "else", "do" -> true
          else -> false
        }
      }
      return false
    }

    while (i < n) {
      val c = source[i]
      // String literals ('...', "...", `...`)
      if (c == '\'' || c == '"' || c == '`') {
        flushSpaceIfNeeded(c)
        val quote = c
        out.append(c)
        i++
        while (i < n) {
          val sc = source[i]
          out.append(sc)
          i++
          if (sc == '\\' && i < n) {
            out.append(source[i])
            i++
          } else if (sc == quote) {
            break
          }
        }
        atLineStart = false
        prevSigChar = quote
        lastWord.setLength(0)
        continue
      }

      // Comments or regex literal starting with '/'
      if (c == '/') {
        val next = if (i + 1 < n) source[i + 1] else '\u0000'
        if (next == '/') {
          // Single-line comment: skip until newline
          i += 2
          while (i < n && source[i] != '\n') i++
          continue
        }
        if (next == '*') {
          val end = source.indexOf("*/", i + 2)
          if (end >= 0) {
            val inner = source.substring(i + 2, end)
            if (inner.startsWith("__") && inner.endsWith("__")) {
              flushSpaceIfNeeded('/')
              out.append("/*").append(inner).append("*/")
              atLineStart = false
              prevSigChar = '/'
              lastWord.setLength(0)
            } else if (!atLineStart) {
              pendingSpace = true
            }
            i = end + 2
            continue
          }
        }
        if (isRegexStart()) {
          flushSpaceIfNeeded(c)
          out.append(c)
          i++
          var inCharClass = false
          while (i < n) {
            val rc = source[i]
            out.append(rc)
            i++
            if (rc == '\\' && i < n) {
              out.append(source[i])
              i++
            } else if (rc == '[') {
              inCharClass = true
            } else if (rc == ']') {
              inCharClass = false
            } else if (rc == '/' && !inCharClass) {
              break
            } else if (rc == '\n') {
              break
            }
          }
          atLineStart = false
          prevSigChar = '/'
          lastWord.setLength(0)
          continue
        }
      }

      if (c == '\r') {
        i++
        continue
      }
      if (c == '\n') {
        pendingSpace = false
        if (!atLineStart && out.isNotEmpty() && out[out.length - 1] != '\n') {
          out.append('\n')
        }
        atLineStart = true
        i++
        continue
      }
      if (c == ' ' || c == '\t') {
        if (!atLineStart) pendingSpace = true
        i++
        continue
      }

      flushSpaceIfNeeded(c)
      out.append(c)
      atLineStart = false
      prevSigChar = c
      if (isIdentPart(c)) {
        lastWord.append(c)
      } else {
        lastWord.setLength(0)
      }
      i++
    }
    return out.toString().trim()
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

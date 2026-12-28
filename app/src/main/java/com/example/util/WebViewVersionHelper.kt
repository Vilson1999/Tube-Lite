package com.example.util

import android.content.Context
import android.webkit.WebView

/**
 * Lightweight inspector for the active Android System WebView package.
 * Used to display the engine version in Settings and gently notify users if
 * their WebView major version is older than recommended for modern YouTube.
 */
object WebViewVersionHelper {
  const val MIN_RECOMMENDED_MAJOR = 115

  fun parseMajorVersion(versionName: String?): Int? {
    val cleaned = versionName?.trim().orEmpty()
    if (cleaned.isEmpty()) return null
    val majorToken = cleaned.substringBefore('.').takeWhile { it.isDigit() }
    return majorToken.toIntOrNull()?.takeIf { it > 0 }
  }

  fun isMajorVersionOutdated(
    versionName: String?,
    minMajor: Int = MIN_RECOMMENDED_MAJOR,
  ): Boolean {
    val major = parseMajorVersion(versionName) ?: return false
    return major < minMajor
  }

  fun getWebViewVersionName(context: Context): String? {
    return runCatching {
      WebView.getCurrentWebViewPackage()?.versionName?.takeIf { it.isNotBlank() }
    }.getOrNull()
  }

  fun isWebViewOutdated(context: Context): Boolean {
    return isMajorVersionOutdated(getWebViewVersionName(context))
  }
}

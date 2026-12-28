package com.example.webview

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import java.util.Locale

/**
 * Keeps Son Tube strictly scoped to YouTube and essential Google account sign-in/consent pages.
 */
object YouTubeUrlGuard {

  private val YOUTUBE_HOSTS =
    setOf(
      "youtube.com",
      "m.youtube.com",
      "www.youtube.com",
      "music.youtube.com",
      "youtu.be",
      "studio.youtube.com",
      "youtube-nocookie.com",
      "www.youtube-nocookie.com",
    )

  private val AUTH_HOSTS =
    setOf(
      "accounts.google.com",
      "accounts.youtube.com",
      "myaccount.google.com",
      "consent.youtube.com",
      "consent.google.com",
      "gds.google.com",
      "ogs.google.com",
    )

  fun isAllowedUrl(url: String?, strictLock: Boolean = true): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = url.toUri()
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
    if (scheme != "https") return false

    val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
    if (isYouTubeHost(host) || isAuthHost(host)) return true

    return if (!strictLock) {
      host.endsWith(".google.com") || host.endsWith(".googleapis.com")
    } else {
      false
    }
  }

  /**
   * Converts vnd.youtube:// or intent:// YouTube links into HTTPS URLs so in-app navigation works smoothly.
   */
  fun resolveYouTubeDeepLink(rawUrl: String?, desktopMode: Boolean): String? {
    if (rawUrl.isNullOrBlank()) return null
    val lower = rawUrl.lowercase(Locale.ROOT)
    val base = if (desktopMode) "https://www.youtube.com" else "https://m.youtube.com"

    if (lower.startsWith("vnd.youtube://")) {
      val rest = rawUrl.removePrefix("vnd.youtube://").substringBefore("?").trim('/')
      if (rest.isNotEmpty()) {
        return "$base/watch?v=$rest"
      }
      return base
    }

    if (lower.startsWith("intent://")) {
      return runCatching {
        val parsed = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
        val fallback = parsed.getStringExtra("browser_fallback_url")
        val data = parsed.dataString
        when {
          !data.isNullOrBlank() && isYouTubeUrl(data) -> normalizeToYouTubeTarget(data, desktopMode)
          !fallback.isNullOrBlank() && isYouTubeUrl(fallback) -> normalizeToYouTubeTarget(fallback, desktopMode)
          else -> null
        }
      }.getOrNull()
    }

    if (lower.startsWith("http://") && lower.contains("youtube.com")) {
      val upgraded = "https://" + rawUrl.substringAfter("://")
      return if (isYouTubeUrl(upgraded)) normalizeToYouTubeTarget(upgraded, desktopMode) else null
    }

    return null
  }

  fun isYouTubeUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val host = url.toUri().host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
    return isYouTubeHost(host)
  }

  fun isYouTubeHost(rawHost: String): Boolean {
    val host = rawHost.lowercase(Locale.ROOT).trimEnd('.')
    return host in YOUTUBE_HOSTS || host.endsWith(".youtube.com")
  }

  fun isAuthUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val host = url.toUri().host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
    return isAuthHost(host)
  }

  fun isYouTubeHomeUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = url.toUri()
    val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
    if (!isYouTubeHost(host)) return false
    val path = uri.path.orEmpty()
    if (path.isNotEmpty() && path != "/") return false
    val query = uri.query.orEmpty().lowercase(Locale.ROOT)
    return !query.contains("v=") && !query.contains("search_query=") && !query.contains("list=")
  }

  private fun isAuthHost(rawHost: String): Boolean {
    val host = rawHost.lowercase(Locale.ROOT).trimEnd('.')
    return host in AUTH_HOSTS ||
      host.startsWith("accounts.google.") ||
      host.startsWith("consent.google.") ||
      host.startsWith("myaccount.google.") ||
      (host.startsWith("accounts.") && host.endsWith(".google.com"))
  }

  fun buildYouTubeSignInUrl(email: String?, desktopMode: Boolean): String {
    val continueTarget = if (desktopMode) "https://www.youtube.com/" else "https://m.youtube.com/"
    val base =
      "https://accounts.google.com/AccountChooser?service=youtube&uilel=3&passive=true&hl=en&continue=${Uri.encode(continueTarget)}"
    val trimmedEmail = email?.trim().orEmpty()
    return if (trimmedEmail.isNotEmpty()) {
      "$base&Email=${Uri.encode(trimmedEmail)}"
    } else {
      base
    }
  }

  fun normalizeToYouTubeTarget(url: String?, desktopMode: Boolean): String {
    val base = if (desktopMode) "https://www.youtube.com" else "https://m.youtube.com"
    if (url.isNullOrBlank()) return base

    val uri = url.toUri()
    if (uri.scheme?.equals("https", ignoreCase = true) != true) return base
    val host = uri.host?.lowercase(Locale.ROOT) ?: ""

    if (host == "youtu.be") {
      val id = uri.lastPathSegment
      return if (!id.isNullOrBlank()) "$base/watch?v=$id" else base
    }

    return if (isYouTubeHost(host)) {
      if (desktopMode && host == "m.youtube.com") {
        url.replaceFirst("https://m.youtube.com", "https://www.youtube.com")
      } else if (!desktopMode && host == "www.youtube.com") {
        url.replaceFirst("https://www.youtube.com", "https://m.youtube.com")
      } else {
        url
      }
    } else {
      base
    }
  }
}

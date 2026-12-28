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

  private val SHARED_URL_REGEX =
    Regex("""(?:https?|vnd\.youtube|intent)://[^\s<>"'\]\)]+""", RegexOption.IGNORE_CASE)

  /**
   * Extracts the first valid YouTube URL from arbitrary shared text (e.g. ACTION_SEND EXTRA_TEXT)
   * and normalizes it to a safe HTTPS YouTube target URL.
   */
  fun extractYouTubeUrlFromText(rawText: String?): String? {
    if (rawText.isNullOrBlank()) return null
    val trimmed = rawText.trim()
    // Direct URL or deep link first
    resolveYouTubeDeepLink(trimmed)?.let { return it }
    if (isYouTubeUrl(trimmed) && isAllowedUrl(trimmed, strictLock = true)) {
      return normalizeToYouTubeTarget(trimmed)
    }
    // Scan shared text for embedded URLs (e.g. "Check this video: https://youtu.be/abc123?si=xyz")
    for (match in SHARED_URL_REGEX.findAll(trimmed)) {
      val candidate = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')
      resolveYouTubeDeepLink(candidate)?.let { return it }
      if (isYouTubeUrl(candidate) && isAllowedUrl(candidate, strictLock = true)) {
        return normalizeToYouTubeTarget(candidate)
      }
    }
    return null
  }

  /**
   * Converts vnd.youtube:// or intent:// or http:// YouTube links into safe HTTPS mobile URLs so in-app playback works smoothly.
   */
  fun resolveYouTubeDeepLink(rawUrl: String?): String? {
    if (rawUrl.isNullOrBlank()) return null
    val trimmed = rawUrl.trim()
    val lower = trimmed.lowercase(Locale.ROOT)
    val base = MOBILE_BASE_URL

    if (lower.startsWith("vnd.youtube:")) {
      val afterScheme =
        if (lower.startsWith("vnd.youtube://")) {
          trimmed.substring("vnd.youtube://".length)
        } else {
          trimmed.substring("vnd.youtube:".length)
        }
      val fakeUri = "https://youtube.com/${afterScheme.trimStart('/')}".toUri()
      val queryV = fakeUri.getQueryParameter("v")?.trim().orEmpty()
      val pathOnly = afterScheme.substringBefore("?").substringBefore("#").trim('/')
      val querySuffix = afterScheme.substringAfter("?", "").substringBefore("#")
      return when {
        queryV.isNotEmpty() -> "$base/watch?v=${Uri.encode(queryV)}"
        pathOnly.startsWith("shorts/") || pathOnly.startsWith("live/") ->
          "$base/$pathOnly" + if (querySuffix.isNotEmpty()) "?$querySuffix" else ""
        pathOnly.equals("watch", ignoreCase = true) -> base
        pathOnly.isNotEmpty() -> {
          val extra = if (querySuffix.isNotEmpty()) "&$querySuffix" else ""
          "$base/watch?v=${Uri.encode(pathOnly)}$extra"
        }
        else -> base
      }
    }

    if (lower.startsWith("intent://")) {
      return runCatching {
        val parsed = Intent.parseUri(trimmed, Intent.URI_INTENT_SCHEME)
        val fallback = parsed.getStringExtra("browser_fallback_url")
        val data = parsed.dataString
        when {
          !data.isNullOrBlank() && isYouTubeUrl(data) -> normalizeToYouTubeTarget(data)
          !fallback.isNullOrBlank() && isYouTubeUrl(fallback) -> normalizeToYouTubeTarget(fallback)
          else -> null
        }
      }.getOrNull()
    }

    if (lower.startsWith("http://")) {
      val upgraded = "https://" + trimmed.substringAfter("://")
      return if (isYouTubeUrl(upgraded)) normalizeToYouTubeTarget(upgraded) else null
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

  fun buildYouTubeSignInUrl(email: String?): String {
    val base =
      "https://accounts.google.com/AccountChooser?service=youtube&uilel=3&passive=true&hl=en&continue=${Uri.encode("$MOBILE_BASE_URL/")}"
    val trimmedEmail = email?.trim().orEmpty()
    return if (trimmedEmail.isNotEmpty()) {
      "$base&Email=${Uri.encode(trimmedEmail)}"
    } else {
      base
    }
  }

  fun normalizeToYouTubeTarget(url: String?): String {
    val base = MOBILE_BASE_URL
    if (url.isNullOrBlank()) return base

    val trimmed = url.trim()
    val safeUrl =
      if (trimmed.startsWith("http://", ignoreCase = true)) {
        "https://" + trimmed.substringAfter("://")
      } else {
        trimmed
      }
    val uri = safeUrl.toUri()
    if (uri.scheme?.equals("https", ignoreCase = true) != true) return base
    val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: ""

    if (host == "youtu.be") {
      val id = uri.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
      if (id == null) return base
      val query = uri.encodedQuery?.takeIf { it.isNotBlank() }
      return if (query != null) "$base/watch?v=${Uri.encode(id)}&$query" else "$base/watch?v=${Uri.encode(id)}"
    }

    if (!isYouTubeHost(host)) return base

    // Convert /embed/<id> share links cleanly to /watch?v=<id>
    val path = uri.path.orEmpty()
    if (path.startsWith("/embed/")) {
      val id = path.removePrefix("/embed/").substringBefore("/").takeIf { it.isNotBlank() }
      if (id != null) {
        val query = uri.encodedQuery?.takeIf { it.isNotBlank() }
        return if (query != null) "$base/watch?v=${Uri.encode(id)}&$query" else "$base/watch?v=${Uri.encode(id)}"
      }
    }

    return when (host) {
      "youtube.com" -> safeUrl.replaceFirst(Regex("^https://youtube\\.com", RegexOption.IGNORE_CASE), base)
      "www.youtube.com" ->
        safeUrl.replaceFirst(Regex("^https://www\\.youtube\\.com", RegexOption.IGNORE_CASE), base)
      else -> safeUrl
    }
  }

  private const val MOBILE_BASE_URL = "https://m.youtube.com"
}

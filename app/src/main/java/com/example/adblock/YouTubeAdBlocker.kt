package com.example.adblock

import android.webkit.WebResourceResponse
import androidx.core.net.toUri
import com.example.BuildConfig
import com.example.data.AppSettings
import com.example.data.ThemeMode
import com.example.webview.BigScreenModeScripts
import com.example.webview.JsScriptLoader
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy
import com.example.webview.YouTubeUrlGuard
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * High-performance YouTube-exclusive ad blocker & playback optimizer:
 * - Zero-allocation fast-path network filtering for YouTube ad domains/endpoints only
 * - Loads DOM/CSS/ad-skipper/topbar/Data Saver scripts from `assets/js/youtube_core.js`
 */
object YouTubeAdBlocker {

  private val YOUTUBE_AD_HOST_FRAGMENTS =
    arrayOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "adservice.google.",
      "2mdn.net",
      "ads.youtube.com",
      "ad.youtube.com",
      "googleads.",
      "pubads.",
      "securepubads.",
      "pagead2.",
      "mediavisor.",
      "tpc.googlesyndication.com",
      "googleads.g.doubleclick.net",
      "static.doubleclick.net",
      "s0.2mdn.net",
      "ad.doubleclick.net",
      "imasdk.googleapis.com",
      "googletagmanager.com",
      "googletagservices.com",
      "google-analytics.com",
      "adtrafficquality.google",
      "fundingchoicesmessages.google.com",
      "static.ads-twitter.com",
    )

  private val YOUTUBE_AD_PATH_MARKERS =
    arrayOf(
      "/api/stats/ads",
      "/pagead/",
      "/pagead/interaction",
      "/pagead/adview",
      "/pagead/paralleladview",
      "/pagead/lvz",
      "/pagead/viewthroughconversion",
      "/get_midroll_info",
      "/pcs/activeview",
      "/pcs/view",
      "/ptracking",
      "/instream/ad_status.js",
      "/youtubei/v1/log_event",
    )

  private val FAST_AD_HINTS =
    arrayOf(
      "doubleclick",
      "googlesyndication",
      "googleadservices",
      "adservice.google",
      "2mdn.net",
      "ads.youtube.com",
      "ad.youtube.com",
      "googleads.",
      "pubads.",
      "securepubads.",
      "pagead2.",
      "mediavisor.",
      "imasdk.googleapis.com",
      "googletagmanager",
      "googletagservices",
      "google-analytics",
      "adtrafficquality.google",
      "fundingchoicesmessages",
      "static.ads-twitter.com",
      "/api/stats/ads",
      "/pagead/",
      "/get_midroll_info",
      "/pcs/view",
      "/ptracking",
      "/activeview",
      "ad_status.js",
      "adformat=",
      "adcontext=",
      "ad_type=",
      "ad_cpn=",
      "&oad=",
      "?oad=",
      "&oas=1",
      "?oas=1",
      "/youtubei/v1/log_event",
    )

  private val NEVER_BLOCK_HOSTS =
    setOf(
      "accounts.google.com",
      "accounts.youtube.com",
      "myaccount.google.com",
      "consent.google.com",
      "consent.youtube.com",
      "i.ytimg.com",
      "i9.ytimg.com",
      "yt3.ggpht.com",
      "yt3.googleusercontent.com",
      "fonts.googleapis.com",
      "fonts.gstatic.com",
      "jnn-pa.googleapis.com",
    )

  private val EMPTY_HEADERS = mapOf("Access-Control-Allow-Origin" to "*")
  private val EMPTY_BYTES = ByteArray(0)
  private val AD_STATUS_BYTES = "window.google_ad_status=1;".toByteArray(Charsets.UTF_8)
  private val EMPTY_AD_JSON_BYTES = """{"playerAds":[],"adPlacements":[],"adSlots":[]}""".toByteArray(Charsets.UTF_8)

  fun shouldBlockRequest(requestUrl: String?, pageUrl: String?, enabled: Boolean): Boolean {
    if (!enabled || requestUrl.isNullOrBlank()) return false

    // Zero-allocation fast-path skip for thumbnails, avatars, fonts, and static YouTube assets
    val isHttps = requestUrl.startsWith("https://")
    if (
      isHttps &&
        (
          requestUrl.startsWith("https://i.ytimg.com/") ||
            requestUrl.startsWith("https://i9.ytimg.com/") ||
            requestUrl.startsWith("https://yt3.ggpht.com/") ||
            requestUrl.startsWith("https://yt3.googleusercontent.com/") ||
            requestUrl.startsWith("https://fonts.gstatic.com/") ||
            requestUrl.startsWith("https://fonts.googleapis.com/") ||
            requestUrl.startsWith("https://www.gstatic.com/youtube/")
        )
    ) {
      return false
    }

    val lowerUrl = requestUrl.lowercase(Locale.ROOT)

    if (
      !isHttps &&
        (
          lowerUrl.contains("://i.ytimg.com/") ||
            lowerUrl.contains("://i9.ytimg.com/") ||
            lowerUrl.contains("://yt3.ggpht.com/") ||
            lowerUrl.contains("://yt3.googleusercontent.com/") ||
            lowerUrl.contains("://fonts.gstatic.com/") ||
            lowerUrl.contains("://fonts.googleapis.com/") ||
            lowerUrl.contains("://www.gstatic.com/youtube/")
        )
    ) {
      return false
    }
    if (lowerUrl.contains(".googlevideo.com/")) {
      if (
        !lowerUrl.contains("adformat=") &&
          !lowerUrl.contains("oas=1") &&
          !lowerUrl.contains("oad=") &&
          !lowerUrl.contains("ad_type=") &&
          !lowerUrl.contains("ad_cpn=")
      ) {
        return false
      }
    }

    var hasHint = false
    for (hint in FAST_AD_HINTS) {
      if (lowerUrl.contains(hint)) {
        hasHint = true
        break
      }
    }
    if (!hasHint) return false

    val activePage = pageUrl.orEmpty()
    if (activePage.isNotBlank() && !YouTubeUrlGuard.isYouTubeUrl(activePage)) {
      return false
    }

    val uri = lowerUrl.toUri()
    val host = uri.host?.trimEnd('.') ?: return false
    if (host in NEVER_BLOCK_HOSTS || host.startsWith("accounts.google.")) return false

    val path = uri.path.orEmpty()
    val query = uri.query.orEmpty()

    if (
      path.contains("/api/stats/playback") ||
        path.contains("/api/stats/watchtime") ||
        path.contains("/api/stats/atr")
    ) {
      return false
    }

    for (fragment in YOUTUBE_AD_HOST_FRAGMENTS) {
      if (host.contains(fragment)) return true
    }

    if (YouTubeUrlGuard.isYouTubeHost(host)) {
      for (marker in YOUTUBE_AD_PATH_MARKERS) {
        if (path.contains(marker)) return true
      }
      if (path.contains("/get_video_info") && query.contains("adformat=")) {
        return true
      }
      if (
        (path.contains("/generate_204") || path.contains("/error_204")) &&
          (query.contains("ad_type=") || query.contains("adformat="))
      ) {
        return true
      }
    }

    if (host.endsWith(".googlevideo.com")) {
      if (
        query.contains("adformat=") ||
          query.contains("oas=1") ||
          query.contains("oad=") ||
          query.contains("ad_type=") ||
          query.contains("ad_cpn=")
      ) {
        return true
      }
    }

    return false
  }

  fun createBlockedResponse(requestUrl: String): WebResourceResponse {
    val lower = requestUrl.lowercase(Locale.ROOT)
    return when {
      lower.contains("ad_status.js") ->
        WebResourceResponse(
          "application/javascript",
          "UTF-8",
          200,
          "OK",
          EMPTY_HEADERS,
          ByteArrayInputStream(AD_STATUS_BYTES),
        )
      lower.contains("ad_break") || lower.contains("get_midroll_info") ->
        WebResourceResponse(
          "application/json",
          "UTF-8",
          200,
          "OK",
          EMPTY_HEADERS,
          ByteArrayInputStream(EMPTY_AD_JSON_BYTES),
        )
      lower.contains(".js") ->
        WebResourceResponse(
          "application/javascript",
          "UTF-8",
          200,
          "OK",
          EMPTY_HEADERS,
          ByteArrayInputStream(EMPTY_BYTES),
        )
      lower.contains(".css") ->
        WebResourceResponse(
          "text/css",
          "UTF-8",
          200,
          "OK",
          EMPTY_HEADERS,
          ByteArrayInputStream(EMPTY_BYTES),
        )
      else ->
        WebResourceResponse(
          "text/plain",
          "UTF-8",
          204,
          "No Content",
          EMPTY_HEADERS,
          ByteArrayInputStream(EMPTY_BYTES),
        )
    }
  }

  fun buildConfigJson(
    settings: AppSettings,
    effectiveDarkTheme: Boolean,
    isLite: Boolean = !BuildConfig.IS_W_BASE,
  ): String {
    val forceMode =
      when (settings.themeMode) {
        ThemeMode.AUTO -> "auto"
        ThemeMode.LIGHT -> "light"
        ThemeMode.DARK -> "dark"
      }
    val quality = if (isLite) com.example.data.VideoQualityPref.SD360.playerLevel else settings.defaultVideoQuality.playerLevel
    return """{"ad":${settings.adBlockEnabled},"skip":${settings.skipVideoAds},"css":${settings.hideCosmeticAds},"shorts":${settings.blockShortsAds},"audio":${settings.audioMode},"bgPlay":${settings.backgroundPlayback},"autoPlayNext":${settings.autoPlayNext},"dataSaver":${settings.dataSaverMode},"lite":$isLite,"quality":"$quality","theme":"$forceMode","dark":$effectiveDarkTheme}"""
  }

  fun buildUpdateConfigScript(
    settings: AppSettings,
    effectiveDarkTheme: Boolean,
    isLite: Boolean = !BuildConfig.IS_W_BASE,
  ): String {
    val cfg = buildConfigJson(settings, effectiveDarkTheme, isLite)
    val watchPatch = WatchModeScripts.buildStatePatch(settings)
    return """(function(){window.__tfCfg=$cfg;window.__stDataSaver=${settings.dataSaverMode};if(window.__tfSync){window.__tfSync();}if(window.__stSyncSkeletons){window.__stSyncSkeletons();}})();$watchPatch"""
  }

  fun buildCoreInjectionScript(
    settings: AppSettings,
    effectiveDarkTheme: Boolean,
    includeLiteCss: Boolean = !BuildConfig.IS_W_BASE,
  ): String {
    val cfg = buildConfigJson(settings, effectiveDarkTheme, isLite = includeLiteCss)
    val coreJs =
      JsScriptLoader.loadWithReplacements(
        "youtube_core.js",
        mapOf("/*__TF_CFG__*/" to cfg),
      )
    val liteCssScript =
      if (includeLiteCss) {
        YouTubeEnginePolicy.buildLiteRenderJs()
      } else {
        YouTubeEnginePolicy.buildFastOpenHintsAndScrollJs()
      }
    val skeletonScript = JsScriptLoader.load("youtube_skeleton.js")
    val watchScript =
      WatchModeScripts.buildWatchPillsScript(
        initialAudioMode = settings.audioMode,
        initialBPlay = settings.backgroundPlayback,
        initialDataSaver = settings.dataSaverMode,
        initialAutoPlayNext = settings.autoPlayNext,
      )
    val layoutScript = BigScreenModeScripts.buildLayoutScript()
    return "$coreJs\n$liteCssScript\n$skeletonScript\n$watchScript\n$layoutScript"
  }
}

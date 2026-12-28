package com.example.webview

import android.content.Context
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.core.net.toUri
import com.example.BuildConfig
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * Custom YouTube-only lightweight rendering engine configuration.
 * - Configures WebView strictly for YouTube media streaming (strips generic browser bloat)
 * - Enforces a fast subresource allowlist so only YouTube & required Google auth assets load
 * - Drops third-party trackers/analytics/bloat immediately with 204 No Content
 * - Injects GPU-saving CSS (disables heavy ambient lighting canvas, reduces overdraw, enables content-visibility)
 */
object YouTubeEnginePolicy {

  private val ALLOWED_DOMAIN_SUFFIXES =
    arrayOf(
      "youtube.com",
      "youtu.be",
      "youtube-nocookie.com",
      "googlevideo.com",
      "ytimg.com",
      "ggpht.com",
      "googleusercontent.com",
      "gstatic.com",
      "googleapis.com",
      "google.com",
      "recaptcha.net",
    )

  private val BLOCKED_TELEMETRY_SUBSTRINGS =
    arrayOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "adservice.google.",
      "2mdn.net",
      "connect.facebook.",
      "scorecardresearch.com",
      "quantserve.com",
      "hotjar.com",
    )

  private val EMPTY_204_RESPONSE_HEADERS = mapOf("Access-Control-Allow-Origin" to "*")

  /**
   * Configures a SonTubeWebView according to the active variant:
   * - SonTube Lite (`isWBase = false`): 2GB RAM profile (low CPU/GPU, fast & lite, no pre-raster overhead)
   * - SonTube (`isWBase = true`): 3GB+ RAM profile (moderate CPU/GPU, balanced pre-raster & smooth animations)
   */
  fun configureForYouTube(
    webView: SonTubeWebView,
    desktopMode: Boolean,
    isDark: Boolean,
    isWBase: Boolean = BuildConfig.IS_W_BASE,
  ) {
    webView.apply {
      setLayerType(View.LAYER_TYPE_HARDWARE, null)
      setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
      if (!isWBase) {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        isScrollbarFadingEnabled = false
      }
      isHapticFeedbackEnabled = true
      setBackgroundColor(if (isDark) android.graphics.Color.rgb(15, 15, 15) else android.graphics.Color.WHITE)

      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false

        // Baseline Play Protect & security hygiene for both variants
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION")
        setGeolocationEnabled(false)
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        safeBrowsingEnabled = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        cacheMode = WebSettings.LOAD_DEFAULT

        if (!isWBase) {
          // SonTube Lite (2GB RAM): custom tuned optimizations for low RAM/CPU/GPU and fast speed
          setNeedInitialFocus(false)
          setSupportZoom(false)
          builtInZoomControls = false
          displayZoomControls = false
          textZoom = 100
          layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
          offscreenPreRaster = false
          userAgentString = buildUserAgent(webView.context, desktopMode)
        } else {
          // SonTube (3GB+ RAM): balanced tile pre-rasterization & smooth animations for moderate CPU/GPU
          offscreenPreRaster = true
          userAgentString =
            if (desktopMode) {
              buildUserAgent(webView.context, true)
            } else {
              WebSettings.getDefaultUserAgent(webView.context)
            }
        }

        loadsImagesAutomatically = true
        blockNetworkImage = false

        // Let YouTube render native dark/light CSS without WebView algorithmic distortion
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
          isAlgorithmicDarkeningAllowed = false
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
          @Suppress("DEPRECATION")
          forceDark = WebSettings.FORCE_DARK_OFF
        }

        useWideViewPort = desktopMode
        loadWithOverviewMode = desktopMode
      }
    }

    CookieManager.getInstance().apply {
      setAcceptCookie(true)
      setAcceptThirdPartyCookies(webView, true)
    }
  }

  private val PREF_COOKIE_REGEX = Regex("""(?:^|;\s*)PREF=([^;]+)""")
  private val PREF_F6_REGEX = Regex("""f6=([0-9a-fA-F]+)""")

  /**
   * Synchronizes YouTube's server-side PREF theme cookie (`f6=400` dark / `f6=80000` light)
   * before initial request or on live system theme changes so YouTube never flashes the wrong theme.
   */
  fun syncYouTubeThemeCookie(isDark: Boolean) {
    runCatching {
      val cm = CookieManager.getInstance()
      cm.setAcceptCookie(true)
      val domains = arrayOf("https://m.youtube.com", "https://www.youtube.com")
      val targetFlag = if (isDark) "f6=400" else "f6=80000"
      var changed = false
      for (origin in domains) {
        val existingCookie = cm.getCookie(origin).orEmpty()
        val existingPref = PREF_COOKIE_REGEX.find(existingCookie)?.groupValues?.getOrNull(1).orEmpty()
        val existingF6 = PREF_F6_REGEX.find(existingPref)?.groupValues?.getOrNull(1)?.toLongOrNull(16)
        val alreadyMatches =
          if (isDark) {
            existingF6 != null && (existingF6 and 0x400L) != 0L
          } else {
            existingF6 != null && (existingF6 and 0x400L) == 0L && (existingF6 and 0x80000L) != 0L
          }
        if (alreadyMatches) continue
        val nextPref =
          when {
            existingPref.isBlank() -> targetFlag
            PREF_F6_REGEX.containsMatchIn(existingPref) ->
              existingPref.replace(PREF_F6_REGEX, targetFlag)
            else -> "$existingPref&$targetFlag"
          }
        cm.setCookie(
          origin,
          "PREF=$nextPref; domain=.youtube.com; path=/; max-age=31536000; SameSite=Lax; Secure",
        )
        changed = true
      }
      if (changed) cm.flush()
    }
  }

  /**
   * Fast-path subresource gatekeeping: drops non-YouTube third-party trackers & unrelated domains
   * so RAM, sockets, CPU, and bandwidth go strictly toward YouTube streaming.
   */
  fun shouldDropNonYouTubeResource(requestUrl: String?, strictLock: Boolean): Boolean {
    if (!strictLock || requestUrl.isNullOrBlank()) return false
    // Allow inline data/blob URLs created by YouTube's HTML5 MSE video engine (zero allocation)
    if (requestUrl.startsWith("data:", ignoreCase = true) || requestUrl.startsWith("blob:", ignoreCase = true)) {
      return false
    }

    val lowerUrl = requestUrl.lowercase(Locale.ROOT)

    // Fast drop for known third-party analytics/trackers
    for (blocked in BLOCKED_TELEMETRY_SUBSTRINGS) {
      if (lowerUrl.contains(blocked)) return true
    }

    // Fast allow for hot YouTube video segments, APIs, scripts, fonts & thumbnails
    if (
      lowerUrl.contains(".googlevideo.com/") ||
        lowerUrl.contains("://i.ytimg.com/") ||
        lowerUrl.contains("://i9.ytimg.com/") ||
        lowerUrl.contains("://yt3.ggpht.com/") ||
        lowerUrl.contains("://yt3.googleusercontent.com/") ||
        lowerUrl.contains("://m.youtube.com/") ||
        lowerUrl.contains("://www.youtube.com/") ||
        lowerUrl.contains("://www.gstatic.com/") ||
        lowerUrl.contains("://fonts.gstatic.com/") ||
        lowerUrl.contains("://fonts.googleapis.com/") ||
        lowerUrl.contains("://youtubei.googleapis.com/") ||
        lowerUrl.contains("://jnn-pa.googleapis.com/")
    ) {
      return false
    }

    // Allow YouTube & essential Google CDN/auth hosts (including regional Google auth)
    val host = lowerUrl.toUri().host?.trimEnd('.') ?: return false
    if (host.startsWith("accounts.google.") || host.startsWith("consent.google.") || host.startsWith("myaccount.google.")) {
      return false
    }
    for (allowed in ALLOWED_DOMAIN_SUFFIXES) {
      if (host == allowed || host.endsWith(".$allowed")) {
        return false
      }
    }
    return true
  }

  fun createEmptyDropResponse(): WebResourceResponse =
    WebResourceResponse(
      "text/plain",
      "UTF-8",
      204,
      "No Content",
      EMPTY_204_RESPONSE_HEADERS,
      ByteArrayInputStream(ByteArray(0)),
    )

  /**
   * Compact GPU-saving & low-animation CSS for SonTube Lite (2GB RAM, low CPU/GPU):
   * - Removes heavy ambient/cinematic lighting canvas behind video player
   * - Removes backdrop-filter blur, inline browse previews, & heavy UI effects
   * - Uses content-visibility:auto on off-screen comment threads for smooth scrolling
   * - Styles video feed posters/thumbnails at 16:9 aspect ratio (excluding Shorts & player)
   * - Hides "Open in YouTube App" upsell banners for clean native fullscreen streaming
   */
  fun buildLiteRenderJs(): String =
    "${JsScriptLoader.load("youtube_lite.js")}\n${buildFastOpenHintsAndScrollJs()}"

  /**
   * Shared fast-open preconnect hints, smart prefetch, 2-page cache & lite nav animations for BOTH variants.
   */
  fun buildFastOpenHintsAndScrollJs(): String = JsScriptLoader.load("youtube_hints.js")

  private val CHROME_VERSION_REGEX = Regex("""Chrome/([\d.]+)""")
  private val VERSION_TOKEN_REGEX = Regex("""Version/\d+\.\d+\s*""")
  private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

  @Volatile private var cachedMobileUa: String? = null
  @Volatile private var cachedDesktopUa: String? = null

  /**
   * Derives a clean Chrome User-Agent directly from the device's actual System WebView UA
   * (stripping only the `; wv` and `Version/X.X` markers) so User-Agent, Sec-CH-UA headers,
   * and Chromium engine fingerprint stay 100% consistent and avoid YouTube bot checks.
   */
  fun buildUserAgent(context: Context, desktopMode: Boolean): String {
    if (desktopMode) {
      cachedDesktopUa?.let { return it }
    } else {
      cachedMobileUa?.let { return it }
    }
    val defaultUa = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    if (desktopMode) {
      val chromeVersion =
        CHROME_VERSION_REGEX.find(defaultUa)?.groupValues?.getOrNull(1) ?: "131.0.0.0"
      val ua = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
      if (defaultUa.isNotBlank()) cachedDesktopUa = ua
      return ua
    }
    if (defaultUa.isBlank()) {
      return "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
    val ua =
      defaultUa
        .replace("; wv", "")
        .replace(VERSION_TOKEN_REGEX, "")
        .replace(MULTI_SPACE_REGEX, " ")
        .trim()
    cachedMobileUa = ua
    return ua
  }
}

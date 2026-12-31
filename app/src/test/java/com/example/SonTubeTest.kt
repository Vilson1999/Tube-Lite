package com.example

import android.content.Context
import android.view.LayoutInflater
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.example.adblock.YouTubeAdBlocker
import com.example.data.AppSettings
import com.example.viewmodel.TubeFlowViewModel
import com.example.webview.TubeFlowJsBridge
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy
import com.example.webview.YouTubeUrlGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SonTubeTest {

  @Test
  fun `app defaults match user requirements`() {
    val defaults = AppSettings()
    assertTrue("B play must be ON by default", defaults.backgroundPlayback)
    assertFalse("Audio mode must be OFF by default", defaults.audioMode)
    assertTrue("YouTube ad blocker must be ON by default", defaults.adBlockEnabled)
    assertTrue("Save on exit must be ON by default", defaults.saveOnExit)
    assertTrue("Auto clean cache must be ON by default", defaults.autoCleanCache)
  }

  @Test
  fun `ad blocker blocks youtube ad domains and endpoints only`() {
    val page = "https://m.youtube.com/watch?v=dQw4w9WgXcQ"
    assertTrue(
      YouTubeAdBlocker.shouldBlockRequest("https://googleads.g.doubleclick.net/pagead/id", page, true),
    )
    assertTrue(
      YouTubeAdBlocker.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", page, true),
    )
    assertTrue(
      YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/ads?ns=yt", page, true),
    )
    assertFalse(
      "Do not intercept /player/ad_break to avoid YouTube bot checks",
      YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/youtubei/v1/player/ad_break", page, true),
    )
    assertTrue(
      YouTubeAdBlocker.shouldBlockRequest("https://rr1---sn.googlevideo.com/videoplayback?adformat=1_2", page, true),
    )
    // Must respect disabled toggle
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://googleads.g.doubleclick.net/pagead/id", page, false),
    )
  }

  @Test
  fun `ad blocker never blocks playback, auth, thumbnails, or botguard`() {
    val page = "https://m.youtube.com/watch?v=dQw4w9WgXcQ"
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/playback?ns=yt", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/watchtime?ns=yt", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/atr?ns=yt", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://jnn-pa.googleapis.com/v1/generateIT", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://accounts.google.com/ServiceLogin?service=youtube", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg", page, true),
    )
    assertFalse(
      YouTubeAdBlocker.shouldBlockRequest("https://rr1---sn.googlevideo.com/videoplayback?itag=18", page, true),
    )
  }

  @Test
  fun `blocked responses return safe stubs`() {
    val statusResp = YouTubeAdBlocker.createBlockedResponse("https://m.youtube.com/instream/ad_status.js")
    assertEquals(200, statusResp.statusCode)
    assertEquals("window.google_ad_status=1;", statusResp.data.bufferedReader().readText())

    val breakResp = YouTubeAdBlocker.createBlockedResponse("https://m.youtube.com/youtubei/v1/player/ad_break")
    assertEquals(200, breakResp.statusCode)
    assertEquals("""{"playerAds":[],"adPlacements":[],"adSlots":[]}""", breakResp.data.bufferedReader().readText())
  }

  @Test
  fun `url guard allows youtube and regional google auth while locking external sites`() {
    assertTrue(YouTubeUrlGuard.isAllowedUrl("https://m.youtube.com/watch?v=abc", strictLock = true))
    assertTrue(YouTubeUrlGuard.isAllowedUrl("https://accounts.google.com/AccountChooser", strictLock = true))
    assertTrue(YouTubeUrlGuard.isAllowedUrl("https://accounts.google.co.in/CheckCookie", strictLock = true))
    assertTrue(YouTubeUrlGuard.isAllowedUrl("https://consent.google.co.uk/m", strictLock = true))
    assertFalse(YouTubeUrlGuard.isAllowedUrl("https://evil.example.com", strictLock = true))
    assertFalse(YouTubeUrlGuard.isAllowedUrl("http://m.youtube.com", strictLock = true))

    val signIn = YouTubeUrlGuard.buildYouTubeSignInUrl("user@gmail.com")
    assertTrue(signIn.startsWith("https://accounts.google.com/AccountChooser?"))
    assertTrue(signIn.contains("user%40gmail.com"))
    assertTrue(signIn.contains("m.youtube.com"))

    val deepLink = YouTubeUrlGuard.resolveYouTubeDeepLink("vnd.youtube://dQw4w9WgXcQ")
    assertEquals("https://m.youtube.com/watch?v=dQw4w9WgXcQ", deepLink)
  }

  @Test
  fun `engine policy allows auth and blocks third-party trackers`() {
    assertFalse(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://m.youtube.com/", true))
    assertFalse(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://accounts.google.co.in/signin", true))
    assertFalse(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://jnn-pa.googleapis.com/x", true))
    assertFalse(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://www.recaptcha.net/recaptcha/api.js", true))
    assertTrue(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://doubleclick.net/pixel", true))
    assertTrue(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://connect.facebook.net/sdk.js", true))
    assertTrue(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://example.org/banner.js", true))
  }

  @Test
  fun `js bridge validates hex colors, ad counts, and https thumbnails`() {
    var capturedTheme: String? = null
    var capturedAds = 0
    var capturedThumb: String? = null
    var capturedDims = 0 to 0

    val bridge =
      TubeFlowJsBridge(
        onThemeDetected = { hex, _ -> capturedTheme = hex },
        onAdBlockedCount = { capturedAds += it },
        onPlaybackChanged = { _, w, h -> capturedDims = w to h },
        onAudioModeToggled = {},
        onMediaInfo = { _, _, thumb -> capturedThumb = thumb },
      )

    bridge.onThemeChanged("invalid", true)
    assertEquals(null, capturedTheme)
    bridge.onThemeChanged("#0f0f0f", true)
    assertEquals("#0f0f0f", capturedTheme)

    bridge.onAdBlocked(0)
    bridge.onAdBlocked(500)
    bridge.onAdBlocked(3)
    assertEquals(3, capturedAds)

    bridge.onPlaybackStateChanged(true, 0, -5)
    assertEquals(1 to 1, capturedDims)

    bridge.onMediaInfoChanged("id", "Title", "http://insecure.example/a.jpg")
    assertEquals("", capturedThumb)
    bridge.onMediaInfoChanged("id", "Title", "https://i.ytimg.com/vi/id/mqdefault.jpg")
    assertEquals("https://i.ytimg.com/vi/id/mqdefault.jpg", capturedThumb)
  }

  @Test
  fun `notification layout uses 16 to 10 thumbnail ratio`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Son Tube", context.getString(R.string.app_name))

    val view = LayoutInflater.from(context).inflate(R.layout.notification_media_player, null)
    val thumb = view.findViewById<ImageView>(R.id.notif_thumbnail)
    assertNotNull(thumb)
    val ratio = thumb.layoutParams.width.toFloat() / thumb.layoutParams.height.toFloat()
    assertEquals("Notification thumbnail must be 16:10", 1.6f, ratio, 0.01f)
  }

  @Test
  fun `music mode uses renamed label and blurred poster controls`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Music Mode", context.getString(R.string.setting_audio_mode))

    val script = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = false)
    assertTrue("Should show crisp full-opacity poster layer with no blur", script.contains("st-ov-poster") && script.contains("filter:none;opacity:1"))
    assertFalse("Music mode thumbnail must not be blurred", script.contains("blur(8px)"))
    assertTrue("Should pin controls and progress bar to bottom", script.contains("justify-content:flex-end"))
    assertTrue("Should include previous control", script.contains("st-ov-prev"))
    assertTrue("Should include play/pause control", script.contains("st-ov-play"))
    assertTrue("Should include next control", script.contains("st-ov-next"))
    assertTrue("Should include seekable progress bar", script.contains("st-ov-seek"))
    assertTrue("Should re-populate poster src if cleared", script.contains("!poster.getAttribute('src')"))
    assertTrue("Should match modern subscribe view-model", script.contains("subscribe-button-view-model"))
    assertTrue("Should support fallback pills row", script.contains("st-watch-pills-row"))
    assertTrue("Should support SPA re-mount guard", script.contains("__stEnsureWatchMounted"))
    assertTrue("Should handle watch and live video pages", script.contains("function isWatchPage()"))
    assertTrue("Should retry beyond 4s for slow loads", script.contains("mountRetries < 24"))
    assertFalse("Must never use innerHTML on YouTube (Trusted Types CSP)", script.contains(".innerHTML"))
    assertTrue("Should build SVG icons via createElementNS", script.contains("createElementNS"))
  }

  @Test
  fun `in-app popup player scripts, strings, and viewmodel transitions work cleanly`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    assertTrue(app.getString(R.string.cd_popup_play).isNotBlank())
    assertTrue(app.getString(R.string.cd_popup_pause).isNotBlank())
    assertTrue(app.getString(R.string.cd_popup_close).isNotBlank())

    val vm = TubeFlowViewModel(app)
    assertTrue(vm.isMediaPageUrl("https://m.youtube.com/watch?v=abc123"))
    assertTrue(vm.isMediaPageUrl("https://m.youtube.com/shorts/xyz"))
    assertTrue(vm.isMediaPageUrl("https://m.youtube.com/live/123"))
    assertFalse(vm.isMediaPageUrl("https://m.youtube.com/"))
    assertFalse(vm.isMediaPageUrl("https://m.youtube.com/results?search_query=music"))

    vm.onPageUrlChanged("https://m.youtube.com/results?search_query=music", canGoBack = true)
    assertEquals("https://m.youtube.com/results?search_query=music", vm.uiState.value.lastBrowseUrl)

    vm.onPageUrlChanged("https://m.youtube.com/watch?v=abc123", canGoBack = true)
    vm.onPlaybackChanged(true, 16, 9)
    assertTrue("Playing media page should allow popup mode", vm.canEnterPopupMode())

    vm.enterPopupMode()
    assertTrue(vm.uiState.value.isPopupMode)
    assertFalse(vm.canEnterPopupMode())

    vm.expandPopupToFullscreen()
    assertFalse(vm.uiState.value.isPopupMode)
    assertTrue(vm.uiState.value.isVideoPlaying)

    vm.enterPopupMode()
    vm.closePopupMode()
    assertFalse(vm.uiState.value.isPopupMode)
    assertFalse(vm.uiState.value.isVideoPlaying)
    assertEquals("https://m.youtube.com/results?search_query=music", vm.uiState.value.currentUrl)

    val enableJs = WatchModeScripts.buildMiniBarAudioScript(true)
    val disableJs = WatchModeScripts.buildMiniBarAudioScript(false)
    val pauseJs = WatchModeScripts.buildPauseScript()
    assertTrue(enableJs.contains("__stMiniAudio=true") && enableJs.contains("__stInPopup=true"))
    assertTrue(disableJs.contains("__stMiniAudio=false") && disableJs.contains("__stInPopup=false"))
    assertTrue(pauseJs.contains("vs[i].pause()"))
  }

  @Test
  fun `side-by-side engine variants expose distinct package IDs and lite css toggle`() {
    assertTrue(
      "Package ID must be com.sontubelite.vilson (SonTube Lite) or com.sontube.vilson (SonTube)",
      BuildConfig.APPLICATION_ID == "com.sontubelite.vilson" ||
        BuildConfig.APPLICATION_ID == "com.sontube.vilson",
    )
    assertTrue(BuildConfig.ENGINE_DISPLAY_NAME.isNotBlank())
    val settings = AppSettings()
    val liteScript = YouTubeAdBlocker.buildCoreInjectionScript(settings, effectiveDarkTheme = true, includeLiteCss = true)
    val fullScript = YouTubeAdBlocker.buildCoreInjectionScript(settings, effectiveDarkTheme = true, includeLiteCss = false)
    assertTrue("SonTube Lite must include low-effect GPU CSS and reduced animations", liteScript.contains("st-lite-engine-css") && liteScript.contains("transition-duration:70ms"))
    assertFalse("SonTube (4GB+ RAM) must skip low-effect CSS to render YouTube normally", fullScript.contains("st-lite-engine-css"))
    assertTrue("SonTube (4GB+ RAM) must still include fast preconnect hints and scroll memory", fullScript.contains("st-preconnect-yt") && fullScript.contains("__stScrollMemoryInstalled"))
    assertTrue("SonTube must retain watch pills and Music Mode", fullScript.contains("st-watch-pills"))
    assertTrue("SonTube must retain ad blocker", fullScript.contains("__tfInstalled"))
  }

  @Test
  fun `media cache enforces 100mb limit by evicting oldest files first`() {
    assertEquals(100L * 1024L * 1024L, com.example.util.CacheCleaner.MAX_MEDIA_CACHE_BYTES)
    assertEquals(64L * 1024L * 1024L, com.example.util.CacheCleaner.MAX_APP_CACHE_BYTES)
    val tempDir = kotlin.io.path.createTempDirectory("sontube_cache_test").toFile()
    try {
      val oldFile = java.io.File(tempDir, "old_media.bin").apply { writeBytes(ByteArray(600)) }
      val midFile = java.io.File(tempDir, "mid_media.bin").apply { writeBytes(ByteArray(600)) }
      val newFile = java.io.File(tempDir, "new_media.bin").apply { writeBytes(ByteArray(600)) }
      val lockFile = java.io.File(tempDir, "LOCK").apply { writeBytes(ByteArray(100)) }
      oldFile.setLastModified(1000L)
      midFile.setLastModified(2000L)
      newFile.setLastModified(3000L)
      lockFile.setLastModified(500L)

      val freed = com.example.util.CacheCleaner.pruneOldestIfOverLimit(
        dirs = listOf(tempDir),
        maxBytes = 1500L,
        targetBytes = 1000L,
      )
      assertTrue("Should free oldest entries when over cap", freed >= 1200L)
      assertFalse("Oldest file should be deleted", oldFile.exists())
      assertFalse("Second oldest file should be deleted to reach target", midFile.exists())
      assertTrue("Newest file should be preserved", newFile.exists())
      assertTrue("Protected LOCK file must never be deleted", lockFile.exists())
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun `mini bar scripts respect user pause and never trigger fullscreen resume loop`() {
    val enterMini = WatchModeScripts.buildMiniBarAudioScript(true)
    val pauseJs = WatchModeScripts.buildPauseScript()
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = false)
    val browseMuteOn = WatchModeScripts.buildBrowseMuteScript(true)
    val browseMuteOff = WatchModeScripts.buildBrowseMuteScript(false)
    assertFalse("Mini bar entry must not trigger fullscreen resume loop", enterMini.contains("__stKeepPlayingOnFs"))
    assertTrue("Mini bar entry clears pending resume guards", enterMini.contains("__stClearResumeGuard"))
    assertTrue("Mini bar guards active playback across switch", enterMini.contains("__stPopupTimers"))
    assertTrue("Pause script marks user pause", pauseJs.contains("__stUserPaused=true"))
    assertTrue("Pause script clears popup resume timers", pauseJs.contains("__stClearPopupTimers"))
    assertTrue("Resume guard skips popup mode and user pauses", watchJs.contains("window.__stInPopup || window.__stUserPaused"))
    assertTrue("Browse mute suppresses inline preview autoplay", browseMuteOn.contains("st-browse-mute-css"))
    assertTrue("Browse unmute restores HTMLMediaElement.play", browseMuteOff.contains("window.__stOrigMediaPlay"))
    assertFalse("Browse mute must never use innerHTML", browseMuteOn.contains(".innerHTML"))
  }

  @Test
  fun `watch script hides mobile Open App button without innerHTML`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = false)
    assertTrue("Should define hideOpenAppButtons helper", watchJs.contains("function hideOpenAppButtons()"))
    assertTrue("Should hide ytm-open-app-button via CSS", watchJs.contains("ytm-open-app-button"))
    assertTrue("Should mark matched Open App controls", watchJs.contains("data-st-open-app"))
    assertFalse("Must never use innerHTML", watchJs.contains(".innerHTML"))
    assertFalse("Must never anchor pills to sticky player container", watchJs.contains("allowPlayerAnchor"))
    assertTrue("Should guard against mounting inside player or header chrome", watchJs.contains("function isInsidePlayerOrChrome("))
    assertTrue("Should keep pills in static normal flow below Subscribe row", watchJs.contains("position:static !important"))
    assertTrue("Should nudge Subscribe pill right of owner avatar", watchJs.contains("margin-left:14px !important"))
    assertTrue("Should keep owner avatar from shrinking under Subscribe pill", watchJs.contains("flex-shrink:0 !important"))
    assertTrue("Should prevent inline pills from forcing 100% width and crushing owner avatar", watchJs.contains("st-watch-pills-inline") && watchJs.contains("width:auto !important"))
    assertTrue("Should include modern avatar and subscribe view-model selectors", watchJs.contains("yt-avatar-shape") && watchJs.contains("yt-subscribe-button-view-model"))
    assertTrue("Should measure and enforce real avatar-to-Subscribe clearance", watchJs.contains("function ensureOwnerAvatarClearance("))
  }

  @Test
  fun `webview version helper parses major version and flags outdated builds`() {
    assertEquals(128, com.example.util.WebViewVersionHelper.parseMajorVersion("128.0.6613.88"))
    assertEquals(114, com.example.util.WebViewVersionHelper.parseMajorVersion("114.0.5735.196"))
    assertEquals(null, com.example.util.WebViewVersionHelper.parseMajorVersion(""))
    assertEquals(null, com.example.util.WebViewVersionHelper.parseMajorVersion("unknown"))
    assertTrue(com.example.util.WebViewVersionHelper.isMajorVersionOutdated("114.0.5735.196"))
    assertFalse(com.example.util.WebViewVersionHelper.isMajorVersionOutdated("115.0.5790.166"))
    assertFalse(com.example.util.WebViewVersionHelper.isMajorVersionOutdated("130.0.6723.102"))
    assertFalse(com.example.util.WebViewVersionHelper.isMajorVersionOutdated(null))
  }

  @Test
  fun `music, popup, and b mode keep-alive rules behave accurately without pip`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    assertFalse(
      "Core script must not include legacy pip config key",
      coreJs.contains("\"pip\":"),
    )
    assertFalse(
      "Core script must not include removed __stInPip flag",
      coreJs.contains("__stInPip"),
    )

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertFalse("Watch script must not show PiP pill", watchJs.contains("st-pill-pip") || watchJs.contains("onEnterPipRequested"))
    assertFalse("Watch script should not show B play pill", watchJs.contains("st-pill-bplay") || watchJs.contains("'B play'"))
    assertTrue("Music mode should reset tiny quality lock per video ID", watchJs.contains("lastQualityVid"))
    assertTrue("Music mode should pause overlay sync timer during popup mode", watchJs.contains("window.__stInPopup"))
    assertFalse("Bottom bar must not force solid dark color override", watchJs.contains("html[dark] ytm-pivot-bar-renderer"))
    assertFalse("Bottom bar must not force solid light color override", watchJs.contains("html:not([dark]) ytm-pivot-bar-renderer"))
    assertTrue("Watch script must exclude Shorts from keep-alive", watchJs.contains("function isShortsPage()") && watchJs.contains("if (isShortsPage()) return false;"))

    val miniJs = WatchModeScripts.buildMiniBarAudioScript(true)
    assertTrue("Mini player script must exclude Shorts", miniJs.contains("indexOf('/shorts')===0"))

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onPageUrlChanged("https://m.youtube.com/watch?v=abc123", canGoBack = true)
    vm.onPlaybackChanged(true, 16, 9)
    assertTrue("Regular playing video should allow background play", vm.shouldKeepAliveInBackground())

    vm.onPageUrlChanged("https://m.youtube.com/shorts/xyz789", canGoBack = true)
    vm.onPlaybackChanged(true, 9, 16)
    assertTrue(vm.isShortsUrl("https://m.youtube.com/shorts/xyz789"))
    assertFalse("Shorts must never enter mini player", vm.canEnterPopupMode())
    assertFalse("Shorts must never play in background", vm.shouldKeepAliveInBackground())
    vm.enterPopupMode()
    assertFalse("enterPopupMode must reject Shorts", vm.uiState.value.isPopupMode)
  }

  @Test
  fun `mini bar audio script hides video, reports progress, and clamps invalid values`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    assertTrue(app.getString(R.string.cd_mini_player_open).isNotBlank())
    assertTrue(app.getString(R.string.cd_mini_player_next).isNotBlank())
    assertTrue(app.getString(R.string.mini_player_untitled).isNotBlank())

    val enableMini = WatchModeScripts.buildMiniBarAudioScript(true)
    val disableMini = WatchModeScripts.buildMiniBarAudioScript(false)
    val pauseJs = WatchModeScripts.buildPauseScript()

    assertTrue("Mini bar must hide video elements", enableMini.contains("st-video-hidden"))
    assertTrue("Mini bar must switch quality to tiny", enableMini.contains("'tiny'"))
    assertTrue("Mini bar must start progress reporter timer", enableMini.contains("__stMiniTimer"))
    assertTrue("Mini bar must call bridge progress callback", enableMini.contains("onPlaybackProgressChanged"))
    assertFalse("Mini bar must never use innerHTML", enableMini.contains(".innerHTML"))
    assertTrue("Exiting mini bar must restore video elements", disableMini.contains("classList.remove('st-video-hidden')"))
    assertTrue("Exiting mini bar must restore auto quality", disableMini.contains("'auto'"))
    assertTrue("Exiting mini bar must stop progress reporter", disableMini.contains("__stStopMiniProgress"))
    assertTrue("Pause script must stop mini progress reporter", pauseJs.contains("__stStopMiniProgress"))

    var capturedPos = -1f
    var capturedDur = -1f
    val bridge =
      TubeFlowJsBridge(
        onThemeDetected = { _, _ -> },
        onAdBlockedCount = {},
        onPlaybackChanged = { _, _, _ -> },
        onAudioModeToggled = {},
        onMediaInfo = { _, _, _ -> },
        onPlaybackProgress = { pos, dur ->
          capturedPos = pos
          capturedDur = dur
        },
      )
    bridge.onPlaybackProgressChanged(-5f, Float.NaN)
    assertEquals(0f, capturedPos, 0.001f)
    assertEquals(0f, capturedDur, 0.001f)
    bridge.onPlaybackProgressChanged(42.5f, 180f)
    assertEquals(42.5f, capturedPos, 0.001f)
    assertEquals(180f, capturedDur, 0.001f)

    val vm = TubeFlowViewModel(app)
    vm.onPageUrlChanged("https://m.youtube.com/watch?v=abc123", canGoBack = true)
    vm.onPlaybackChanged(true, 16, 9)
    vm.onMediaInfoChanged("abc123", "My Song", "https://i.ytimg.com/vi/abc123/mqdefault.jpg")
    vm.onMediaInfoChanged("abc123", "YouTube", "https://i.ytimg.com/vi/abc123/mqdefault.jpg")
    assertEquals("My Song", vm.uiState.value.mediaTitle)
    vm.onMediaInfoChanged("xyz789", "YouTube", "https://i.ytimg.com/vi/xyz789/mqdefault.jpg")
    assertEquals("", vm.uiState.value.mediaTitle)
    vm.onPlaybackProgressChanged(30f, 120f)
    assertEquals(30f, vm.uiState.value.mediaPositionSec, 0.001f)
    assertEquals(120f, vm.uiState.value.mediaDurationSec, 0.001f)

    vm.enterPopupMode()
    vm.closePopupMode()
    assertEquals(0f, vm.uiState.value.mediaPositionSec, 0.001f)
    assertEquals(0f, vm.uiState.value.mediaDurationSec, 0.001f)
  }

  @Test
  fun `watch progress persists lru map, clears completed videos, and exposes seek helper`() {
    val rawMap = linkedMapOf<String, Float>()
    for (i in 1..35) {
      rawMap["vid_${i.toString().padStart(2, '0')}"] = (i * 10).toFloat()
    }
    rawMap["short_skip"] = 2.5f
    rawMap["bad id!"] = 50f

    val encoded = com.example.data.SettingsRepository.encodeWatchProgress(rawMap)
    val decoded = com.example.data.SettingsRepository.decodeWatchProgress(encoded)
    assertEquals(com.example.data.SettingsRepository.MAX_SAVED_PROGRESS_ENTRIES, decoded.size)
    assertFalse("Entries below 5s must be skipped", decoded.containsKey("short_skip"))
    assertFalse("Invalid IDs must be rejected", decoded.containsKey("bad id!"))
    assertEquals(350f, decoded["vid_35"] ?: 0f, 0.1f)
    assertFalse("Oldest entries beyond 30 should be evicted", decoded.containsKey("vid_01"))

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onMediaInfoChanged("dQw4w9WgXcQ", "Test Video", "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg")
    vm.onPlaybackProgressChanged(3f, 200f)
    assertEquals(0f, vm.getSavedProgressFor("dQw4w9WgXcQ"), 0.001f)
    vm.onPlaybackProgressChanged(65.5f, 200f)
    assertEquals(65.5f, vm.getSavedProgressFor("dQw4w9WgXcQ"), 0.001f)
    vm.onPlaybackProgressChanged(195f, 200f)
    assertEquals("Finished video should clear saved resume point", 0f, vm.getSavedProgressFor("dQw4w9WgXcQ"), 0.001f)

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = false)
    assertTrue("Should expose one-shot saved seek helper", watchJs.contains("window.__stSeekToSaved"))
    assertTrue("Should periodically report watch progress", watchJs.contains("function reportWatchProgress("))
    assertFalse("Must never use innerHTML", watchJs.contains(".innerHTML"))
  }

  @Test
  fun `single poster view keeps shorts in a single row and omits force rotate mode`() {
    val js = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("Should enforce single poster view across Home, Search, and Related", js.contains("data-st-single-poster") && js.contains("flex-direction:column !important") && js.contains("grid-template-columns:minmax(0,1fr) !important"))
    assertTrue("Should stack compact horizontal cards into single poster layout", js.contains("ytm-compact-video-renderer") && js.contains("data-st-poster-stack") && js.contains("scanSinglePosterCards()"))
    assertTrue("Should keep regular video posters full-width 16:9", js.contains("aspect-ratio:16 / 9 !important"))
    assertFalse("Must never combine padding-bottom:56.25% with aspect-ratio:16 / 9 (causes 2x zoom/crop)", js.contains("padding-bottom:56.25%"))
    assertTrue("Should zero out native thumbnail padding-bottom to prevent double height", js.contains("padding-bottom:0 !important"))
    assertTrue("Should pin poster img cleanly with aspect-ratio:auto and transform:none", js.contains("object-position:center center !important") && js.contains("transform:none !important"))
    assertTrue("Should handle Mix and Playlist cards in Related/Search", js.contains("ytm-compact-radio-renderer") && js.contains("ytm-compact-playlist-renderer"))
    assertTrue("Should upgrade compact thumbnails to hqdefault with safe fallback", js.contains("hqdefault.jpg") && js.contains("data-st-hq-tried"))
    assertTrue("Should keep Shorts in a single non-wrapping horizontal row", js.contains("flex-wrap:nowrap !important") && js.contains("overflow-x:auto !important"))
    assertTrue("Should preserve 9:16 portrait aspect ratio on Shorts", js.contains("aspect-ratio:9 / 16 !important"))
    assertTrue("Should enforce single-row Shorts on all screens", js.contains("data-st-shorts-single-row") && js.contains("grid-template-columns:none !important") && js.contains("scanShortsSingleRow()"))
    assertTrue("Should flatten multi-row Shorts grids and detect /shorts/ links", js.contains("data-st-shorts-row-flatten") && js.contains("scanShortsLinksFallback()"))
    assertTrue("Should keep Shorts header separate using a scroll track and prevent nested item overlap", js.contains("data-st-shorts-track") && js.contains("markShortThumbnailContainer") && js.contains("width:148px !important") && js.contains("min-width:148px !important"))
    assertTrue("Should give flattened Shorts rows higher specificity than row rules", js.contains(":not([data-st-shorts-row-flatten=\"1\"])"))
    assertTrue("Should keep channel avatar images circular instead of stretching", js.contains("aspect-ratio:1 / 1 !important"))
    assertFalse("1/2/3 grid view forcing must be removed", js.contains("repeat(2,minmax(0,1fr))") || js.contains("repeat(3,minmax(0,1fr))") || js.contains("small_tablet") || js.contains("big_tablet") || js.contains("__stGridCols"))
    assertFalse("Force rotate spoofing must be removed", js.contains("__stLandscapeMode") || js.contains("applySpoofedOrientation") || js.contains("spoofedMqlEntries") || js.contains("landscape-primary"))
    val modalFile = listOf(java.io.File("src/main/java/com/example/ui/components/AppSettingsModal.kt"), java.io.File("app/src/main/java/com/example/ui/components/AppSettingsModal.kt")).first { it.isFile }
    val modalSrc = modalFile.readText()
    assertFalse("Settings modal must not include Portrait/Landscape layout mode buttons", modalSrc.contains("setting_layout_portrait") || modalSrc.contains("setting_layout_landscape") || modalSrc.contains("setting_layout_mode"))
    assertTrue("Settings modal must include Autoplay next video toggle", modalSrc.contains("setting_auto_play_next"))
    assertFalse("1/2/3 Grid buttons must be removed from Settings modal", modalSrc.contains("setting_grid_"))
    assertFalse("Big Screen switch must be removed from Settings modal", modalSrc.contains("setting_big_screen_grid"))
    assertFalse("Must never use innerHTML", js.contains(".innerHTML"))

    val liteEngineJs = YouTubeEnginePolicy.buildLiteRenderJs()
    assertFalse("Lite engine must not combine 62.5% padding-bottom cropping", liteEngineJs.contains("padding-bottom:62.5%"))
    assertFalse("Lite engine must not crop thumbnails to 16:10", liteEngineJs.contains("aspect-ratio:16 / 10"))
    assertTrue("Lite engine should use crisp 16:9 thumbnails", liteEngineJs.contains("aspect-ratio:16 / 9 !important"))

    val coreC = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(autoPlayNext = true), effectiveDarkTheme = true, includeLiteCss = true)
    val coreW = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(autoPlayNext = false), effectiveDarkTheme = true, includeLiteCss = false)
    assertTrue("SonTube Lite must include Single Poster script", coreC.contains("__stBigScreenInstalled") && !coreC.contains("__stLandscapeMode"))
    assertTrue("SonTube must include Single Poster script", coreW.contains("__stBigScreenInstalled") && !coreW.contains("__stLandscapeMode"))
    val cfgC = YouTubeAdBlocker.buildConfigJson(AppSettings(autoPlayNext = true), effectiveDarkTheme = true, isLite = true)
    val cfgW = YouTubeAdBlocker.buildConfigJson(AppSettings(autoPlayNext = false), effectiveDarkTheme = true, isLite = false)
    assertTrue("Config JSON must include autoPlayNext and omit landscape flag", cfgC.contains("\"autoPlayNext\":true") && cfgW.contains("\"autoPlayNext\":false") && !cfgC.contains("\"landscape\"") && !cfgW.contains("\"landscape\""))
    assertTrue("Core script must hide active ad video frame to eliminate ad flash", coreC.contains("data-st-ad-active") && coreC.contains("#movie_player.ad-showing video"))
    assertTrue("Core script must use fast startup burst and 16x fallback for ad skipping", coreC.contains("function startFastAdBurst()") && coreC.contains("video.playbackRate = 16"))
    assertTrue("Core script must include unmuted autoplay helper", coreC.contains("function ensureUnmutedAutoplay("))
    assertTrue("Core script must include flash-free theme switching CSS", coreC.contains("st-theme-switching") && coreC.contains("st-theme-fix-css"))
    assertTrue("Engine hints should preconnect attestation host for faster play start", coreC.contains("https://jnn-pa.googleapis.com"))
    val browseUnmuteJs = WatchModeScripts.buildBrowseMuteScript(false)
    assertTrue("Leaving browse mute must clear muted flag on video elements", browseUnmuteJs.contains("vs[i].muted=false"))
  }

  @Test
  fun `shorts remain visible when music mode is on and handle recycled ads safely`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertTrue(
      "Music Mode must be disabled on Shorts pages so Shorts video is never hidden",
      watchJs.contains("var onShorts = isShortsPage();") &&
        watchJs.contains("var audioOn = !!window.__stAudio && !onShorts;") &&
        watchJs.contains("var hideVideo = !onShorts &&"),
    )
    assertTrue(
      "Returning to foreground on Shorts must clear st-video-hidden",
      watchJs.contains("videos[ri].classList.remove('st-video-hidden')"),
    )
    val pauseJs = WatchModeScripts.buildPauseScript()
    assertTrue("Pause script must pause all videos including Shorts", pauseJs.contains("querySelectorAll('video')"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(blockShortsAds = true), effectiveDarkTheme = true)
    assertTrue(
      "Ad blocker must clear stale data-st-ad on recycled Shorts renderers",
      coreJs.contains("markedReels") && coreJs.contains("reel.removeAttribute('data-st-ad')"),
    )
    assertTrue(
      "Ad blocker must resolve active Short video instead of hidden #movie_player",
      coreJs.contains("function findActiveVideo()") && coreJs.contains("ytm-reel-video-renderer[is-active] video"),
    )

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onPageUrlChanged("https://m.youtube.com/shorts/short123", canGoBack = true)
    vm.onMediaInfoChanged("short123", "Funny Short", "https://i.ytimg.com/vi/short123/mqdefault.jpg")
    vm.onPlaybackProgressChanged(12f, 30f)
    assertEquals("Shorts progress must not pollute watch resume map", 0f, vm.getSavedProgressFor("short123"), 0.001f)
    assertFalse("Shorts must never keep alive in background", vm.shouldKeepAliveInBackground())

    val liteJs = YouTubeEnginePolicy.buildLiteRenderJs()
    assertTrue("Lite engine should preconnect to gstatic layout bundle host", liteJs.contains("https://www.gstatic.com"))
    assertTrue("Lite engine should preconnect to yt3 avatar host", liteJs.contains("https://yt3.ggpht.com"))
    assertTrue("Lite engine should remember browse scroll position", liteJs.contains("__stScrollMemoryInstalled") && liteJs.contains("st_scroll_v1:"))
  }

  @Test
  fun `home url detection matches only youtube home and app defaults to home on launch`() {
    assertEquals(AppSettings.DEFAULT_YOUTUBE_URL, AppSettings().lastUrl)
    assertTrue(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com"))
    assertTrue(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/"))
    assertTrue(YouTubeUrlGuard.isYouTubeHomeUrl("https://www.youtube.com/"))
    assertTrue(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/?app=m"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/watch?v=abc123"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/?v=abc123"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/shorts/xyz789"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/results?search_query=music"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://m.youtube.com/feed/subscriptions"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl("https://accounts.google.com/ServiceLogin"))
    assertFalse(YouTubeUrlGuard.isYouTubeHomeUrl(null))
  }

  @Test
  fun `topbar contrast keeps youtube wordmark and icons visible and syncs player status bar color`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false)
    assertTrue("Must measure real YouTube topbar color", coreJs.contains("function getEffectiveTopBarHex()"))
    assertTrue("Must enforce visible foreground contrast on both light and dark topbars", coreJs.contains("function syncTopbarContrast(") && coreJs.contains("data-st-topbar-dark"))
    assertTrue("Must preserve red YouTube badge and white inner play triangle", coreJs.contains("isRedLogoFill") && coreJs.contains("hasRedBadge && isWhiteFill") && coreJs.contains("isInsideBox"))
    assertTrue("Must preserve stroke-only topbar outline icons without filling them solid", coreJs.contains("data-st-tb-stroke"))
    assertTrue("Must hide YouTube topbar strictly on playing screen and shift player to top", coreJs.contains("data-st-hide-watch-topbar") && coreJs.contains("function isWatchTopbarHiddenPath()") && coreJs.contains("if (isWatchTopbarHiddenPath()) return '#000000';"))
    assertTrue("Must re-check topbar color after SPA navigation hydration", coreJs.contains("setTimeout(reportTheme,180)"))
    assertFalse("Must never use innerHTML", coreJs.contains(".innerHTML"))

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.setThemeMode(com.example.data.ThemeMode.LIGHT)
    vm.onWebThemeDetected("#212121", isDark = true)
    assertEquals(androidx.compose.ui.graphics.Color(0xFF212121), vm.uiState.value.pageColor)
    assertTrue("Detected dark player topbar color must be preserved even in LIGHT mode", vm.uiState.value.pageIsDark)
    assertTrue(vm.uiState.value.hasWebThemeReported)
  }

  @Test
  fun `shorts hides topbar and darkens bottom bar and system nav bar on both variants`() {
    val coreLite = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = true), effectiveDarkTheme = false, includeLiteCss = true)
    val coreFull = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = false), effectiveDarkTheme = false, includeLiteCss = false)
    for (script in listOf(coreLite, coreFull)) {
      assertTrue("Must hide Shorts topbar and custom icons", script.contains("html[data-st-hide-shorts-topbar=\"1\"] ytm-mobile-topbar-renderer") && script.contains("#st-topbar-settings"))
      assertTrue("Must force dark bottom pivot bar on Shorts even in light mode", script.contains("html[data-st-theme=\"light\"][data-st-hide-shorts-topbar=\"1\"] ytm-pivot-bar-renderer"))
      assertTrue("Must skip/remove custom topbar actions on Shorts", script.contains("if (isWatchTopbarHiddenPath() || isShortsPath())"))
      assertTrue("Must report black topbar hex on Shorts", script.contains("if (isShortsPath()) return '#000000';"))
      assertTrue("Must keep bottom bar instant sync dark on Shorts", script.contains("var useDark = wantDark || isShortsPath();"))
      assertFalse("Must never use innerHTML", script.contains(".innerHTML"))
    }

    val screenFile =
      listOf(
        java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"),
        java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt"),
      ).firstOrNull { it.isFile }
    assertNotNull("TubeFlowScreen.kt must exist", screenFile)
    val screenSrc = screenFile!!.readText()
    assertTrue("TubeFlowScreen must detect Shorts screen", screenSrc.contains("val isShortsScreen = !state.isPopupMode && viewModel.isShortsUrl(state.currentUrl)"))
    assertTrue("TubeFlowScreen must darken nav bar on Shorts", screenSrc.contains("val barColor = if (isShortsScreen) Color(0xFF0F0F0F) else baseThemeColor"))
    assertTrue("TubeFlowScreen must use light nav bar icons on Shorts", screenSrc.contains("val lightNavBarIcons = if (isShortsScreen) false else !effectiveDarkTheme"))
    assertTrue("TubeFlowScreen must use black status bar on Shorts", screenSrc.contains("isShortsScreen -> Color.Black"))

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    assertTrue(vm.isShortsUrl("https://m.youtube.com/shorts/abc123"))
    assertTrue(vm.isShortsUrl("https://m.youtube.com/shorts"))
    assertTrue(vm.isShortsUrl("https://m.youtube.com/shorts?feature=share"))
    assertFalse(vm.isShortsUrl("https://m.youtube.com/watch?v=abc123"))

    // SonTube Lite must show Back, Search, and 3-dot menu at the top of Shorts without duplicating visible native controls
    assertTrue("Lite Shorts must enable data-st-shorts-controls", coreLite.contains("data-st-shorts-controls"))
    assertTrue("Lite Shorts must provide Back, Search, and More controls", coreLite.contains("st-shorts-back") && coreLite.contains("st-shorts-search") && coreLite.contains("st-shorts-more"))
    assertTrue("Must check for existing visible native top controls to avoid duplicates", coreLite.contains("function hasVisibleTopControl"))
    assertTrue("Must protect Shorts overlay controls from watch topbar hider", coreLite.contains("ytm-reel-player-header-renderer") && coreLite.contains("#st-shorts-lite-topbar"))
    assertFalse("syncWatchTopbarVisibility must not run hideWatchTopOverlayBar on Shorts", coreLite.contains("if (hideWatch || hideShorts) {\n        hideWatchTopOverlayBar();"))
  }

  @Test
  fun `external and shared youtube links resolve safely and survive cold launch`() {
    val manifestFile =
      listOf(
        java.io.File("src/main/AndroidManifest.xml"),
        java.io.File("app/src/main/AndroidManifest.xml"),
      ).first { it.isFile }
    val manifest = manifestFile.readText()
    assertTrue("Manifest must accept http YouTube links", manifest.contains("android:scheme=\"http\""))
    assertTrue("Manifest must accept vnd.youtube links", manifest.contains("android:scheme=\"vnd.youtube\""))
    assertTrue("Manifest must accept ACTION_SEND text/plain shares", manifest.contains("android.intent.action.SEND") && manifest.contains("text/plain"))

    val mainFile =
      listOf(
        java.io.File("src/main/java/com/example/MainActivity.kt"),
        java.io.File("app/src/main/java/com/example/MainActivity.kt"),
      ).first { it.isFile }
    assertTrue("MainActivity must handle Intent.ACTION_SEND", mainFile.readText().contains("Intent.ACTION_SEND"))

    assertEquals(
      "https://m.youtube.com/watch?v=abc123&t=45",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("https://youtu.be/abc123?t=45"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=xyz789&si=123",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("Watch this video! https://youtu.be/xyz789?si=123!"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=abc123",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("http://youtube.com/watch?v=abc123"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=abc123",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("http://youtu.be/abc123"),
    )
    assertEquals(
      "https://m.youtube.com/shorts/shortId1?feature=share",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("https://www.youtube.com/shorts/shortId1?feature=share"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=embId1&start=10",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("https://www.youtube.com/embed/embId1?start=10"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("vnd.youtube://dQw4w9WgXcQ"),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("vnd.youtube://watch?v=dQw4w9WgXcQ"),
    )
    assertEquals(
      null,
      com.example.webview.YouTubeUrlGuard.extractYouTubeUrlFromText("Read https://evil.example.com/foo"),
    )

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onExternalIntentUrl("Check this https://youtu.be/coldVid99")
    assertEquals("https://m.youtube.com/watch?v=coldVid99", vm.uiState.value.currentUrl)
    assertEquals("https://m.youtube.com/watch?v=coldVid99", vm.uiState.value.pendingExternalUrl)
    vm.consumePendingExternalUrl("https://m.youtube.com/watch?v=coldVid99")
    assertEquals(null, vm.uiState.value.pendingExternalUrl)
  }

  @Test
  fun `video startup avoids play spam, layout thrash, duplicate timers, and premature thumbnail upgrades`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    val firstBurstIdx = coreJs.indexOf("function startFastAdBurst()")
    assertTrue("Core script must define startFastAdBurst", firstBurstIdx >= 0)
    assertEquals(
      "Must not duplicate startFastAdBurst()",
      -1,
      coreJs.indexOf("function startFastAdBurst()", firstBurstIdx + 1),
    )
    assertTrue("Must guard video.play() against AbortError spam", coreJs.contains("playInFlight") && coreJs.contains("lastPlayAttemptAt"))
    assertTrue("Must cache topbar contrast SVG scans", coreJs.contains("lastTopbarContrastKey"))
    assertTrue("Must debounce html/body MutationObserver theme checks", coreJs.contains("htmlObsTimer"))

    val gridJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("Must defer thumbnail upgrades while video is starting on watch", gridJs.contains("function isVideoStartingOnWatch()"))
    assertTrue("Must avoid getComputedStyle layout thrash and batch card attribute writes", !gridJs.contains("getComputedStyle") && gridJs.contains("cardsToMark") && gridJs.contains("data-st-poster-scanned"))
    assertTrue("Must ignore mutations inside #movie_player", gridJs.contains("tgt.closest('#movie_player, .html5-video-player')"))

    assertFalse(
      "Hot YouTube/API/gstatic hosts must stay fast-allowed",
      YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/Create", strictLock = true),
    )
    assertTrue("Preconnect hints must include redirector.googlevideo.com with CORS", coreJs.contains("https://redirector.googlevideo.com") && coreJs.contains("crossOrigin"))
  }

  @Test
  fun `asset js loader serves all scripts cleanly without innerHTML`() {
    val files = listOf(
      "youtube_core.js",
      "youtube_watch.js",
      "youtube_bigscreen.js",
      "youtube_lite.js",
      "youtube_hints.js",
      "youtube_skeleton.js",
    )
    for (name in files) {
      val content = com.example.webview.JsScriptLoader.load(name)
      assertTrue("Asset $name must not be empty", content.isNotBlank())
      assertFalse("Asset $name must never use innerHTML", content.contains(".innerHTML"))
    }
  }

  @Test
  fun `topbar puts bookmarks before search, settings after search, hides while searching, and drops datasaver icon`() {
    val cfgJson = YouTubeAdBlocker.buildConfigJson(AppSettings(dataSaverMode = true), effectiveDarkTheme = true)
    assertTrue("Config JSON must include dataSaver flag", cfgJson.contains("\"dataSaver\":true"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = true), effectiveDarkTheme = true)
    assertFalse("Topbar must not show Data Saver icon", coreJs.contains("st-topbar-datasaver"))
    assertTrue("Core script must define topbar Bookmarks and Settings buttons", coreJs.contains("st-topbar-bookmarks") && coreJs.contains("st-topbar-settings"))
    assertTrue("Core script must insert Bookmarks before Search anchor", coreJs.contains("insertBefore(wrap,searchAnchor)"))
    assertTrue("Core script must insert Settings after Search anchor", coreJs.contains("insertBefore(setBtn,searchAnchor.nextSibling)"))
    assertTrue("Core script must hide Bookmarks and Settings while searching or typing", coreJs.contains("html.st-searching #st-topbar-actions,html.st-searching #st-topbar-bookmarks,html.st-searching #st-topbar-settings") && coreJs.contains("function isSearchingOrTyping()") && coreJs.contains("function syncSearchingState()"))
    assertTrue("Core script must call TubeFlowBridge.onOpenSettings", coreJs.contains("window.TubeFlowBridge.onOpenSettings"))
    assertTrue("Core script must hide feed preview videos under data saver", coreJs.contains("data-st-data-saver"))

    var settingsOpened = 0
    val allowedBridge = com.example.webview.TubeFlowJsBridge(
      onThemeDetected = { _, _ -> },
      onAdBlockedCount = {},
      onPlaybackChanged = { _, _, _ -> },
      onAudioModeToggled = {},
      onMediaInfo = { _, _, _ -> },
      onSettingsOpenRequested = { settingsOpened += 1 },
      isBridgeAllowed = { true },
    )
    allowedBridge.onOpenSettings()
    assertEquals(1, settingsOpened)

    val blockedBridge = com.example.webview.TubeFlowJsBridge(
      onThemeDetected = { _, _ -> },
      onAdBlockedCount = {},
      onPlaybackChanged = { _, _, _ -> },
      onAudioModeToggled = {},
      onMediaInfo = { _, _, _ -> },
      onSettingsOpenRequested = { settingsOpened += 1 },
      isBridgeAllowed = { false },
    )
    blockedBridge.onOpenSettings()
    assertEquals(1, settingsOpened)

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.openBookmarks()
    assertTrue(vm.uiState.value.showBookmarksSheet)
    assertFalse(vm.uiState.value.showSettingsSheet)
    vm.openSettings()
    assertTrue(vm.uiState.value.showSettingsSheet)
    assertFalse(vm.uiState.value.showBookmarksSheet)
    vm.closeSettings()
    assertFalse(vm.uiState.value.showSettingsSheet)

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true, initialDataSaver = true)
    assertTrue("Watch script must support Data Saver quality cap", watchJs.contains("window.__stDataSaver") && watchJs.contains("'medium'"))
    assertTrue("Watch script must include Save/Bookmark pill", watchJs.contains("st-pill-bookmark") && watchJs.contains("window.__stSetBookmarkIds"))
    assertTrue("Watch script must support lock-screen seek action", watchJs.contains("action.indexOf('seek:') === 0"))

    val gridJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("BigScreen script must skip hqdefault upgrades when Data Saver is ON", gridJs.contains("window.__stDataSaver"))
  }

  @Test
  fun `local bookmarks persist safely with validation and viewmodel actions work`() {
    val valid = com.example.data.BookmarkItem(
      videoId = "dQw4w9WgXcQ",
      title = "Sample Track",
      url = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
      thumbUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
      addedAtMs = 123456L,
    )
    val dup = valid.copy(title = "Duplicate")
    val badUrl = valid.copy(videoId = "bad_url1", url = "http://insecure.example/x")
    val badId = valid.copy(videoId = "x!")

    val encoded = com.example.data.SettingsRepository.encodeBookmarks(listOf(valid, dup, badUrl, badId))
    val decoded = com.example.data.SettingsRepository.decodeBookmarks(encoded)
    assertEquals(1, decoded.size)
    assertEquals("dQw4w9WgXcQ", decoded.first().videoId)
    assertEquals("Sample Track", decoded.first().title)

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.toggleBookmark(
      videoId = "abc12345",
      title = "My Saved Video",
      url = "https://m.youtube.com/watch?v=abc12345",
      thumbUrl = "https://i.ytimg.com/vi/abc12345/mqdefault.jpg",
    )
    assertEquals(1, vm.uiState.value.bookmarks.size)
    vm.openBookmarks()
    assertTrue(vm.uiState.value.showBookmarksSheet)
    vm.playBookmark(vm.uiState.value.bookmarks.first())
    assertFalse(vm.uiState.value.showBookmarksSheet)
    assertEquals("https://m.youtube.com/watch?v=abc12345", vm.uiState.value.currentUrl)
    vm.removeBookmark("abc12345")
    assertTrue(vm.uiState.value.bookmarks.isEmpty())

    vm.toggleBookmark("vid1111", "One", "https://m.youtube.com/watch?v=vid1111", "")
    vm.toggleBookmark("vid2222", "Two", "https://m.youtube.com/watch?v=vid2222", "")
    assertEquals(2, vm.uiState.value.bookmarks.size)
    vm.clearBookmarks()
    assertTrue(vm.uiState.value.bookmarks.isEmpty())
  }

  @Test
  fun `media playback foreground service is declared and settings sheet is removed`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pm = context.packageManager
    val svcInfo = pm.getServiceInfo(
      android.content.ComponentName(context, com.example.service.MediaPlaybackService::class.java),
      0,
    )
    assertNotNull(svcInfo)
    assertFalse("MediaPlaybackService must not be exported", svcInfo.exported)
    assertFalse(
      "SettingsSheet.kt must be deleted",
      java.io.File("src/main/java/com/example/ui/components/SettingsSheet.kt").exists(),
    )
    assertTrue(
      "AppSettingsModal.kt must exist",
      listOf(
        java.io.File("src/main/java/com/example/ui/components/AppSettingsModal.kt"),
        java.io.File("app/src/main/java/com/example/ui/components/AppSettingsModal.kt"),
      ).any { it.exists() },
    )
    assertEquals("Watch Later", context.getString(R.string.bookmarks_title))
    assertEquals("Watch Later", context.getString(R.string.shortcut_bookmarks_short))
  }

  @Test
  fun `shorts layout promotes card wrappers and prevents per-poster horizontal scrolling`() {
    val js = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("Must promote single-Short wrapper divs inside rows", js.contains("function promoteSingleShortCard("))
    assertTrue("Must count distinct Shorts so single-card wrappers never become rows", js.contains("function countDistinctShorts("))
    assertTrue("Must clear stale or nested row attributes", js.contains("function clearStaleShortsRowAttrs("))
    assertTrue("Must detect multi-row Shorts grids structurally without relying only on class names", js.contains("function findStructuralMultiRowGroup("))
    assertTrue("Must flatten intermediate multi-short wrappers between cards and host row", js.contains("function flattenAncestorsBetween("))
    assertTrue("Must disable contain so display:contents works reliably", js.contains("contain:none !important;content-visibility:visible !important"))
    assertTrue("Must prevent nested [data-st-shorts-row] from becoming inner scrollboxes", js.contains("[data-st-shorts-row=\"1\"] [data-st-shorts-row=\"1\"]"))
    assertTrue("Must keep card width fixed at 148px with flex-shrink:0 and overflow:visible", js.contains("flex-shrink:0 !important") && js.contains("overflow-x:visible !important"))
    assertTrue("Must never use innerHTML", !js.contains(".innerHTML"))
    assertTrue("Lite mode must also reset aspect-ratio on shorts-lockup-view-model images", YouTubeEnginePolicy.buildLiteRenderJs().contains("shorts-lockup-view-model img"))
  }

  @Test
  fun `ambient mode is always disabled and bottom bar switches theme instantly`() {
    val coreFull = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = false), effectiveDarkTheme = true, includeLiteCss = false)
    val coreLite = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = false), effectiveDarkTheme = false, includeLiteCss = true)
    assertTrue("Full variant must unconditionally disable ambient/cinematic mode", coreFull.contains("function disableAmbientMode()") && coreFull.contains("ytm-cinematic-container-renderer") && coreFull.contains("data-st-ambient-off"))
    assertTrue("Lite variant must unconditionally disable ambient/cinematic mode", coreLite.contains("function disableAmbientMode()") && coreLite.contains("#cinematics canvas"))
    assertFalse("Ambient mode CSS must not be gated behind Data Saver", coreFull.contains("html[data-st-data-saver=\"1\"] #cinematics"))
    assertTrue("Bottom bar must disable transitions and backdrop-filter lag", coreFull.contains("ytm-pivot-bar-renderer,ytm-pivot-bar-renderer *") && coreFull.contains("function syncBottomBarInstant("))
    assertTrue("Bottom bar must switch dark and light colors directly via data-st-theme", coreFull.contains("html[data-st-theme=\"dark\"] ytm-pivot-bar-renderer") && coreFull.contains("html[data-st-theme=\"light\"] ytm-pivot-bar-renderer"))
    assertTrue("Must preserve stroke-only icons in bottom bar", coreFull.contains("svg path:not([fill=\"none\"])"))
    assertFalse("Core script must never use innerHTML", coreFull.contains(".innerHTML"))
  }

  @Test
  fun `music mode pill and controls use cyan and seek progress bar uses red`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = false)
    assertTrue("Active Music Mode pill must be cyan", watchJs.contains(".st-mode-pill.st-on{background:#00BCD4"))
    assertTrue("Music overlay play button must be cyan", watchJs.contains("background:rgba(0,188,212,0.95)"))
    assertTrue("Music overlay prev/next buttons must use cyan accent", watchJs.contains("#00E5FF"))
    assertTrue("Seek progress bar fill must be red", watchJs.contains("linear-gradient(to right,#FF0033 0%,#FF0033"))
    assertTrue("Seek progress bar thumb must be red", watchJs.contains("background:#FF0033;border:2px solid #FFFFFF"))
    assertFalse("Watch script must not retain old blue accent", watchJs.contains("#1A73E8"))
  }

  @Test
  fun `pip pill and android pip are completely removed on both variants`() {
    val watchJs =
      WatchModeScripts.buildWatchPillsScript(
        initialAudioMode = false,
        initialBPlay = true,
      )
    assertFalse("Watch script must not contain st-pill-pip", watchJs.contains("st-pill-pip"))
    assertFalse("Watch script must not call onEnterPipRequested", watchJs.contains("onEnterPipRequested"))
    assertFalse("Watch script must not include PATH_PIP", watchJs.contains("PATH_PIP"))
    assertFalse("Watch script must never use innerHTML", watchJs.contains(".innerHTML"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    assertFalse("Core script must omit PiP pill", coreJs.contains("st-pill-pip"))
    assertFalse("Core script must omit __stInPip", coreJs.contains("__stInPip"))

    val bridgeMethods = TubeFlowJsBridge::class.java.declaredMethods.map { it.name }
    assertFalse("Bridge must not expose onEnterPipRequested", bridgeMethods.contains("onEnterPipRequested"))
  }

  @Test
  fun `optimization fixes handle stale thumbnails, explicit media actions, observer guards, and cache pruning`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onMediaInfoChanged("vidA1111", "Track A", "https://i.ytimg.com/vi/vidA1111/mqdefault.jpg")
    assertEquals("https://i.ytimg.com/vi/vidA1111/mqdefault.jpg", vm.uiState.value.mediaThumbUrl)
    vm.onMediaInfoChanged("vidB2222", "Track B", "")
    assertEquals("Changing video with blank thumb must clear stale thumbnail", "", vm.uiState.value.mediaThumbUrl)
    assertEquals("Track B", vm.uiState.value.mediaTitle)

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true)
    assertTrue("Watch script must handle explicit play action", watchJs.contains("if (action === 'play')"))
    assertTrue("Watch script must handle explicit pause action", watchJs.contains("if (action === 'pause')"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    assertTrue("Core script must guard body observer attachment", coreJs.contains("function ensureBodyObserved()"))
    assertTrue("Core script must skip htmlObs while switching theme", coreJs.contains("classList.contains('st-theme-switching')"))

    val tmpDir = java.nio.file.Files.createTempDirectory("sontube_cache_test").toFile()
    try {
      val oldest = java.io.File(tmpDir, "a_old.tmp").apply {
        writeBytes(ByteArray(1200))
        setLastModified(1_000L)
      }
      val locked = java.io.File(tmpDir, "index").apply {
        writeBytes(ByteArray(1000))
        setLastModified(500L)
      }
      val newest = java.io.File(tmpDir, "b_new.tmp").apply {
        writeBytes(ByteArray(1200))
        setLastModified(9_000L)
      }
      val freed = com.example.util.CacheCleaner.pruneOldestIfOverLimit(listOf(tmpDir), maxBytes = 2500L, targetBytes = 2200L)
      assertEquals(1200L, freed)
      assertFalse("Oldest disposable file should be deleted", oldest.exists())
      assertTrue("Protected index file must remain", locked.exists())
      assertTrue("Newest file should remain", newest.exists())
    } finally {
      tmpDir.deleteRecursively()
    }
  }

  @Test
  fun `watch screen hides top overlay bar and shows circular red loading ring on player`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false)
    assertTrue("Core script must dynamically hide top overlay bars on watch pages", coreJs.contains("function hideWatchTopOverlayBar()"))
    assertTrue("Core script must restore hidden topbars when leaving watch pages", coreJs.contains("function restoreWatchHiddenBars()"))
    assertTrue("Core script must hide mobile topbar background and header bar on watch", coreJs.contains(".mobile-topbar-header-background") && coreJs.contains("ytm-header-bar"))
    assertTrue("Core script must protect player containers from being hidden", coreJs.contains("function isProtectedWatchPlayerEl("))
    assertFalse("Core script must never use innerHTML", coreJs.contains(".innerHTML"))

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true)
    assertTrue("Watch script must define circular red player ring loader", watchJs.contains("#st-player-loader") && watchJs.contains("border-top-color:#FF0033") && watchJs.contains("@keyframes st-player-spin"))
    assertTrue("Watch script must hide native YouTube player spinner", watchJs.contains("#movie_player .ytp-spinner"))
    assertTrue("Watch script must sync player loader on video buffering events", watchJs.contains("function syncPlayerLoader(") && watchJs.contains("function ensureLoaderHooks("))
    assertTrue("Watch script must hide red ring loader in PiP mode", watchJs.contains("html.st-popup-mode #st-player-loader"))
    assertFalse("Watch script must never use innerHTML", watchJs.contains(".innerHTML"))

    val screenFile =
      listOf(
        java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"),
        java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt"),
      ).firstOrNull { it.isFile }
    assertTrue("TubeFlowScreen.kt must exist for verification", screenFile != null)
    val screenSrc = screenFile!!.readText()
    assertFalse("Top LinearProgressIndicator loading bar must be removed", screenSrc.contains("LinearProgressIndicator"))
  }

  @Test
  fun `background playback handles call focus pause and resume and keeps data saver back warm`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true)
    assertTrue("Watch script must support pause_focus action for calls", watchJs.contains("if (action === 'pause_focus')"))
    assertTrue("Watch script must support resume_focus action after calls", watchJs.contains("if (action === 'resume_focus')"))
    assertTrue("Watch script must guard unexpected background pauses", watchJs.contains("bgGuardTimers") && watchJs.contains("__stFocusPaused"))
    assertFalse("Watch script must never use innerHTML", watchJs.contains(".innerHTML"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(dataSaverMode = true), effectiveDarkTheme = true)
    assertFalse("Data Saver icon must be removed from topbar", coreJs.contains("M8.75 6.5L6.4 9.5") || coreJs.contains("st-topbar-datasaver"))
    assertTrue("Settings icon must use gear path in topbar", coreJs.contains("st-topbar-settings") && coreJs.contains("PATH_SETTINGS"))

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    vm.onPageUrlChanged("https://m.youtube.com/watch?v=abc123", canGoBack = true)
    vm.onPlaybackChanged(true, 16, 9)
    vm.onFocusPausedChanged(true)
    vm.onPlaybackChanged(false, 16, 9)
    assertTrue("Background keep-alive must stay true during transient call pause", vm.shouldKeepAliveInBackground())
    assertTrue("isMediaActiveForBackground must stay true during transient call pause", vm.isMediaActiveForBackground())

    val serviceFile =
      listOf(
        java.io.File("src/main/java/com/example/service/MediaPlaybackService.kt"),
        java.io.File("app/src/main/java/com/example/service/MediaPlaybackService.kt"),
      ).firstOrNull { it.isFile }
    assertNotNull(serviceFile)
    val serviceSrc = serviceFile!!.readText()
    assertFalse("MediaPlaybackService must not call requestAudioFocus (conflicts with WebView AudioFocusDelegate)", serviceSrc.contains("am.requestAudioFocus("))
    assertTrue("MediaPlaybackService must monitor AudioManager call modes for pause/resume", serviceSrc.contains("OnModeChangedListener") && serviceSrc.contains("MODE_IN_CALL"))

    val screenFile =
      listOf(
        java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"),
        java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt"),
      ).firstOrNull { it.isFile }
    assertNotNull(screenFile)
    val screenSrc = screenFile!!.readText()
    assertFalse("Preload slot must stay warm when Data Saver is ON to avoid reloading YouTube on Back", screenSrc.contains("!state.settings.dataSaverMode &&"))
    assertTrue("MiniPlayerBar backdrop must be gated to normal SonTube only", screenSrc.contains("useThumbnailBackdrop = BuildConfig.IS_W_BASE"))
    assertTrue("MiniPlayerBar solid thumbnail color must be gated to SonTube Lite only", screenSrc.contains("useThumbnailColor = !BuildConfig.IS_W_BASE"))

    // Verify thumbnail color extraction & non-mutating blur
    val srcBmp = android.graphics.Bitmap.createBitmap(48, 30, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until 30) {
      for (x in 0 until 48) {
        srcBmp.setPixel(x, y, if (x < 24) android.graphics.Color.RED else android.graphics.Color.BLUE)
      }
    }
    val backdrop = com.example.ui.components.buildMiniPlayerBackdrop(srcBmp)
    assertTrue("Left gradient color should pick red from thumbnail", backdrop.startColor.red > backdrop.startColor.blue)
    assertTrue("Right gradient color should pick blue from thumbnail", backdrop.endColor.blue > backdrop.endColor.red)
    assertTrue("Source bitmap must not be mutated or recycled", !srcBmp.isRecycled && srcBmp.getPixel(0, 0) == android.graphics.Color.RED)
    srcBmp.recycle()
    backdrop.blurredBitmap.recycle()

    // Verify SonTube Lite solid color extraction prefers vibrant interior over dark letterbox bars
    val liteBmp = android.graphics.Bitmap.createBitmap(48, 32, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until 32) {
      for (x in 0 until 48) {
        val color =
          if (y < 4 || y >= 28) android.graphics.Color.BLACK
          else if (x in 12..35) android.graphics.Color.rgb(20, 180, 90)
          else android.graphics.Color.rgb(40, 40, 40)
        liteBmp.setPixel(x, y, color)
      }
    }
    val liteColor = com.example.ui.components.extractThumbnailColor(liteBmp)
    assertTrue("Lite color should pick vibrant green from thumbnail interior", liteColor.green > liteColor.red && liteColor.green > liteColor.blue)
    assertTrue("Lite source bitmap must not be recycled", !liteBmp.isRecycled)
    val darkTinted = com.example.ui.components.tintForTheme(liteColor, isDarkTheme = true)
    val lightTinted = com.example.ui.components.tintForTheme(liteColor, isDarkTheme = false)
    assertEquals("Lite extracted color must be fully opaque", 1f, liteColor.alpha, 0.001f)
    assertEquals("Dark tint must be fully opaque", 1f, darkTinted.alpha, 0.001f)
    assertEquals("Light tint must be fully opaque", 1f, lightTinted.alpha, 0.001f)
    assertTrue("Dark tint must keep green dominant and readable", darkTinted.green > darkTinted.red && darkTinted.green <= 0.45f)
    assertTrue("Light tint must stay bright for dark text", lightTinted.green >= 0.80f)
    liteBmp.recycle()

    val grayBmp = android.graphics.Bitmap.createBitmap(12, 8, android.graphics.Bitmap.Config.ARGB_8888)
    grayBmp.eraseColor(android.graphics.Color.rgb(120, 120, 120))
    val grayColor = com.example.ui.components.extractThumbnailColor(grayBmp)
    assertEquals("Monochrome fallback should stay neutral", grayColor.red, grayColor.green, 0.02f)
    grayBmp.recycle()
  }

  @Test
  fun `watch page unsticks floating chip and owner rows and shorts row preserves last card corner`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertTrue("Watch script must unstick filter chip bars and owner metadata rows", watchJs.contains("ytm-chip-cloud-renderer") && watchJs.contains("ytm-slim-owner-renderer") && watchJs.contains("position:relative !important;top:auto !important"))
    assertTrue("Watch script must include dynamic unstickWatchFloatingRows helper", watchJs.contains("function unstickWatchFloatingRows()") && watchJs.contains("data-st-watch-unstick"))
    assertTrue("Watch script must clear unstick marks when leaving watch pages", watchJs.contains("function clearWatchUnstickMarks()"))
    assertFalse("Watch script must never use innerHTML", watchJs.contains(".innerHTML"))

    val gridJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("Shorts row must reserve trailing right-edge spacer via ::after", gridJs.contains("::after") && gridJs.contains("scroll-padding-right:16px !important") && gridJs.contains("scroll-snap-align:end !important"))
    assertTrue("Shorts shelf must zero out horizontal margins and padding", gridJs.contains("margin-left:0 !important;margin-right:0 !important;padding-left:0 !important;padding-right:0 !important"))
    assertFalse("BigScreen script must never use innerHTML", gridJs.contains(".innerHTML"))
  }

  @Test
  fun `sontube lite optimizations are gated to lite variant and unused drawables removed`() {
    assertEquals("Data Saver must default to ON only on Lite", !BuildConfig.IS_W_BASE, AppSettings().dataSaverMode)

    val liteCfg = YouTubeAdBlocker.buildConfigJson(AppSettings(), effectiveDarkTheme = false, isLite = true)
    val fullCfg = YouTubeAdBlocker.buildConfigJson(AppSettings(), effectiveDarkTheme = false, isLite = false)
    assertTrue("Lite config JSON must expose lite:true", liteCfg.contains("\"lite\":true"))
    assertTrue("Full config JSON must expose lite:false", fullCfg.contains("\"lite\":false"))

    val liteGridDefault = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false, includeLiteCss = true)
    val fullGridDefault = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false, includeLiteCss = false)
    assertTrue("SonTube Lite must include manual Grid View script", liteGridDefault.contains("__stBigScreenInstalled"))
    assertTrue("Full SonTube must include manual Grid View script", fullGridDefault.contains("__stBigScreenInstalled"))

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false, includeLiteCss = true)
    assertTrue("Core JS must use metadata preload on Lite/DataSaver", coreJs.contains("'metadata'"))
    assertTrue("Core JS must slow housekeeping interval to 6000ms on Lite", coreJs.contains("housekeepMs") && coreJs.contains("6000"))
    assertFalse("Core JS must never use innerHTML", coreJs.contains(".innerHTML"))

    val gridJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertTrue("BigScreen JS must skip hqdefault upgrades on Lite", gridJs.contains("isLiteMode") && gridJs.contains("window.__tfCfg.lite"))
    assertTrue("BigScreen JS must pause MutationObserver scans while scrolling on Lite", gridJs.contains("isLiteScrolling"))
    assertFalse("BigScreen JS must never use innerHTML", gridJs.contains(".innerHTML"))

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertTrue("Watch JS must cap elementsFromPoint probes on Lite", watchJs.contains("__stUnstickProbes"))
    assertTrue("Watch JS must debounce scroll unstick longer on Lite", watchJs.contains("scrollWait"))
    assertFalse("Watch JS must never use innerHTML", watchJs.contains(".innerHTML"))

    fun readSource(rel: String): String {
      val f = listOf(java.io.File(rel), java.io.File("app/$rel")).firstOrNull { it.isFile }
      assertNotNull("Missing source file $rel", f)
      return f!!.readText()
    }

    val screenSrc = readSource("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue("Warm browse slot must be preserved on expand for both variants", screenSrc.contains("if (existingBrowse in 0..1)"))
    assertTrue("Low-memory preload release must stay active on both variants", screenSrc.contains("if (trimPreloadSignal > 0 && preloadSlotIdRef.get() != -1)"))
    assertTrue("Background cache cleanup must preserve cache up to 100 MB cap", screenSrc.contains("autoCleanCacheIfNeeded(aggressive = false)"))

    val webViewSrc = readSource("src/main/java/com/example/webview/SonTubeWebView.kt")
    assertTrue("Suspended WebView must stay bound to prevent reloads on Back", webViewSrc.contains("RENDERER_PRIORITY_BOUND"))
    assertFalse("Suspended WebView must not waive renderer priority", webViewSrc.contains("RENDERER_PRIORITY_WAIVED"))

    val popupSrc = readSource("src/main/java/com/example/ui/components/PopupBrowseWebView.kt")
    assertTrue("Background popup browse WebView must stay bound to prevent reloads on Back", popupSrc.contains("WebView.RENDERER_PRIORITY_BOUND"))
    assertFalse("Background popup browse WebView must not waive renderer priority", popupSrc.contains("RENDERER_PRIORITY_WAIVED"))

    val deletedDrawables = listOf(
      "ic_palette.xml",
      "ic_shield.xml",
      "ic_verified_user.xml",
      "ic_login.xml",
      "ic_logout.xml",
      "ic_expand_more.xml",
      "ic_expand_less.xml",
      "ic_restart_alt.xml",
      "ic_play_circle.xml",
    )
    for (name in deletedDrawables) {
      val exists =
        java.io.File("src/main/res/drawable/$name").exists() ||
          java.io.File("app/src/main/res/drawable/$name").exists()
      assertFalse("Unused drawable $name should be deleted", exists)
    }
  }

  @Test
  fun `normal sontube upgrades and shared fullscreen gestures work as configured`() {
    // 1. Watch history encode/decode round-trip
    val history = listOf(
      com.example.data.WatchHistoryItem(
        videoId = "dQw4w9WgXcQ",
        title = "Sample Video",
        url = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
        thumbUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
        positionSec = 95.5f,
        durationSec = 240f,
        watchedAtMs = 1_700_000_000_000L,
      ),
    )
    val encoded = com.example.data.SettingsRepository.encodeWatchHistory(history)
    val decoded = com.example.data.SettingsRepository.decodeWatchHistory(encoded)
    assertEquals(1, decoded.size)
    assertEquals("dQw4w9WgXcQ", decoded[0].videoId)
    assertEquals(95.5f, decoded[0].positionSec, 0.01f)

    // 2. Resume URL timestamp injection
    val vm = TubeFlowViewModel(ApplicationProvider.getApplicationContext())
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=95s",
      vm.buildResumeUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ", 95f, 240f),
    )
    assertEquals(
      "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
      vm.buildResumeUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ", 235f, 240f),
    )

    // 3. Wi-Fi high-res thumbnail candidates with fallback
    val hdCandidates = com.example.util.MediaNotificationHelper.buildThumbCandidates(
      "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
      highRes = true,
    )
    assertEquals(
      listOf(
        "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
        "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
        "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
      ),
      hdCandidates,
    )

    // 4. Default video quality config JSON gated strictly to normal SonTube
    val fullQ = YouTubeAdBlocker.buildConfigJson(
      AppSettings(defaultVideoQuality = com.example.data.VideoQualityPref.HD1080),
      effectiveDarkTheme = false,
      isLite = false,
    )
    val liteQ = YouTubeAdBlocker.buildConfigJson(
      AppSettings(defaultVideoQuality = com.example.data.VideoQualityPref.HD1080),
      effectiveDarkTheme = false,
      isLite = true,
    )
    assertTrue("Normal SonTube config must expose preferred quality", fullQ.contains("\"quality\":\"hd1080\""))
    assertTrue("Lite config must default to 360p (medium) quality", liteQ.contains("\"quality\":\"medium\""))

    // 5. Watch script includes quality pref & seek_rel for fullscreen gestures (no innerHTML)
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true)
    assertTrue("Watch JS must support seek_rel for fullscreen swipe/double-tap", watchJs.contains("seek_rel:"))
    assertTrue("Watch JS must honor normal SonTube quality preference", watchJs.contains("pref:"))
    assertFalse("Watch JS must never use innerHTML", watchJs.contains(".innerHTML"))

    fun readSource(rel: String): String {
      val f = listOf(java.io.File(rel), java.io.File("app/$rel")).firstOrNull { it.isFile }
      assertNotNull("Missing source file $rel", f)
      return f!!.readText()
    }

    // 6. PiP fully removed; low-memory trim still active
    val mainSrc = readSource("src/main/java/com/example/MainActivity.kt")
    assertFalse("MainActivity must not contain PiP actions", mainSrc.contains("PIP_REQUEST_CODE_PREV") || mainSrc.contains("buildPipParams"))
    assertTrue("Low memory must trigger preload trim signal on normal SonTube", mainSrc.contains("trimPreloadSignal += 1"))

    // 7. Fullscreen gestures must be active unconditionally in TubeFlowScreen (both SonTube and Lite)
    val screenSrc = readSource("src/main/java/com/example/ui/TubeFlowScreen.kt")
    val fsSrc = readSource("src/main/java/com/example/ui/components/FullscreenVideoOverlay.kt")
    assertTrue("Fullscreen gesture layout must wrap customFullscreenView for both variants", screenSrc.contains("FullscreenVideoOverlay") && fsSrc.contains("FullscreenGestureFrameLayout"))
    assertTrue("Normal SonTube must pass enhanced tabs to BookmarksSheet", screenSrc.contains("showEnhancedTabs = BuildConfig.IS_W_BASE"))
    assertTrue("Normal SonTube must run periodic non-aggressive cache cap", screenSrc.contains("maybePeriodicCacheCap()"))
    assertTrue("Normal SonTube must crossfade MiniPlayerBar backdrop", readSource("src/main/java/com/example/ui/components/InAppPopupOverlay.kt").contains("Crossfade"))

    // 8. Baseline profile packaged with valid ART HRF syntax
    val profileFile =
      listOf(java.io.File("src/main/baseline-prof.txt"), java.io.File("app/src/main/baseline-prof.txt"))
        .firstOrNull { it.isFile }
    assertNotNull("Baseline profile file should exist", profileFile)
    val invalidRules =
      profileFile!!.readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("->") && !it.contains("(") }
    assertTrue("Invalid baseline-prof.txt rules missing '(': $invalidRules", invalidRules.isEmpty())
  }

  @Test
  fun `security bridge guard, auto-retry, duration seek, conditional firebase, and modular files`() {
    // 1. JS bridge rejects calls when isBridgeAllowed returns false (e.g. Google Sign-In)
    var themeCalled = false
    val blockedBridge = com.example.webview.TubeFlowJsBridge(
      onThemeDetected = { _, _ -> themeCalled = true },
      onAdBlockedCount = {},
      onPlaybackChanged = { _, _, _ -> },
      onAudioModeToggled = {},
      onMediaInfo = { _, _, _ -> },
      isBridgeAllowed = { false },
    )
    blockedBridge.onThemeChanged("#FFFFFF", false)
    assertFalse("Bridge must block callbacks on auth pages", themeCalled)

    // 2. Duration-aware seek range & formatting
    assertEquals(30f, com.example.ui.components.FullscreenGestureFrameLayout.computeSeekRangeSec(60f), 0.01f)
    assertEquals(180f, com.example.ui.components.FullscreenGestureFrameLayout.computeSeekRangeSec(3600f), 0.01f)
    assertEquals(90f, com.example.ui.components.FullscreenGestureFrameLayout.computeSeekRangeSec(0f), 0.01f)
    assertEquals("+1:15", com.example.ui.components.FullscreenGestureFrameLayout.formatSeekDelta(75))
    assertEquals("-12s", com.example.ui.components.FullscreenGestureFrameLayout.formatSeekDelta(-12))
    val screenSrcCheck = listOf(
      java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"),
      java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt"),
    ).first { it.isFile }.readText()
    assertTrue("Seek preview must be disabled on SonTube Lite only", screenSrcCheck.contains("showSeekPreview = BuildConfig.IS_W_BASE"))
    val gestureSrcCheck = listOf(
      java.io.File("src/main/java/com/example/ui/components/FullscreenGestureHelper.kt"),
      java.io.File("app/src/main/java/com/example/ui/components/FullscreenGestureHelper.kt"),
    ).first { it.isFile }.readText()
    assertTrue("DragMode.SEEK must guard feedback with showSeekPreview", gestureSrcCheck.contains("if (showSeekPreview)"))
    assertTrue("Lite CSS must hide native storyboard seek previews", YouTubeEnginePolicy.buildLiteRenderJs().contains(".ytp-tooltip.ytp-preview"))

    // 3. OfflineOverlay uses NetworkCallback auto-retry
    val offlineFile = listOf(
      java.io.File("src/main/java/com/example/ui/components/OfflineOverlay.kt"),
      java.io.File("app/src/main/java/com/example/ui/components/OfflineOverlay.kt"),
    ).firstOrNull { it.isFile }
    assertNotNull(offlineFile)
    assertTrue(offlineFile!!.readText().contains("registerDefaultNetworkCallback"))

    // 4. Conditional google-services plugin & README present
    val gradleFile = listOf(java.io.File("build.gradle.kts"), java.io.File("app/build.gradle.kts")).firstOrNull { it.isFile && it.readText().contains("google-services.json") }
    assertNotNull("app/build.gradle.kts must check google-services.json conditionally", gradleFile)
    val readmeExists = java.io.File("README.md").isFile || java.io.File("../README.md").isFile
    assertTrue("README.md must exist", readmeExists)

    // 5. Modular watch unstick script merged cleanly with zero innerHTML
    val unstickExists =
      java.io.File("src/main/assets/js/youtube_watch_unstick.js").isFile ||
        java.io.File("app/src/main/assets/js/youtube_watch_unstick.js").isFile
    assertTrue("youtube_watch_unstick.js must exist", unstickExists)
    val policySrc = listOf(
      java.io.File("src/main/java/com/example/webview/YouTubeEnginePolicy.kt"),
      java.io.File("app/src/main/java/com/example/webview/YouTubeEnginePolicy.kt"),
    ).first { it.isFile }.readText()
    assertFalse("Deprecated saveFormData must be removed", policySrc.contains("saveFormData"))
  }

  @Test
  fun `shorts cards isolate stacking context below watch player`() {
    val gridJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    val isolatedRule = "z-index:0 !important;isolation:isolate !important;"
    val occurrences = gridJs.split(isolatedRule).size - 1
    assertTrue(
      "BigScreen JS must isolate poster cards, Shorts shelf, Shorts row, and Shorts cards (found $occurrences)",
      occurrences >= 4,
    )
    assertFalse("BigScreen JS must never leave Shorts cards at z-index:auto", gridJs.contains("z-index:auto !important;"))
    assertFalse("BigScreen JS must never use innerHTML", gridJs.contains(".innerHTML"))

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertTrue(
      "Watch JS must layer outer player container above scrolling feed outside popup and fullscreen modes",
      watchJs.contains("html[data-st-hide-watch-topbar=\"1\"]:not(.st-popup-mode):not([data-st-in-fs=\"1\"]) #player-container-id") &&
        watchJs.contains("z-index:2 !important;isolation:isolate !important;background-color:#000 !important;"),
    )
    assertTrue(
      "Watch JS must keep inner #player below sibling #player-control-container so controls stay visible and tappable",
      watchJs.contains("#player-container-id #player,html[data-st-hide-watch-topbar=\"1\"]:not(.st-popup-mode):not([data-st-in-fs=\"1\"]) #player-container-id ytm-player{z-index:0 !important;}") &&
        watchJs.contains("#player-control-container") &&
        watchJs.contains("z-index:5 !important;"),
    )
    assertTrue(
      "Watch JS must toggle data-st-in-fs attribute on fullscreen changes",
      watchJs.contains("syncFullscreenAttr") && watchJs.contains("data-st-in-fs"),
    )
    assertTrue(
      "Watch JS must isolate Shorts and related feed below player outside popup mode",
      watchJs.contains("html[data-st-hide-watch-topbar=\"1\"]:not(.st-popup-mode) ytm-watch-next-secondary-results-renderer") &&
        watchJs.contains("ytm-shorts-lockup-view-model-v2") &&
        watchJs.contains(isolatedRule),
    )
    assertFalse("Watch JS must never use innerHTML", watchJs.contains(".innerHTML"))

    val liteJs = YouTubeEnginePolicy.buildLiteRenderJs()
    assertTrue(
      "Lite CSS must isolate native Shorts shelves and cards",
      liteJs.contains("ytm-reel-shelf-renderer") && liteJs.contains(isolatedRule),
    )
    assertTrue(
      "Lite CSS must exclude fullscreen player from layout containment",
      liteJs.contains("html:not([data-st-in-fs=\"1\"]) #movie_player:not(.ytp-fullscreen):not(:fullscreen)"),
    )
    assertFalse("Lite JS must never use innerHTML", liteJs.contains(".innerHTML"))
  }

  @Test
  fun `ram cpu gpu optimizations stay active with zero innerHTML`() {
    fun readSrc(rel: String): String {
      val f = listOf(java.io.File(rel), java.io.File("app/$rel")).firstOrNull { it.isFile }
      assertNotNull("Missing source file $rel", f)
      return f!!.readText()
    }

    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = false, includeLiteCss = true)
    assertTrue("Core JS must pause housekeeping while scrolling", coreJs.contains("isCoreScrolling"))
    assertTrue("Core JS must throttle fallback ad overlay query", coreJs.contains("lastAdQueryAt"))
    assertTrue("Core JS must skip redundant ambient sweeps", coreJs.contains("lastAmbientHref"))
    assertTrue("Core JS must protect player control containers from topbar hiding", coreJs.contains("#player-control-container") && coreJs.contains("ytm-custom-control"))
    assertFalse("Core JS must never use innerHTML", coreJs.contains(".innerHTML"))

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true)
    assertTrue("Loader ring animation must only run while loading", watchJs.contains("#st-player-loader.st-loading .st-player-ring{animation:"))
    assertTrue("Avatar clearance must be cached per video/viewport", watchJs.contains("lastAvatarClearanceKey"))
    assertFalse("Watch JS must never use innerHTML", watchJs.contains(".innerHTML"))

    val miniJs = WatchModeScripts.buildMiniBarAudioScript(true)
    assertTrue("MiniPlayer progress IPC must run at 1000ms and cache video element", miniJs.contains("},1000);") && miniJs.contains("cachedMiniVid"))

    val adBlockerSrc = readSrc("src/main/java/com/example/adblock/YouTubeAdBlocker.kt")
    assertTrue("YouTubeAdBlocker must cache empty headers and bytes", adBlockerSrc.contains("EMPTY_HEADERS") && adBlockerSrc.contains("EMPTY_BYTES"))
    assertTrue("YouTubeAdBlocker must lowercase request URL once", !adBlockerSrc.contains("ignoreCase = true"))

    val policySrc = readSrc("src/main/java/com/example/webview/YouTubeEnginePolicy.kt")
    assertTrue("YouTubeEnginePolicy must lowercase request URL once", policySrc.contains("val lowerUrl = requestUrl.lowercase(Locale.ROOT)"))

    val popupSrc = readSrc("src/main/java/com/example/ui/components/PopupBrowseWebView.kt")
    assertTrue("Hidden PRELOAD slot must hibernate JS after load", popupSrc.contains("window.__tfInBg=true;"))
    assertTrue("Slot role transitions must restore IMPORTANT priority for BROWSE and FULLSCREEN", popupSrc.contains("lastAppliedRole") && popupSrc.contains("WebView.RENDERER_PRIORITY_IMPORTANT"))

    val screenSrc = readSrc("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue("Promoted PRELOAD slot must wake JS cleanly", screenSrc.contains("window.__tfInBg=false;"))
    assertTrue("FullscreenVideoOverlay must render above WebView zIndex(1f)", screenSrc.contains("modifier = Modifier.fillMaxSize().zIndex(10f)"))
    assertTrue("OfflineOverlay must render above WebView zIndex(1f)", screenSrc.contains("modifier = Modifier.fillMaxSize().zIndex(5f)"))

    val loaderSrc = readSrc("src/main/java/com/example/webview/JsScriptLoader.kt")
    assertTrue("JsScriptLoader must preload youtube_watch_unstick.js", loaderSrc.contains("\"youtube_watch_unstick.js\""))

    val cacheSrc = readSrc("src/main/java/com/example/util/CacheCleaner.kt")
    assertTrue("CacheCleaner must defer lastModified syscalls until pruning", cacheSrc.contains("entry.lastModified = entry.file.lastModified()"))

    val notifSrc = readSrc("src/main/java/com/example/util/MediaNotificationHelper.kt")
    assertTrue("MediaNotificationHelper must pre-size ByteArrayOutputStream", notifSrc.contains("ByteArrayOutputStream(initialCap)"))
  }

  @Test
  fun `reusable skeleton loading saves layout blueprint and preserves home slot on video open`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    assertTrue("Core script must include Home skeleton container", coreJs.contains("st-home-skeleton"))
    assertTrue("Core script must include Watch related videos skeleton container", coreJs.contains("st-related-skeleton"))
    assertTrue("Core script must save and reuse layout blueprint", coreJs.contains("st_layout_blueprint_v1") && coreJs.contains("function saveBlueprint()") && coreJs.contains("function readBlueprint()"))
    assertTrue("Core script must expose safe in-place SPA watch navigator", coreJs.contains("window.__stOpenVideoSpa"))
    assertTrue("Skeleton CSS must hide during fullscreen and PiP", coreJs.contains("html[data-st-in-fs=\"1\"] #st-related-skeleton") && coreJs.contains("html.st-popup-mode #st-home-skeleton"))
    assertFalse("Skeleton script must never use innerHTML", coreJs.contains(".innerHTML"))

    val updateJs = YouTubeAdBlocker.buildUpdateConfigScript(AppSettings(), effectiveDarkTheme = true)
    assertTrue("Config updates must sync skeletons", updateJs.contains("__stSyncSkeletons"))

    val screenFile =
      listOf(
        java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"),
        java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt"),
      ).firstOrNull { it.isFile }
    assertNotNull("TubeFlowScreen.kt must exist", screenFile)
    val screenSrc = screenFile!!.readText()
    assertTrue("openVideoFromBrowse must preserve the Browse/Home slot as preload", screenSrc.contains("canReuseWatchSlot") && screenSrc.contains("preloadSlotIdRef.set(bId)"))
    assertTrue("openVideoFromBrowse must reuse Watch slot via SPA navigation", screenSrc.contains("__stOpenVideoSpa"))

    val loaderFile =
      listOf(
        java.io.File("src/main/java/com/example/webview/JsScriptLoader.kt"),
        java.io.File("app/src/main/java/com/example/webview/JsScriptLoader.kt"),
      ).firstOrNull { it.isFile }
    assertNotNull("JsScriptLoader.kt must exist", loaderFile)
    assertTrue("JsScriptLoader must preload youtube_skeleton.js", loaderFile!!.readText().contains("\"youtube_skeleton.js\""))
  }

  @Test
  fun `defaults to 360p, removes PiP, cleans player controls, upgrades adblock, and caches 2 pages`() {
    // 1. Default quality is 360p (medium)
    assertEquals(com.example.data.VideoQualityPref.SD360, AppSettings().defaultVideoQuality)
    assertEquals(com.example.data.VideoQualityPref.SD360, com.example.data.VideoQualityPref.fromName("unknown"))

    // 2. PiP is completely removed from SonTubeWebView
    val wvFile = listOf(java.io.File("src/main/java/com/example/webview/SonTubeWebView.kt"), java.io.File("app/src/main/java/com/example/webview/SonTubeWebView.kt")).first { it.isFile }
    assertFalse("SonTubeWebView must not contain PiP flags", wvFile.readText().contains("autoEnterPipArmed") || wvFile.readText().contains("isInPipMode"))

    // 3. Music Mode controls remove square backdrop with shadows; video player controls keep defaults
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true)
    assertTrue("Music mode controls must remove square translucent background", watchJs.contains(".st-ov-center") && watchJs.contains("background:transparent;border:none;box-shadow:none;"))
    assertFalse("Music mode controls must not keep translucent box background", watchJs.contains("rgba(10,12,18,0.42)"))
    assertFalse("Music mode control icons must skip heavy GPU drop-shadow filters", watchJs.contains("drop-shadow("))
    assertTrue("Music mode time labels must have text shadow", watchJs.contains(".st-ov-time") && watchJs.contains("text-shadow:"))
    assertTrue("Music mode progress bar must have lightweight shadow", watchJs.contains(".st-ov-seek") && watchJs.contains("box-shadow:0 1px 4px rgba(0,0,0,0.65)"))
    assertFalse("Video player controls must keep YouTube defaults", watchJs.contains(".player-controls-background"))
    assertFalse("Video player gradients must keep YouTube defaults", watchJs.contains(".ytp-gradient-bottom"))
    assertFalse("Watch JS must not use innerHTML", watchJs.contains(".innerHTML"))

    // 4. Upgraded ad blocker blocks new safe ad-only hosts/paths without blocking stats
    assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://imasdk.googleapis.com/js/sdkloader/ima3.js", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/ptracking?eid=123", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/playback?docid=abc", "https://m.youtube.com/watch?v=abc", enabled = true))

    // 5. Hints JS: preconnect, scroll-safe prefetch, shared CV CSS, 2-page cache, async poster decoding & retry, NO forced reflow/double nav anim
    val hintsJs = com.example.webview.JsScriptLoader.load("youtube_hints.js")
    assertTrue("Hints JS must include bounded 2-page cache", hintsJs.contains("st_page_cache_v1") && hintsJs.contains("prev:") && hintsJs.contains("cur:"))
    assertTrue("Hints JS must include scroll-safe link prefetch", hintsJs.contains("rel = 'prefetch'") && hintsJs.contains("touchstart") && hintsJs.contains("cancelPendingPrefetch"))
    assertTrue("Hints JS must apply shared content-visibility CSS", hintsJs.contains("st-feed-cv-css") && hintsJs.contains("contain-intrinsic-size:auto 280px"))
    assertTrue("Hints JS must decode posters asynchronously and retry video poster", hintsJs.contains("markAsyncPosterDecoding") && hintsJs.contains("decoding = 'async'") && hintsJs.contains("__stApplyTappedPoster"))
    assertFalse("Hints JS must not trigger forced layout reflow", hintsJs.contains("offsetWidth"))
    assertFalse("Hints JS must not run duplicate ytm-app nav CSS animation", hintsJs.contains("st-nav-anim-css"))
    assertFalse("Hints JS must not use innerHTML", hintsJs.contains(".innerHTML"))

    // 5b. Lite CSS enables content-visibility:auto on feed video cards
    val liteJs = com.example.webview.JsScriptLoader.load("youtube_lite.js")
    assertTrue("Lite CSS must skip off-screen feed cards", liteJs.contains("contain-intrinsic-size:auto 280px"))

    // 6. CacheCleaner must preserve session storage for 2-page cache and cap at 100 MB media / 64 MB app
    val cacheFile = listOf(java.io.File("src/main/java/com/example/util/CacheCleaner.kt"), java.io.File("app/src/main/java/com/example/util/CacheCleaner.kt")).first { it.isFile }
    assertTrue("CacheCleaner must preserve session storage", cacheFile.readText().contains("session storage"))
    assertEquals(100L * 1024L * 1024L, com.example.util.CacheCleaner.MAX_MEDIA_CACHE_BYTES)
    assertEquals(64L * 1024L * 1024L, com.example.util.CacheCleaner.MAX_APP_CACHE_BYTES)

    // 7. Instant Home feed snapshot on cold open (no duplicate helpers, avatar sanitized, observer paused when idle, no innerHTML)
    val skelJs = com.example.webview.JsScriptLoader.load("youtube_skeleton.js")
    assertTrue("Skeleton JS must save/restore Home feed snapshot", skelJs.contains("st_home_snapshot_v1") && skelJs.contains("function saveHomeSnapshot()") && skelJs.contains("function readHomeSnapshot()"))
    assertEquals("saveHomeSnapshot must not be duplicated", 1, Regex("""function saveHomeSnapshot\(\)""").findAll(skelJs).count())
    assertEquals("readHomeSnapshot must not be duplicated", 1, Regex("""function readHomeSnapshot\(\)""").findAll(skelJs).count())
    assertTrue("Skeleton JS must sanitize cached channel avatars", skelJs.contains("sanitizeAvatarUrl"))
    assertTrue("Skeleton JS must stop MutationObserver when idle", skelJs.contains("stopSkeletonObserver"))
    assertFalse("Skeleton JS must never use innerHTML", skelJs.contains(".innerHTML"))

    // 8. Safe per-slot WebView freeze/unfreeze (no global pauseTimers, deferred rAF sync on wake)
    val wvSrc = wvFile.readText()
    assertTrue("SonTubeWebView must expose freezeAsIdleSlot and unfreezeSlot", wvSrc.contains("fun freezeAsIdleSlot()") && wvSrc.contains("fun unfreezeSlot()"))
    assertTrue("Freeze CSS must pause animations cleanly", wvSrc.contains("st-slot-frozen") && wvSrc.contains("animation-play-state:paused"))
    assertTrue("Unfreeze must defer sync via requestAnimationFrame", wvSrc.contains("requestAnimationFrame"))
    val freezeBody = wvSrc.substringAfter("fun freezeAsIdleSlot()").substringBefore("fun unfreezeSlot()")
    assertFalse("freezeAsIdleSlot must never call global pauseTimers()", freezeBody.contains("pauseTimers()"))

    // 9. Idle graphicsLayer guard in TubeFlowScreen
    val screenFile = listOf(java.io.File("src/main/java/com/example/ui/TubeFlowScreen.kt"), java.io.File("app/src/main/java/com/example/ui/TubeFlowScreen.kt")).first { it.isFile }
    assertTrue("TubeFlowScreen must gate graphicsLayer behind isNavAnimating", screenFile.readText().contains("isNavAnimating"))
  }

  @Test
  fun `all rendered injected javascript scripts pass node syntax check`() {
    val nodeCheck = runCatching {
      ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)
    org.junit.Assume.assumeTrue("node is required for JS syntax verification", nodeCheck)

    val scripts = linkedMapOf(
      "core_lite" to YouTubeAdBlocker.buildCoreInjectionScript(
        settings = AppSettings(dataSaverMode = true),
        effectiveDarkTheme = true,
        includeLiteCss = true,
      ),
      "core_standard" to YouTubeAdBlocker.buildCoreInjectionScript(
        settings = AppSettings(dataSaverMode = false, autoPlayNext = true),
        effectiveDarkTheme = false,
        includeLiteCss = false,
      ),
      "update_cfg_lite" to YouTubeAdBlocker.buildUpdateConfigScript(AppSettings(dataSaverMode = true, autoPlayNext = false), true, isLite = true),
      "update_cfg_standard" to YouTubeAdBlocker.buildUpdateConfigScript(AppSettings(dataSaverMode = false, autoPlayNext = true), false, isLite = false),
      "mini_audio_on" to WatchModeScripts.buildMiniBarAudioScript(true),
      "mini_audio_off" to WatchModeScripts.buildMiniBarAudioScript(false),
      "browse_mute_on" to WatchModeScripts.buildBrowseMuteScript(true),
      "browse_mute_off" to WatchModeScripts.buildBrowseMuteScript(false),
      "pause" to WatchModeScripts.buildPauseScript(),
      "bg_true" to WatchModeScripts.buildBackgroundTransition(true),
      "bg_false" to WatchModeScripts.buildBackgroundTransition(false),
      "media_action" to WatchModeScripts.buildMediaActionScript("play"),
      "bookmark_ids" to WatchModeScripts.buildBookmarkIdsPatch(listOf("abc123", "xyz789")),
      "watch_pills_standard" to WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = true, initialDataSaver = false, initialAutoPlayNext = true),
      "watch_pills_lite" to WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true, initialDataSaver = true, initialAutoPlayNext = false),
      "layout_single_poster" to com.example.webview.BigScreenModeScripts.buildLayoutScript(),
    )

    val tmpDir = kotlin.io.path.createTempDirectory("sontube-js-check").toFile()
    try {
      for ((name, source) in scripts) {
        val file = java.io.File(tmpDir, "$name.js").apply { writeText(source) }
        val proc = ProcessBuilder("node", "--check", file.absolutePath).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()
        assertEquals("JS syntax error in $name:\n$output", 0, exitCode)
      }
    } finally {
      tmpDir.deleteRecursively()
    }
  }

  private fun readProjectSrc(relPath: String): String =
    listOf(java.io.File(relPath), java.io.File("app/$relPath")).first { it.isFile }.readText()

  @Test
  fun `desktop mode and unused legacy keys are removed cleanly`() {
    val modalSrc = readProjectSrc("src/main/java/com/example/ui/components/AppSettingsModal.kt")
    assertFalse("Desktop mode toggle must be removed", modalSrc.contains("setting_desktop_mode"))
    val repoSrc = readProjectSrc("src/main/java/com/example/data/SettingsRepository.kt")
    assertFalse("Legacy grid key must be removed", repoSrc.contains("LEGACY_GRID_COLUMNS"))
    assertFalse("Desktop mode key must be removed", repoSrc.contains("DESKTOP_MODE"))
    assertFalse("Expanded folders key must be removed", repoSrc.contains("EXPANDED_FOLDERS"))
    assertFalse("Resume last page key must be removed", repoSrc.contains("RESUME_LAST_PAGE"))
    val liteJs = com.example.webview.JsScriptLoader.load("youtube_lite.js")
    assertFalse("Lite JS must drop desktop ytd- selectors", liteJs.contains("ytd-"))
  }

  @Test
  fun `js minifier trims comments and whitespace while preserving tokens urls and regex`() {
    val sample = """
      // line comment
      /* block comment */
      window.__tfCfg = /*__TF_CFG__*/;
      var url = 'https://m.youtube.com/watch?v=abc';
      var re = /(^|\.)youtube\.com$/i;
      function test() {
        return re.test(url);
      }
    """.trimIndent()
    val minified = com.example.webview.JsScriptLoader.minifyJs(sample)
    assertTrue("Must reduce size", minified.length < sample.length)
    assertFalse("Must strip line comment", minified.contains("line comment"))
    assertFalse("Must strip block comment", minified.contains("block comment"))
    assertTrue("Must preserve placeholder token", minified.contains("/*__TF_CFG__*/"))
    assertTrue("Must preserve https URL", minified.contains("'https://m.youtube.com/watch?v=abc'"))
    assertTrue("Must preserve regex literal", minified.contains("""/(^|\.)youtube\.com$/i"""))
  }

  @Test
  fun `playback error recovery and offline auto retry work reliably`() {
    var capturedCode = -1
    val bridge =
      TubeFlowJsBridge(
        onThemeDetected = { _, _ -> },
        onAdBlockedCount = {},
        onPlaybackChanged = { _, _, _ -> },
        onAudioModeToggled = {},
        onMediaInfo = { _, _, _ -> },
        onPlaybackErrorReported = { capturedCode = it },
      )
    bridge.onPlaybackError(3)
    assertEquals(3, capturedCode)
    bridge.onPlaybackError(99)
    assertEquals(1, capturedCode)

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    // Ignored on home page
    vm.onPageUrlChanged("https://m.youtube.com/", canGoBack = false)
    vm.onPlaybackError(2)
    assertEquals(null, vm.uiState.value.playbackErrorCode)

    // Reported on watch page and cleared by playing / dismiss / retry
    vm.onPageUrlChanged("https://m.youtube.com/watch?v=errVid1", canGoBack = true)
    vm.onPlaybackChanged(true, 16, 9)
    vm.onPlaybackError(0)
    assertEquals(0, vm.uiState.value.playbackErrorCode)
    assertFalse(vm.uiState.value.isVideoPlaying)
    vm.dismissPlaybackError()
    assertEquals(null, vm.uiState.value.playbackErrorCode)
    vm.onPlaybackError(4)
    vm.retryPlayback()
    assertEquals(null, vm.uiState.value.playbackErrorCode)

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = false)
    assertTrue("Watch JS must expose __stRetryPlayback", watchJs.contains("window.__stRetryPlayback"))
    assertTrue("Watch JS must report errors to bridge", watchJs.contains("onPlaybackError"))
    assertTrue("Watch JS must detect stalled playback after 12s", watchJs.contains("12000"))

    val offlineSrc = readProjectSrc("src/main/java/com/example/ui/components/OfflineOverlay.kt")
    assertTrue("OfflineOverlay must handle onAvailable", offlineSrc.contains("override fun onAvailable"))
    assertTrue("OfflineOverlay must inspect activeNetwork", offlineSrc.contains("cm.activeNetwork"))
    assertTrue("OfflineOverlay must debounce auto-retry", offlineSrc.contains("1500L"))

    val screenSrc = readProjectSrc("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue("TubeFlowScreen must show opaque playback error bar", screenSrc.contains("playback_error_bar") && screenSrc.contains("playback_error_retry"))
  }

  @Test
  fun `force rotate mode is fully removed and autoplay next advances on ended`() {
    val bigJs = com.example.webview.BigScreenModeScripts.buildLayoutScript()
    assertFalse("Must not contain __stLandscapeMode", bigJs.contains("__stLandscapeMode"))
    assertFalse("Must not spoof screen.orientation", bigJs.contains("landscape-primary") || bigJs.contains("ensureFakeScreenOrientation"))
    assertFalse("Must not spoof matchMedia", bigJs.contains("window.matchMedia = function"))
    assertFalse("Must not retain spoofedMqlEntries", bigJs.contains("spoofedMqlEntries"))
    assertTrue("Must still apply single poster view immediately", bigJs.contains("applyBigScreenMode(true)"))
    assertFalse("Must remove 2/3 grid flatten helpers", bigJs.contains("extractSingleVideoCardFromWrapper") || bigJs.contains("data-st-grid-flatten"))
    assertFalse("Must not run getComputedStyle layout-thrashing scans on either variant", bigJs.contains("getComputedStyle"))
    assertFalse("Must drop desktop ytd- selectors", bigJs.contains("ytd-"))
    assertFalse("Must never use innerHTML", bigJs.contains(".innerHTML"))

    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = false, initialBPlay = true, initialDataSaver = false, initialAutoPlayNext = true)
    assertTrue("Watch script must initialize __stAutoPlayNext", watchJs.contains("window.__stAutoPlayNext = true;"))
    assertTrue("Watch patch must emit __stAutoPlayNext", WatchModeScripts.buildStatePatch(AppSettings(autoPlayNext = false)).contains("window.__stAutoPlayNext=false;"))
    assertTrue("Watch script must schedule autoplay next on ended event", watchJs.contains("scheduleAutoPlayNext(e.target)"))
    assertTrue("Watch script must fall back to related watch links and exclude Shorts/ads", watchJs.contains("findNextVideoTarget()") && watchJs.contains("ytm-watch-next-secondary-results-renderer") && watchJs.contains("href.indexOf('/shorts/') !== -1"))
    assertTrue("Watch script must deduplicate repeated ended triggers and sync player autonav", watchJs.contains("lastAutoPlayedFromVid") && watchJs.contains("syncPlayerAutonav()"))
    assertFalse("Watch script must not run drop-shadow filters on audio overlay icons", watchJs.contains("filter:drop-shadow"))
    assertTrue("Watch script must cache video node and pause sync when hidden", watchJs.contains("cachedSyncVideo") && watchJs.contains("document.hidden"))
    assertFalse("Watch script must never use innerHTML", watchJs.contains(".innerHTML"))

    assertTrue(AppSettings().autoPlayNext)

    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = TubeFlowViewModel(app)
    val deadline = System.currentTimeMillis() + 3000L
    while (!vm.uiState.value.isLoaded && System.currentTimeMillis() < deadline) {
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
      Thread.sleep(20L)
    }
    assertTrue("ViewModel should load initial settings snapshot", vm.uiState.value.isLoaded)
    vm.setAutoPlayNext(false)
    assertFalse(vm.uiState.value.settings.autoPlayNext)
    vm.setAutoPlayNext(true)
    assertTrue(vm.uiState.value.settings.autoPlayNext)
  }

  @Test
  fun `lite app optimizations reduce ram cpu gpu and telemetry overhead`() {
    val screenSrc = readProjectSrc("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue(
      "Both variants must preload 1 extra browse WebView slot while watching a video",
      !screenSrc.contains("BuildConfig.IS_W_BASE &&\n        state.isLoaded") &&
        screenSrc.contains("state.isLoaded &&\n        !isAppInBackground &&\n        !state.isPopupMode") &&
        screenSrc.contains("preloadWv.freezeAsIdleSlot()"),
    )
    assertTrue("Lite must wait slightly longer before warming preload slot", screenSrc.contains("delay(if (BuildConfig.IS_W_BASE) 400L else 600L)"))
    assertTrue("Lite idle background preload release must be 10s", screenSrc.contains("10_000L"))

    val vmSrc = readProjectSrc("src/main/java/com/example/viewmodel/TubeFlowViewModel.kt")
    assertTrue("Periodic cache cap must run on both variants", !vmSrc.substringAfter("fun maybePeriodicCacheCap").substringBefore("}").contains("if (!BuildConfig.IS_W_BASE) return"))

    val policySrc = readProjectSrc("src/main/java/com/example/webview/YouTubeEnginePolicy.kt")
    assertTrue("Lite must avoid forcing root LAYER_TYPE_HARDWARE", policySrc.contains("View.LAYER_TYPE_NONE"))
    assertTrue("Theme cookie sync must cache last synced state", policySrc.contains("lastSyncedThemeDark"))

    val coreJs = com.example.webview.JsScriptLoader.load("youtube_core.js")
    val gridJs = com.example.webview.JsScriptLoader.load("youtube_bigscreen.js")
    val hintsJs = com.example.webview.JsScriptLoader.load("youtube_hints.js")
    val skelJs = com.example.webview.JsScriptLoader.load("youtube_skeleton.js")
    val watchJs = com.example.webview.JsScriptLoader.load("youtube_watch.js")
    assertTrue("Core JS must provide shared feed MutationObserver hub", coreJs.contains("window.__stRegisterFeedObserver"))
    assertTrue("Core JS must skip idle housekeeping on Lite browse pages", coreJs.contains("if (isLiteTick && !isMediaPath()) return;"))
    assertTrue("Core JS must pause timers when document is hidden", coreJs.contains("document.hidden"))
    assertTrue("BigScreen JS must register with shared observer hub", gridJs.contains("window.__stRegisterFeedObserver"))
    assertTrue("Hints JS must register with shared observer hub, cap queue, and skip page-cache JSON on Lite", hintsJs.contains("window.__stRegisterFeedObserver") && hintsJs.contains("if (isLite) return;") && hintsJs.contains("pendingImgNodes.length >= 96"))
    assertTrue("Skeleton JS must skip overlays and observer on Lite", skelJs.contains("if (isLite() || window.__tfInBg) return false;"))
    assertTrue("Watch JS must stop music overlay polling when paused", watchJs.contains("stopMusicSyncLoop();"))

    val mainSrc = readProjectSrc("src/main/java/com/example/MainActivity.kt")
    assertTrue("MainActivity must release MiniPlayerBar caches on memory trim", mainSrc.contains("releaseMiniPlayerCaches()"))
    assertFalse("Hidden WebView slots must avoid forcing full-screen offscreen alpha layers", screenSrc.contains("zIndex(-2f).graphicsLayer") || screenSrc.contains("zIndex(-1f).graphicsLayer"))
    val notifSrc = readProjectSrc("src/main/java/com/example/util/MediaNotificationHelper.kt")
    assertTrue("Notification thumbnail decoder must use RGB_565 to halve decode RAM", notifSrc.contains("inPreferredConfig = Bitmap.Config.RGB_565") && !notifSrc.contains("if (highRes) Bitmap.Config.ARGB_8888"))

    assertTrue(
      "Ad blocker must drop /youtubei/v1/log_event telemetry",
      YouTubeAdBlocker.shouldBlockRequest(
        "https://m.youtube.com/youtubei/v1/log_event?alt=json",
        "https://m.youtube.com/",
        enabled = true,
      ),
    )
    assertFalse(
      "Ad blocker must keep clean thumbnail hosts fast-pathed",
      YouTubeAdBlocker.shouldBlockRequest(
        "https://i.ytimg.com/vi/abc123/mqdefault.jpg",
        "https://m.youtube.com/",
        enabled = true,
      ),
    )
  }

  @Test
  fun `upgraded ad blocker blocks modern trackers and accelerates ad transitions safely`() {
    val page = "https://m.youtube.com/watch?v=dQw4w9WgXcQ"
    val shouldBlock =
      listOf(
        "https://m.youtube.com/get_midroll_info?docid=abc",
        "https://m.youtube.com/pagead/paralleladview?ai=1",
        "https://m.youtube.com/pagead/lvz?evtid=1",
        "https://m.youtube.com/error_204?ad_type=instream",
        "https://m.youtube.com/generate_204?adformat=1_2",
        "https://www.googletagmanager.com/gtm.js?id=GTM-XYZ",
        "https://www.googletagservices.com/tag/js/gpt.js",
        "https://www.google-analytics.com/analytics.js",
        "https://ep1.adtrafficquality.google/sodar/sodar2.js",
        "https://fundingchoicesmessages.google.com/el/abc",
        "https://rr2---sn.googlevideo.com/videoplayback?ad_cpn=xyz123",
      )
    for (url in shouldBlock) {
      assertTrue("Expected blocked: $url", YouTubeAdBlocker.shouldBlockRequest(url, page, true))
    }

    val shouldAllow =
      listOf(
        "https://m.youtube.com/youtubei/v1/player/ad_break",
        "https://m.youtube.com/api/stats/playback?ns=yt",
        "https://www.gstatic.com/youtube/img/branding/favicon/favicon_144x144.png",
        "https://accounts.google.com/ServiceLogin?service=youtube",
        "https://jnn-pa.googleapis.com/v1/generateIT",
        "https://rr2---sn.googlevideo.com/videoplayback?itag=18&cpn=abc123",
      )
    for (url in shouldAllow) {
      assertFalse("Expected allowed: $url", YouTubeAdBlocker.shouldBlockRequest(url, page, true))
    }

    val midrollResp = YouTubeAdBlocker.createBlockedResponse("https://m.youtube.com/get_midroll_info?cb=foo.js")
    assertEquals(200, midrollResp.statusCode)
    assertEquals("application/json", midrollResp.mimeType)
    assertEquals("""{"playerAds":[],"adPlacements":[],"adSlots":[]}""", midrollResp.data.bufferedReader().readText())

    val coreJs = com.example.webview.JsScriptLoader.load("youtube_core.js")
    assertTrue("Core JS must reset ad query cache on player/media transitions", coreJs.contains("function resetAdQueryCache()"))
    assertTrue("Core JS must scope skip button queries to player first", coreJs.contains("function tryClickSkipIn(root)") && coreJs.contains("if (player && tryClickSkipIn(player)) return true;"))
    assertTrue("Core JS must gate unmute button DOM scans when already unmuted", coreJs.contains("if (needsUnmuteBtn)"))
    assertTrue("Core JS must preserve BotGuard (no fetch/XHR override)", !coreJs.contains("window.fetch =") && !coreJs.contains("XMLHttpRequest.prototype.open ="))
    assertFalse("Core JS must never use innerHTML", coreJs.contains(".innerHTML"))

    val popupSrc = readProjectSrc("src/main/java/com/example/ui/components/PopupBrowseWebView.kt")
    assertTrue("PopupBrowseWebView must batch ad-blocked UI counter posts", popupSrc.contains("pendingBlockedCount") && popupSrc.contains("flushBlockedRunnable"))
  }

  @Test
  fun `android 9 to 11 webview fallbacks and low-overhead service guards stay intact`() {
    val liteJs = com.example.webview.JsScriptLoader.load("youtube_lite.js")
    assertTrue("Lite CSS must provide top/left/right/bottom fallback for Chrome < 87", liteJs.contains("top:0 !important;left:0 !important;right:0 !important;bottom:0 !important;inset:0 !important;"))
    assertTrue("Lite CSS must provide aspect-ratio fallback for Chrome < 88", liteJs.contains("@supports not (aspect-ratio: 16 / 9)"))

    val watchJs = com.example.webview.JsScriptLoader.load("youtube_watch.js")
    assertTrue("Watch CSS must provide top/right/bottom/left fallback for audio overlay and loader", watchJs.contains("#st-audio-overlay{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;") && watchJs.contains("#st-player-loader{position:absolute;top:0;right:0;bottom:0;left:0;inset:0;"))
    assertTrue("Watch CSS must provide flex-gap fallback for Chrome < 84", watchJs.contains("@supports not (gap: 1px)"))

    val gridJs = com.example.webview.JsScriptLoader.load("youtube_bigscreen.js")
    assertTrue("BigScreen CSS must provide aspect-ratio fallback for Chrome < 88", gridJs.contains("@supports not (aspect-ratio: 16 / 9)") && gridJs.contains("padding-top:177.7778% !important;"))
    assertTrue("BigScreen CSS must provide flex-gap fallback for Shorts row on Chrome < 84", gridJs.contains("@supports not (gap: 1px)"))

    val skelJs = com.example.webview.JsScriptLoader.load("youtube_skeleton.js")
    assertTrue("Skeleton CSS must provide inset and aspect-ratio fallbacks for Chrome < 88", skelJs.contains("top:0;right:0;bottom:0;left:0;inset:0;") && skelJs.contains("@supports not (aspect-ratio: 16 / 9)"))

    val serviceSrc = readProjectSrc("src/main/java/com/example/service/MediaPlaybackService.kt")
    assertTrue("MediaPlaybackService must keep pre-Android 12 call monitor gentle on CPU", serviceSrc.contains("delay(1200L)"))
  }
}

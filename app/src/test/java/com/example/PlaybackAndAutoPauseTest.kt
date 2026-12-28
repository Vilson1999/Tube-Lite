package com.example

import android.app.Application
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.adblock.YouTubeAdBlocker
import com.example.data.AppSettings
import com.example.data.VideoQualityPref
import com.example.viewmodel.TubeFlowViewModel
import com.example.webview.JsScriptLoader
import com.example.webview.SonTubeWebView
import com.example.webview.WatchModeScripts
import com.example.webview.YouTubeEnginePolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Full regression suite covering video playback lifecycle, PiP auto-pause prevention,
 * Music Mode / MiniPlayerBar audio continuity, Shorts isolation, slot freeze/unfreeze,
 * and key app flows across both Lite and Standard variants.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackAndAutoPauseTest {

  private lateinit var app: Application

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    JsScriptLoader.init(app)
  }

  private fun readProjectFile(rel: String): String {
    val candidates = listOf(File(rel), File("app/$rel"))
    val match = candidates.firstOrNull { it.isFile }
      ?: error("Missing expected file: $rel")
    return match.readText()
  }

  @Test
  fun `playing video keeps alive across modes while shorts stay strictly foreground only`() {
    val vm = TubeFlowViewModel(app)

    // Regular watch video
    vm.onPageUrlChanged("https://m.youtube.com/watch?v=testVid1234", canGoBack = true)
    vm.onPlaybackChanged(true, 1280, 720)
    assertTrue("Playing video must allow entering MiniPlayerBar", vm.canEnterPopupMode())
    assertTrue("Playing video must stay active for background", vm.isMediaActiveForBackground())
    assertTrue("Playing video with default settings must keep alive in background", vm.shouldKeepAliveInBackground())

    // Call focus loss pauses without losing background-active status
    vm.onPlaybackChanged(false, 1280, 720)
    vm.onFocusPausedChanged(true)
    assertTrue("Call-paused video must remain active for auto-resume", vm.isMediaActiveForBackground())
    assertTrue("Call-paused video must keep alive in background", vm.shouldKeepAliveInBackground())
    vm.onFocusPausedChanged(false)
    vm.onPlaybackChanged(true, 1280, 720)

    // Music mode enabled
    vm.setAudioModeFromWeb(true)
    assertTrue("Music mode must keep regular video alive", vm.shouldKeepAliveInBackground())

    // Shorts must NEVER enter popup or play in background even when Music mode is ON
    vm.onPageUrlChanged("https://m.youtube.com/shorts/shortId999", canGoBack = true)
    vm.onPlaybackChanged(true, 720, 1280)
    assertFalse("Shorts must never enter MiniPlayerBar", vm.canEnterPopupMode())
    assertFalse("Shorts must never be active for background", vm.isMediaActiveForBackground())
    assertFalse("Shorts must never keep alive in background", vm.shouldKeepAliveInBackground())
    vm.enterPopupMode()
    assertFalse("enterPopupMode must reject Shorts", vm.uiState.value.isPopupMode)
  }

  @Test
  fun `music mode and mini bar audio prevent involuntary auto pause and respect user pause`() {
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = false)
    val miniOn = WatchModeScripts.buildMiniBarAudioScript(true)
    val miniOff = WatchModeScripts.buildMiniBarAudioScript(false)
    val pauseJs = WatchModeScripts.buildPauseScript()

    // shouldKeepAliveNow must cover PiP, popup, and MiniPlayerBar in addition to Music Mode & B-Play
    val keepAliveBody = watchJs.substringAfter("function shouldKeepAliveNow()").substringBefore("function applyAudioAndVideoState()")
    assertTrue("shouldKeepAliveNow must exclude Shorts first", keepAliveBody.contains("if (isShortsPage()) return false;"))
    assertTrue("shouldKeepAliveNow must include __stInPip", keepAliveBody.contains("window.__stInPip"))
    assertTrue("shouldKeepAliveNow must include __stInPopup", keepAliveBody.contains("window.__stInPopup"))
    assertTrue("shouldKeepAliveNow must include __stMiniAudio", keepAliveBody.contains("window.__stMiniAudio"))

    // Pause guard in youtube_watch.js must NOT exclude __stMiniAudio
    val pauseGuard = watchJs.substringAfter("document.addEventListener('pause'").substringBefore("document.addEventListener('timeupdate'")
    assertFalse("Pause guard must NOT exclude MiniPlayerBar", pauseGuard.contains("!window.__stMiniAudio"))
    assertTrue("Pause guard must protect MiniPlayerBar", pauseGuard.contains("window.__stMiniAudio"))
    assertTrue("Pause guard must respect __stUserPaused", pauseGuard.contains("window.__stUserPaused"))
    assertTrue("Pause guard must respect __stFocusPaused", pauseGuard.contains("window.__stFocusPaused"))

    // MiniPlayerBar entry must track recent playback & guard quality switch to tiny
    assertTrue("MiniBar entry must check recent playback window", miniOn.contains("__stLastPlayingAt"))
    assertTrue("MiniBar entry must set __stPopupWasPlaying", miniOn.contains("window.__stPopupWasPlaying=shouldResume"))
    assertTrue("MiniBar entry must respect __stFocusPaused", miniOn.contains("window.__stFocusPaused"))
    assertTrue("MiniBar exit must preserve __stPopupWasPlaying when PiP is active", miniOff.contains("if(!window.__stInPip)window.__stPopupWasPlaying=false"))
    assertTrue("Pause script must clear __stPopupWasPlaying", pauseJs.contains("window.__stPopupWasPlaying=false"))
  }

  @Test
  fun `pip mode guards keep playback alive across home swipe and exit cleanly`() {
    val pipOn = WatchModeScripts.buildPopupModeScript(enabled = true, wasPlayingHint = true)
    val pipOff = WatchModeScripts.buildPopupModeScript(enabled = false)
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    val mainSrc = readProjectFile("src/main/java/com/example/MainActivity.kt")
    val screenSrc = readProjectFile("src/main/java/com/example/ui/TubeFlowScreen.kt")

    assertTrue("PiP enter must set __stInPip=true", pipOn.contains("window.__stInPip=true"))
    assertTrue("PiP enter must guard pause/visibilitychange", pipOn.contains("'pause'") && pipOn.contains("'visibilitychange'"))
    assertFalse("PiP enter must NOT re-arm resume timers on resize", pipOn.contains("addEventListener('resize'"))
    assertTrue("PiP enter must bound retries within an entry window", pipOn.contains("__stPipMaxResumes") && pipOn.contains("__stPipEnteredAt") && pipOn.contains("canAttemptPipResume"))
    assertTrue("PiP enter must respect __stUserPaused and __stFocusPaused", pipOn.contains("if(window.__stUserPaused||window.__stFocusPaused)shouldResume=false"))
    assertTrue("PiP exit must clear __stInPip and __stPopupWasPlaying", pipOff.contains("window.__stInPip=false") && pipOff.contains("window.__stPopupWasPlaying=false"))
    assertFalse("Auto-enter PiP must default to disabled", AppSettings().autoEnterPip)

    val watchPauseGuard =
      WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = false)
        .substringAfter("document.addEventListener('pause'")
        .substringBefore("document.addEventListener('timeupdate'")
    assertTrue("Watch pause guard must yield to bounded PiP guard during __stInPip", watchPauseGuard.contains("if (window.__stInPip) return;"))

    // Core visibility shield must include __stMiniAudio, __stInPip, and __stInPopup
    val coreKeepAlive = coreJs.substringAfter("function shouldKeepAlive()").substringBefore("Object.defineProperty(document, 'hidden'")
    assertTrue("Core shield must guard __stInPip", coreKeepAlive.contains("window.__stInPip"))
    assertTrue("Core shield must guard __stInPopup", coreKeepAlive.contains("window.__stInPopup"))
    assertTrue("Core shield must guard __stMiniAudio", coreKeepAlive.contains("window.__stMiniAudio"))

    // Native lifecycle guards
    assertTrue("MainActivity.onStop must skip suspending during armed auto-enter PiP", mainSrc.contains("autoEnterPipArmed == true") && mainSrc.contains("wasRecentlyPlaying()"))
    assertTrue("MainActivity must debounce PiP RemoteAction icon flips", mainSrc.contains("PIP_STATE_DEBOUNCE_MS"))
    assertTrue("TubeFlowScreen must guard background effect during PiP transition", screenSrc.contains("pipTransitionGuard"))

    // Aspect ratio clamping sanity checks
    val ratio16x9 = MainActivity.computePipAspectRatio(1920, 1080)
    assertEquals(1.778f, ratio16x9.toFloat(), 0.01f)
    val ratioTall = MainActivity.computePipAspectRatio(200, 1000)
    assertTrue("Tall aspect ratio must clamp to PiP min", ratioTall.toFloat() >= 0.418f)
    val ratioWide = MainActivity.computePipAspectRatio(5000, 1000)
    assertTrue("Ultra-wide aspect ratio must clamp to PiP max", ratioWide.toFloat() <= 2.391f)
  }

  @Test
  fun `webview slot freeze and unfreeze keep window visibility alive during pip and background audio`() {
    val wv = SonTubeWebView(app)

    // Initially foreground & not frozen
    assertFalse(wv.isFrozenSlot)

    // Freeze idle slot cleanly
    wv.freezeAsIdleSlot()
    assertTrue("freezeAsIdleSlot must mark isFrozenSlot=true", wv.isFrozenSlot)
    assertTrue("freezeAsIdleSlot must mark isAppInBackground=true", wv.isAppInBackground)
    assertFalse("freezeAsIdleSlot must clear isMediaPlaying", wv.isMediaPlaying)

    // Unfreeze restores full active state
    wv.unfreezeSlot()
    assertFalse("unfreezeSlot must clear isFrozenSlot", wv.isFrozenSlot)
    assertFalse("unfreezeSlot must clear isAppInBackground", wv.isAppInBackground)

    // Verify background playback & PiP flags survive lifecycle sync without crashing
    wv.syncPlaybackLifecycle(backgrounded = true, playing = true, bgPlaybackAllowed = true)
    assertTrue(wv.isAppInBackground)
    assertTrue(wv.isMediaPlaying)
    assertTrue(wv.allowBackgroundPlayback)

    val visMethod = SonTubeWebView::class.java.getDeclaredMethod("onWindowVisibilityChanged", Int::class.javaPrimitiveType)
    visMethod.isAccessible = true
    wv.isInPipMode = true
    visMethod.invoke(wv, View.GONE)
    wv.isInPipMode = false
    wv.autoEnterPipArmed = true
    visMethod.invoke(wv, View.INVISIBLE)
    wv.autoEnterPipArmed = false

    // TubeFlowScreen must unfreeze slots rather than bypassing isFrozenSlot
    val screenSrc = readProjectFile("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue("enterInAppPopup must call unfreezeSlot", screenSrc.contains("targetBrowseWv.unfreezeSlot()"))
    assertTrue("openVideoFromBrowse must call unfreezeSlot", screenSrc.contains("mediaWv.unfreezeSlot()"))
    assertTrue("closeInAppPopup/BackHandler must call unfreezeSlot", screenSrc.contains("wv.unfreezeSlot()"))
  }

  @Test
  fun `full app core flows work cleanly with zero innerHTML and balanced js scripts`() {
    // Default quality is 360p
    assertEquals(VideoQualityPref.SD360, AppSettings().defaultVideoQuality)

    // Ad blocker blocks ads and never blocks playback/stats/auth
    assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://doubleclick.net/ad", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertTrue(YouTubeAdBlocker.shouldBlockRequest("https://imasdk.googleapis.com/js/sdkloader/ima3.js", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://rr1---sn.googlevideo.com/videoplayback?id=1", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertFalse(YouTubeAdBlocker.shouldBlockRequest("https://m.youtube.com/api/stats/playback?docid=abc", "https://m.youtube.com/watch?v=abc", enabled = true))
    assertFalse(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://accounts.google.com/ServiceLogin", strictLock = true))
    assertTrue(YouTubeEnginePolicy.shouldDropNonYouTubeResource("https://hotjar.com/track.js", strictLock = true))

    // Bookmarks & MiniPlayerBar viewmodel flows
    val vm = TubeFlowViewModel(app)
    vm.toggleBookmark("vid111", "Song One", "https://m.youtube.com/watch?v=vid111", "https://i.ytimg.com/vi/vid111/mqdefault.jpg")
    assertEquals(1, vm.uiState.value.bookmarks.size)
    vm.toggleBookmark("vid111", "Song One", "https://m.youtube.com/watch?v=vid111", "https://i.ytimg.com/vi/vid111/mqdefault.jpg")
    assertTrue(vm.uiState.value.bookmarks.isEmpty())

    // All JS assets must stay free of innerHTML and remain non-empty
    val jsFiles = listOf("youtube_core.js", "youtube_watch.js", "youtube_hints.js", "youtube_skeleton.js", "youtube_lite.js")
    for (name in jsFiles) {
      val content = JsScriptLoader.load(name)
      assertTrue("$name must load non-empty", content.isNotBlank())
      assertFalse("$name must never use innerHTML", content.contains(".innerHTML"))
    }
  }
}

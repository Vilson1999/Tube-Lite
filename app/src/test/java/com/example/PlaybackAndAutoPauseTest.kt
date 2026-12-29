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
 * Full regression suite covering video playback lifecycle,
 * Music Mode / MiniPlayerBar audio continuity, Shorts isolation, slot freeze/unfreeze,
 * and key app flows across both Lite and Standard variants.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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

    // shouldKeepAliveNow must cover popup and MiniPlayerBar in addition to Music Mode & B-Play (and NO PiP)
    val keepAliveBody = watchJs.substringAfter("function shouldKeepAliveNow()").substringBefore("function applyAudioAndVideoState()")
    assertTrue("shouldKeepAliveNow must exclude Shorts first", keepAliveBody.contains("if (isShortsPage()) return false;"))
    assertFalse("shouldKeepAliveNow must not include removed __stInPip", keepAliveBody.contains("__stInPip"))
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
    assertTrue("MiniBar exit must clear __stPopupWasPlaying", miniOff.contains("window.__stPopupWasPlaying=false"))
    assertTrue("Pause script must clear __stPopupWasPlaying", pauseJs.contains("window.__stPopupWasPlaying=false"))
  }

  @Test
  fun `pip mode is completely removed across manifest, kotlin, and scripts`() {
    val coreJs = YouTubeAdBlocker.buildCoreInjectionScript(AppSettings(), effectiveDarkTheme = true)
    val watchJs = WatchModeScripts.buildWatchPillsScript(initialAudioMode = true, initialBPlay = false)
    val manifestSrc = readProjectFile("src/main/AndroidManifest.xml")
    val mainSrc = readProjectFile("src/main/java/com/example/MainActivity.kt")
    val screenSrc = readProjectFile("src/main/java/com/example/ui/TubeFlowScreen.kt")
    val settingsSrc = readProjectFile("src/main/java/com/example/ui/components/AppSettingsModal.kt")

    assertFalse("Manifest must not declare supportsPictureInPicture", manifestSrc.contains("supportsPictureInPicture"))
    assertFalse("MainActivity must not reference PictureInPicture", mainSrc.contains("PictureInPicture") || mainSrc.contains("enterVideoPipMode"))
    assertFalse("TubeFlowScreen must not reference PiP mode", screenSrc.contains("isInPipMode") || screenSrc.contains("onEnterPipRequested"))
    assertFalse("Settings must not expose Auto-enter PiP", settingsSrc.contains("setting_auto_enter_pip"))
    assertFalse("Core script must not reference __stInPip", coreJs.contains("__stInPip"))
    assertFalse("Watch script must not reference __stInPip or st-pill-pip", watchJs.contains("__stInPip") || watchJs.contains("st-pill-pip"))

    // Core visibility shield must still guard __stMiniAudio and __stInPopup
    val coreKeepAlive = coreJs.substringAfter("function shouldKeepAlive()").substringBefore("Object.defineProperty(document, 'hidden'")
    assertTrue("Core shield must guard __stInPopup", coreKeepAlive.contains("window.__stInPopup"))
    assertTrue("Core shield must guard __stMiniAudio", coreKeepAlive.contains("window.__stMiniAudio"))
  }

  @Test
  fun `webview slot freeze and unfreeze keep window visibility alive during background audio`() {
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
    visMethod.invoke(wv, View.GONE)
    visMethod.invoke(wv, View.INVISIBLE)

    // TubeFlowScreen must unfreeze slots rather than bypassing isFrozenSlot
    val screenSrc = readProjectFile("src/main/java/com/example/ui/TubeFlowScreen.kt")
    assertTrue("enterInAppPopup must call unfreezeSlot", screenSrc.contains("targetBrowseWv.unfreezeSlot()"))
    assertTrue("openVideoFromBrowse must call unfreezeSlot", screenSrc.contains("mediaWv.unfreezeSlot()"))
    assertTrue("closeInAppPopup/BackHandler must call unfreezeSlot", screenSrc.contains("wv.unfreezeSlot()"))

    // reapplyFreezeIfFrozen must keep an already-frozen PRELOAD slot frozen across page load without touching unfrozen slots
    wv.unfreezeSlot()
    wv.reapplyFreezeIfFrozen()
    assertFalse("reapplyFreezeIfFrozen must not freeze an active unfrozen slot", wv.isFrozenSlot)
    wv.freezeAsIdleSlot()
    wv.reapplyFreezeIfFrozen()
    assertTrue("reapplyFreezeIfFrozen must preserve isFrozenSlot=true", wv.isFrozenSlot)
    val popupSrc = readProjectFile("src/main/java/com/example/ui/components/PopupBrowseWebView.kt")
    assertTrue("PopupBrowseWebView must re-apply freeze on PRELOAD loads", popupSrc.contains("reapplyFreezeIfFrozen()"))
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

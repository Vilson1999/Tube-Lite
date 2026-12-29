package com.example.webview

import android.content.Context
import android.view.View
import android.webkit.WebView

/**
 * Lightweight WebView subclass enabling zero-service background audio playback on screen-off
 * or app-switch strictly while YouTube media is actively playing.
 * Automatically releases to normal background suspension when idle to keep 2GB RAM devices fast.
 */
class SonTubeWebView(context: Context) : WebView(context) {

  @Volatile var allowBackgroundPlayback: Boolean = true
  @Volatile var isMediaPlaying: Boolean = false
  @Volatile var isAppInBackground: Boolean = false
  @Volatile var pausedForFocusLoss: Boolean = false
  @Volatile var isFrozenSlot: Boolean = false
  @Volatile private var lastSuspendedState: Boolean? = null

  /**
   * Freezes an inactive sibling WebView (e.g. Home hidden behind the active Video player)
   * without calling global pauseTimers() or sibling-affecting onPause(), so the active
   * playing WebView keeps running smoothly with zero audio/video interruption.
   */
  fun freezeAsIdleSlot() {
    if (isFrozenSlot) return
    isFrozenSlot = true
    isAppInBackground = true
    isMediaPlaying = false
    lastSuspendedState = true
    setRendererPriorityPolicy(RENDERER_PRIORITY_BOUND, false)
    clearFocus()
    evaluateJavascript(FREEZE_SLOT_JS, null)
  }

  /**
   * Wakes a previously frozen WebView immediately without reloading its DOM or scroll position.
   */
  fun unfreezeSlot() {
    isFrozenSlot = false
    isAppInBackground = false
    lastSuspendedState = false
    setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false)
    resumeTimers()
    onResume()
    evaluateJavascript(UNFREEZE_SLOT_JS, null)
    postInvalidate()
  }

  /**
   * Re-applies the idle freeze JS/CSS after a navigation starts, commits, or finishes on an
   * already-frozen PRELOAD slot, since navigation clears the previous document's DOM and JS state.
   */
  fun reapplyFreezeIfFrozen() {
    if (!isFrozenSlot) return
    isAppInBackground = true
    isMediaPlaying = false
    lastSuspendedState = true
    setRendererPriorityPolicy(RENDERER_PRIORITY_BOUND, false)
    clearFocus()
    evaluateJavascript(FREEZE_SLOT_JS, null)
  }

  override fun onWindowVisibilityChanged(visibility: Int) {
    if (allowBackgroundPlayback && (isMediaPlaying || pausedForFocusLoss) && visibility != View.VISIBLE) {
      // Keep Chromium's audio/video pipeline alive during screen-off or direct app switch
      super.onWindowVisibilityChanged(View.VISIBLE)
    } else {
      super.onWindowVisibilityChanged(visibility)
    }
  }

  fun syncPlaybackLifecycle(backgrounded: Boolean, playing: Boolean, bgPlaybackAllowed: Boolean) {
    isAppInBackground = backgrounded
    isMediaPlaying = playing
    allowBackgroundPlayback = bgPlaybackAllowed

    // Never suspend while background playback is allowed and media is active
    val keepAlive = bgPlaybackAllowed && (playing || pausedForFocusLoss)
    val shouldSuspend = backgrounded && !keepAlive
    if (lastSuspendedState == shouldSuspend) {
      if (backgrounded && !bgPlaybackAllowed && playing) {
        evaluateJavascript(
          "(function(){var vs=document.querySelectorAll('video');for(var i=0;i<vs.length;i++){if(!vs[i].paused){try{vs[i].pause();}catch(e){}}}})();",
          null,
        )
      }
      return
    }
    lastSuspendedState = shouldSuspend

    if (shouldSuspend) {
      // Idle or Shorts/background-off: pause all videos cleanly without killing the renderer
      // or globally pausing JS timers (which causes blank/black Shorts when switching windows).
      if (!bgPlaybackAllowed) {
        evaluateJavascript(
          "(function(){if(window.__stClearResumeGuard)window.__stClearResumeGuard();var vs=document.querySelectorAll('video');for(var i=0;i<vs.length;i++){if(!vs[i].paused){try{vs[i].pause();}catch(e){}}}})();",
          null,
        )
      }
      setRendererPriorityPolicy(RENDERER_PRIORITY_BOUND, false)
      clearFocus()
      onPause()
    } else {
      // Active foreground or background audio-only/B play playback
      setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false)
      resumeTimers()
      onResume()
    }
  }

  companion object {
    internal const val FREEZE_SLOT_JS =
      "(function(){window.__tfInBg=true;var r=document.documentElement;if(r){r.classList.add('st-slot-frozen');var st=document.getElementById('st-slot-freeze-css');if(!st){st=document.createElement('style');st.id='st-slot-freeze-css';st.textContent='html.st-slot-frozen *,html.st-slot-frozen *::before,html.st-slot-frozen *::after{animation-play-state:paused!important;transition:none!important;}';(document.head||r).appendChild(st);}}var ms=document.querySelectorAll('video,audio');for(var i=0;i<ms.length;i++){try{if(!ms[i].paused)ms[i].pause();}catch(e){}}})();"

    internal const val UNFREEZE_SLOT_JS =
      "(function(){window.__tfInBg=false;var r=document.documentElement;if(r)r.classList.remove('st-slot-frozen');try{if(window.scrollX){window.scrollTo(0,window.scrollY||0);}if(r&&r.scrollLeft){r.scrollLeft=0;}if(document.body&&document.body.scrollLeft){document.body.scrollLeft=0;}if(window.__stSyncBigScreen)window.__stSyncBigScreen();}catch(e){}var run=function(){if(window.__tfSync)window.__tfSync();if(window.__stSyncBigScreen)window.__stSyncBigScreen();};if(window.requestAnimationFrame){window.requestAnimationFrame(run);}else{setTimeout(run,16);}})();"
  }
}

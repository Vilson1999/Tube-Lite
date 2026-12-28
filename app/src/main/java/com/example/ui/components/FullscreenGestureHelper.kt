package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Non-blocking fullscreen gesture container shared by BOTH SonTube and SonTube Lite:
 * - Single taps pass straight through to YouTube's native fullscreen controls
 * - Double-tap left/right third: seek -10s / +10s
 * - Vertical drag on left half: adjust screen brightness
 * - Vertical drag on right half: adjust media volume
 * - Horizontal drag: relative seek committed on finger release
 */
class FullscreenGestureFrameLayout(
  context: Context,
  private val activity: Activity?,
  private val onSeekRelative: (deltaSec: Int) -> Unit,
  private val onGestureFeedback: (label: String) -> Unit,
  private val onGestureEnded: () -> Unit,
  private val getDurationSec: () -> Float = { 0f },
  private val showSeekPreview: Boolean = com.example.BuildConfig.IS_W_BASE,
) : FrameLayout(context) {

  private enum class DragMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK,
  }

  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
  private val audioManager = context.getSystemService(AudioManager::class.java)
  private val maxVolume =
    (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)

  private var downX = 0f
  private var downY = 0f
  private var dragMode = DragMode.NONE
  private var startBrightness = 0.5f
  private var startVolume = 0
  private var pendingSeekSec = 0

  private val gestureDetector =
    GestureDetector(
      context,
      object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
          val w = width.coerceAtLeast(1).toFloat()
          return when {
            e.x < w * 0.35f -> {
              onSeekRelative(-10)
              onGestureFeedback("« 10s")
              onGestureEnded()
              true
            }
            e.x > w * 0.65f -> {
              onSeekRelative(10)
              onGestureFeedback("10s »")
              onGestureEnded()
              true
            }
            else -> false
          }
        }
      },
    )

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (gestureDetector.onTouchEvent(ev)) {
      val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
      super.dispatchTouchEvent(cancel)
      cancel.recycle()
      return true
    }

    when (ev.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        downX = ev.x
        downY = ev.y
        dragMode = DragMode.NONE
        pendingSeekSec = 0
        startBrightness = readCurrentBrightness()
        startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
      }

      MotionEvent.ACTION_MOVE -> {
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (dragMode == DragMode.NONE && (abs(dx) > touchSlop * 2 || abs(dy) > touchSlop * 2)) {
          val w = width.coerceAtLeast(1).toFloat()
          dragMode =
            if (abs(dx) > abs(dy) * 1.25f) {
              DragMode.SEEK
            } else if (downX < w * 0.5f) {
              DragMode.BRIGHTNESS
            } else {
              DragMode.VOLUME
            }
          val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
          super.dispatchTouchEvent(cancel)
          cancel.recycle()
        }

        if (dragMode != DragMode.NONE) {
          val h = height.coerceAtLeast(1).toFloat()
          val w = width.coerceAtLeast(1).toFloat()
          when (dragMode) {
            DragMode.BRIGHTNESS -> {
              val next = (startBrightness + (-dy / (h * 0.7f))).coerceIn(0.02f, 1.0f)
              applyBrightness(next)
              onGestureFeedback(
                context.getString(com.example.R.string.gesture_brightness, (next * 100f).roundToInt()),
              )
            }
            DragMode.VOLUME -> {
              val next =
                (startVolume + (-dy / (h * 0.65f)) * maxVolume)
                  .roundToInt()
                  .coerceIn(0, maxVolume)
              runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
              val pct = ((next.toFloat() / maxVolume.toFloat()) * 100f).roundToInt()
              onGestureFeedback(context.getString(com.example.R.string.gesture_volume, pct))
            }
            DragMode.SEEK -> {
              val rangeSec = computeSeekRangeSec(getDurationSec())
              pendingSeekSec =
                ((dx / w) * rangeSec)
                  .roundToInt()
                  .coerceIn(-rangeSec.roundToInt(), rangeSec.roundToInt())
              if (showSeekPreview) {
                onGestureFeedback(formatSeekDelta(pendingSeekSec))
              }
            }
            DragMode.NONE -> Unit
          }
          return true
        }
      }

      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL,
      -> {
        if (dragMode != DragMode.NONE) {
          if (dragMode == DragMode.SEEK && ev.actionMasked == MotionEvent.ACTION_UP && pendingSeekSec != 0) {
            onSeekRelative(pendingSeekSec)
          }
          dragMode = DragMode.NONE
          pendingSeekSec = 0
          onGestureEnded()
          return true
        }
      }
    }

    return super.dispatchTouchEvent(ev)
  }

  private fun readCurrentBrightness(): Float {
    val lp = activity?.window?.attributes
    val current = lp?.screenBrightness ?: -1f
    if (current in 0.0f..1.0f) return current
    return runCatching {
      val sys =
        android.provider.Settings.System.getInt(
          context.contentResolver,
          android.provider.Settings.System.SCREEN_BRIGHTNESS,
          128,
        )
      (sys / 255f).coerceIn(0.05f, 1.0f)
    }.getOrDefault(0.5f)
  }

  private fun applyBrightness(level: Float) {
    val win = activity?.window ?: return
    val lp = win.attributes
    lp.screenBrightness = level.coerceIn(0.02f, 1.0f)
    win.attributes = lp
  }

  companion object {
    internal fun computeSeekRangeSec(durationSec: Float): Float {
      if (!durationSec.isFinite() || durationSec <= 0f) return 90f
      return (durationSec * 0.25f).coerceIn(30f, 180f)
    }

    internal fun formatSeekDelta(deltaSec: Int): String {
      val sign = if (deltaSec >= 0) "+" else "-"
      val total = abs(deltaSec)
      return if (total >= 60) {
        val m = total / 60
        val s = total % 60
        String.format(java.util.Locale.US, "%s%d:%02d", sign, m, s)
      } else {
        "$sign${total}s"
      }
    }
  }
}

package com.example.ui.components

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/**
 * Fullscreen HTML5 video container with non-blocking brightness, volume, duration-scaled
 * horizontal seek, and double-tap ±10s gestures for BOTH SonTube and SonTube Lite.
 */
@Composable
fun FullscreenVideoOverlay(
  fsView: View,
  activity: Activity?,
  onSeekRelative: (deltaSec: Int) -> Unit,
  getDurationSec: () -> Float,
  showSeekPreview: Boolean = com.example.BuildConfig.IS_W_BASE,
  modifier: Modifier = Modifier,
) {
  var gestureLabel by remember(fsView) { mutableStateOf<String?>(null) }
  var gestureHideSeq by remember(fsView) { mutableIntStateOf(0) }
  LaunchedEffect(gestureHideSeq) {
    if (gestureHideSeq > 0) {
      delay(700L)
      gestureLabel = null
    }
  }
  Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
    key(fsView) {
      AndroidView(
        modifier = Modifier.fillMaxSize().testTag("fullscreen_gesture_container"),
        factory = { ctx ->
          FullscreenGestureFrameLayout(
            context = ctx,
            activity = activity,
            onSeekRelative = onSeekRelative,
            onGestureFeedback = { label -> gestureLabel = label },
            onGestureEnded = { gestureHideSeq += 1 },
            getDurationSec = getDurationSec,
            showSeekPreview = showSeekPreview,
          ).apply {
            keepScreenOn = true
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams =
              ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              )
            (fsView.parent as? ViewGroup)?.removeView(fsView)
            fsView.visibility = View.VISIBLE
            addView(
              fsView,
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              ),
            )
            bringToFront()
            requestLayout()
            invalidate()
          }
        },
        onRelease = { container ->
          runCatching { container.removeAllViews() }
        },
      )
    }
    gestureLabel?.let { label ->
      Surface(
        color = Color.Black.copy(alpha = 0.68f),
        shape = RoundedCornerShape(16.dp),
        modifier =
          Modifier.align(Alignment.Center)
            .padding(16.dp)
            .testTag("fullscreen_gesture_indicator"),
      ) {
        Text(
          text = label,
          color = Color.White,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
      }
    }
  }
}

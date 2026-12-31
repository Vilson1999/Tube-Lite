package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import androidx.core.graphics.scale
import androidx.core.graphics.set
import com.example.BuildConfig
import com.example.R
import com.example.util.MediaNotificationHelper
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Extracted two-tone palette + lightweight pre-blurred bitmap derived from the video thumbnail.
 * Used strictly on normal SonTube (`BuildConfig.IS_W_BASE == true`) so SonTube Lite stays ultra-fast.
 */
data class MiniPlayerBackdrop(
  val blurredBitmap: Bitmap,
  val startColor: Color,
  val endColor: Color,
)

private const val MAX_CACHED_BACKDROPS = 4
private val backdropCacheLock = Any()
private val backdropCache =
  object : LinkedHashMap<String, MiniPlayerBackdrop>(MAX_CACHED_BACKDROPS, 0.75f, true) {
    override fun removeEldestEntry(
      eldest: MutableMap.MutableEntry<String, MiniPlayerBackdrop>?,
    ): Boolean = size > MAX_CACHED_BACKDROPS
  }

private fun getOrBuildMiniPlayerBackdrop(cacheKey: String, source: Bitmap): MiniPlayerBackdrop {
  synchronized(backdropCacheLock) {
    backdropCache[cacheKey]?.takeUnless { it.blurredBitmap.isRecycled }?.let { return it }
  }
  val built = buildMiniPlayerBackdrop(source)
  synchronized(backdropCacheLock) {
    backdropCache[cacheKey] = built
  }
  return built
}

private const val MAX_CACHED_COLORS = 4
private val colorCacheLock = Any()
private val colorCache =
  object : LinkedHashMap<String, Color>(MAX_CACHED_COLORS, 0.75f, true) {
    override fun removeEldestEntry(
      eldest: MutableMap.MutableEntry<String, Color>?,
    ): Boolean = size > MAX_CACHED_COLORS
  }

private fun getOrExtractThumbnailColor(cacheKey: String, source: Bitmap): Color {
  synchronized(colorCacheLock) {
    colorCache[cacheKey]?.let { return it }
  }
  val extracted = extractThumbnailColor(source)
  synchronized(colorCacheLock) {
    colorCache[cacheKey] = extracted
  }
  return extracted
}

/**
 * Drops cached MiniPlayerBar bitmaps and colors under memory pressure or shutdown
 * so GC can reclaim them without risking drawing a recycled bitmap mid-frame.
 */
fun releaseMiniPlayerCaches() {
  synchronized(backdropCacheLock) { backdropCache.clear() }
  synchronized(colorCacheLock) { colorCache.clear() }
}

/**
 * Classic full-width 56.dp bottom Mini Audio Player Bar:
 * - Normal SonTube (`useThumbnailBackdrop = true`): blurred video thumbnail + color-matched gradient
 * - SonTube Lite (`useThumbnailColor = true`, `useThumbnailBackdrop = false`): solid thumbnail-matched color with zero blur overhead
 * - Left: rounded 16:10 thumbnail
 * - Center (starts after thumbnail): single-line title with sleek progress bar below
 * - Right: Play/Pause and Next buttons (48.dp touch targets)
 * - Tap bar to reopen full playing screen with video ON
 * - Swipe left/right to dismiss and keep the current YouTube browse page with zero reload
 */
@Composable
fun MiniPlayerBar(
  title: String,
  thumbUrl: String,
  isPlaying: Boolean,
  positionSec: Float,
  durationSec: Float,
  isDarkTheme: Boolean,
  onOpenPlayingScreen: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNext: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  useThumbnailBackdrop: Boolean = BuildConfig.IS_W_BASE,
  useThumbnailColor: Boolean = !BuildConfig.IS_W_BASE,
) {
  val density = LocalDensity.current
  val dismissThresholdPx = with(density) { 96.dp.toPx() }
  val latestOnDismiss by rememberUpdatedState(onDismiss)
  var dragOffsetX by remember { mutableFloatStateOf(0f) }

  val context = androidx.compose.ui.platform.LocalContext.current
  val thumbBitmap by
    produceState<Bitmap?>(initialValue = null, key1 = thumbUrl) {
      value =
        if (thumbUrl.startsWith("https://")) {
          MediaNotificationHelper.loadThumbnailBitmap(thumbUrl, context)
        } else {
          null
        }
    }

  // Only compute thumbnail blur + color extraction on normal SonTube (memoized by thumbUrl)
  val backdrop by
    produceState<MiniPlayerBackdrop?>(
      initialValue = null,
      key1 = useThumbnailBackdrop,
      key2 = thumbUrl,
      key3 = thumbBitmap,
    ) {
      val bmp = thumbBitmap
      value =
        if (useThumbnailBackdrop && bmp != null && !bmp.isRecycled) {
          val cacheKey = thumbUrl.ifBlank { "${bmp.width}x${bmp.height}:${bmp.hashCode()}" }
          withContext(Dispatchers.Default) { getOrBuildMiniPlayerBackdrop(cacheKey, bmp) }
        } else {
          null
        }
    }

  // Lightweight dominant color extraction strictly for SonTube Lite (no blur, no extra layer)
  val liteThumbColor by
    produceState<Color?>(
      initialValue = null,
      key1 = useThumbnailColor && !useThumbnailBackdrop,
      key2 = thumbUrl,
      key3 = thumbBitmap,
    ) {
      val bmp = thumbBitmap
      value =
        if (useThumbnailColor && !useThumbnailBackdrop && bmp != null && !bmp.isRecycled) {
          val cacheKey = thumbUrl.ifBlank { "${bmp.width}x${bmp.height}:${bmp.hashCode()}" }
          withContext(Dispatchers.Default) { getOrExtractThumbnailColor(cacheKey, bmp) }
        } else {
          null
        }
    }

  val progress =
    if (durationSec > 0f && positionSec >= 0f) {
      (positionSec / durationSec).coerceIn(0f, 1f)
    } else {
      0f
    }

  val barBg = if (isDarkTheme) Color(0xFF0F0F0F) else Color(0xFFFFFFFF)
  val hasBackdrop = useThumbnailBackdrop && backdrop != null
  val hasSolidThumbColor = !useThumbnailBackdrop && useThumbnailColor && liteThumbColor != null
  val animatedLiteColor by
    animateColorAsState(
      targetValue = liteThumbColor?.let { tintForTheme(it, isDarkTheme) } ?: barBg,
      animationSpec = tween(durationMillis = 300),
      label = "mini_player_lite_bg",
    )
  val rawStartColor = backdrop?.startColor ?: barBg
  val rawEndColor = backdrop?.endColor ?: barBg
  val animatedStartColor by
    animateColorAsState(
      targetValue = tintForTheme(rawStartColor, isDarkTheme),
      animationSpec = tween(durationMillis = 350),
      label = "mini_player_grad_start",
    )
  val animatedEndColor by
    animateColorAsState(
      targetValue = tintForTheme(rawEndColor, isDarkTheme),
      animationSpec = tween(durationMillis = 350),
      label = "mini_player_grad_end",
    )

  val solidLiteSurface =
    (if (!useThumbnailBackdrop && useThumbnailColor) animatedLiteColor else barBg).copy(alpha = 1f)
  val borderColor =
    when {
      hasSolidThumbColor ->
        if (isDarkTheme) blendOpaque(solidLiteSurface, Color.White, 0.20f)
        else blendOpaque(solidLiteSurface, Color.Black, 0.14f)
      hasBackdrop ->
        if (isDarkTheme) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.14f)
      else ->
        if (isDarkTheme) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f)
    }
  val titleColor = if (isDarkTheme) Color.White else Color(0xFF111216)
  val iconTint = if (isDarkTheme) Color.White else Color(0xFF111216)
  val trackBg =
    if (hasSolidThumbColor) {
      if (isDarkTheme) blendOpaque(solidLiteSurface, Color.White, 0.26f)
      else blendOpaque(solidLiteSurface, Color.Black, 0.16f)
    } else {
      if (isDarkTheme) Color.White.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.16f)
    }
  val fillColor =
    if (hasSolidThumbColor) {
      if (isDarkTheme) Color.White else Color(0xFF111216)
    } else {
      MaterialTheme.colorScheme.primary
    }
  val openDesc = stringResource(R.string.cd_mini_player_open)
  val displayTitle = title.ifBlank { stringResource(R.string.mini_player_untitled) }

  Surface(
    color = solidLiteSurface,
    shape = RectangleShape,
    tonalElevation = 0.dp,
    shadowElevation = 4.dp,
    modifier =
      modifier
        .fillMaxWidth()
        .height(56.dp)
        .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
        .pointerInput(dismissThresholdPx) {
          detectHorizontalDragGestures(
            onDragEnd = {
              if (abs(dragOffsetX) >= dismissThresholdPx) {
                dragOffsetX = 0f
                latestOnDismiss()
              } else {
                dragOffsetX = 0f
              }
            },
            onDragCancel = { dragOffsetX = 0f },
            onHorizontalDrag = { change, dragAmount ->
              change.consume()
              dragOffsetX += dragAmount
            },
          )
        }
        .testTag("in_app_popup_player"),
  ) {
    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
      // Blurred thumbnail + extracted gradient layer with smooth crossfade (normal SonTube only)
      if (hasBackdrop) {
        androidx.compose.animation.Crossfade(
          targetState = backdrop,
          animationSpec = tween(durationMillis = 350),
          label = "mini_player_blur_crossfade",
        ) { bd ->
          if (bd != null && !bd.blurredBitmap.isRecycled) {
            Image(
              bitmap = bd.blurredBitmap.asImageBitmap(),
              contentDescription = null,
              contentScale = ContentScale.Crop,
              alpha = if (isDarkTheme) 0.55f else 0.38f,
              modifier = Modifier.fillMaxSize().testTag("mini_player_blur_bg"),
            )
          }
        }
        Box(
            modifier =
              Modifier.fillMaxSize()
                .background(
                  Brush.horizontalGradient(
                    colorStops =
                      arrayOf(
                        0.0f to animatedStartColor.copy(alpha = if (isDarkTheme) 0.80f else 0.78f),
                        0.55f to animatedEndColor.copy(alpha = if (isDarkTheme) 0.72f else 0.72f),
                        1.0f to animatedStartColor.copy(alpha = if (isDarkTheme) 0.86f else 0.84f),
                      ),
                  ),
                )
                .testTag("mini_player_gradient_bg"),
          )
          Box(
            modifier =
              Modifier.fillMaxSize()
                .background(
                  Brush.verticalGradient(
                    colors =
                      if (isDarkTheme) {
                        listOf(Color.Black.copy(alpha = 0.14f), Color.Black.copy(alpha = 0.34f))
                      } else {
                        listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.16f))
                      },
                  ),
                ),
          )
      }

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(0.75.dp)
            .align(Alignment.TopCenter)
            .background(borderColor),
      )
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxSize().padding(start = 8.dp, end = 2.dp),
      ) {
        // Clickable thumbnail + title + progress region -> opens full playing screen with video ON
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier =
            Modifier.weight(1f)
              .fillMaxHeight()
              .clip(RoundedCornerShape(6.dp))
              .semantics { contentDescription = openDesc }
              .clickable(role = Role.Button, onClick = onOpenPlayingScreen)
              .padding(end = 4.dp)
              .testTag("mini_player_open_area"),
        ) {
          // Left-side 16:10 rounded thumbnail sized cleanly inside the 56.dp bar
          Box(
            contentAlignment = Alignment.Center,
            modifier =
              Modifier.size(width = 64.dp, height = 40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                  if (isDarkTheme) Color(0xFF282A32) else Color(0xFFE0E3EC),
                ),
          ) {
            val bmp = thumbBitmap
            if (bmp != null) {
              Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_notif_thumbnail),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              Icon(
                painter = painterResource(R.drawable.ic_media_note),
                contentDescription = stringResource(R.string.cd_notif_thumbnail),
                tint = fillColor,
                modifier = Modifier.size(24.dp),
              )
            }
          }

          Spacer(modifier = Modifier.width(10.dp))

          // Title shifted slightly up with progress bar below
          Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f).fillMaxHeight().padding(bottom = 4.dp),
          ) {
            Text(
              text = displayTitle,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium,
              color = titleColor,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .height(3.dp)
                  .clip(RoundedCornerShape(999.dp))
                  .background(trackBg)
                  .testTag("mini_player_progress_bar"),
            ) {
              if (progress > 0f) {
                Box(
                  modifier =
                    Modifier.fillMaxHeight()
                      .fillMaxWidth(progress)
                      .clip(RoundedCornerShape(999.dp))
                      .background(fillColor),
                )
              }
            }
          }
        }

        // Right-side Play/Pause button (48.dp touch target)
        IconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.testTag("popup_play_pause_button"),
        ) {
          if (isPlaying) {
            Icon(
              painter = painterResource(R.drawable.ic_pause),
              contentDescription = stringResource(R.string.cd_popup_pause),
              tint = iconTint,
              modifier = Modifier.size(30.dp),
            )
          } else {
            Icon(
              painter = painterResource(R.drawable.ic_media_play),
              contentDescription = stringResource(R.string.cd_popup_play),
              tint = iconTint,
              modifier = Modifier.size(32.dp),
            )
          }
        }

        // Right-side Next button (48.dp touch target)
        IconButton(
          onClick = onNext,
          modifier = Modifier.testTag("mini_player_next_button"),
        ) {
          Icon(
            painter = painterResource(R.drawable.ic_media_next),
            contentDescription = stringResource(R.string.cd_mini_player_next),
            tint = iconTint,
            modifier = Modifier.size(28.dp),
          )
        }
      }
    }
  }
}

private fun blendOpaque(base: Color, overlay: Color, ratio: Float): Color {
  val inv = 1f - ratio
  return Color(
    red = (base.red * inv + overlay.red * ratio).coerceIn(0f, 1f),
    green = (base.green * inv + overlay.green * ratio).coerceIn(0f, 1f),
    blue = (base.blue * inv + overlay.blue * ratio).coerceIn(0f, 1f),
    alpha = 1f,
  )
}

internal fun tintForTheme(raw: Color, isDarkTheme: Boolean): Color {
  val hsv = FloatArray(3)
  AndroidColor.colorToHSV(
    AndroidColor.rgb(
      (raw.red * 255f).roundToInt().coerceIn(0, 255),
      (raw.green * 255f).roundToInt().coerceIn(0, 255),
      (raw.blue * 255f).roundToInt().coerceIn(0, 255),
    ),
    hsv,
  )
  return if (isDarkTheme) {
    // Rich dark glass tone preserving hue while keeping white text razor sharp
    hsv[1] = hsv[1].coerceAtMost(0.75f).coerceAtLeast(if (hsv[1] > 0.08f) 0.35f else 0f)
    hsv[2] = hsv[2].coerceIn(0.18f, 0.42f)
    Color(AndroidColor.HSVToColor(hsv))
  } else {
    // Luminous pastel-tinted frosted tone keeping dark text readable and colorful
    hsv[1] = hsv[1].coerceAtMost(0.45f).coerceAtLeast(if (hsv[1] > 0.08f) 0.18f else 0f)
    hsv[2] = hsv[2].coerceIn(0.84f, 0.96f)
    Color(AndroidColor.HSVToColor(hsv))
  }
}

/**
 * Ultra-fast solid color extraction for SonTube Lite mini player.
 * Downsamples to 12x8 (96 px), favors vibrant interior pixels, and falls back to average.
 * Never mutates or recycles the source bitmap.
 */
internal fun extractThumbnailColor(source: Bitmap): Color {
  val w = 12
  val h = 8
  val small = source.scale(w, h, filter = true)
  val hsv = FloatArray(3)
  var weightedR = 0f
  var weightedG = 0f
  var weightedB = 0f
  var totalWeight = 0f
  var avgR = 0L
  var avgG = 0L
  var avgB = 0L
  var avgCount = 0L

  try {
    for (y in 1 until h - 1) {
      for (x in 1 until w - 1) {
        val px = small[x, y]
        val r = AndroidColor.red(px)
        val g = AndroidColor.green(px)
        val b = AndroidColor.blue(px)
        avgR += r; avgG += g; avgB += b; avgCount++
        AndroidColor.RGBToHSV(r, g, b, hsv)
        val sat = hsv[1]
        val bri = hsv[2]
        if (sat >= 0.18f && bri in 0.15f..0.95f) {
          val weight = sat * sat + 0.15f
          weightedR += r * weight
          weightedG += g * weight
          weightedB += b * weight
          totalWeight += weight
        }
      }
    }
  } finally {
    if (small !== source && !small.isRecycled) small.recycle()
  }

  return when {
    totalWeight > 0f ->
      Color(
        red = (weightedR / totalWeight).roundToInt().coerceIn(0, 255),
        green = (weightedG / totalWeight).roundToInt().coerceIn(0, 255),
        blue = (weightedB / totalWeight).roundToInt().coerceIn(0, 255),
      )
    avgCount > 0L ->
      Color(
        red = (avgR / avgCount).toInt(),
        green = (avgG / avgCount).toInt(),
        blue = (avgB / avgCount).toInt(),
      )
    else -> Color(0xFF1F2430)
  }
}

/**
 * Downsamples the thumbnail to a tiny 48x30 image, extracts dominant left/right average hues
 * for the horizontal gradient, and applies a fast 2-pass box blur (API 28+ compatible).
 */
internal fun buildMiniPlayerBackdrop(source: Bitmap): MiniPlayerBackdrop {
  val w = 48
  val h = 30
  val small = source.scale(w, h, filter = true)
  val blurred =
    if (small !== source && small.isMutable && small.config == Bitmap.Config.ARGB_8888) {
      small
    } else {
      small.copy(Bitmap.Config.ARGB_8888, true).also {
        if (small !== source) small.recycle()
      }
    }

  var leftR = 0L
  var leftG = 0L
  var leftB = 0L
  var leftCount = 0L
  var rightR = 0L
  var rightG = 0L
  var rightB = 0L
  var rightCount = 0L

  val halfW = w / 2
  for (y in 2 until h - 2) {
    for (x in 0 until w) {
      val px = blurred[x, y]
      val r = AndroidColor.red(px)
      val g = AndroidColor.green(px)
      val b = AndroidColor.blue(px)
      if (x < halfW) {
        leftR += r; leftG += g; leftB += b; leftCount++
      } else {
        rightR += r; rightG += g; rightB += b; rightCount++
      }
    }
  }

  val startColor =
    if (leftCount > 0) {
      Color(
        red = (leftR / leftCount).toInt(),
        green = (leftG / leftCount).toInt(),
        blue = (leftB / leftCount).toInt(),
      )
    } else {
      Color(0xFF1F2430)
    }
  val endColor =
    if (rightCount > 0) {
      Color(
        red = (rightR / rightCount).toInt(),
        green = (rightG / rightCount).toInt(),
        blue = (rightB / rightCount).toInt(),
      )
    } else {
      startColor
    }

  // Fast 2-pass separable box blur (radius = 3) for buttery frosted look on all Android versions
  boxBlurInPlace(blurred, radius = 3, passes = 2)

  return MiniPlayerBackdrop(
    blurredBitmap = blurred,
    startColor = startColor,
    endColor = endColor,
  )
}

private fun boxBlurInPlace(bitmap: Bitmap, radius: Int, passes: Int) {
  val w = bitmap.width
  val h = bitmap.height
  val pixels = IntArray(w * h)
  val temp = IntArray(w * h)
  bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

  repeat(passes) {
    // Horizontal O(w*h) sliding-window pass
    for (y in 0 until h) {
      val rowOffset = y * w
      var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
      val initEnd = radius.coerceAtMost(w - 1)
      for (x in 0..initEnd) {
        val c = pixels[rowOffset + x]
        rSum += (c shr 16) and 0xFF
        gSum += (c shr 8) and 0xFF
        bSum += c and 0xFF
        count++
      }
      for (x in 0 until w) {
        temp[rowOffset + x] =
          (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
        val addX = x + radius + 1
        if (addX < w) {
          val cAdd = pixels[rowOffset + addX]
          rSum += (cAdd shr 16) and 0xFF
          gSum += (cAdd shr 8) and 0xFF
          bSum += cAdd and 0xFF
          count++
        }
        val remX = x - radius
        if (remX >= 0) {
          val cRem = pixels[rowOffset + remX]
          rSum -= (cRem shr 16) and 0xFF
          gSum -= (cRem shr 8) and 0xFF
          bSum -= cRem and 0xFF
          count--
        }
      }
    }
    // Vertical O(w*h) sliding-window pass
    for (x in 0 until w) {
      var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
      val initEnd = radius.coerceAtMost(h - 1)
      for (y in 0..initEnd) {
        val c = temp[y * w + x]
        rSum += (c shr 16) and 0xFF
        gSum += (c shr 8) and 0xFF
        bSum += c and 0xFF
        count++
      }
      for (y in 0 until h) {
        pixels[y * w + x] =
          (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
        val addY = y + radius + 1
        if (addY < h) {
          val cAdd = temp[addY * w + x]
          rSum += (cAdd shr 16) and 0xFF
          gSum += (cAdd shr 8) and 0xFF
          bSum += cAdd and 0xFF
          count++
        }
        val remY = y - radius
        if (remY >= 0) {
          val cRem = temp[remY * w + x]
          rSum -= (cRem shr 16) and 0xFF
          gSum -= (cRem shr 8) and 0xFF
          bSum -= cRem and 0xFF
          count--
        }
      }
    }
  }
  bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
}


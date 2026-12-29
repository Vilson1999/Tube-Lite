package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight, service-free custom playing media notification controller.
 * - Left thumbnail (downsampled & rounded for low-RAM devices)
 * - Title starting right after thumbnail
 * - Previous / Play-Pause / Next buttons centered below title
 * - Auto-hides immediately when media is not playing
 */
object MediaNotificationHelper {

  const val CHANNEL_ID = "sontube_media_playback"
  const val NOTIFICATION_ID = 4201

  const val ACTION_PREV = "${BuildConfig.APPLICATION_ID}.MEDIA_PREV"
  const val ACTION_PLAY_PAUSE = "${BuildConfig.APPLICATION_ID}.MEDIA_PLAY_PAUSE"
  const val ACTION_NEXT = "${BuildConfig.APPLICATION_ID}.MEDIA_NEXT"

  private const val MAX_THUMB_BYTES = 512 * 1024
  private const val MAX_HD_THUMB_BYTES = 1536 * 1024
  private val YT_THUMB_REGEX = Regex("""^(https://i\d?\.ytimg\.com/vi/[^/]+/)(?:mqdefault|hqdefault|sddefault|default)(\.jpg(?:\?.*)?)$""")
  private val thumbLock = Any()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var thumbJob: Job? = null
  @Volatile private var isNotificationActive = false
  private const val MAX_CACHED_THUMBS = 4
  private val thumbCache =
    object : LinkedHashMap<String, Bitmap>(MAX_CACHED_THUMBS, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
        return size > MAX_CACHED_THUMBS
      }
    }

  fun ensureChannel(context: Context) {
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    if (nm.getNotificationChannel(CHANNEL_ID) != null) return
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        context.getString(R.string.notif_channel_media_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = context.getString(R.string.notif_channel_media_desc)
        setShowBadge(false)
        setSound(null, null)
        enableVibration(false)
      }
    nm.createNotificationChannel(channel)
  }

  fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  /**
   * Shows/updates notification when media is playing; automatically hides it when not playing.
   */
  fun updatePlaybackNotification(
    context: Context,
    isPlaying: Boolean,
    title: String,
    thumbUrl: String,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    useForegroundService: Boolean = false,
  ) {
    if (!isPlaying && !useForegroundService) {
      hide(context)
      return
    }
    if (!hasNotificationPermission(context) && !useForegroundService) return

    ensureChannel(context)
    val cleanTitle = title.ifBlank { context.getString(R.string.app_name) }
    isNotificationActive = isPlaying

    if (useForegroundService) {
      com.example.service.MediaPlaybackService.startOrUpdate(
        context = context,
        isPlaying = isPlaying,
        title = cleanTitle,
        thumbUrl = thumbUrl,
        positionMs = positionMs,
        durationMs = durationMs,
        keepAlive = true,
      )
      return
    }

    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    val (currentThumb, needsFetch) =
      synchronized(thumbLock) {
        val hit = if (thumbUrl.isNotBlank()) thumbCache[thumbUrl]?.takeUnless { it.isRecycled } else null
        hit to (thumbUrl.isNotBlank() && hit == null)
      }

    postNotification(context, nm, cleanTitle, true, currentThumb)

    if (needsFetch) {
      val appContext = context.applicationContext
      val useHighRes = BuildConfig.IS_W_BASE && isOnUnmeteredWifi(appContext)
      thumbJob?.cancel()
      thumbJob =
        scope.launch {
          val fetched = fetchRoundedThumbnailWithFallback(thumbUrl, useHighRes)
          if (fetched != null && isActive) {
            synchronized(thumbLock) {
              thumbCache[thumbUrl] = fetched
            }
            withContext(Dispatchers.Main) {
              if (isActive && isNotificationActive && hasNotificationPermission(appContext)) {
                val latestNm = appContext.getSystemService(NotificationManager::class.java) ?: return@withContext
                postNotification(appContext, latestNm, cleanTitle, true, fetched)
              }
            }
          }
        }
    }
  }

  fun hide(context: Context) {
    isNotificationActive = false
    thumbJob?.cancel()
    com.example.service.MediaPlaybackService.stop(context)
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    nm.cancel(NOTIFICATION_ID)
  }

  fun releaseThumbnailCache() {
    isNotificationActive = false
    thumbJob?.cancel()
    synchronized(thumbLock) {
      thumbCache.clear()
    }
  }

  fun evictIdleThumbnails() {
    synchronized(thumbLock) {
      while (thumbCache.size > 1) {
        val oldestKey = thumbCache.entries.firstOrNull()?.key ?: break
        thumbCache.remove(oldestKey)
      }
    }
  }

  suspend fun loadThumbnailBitmap(rawUrl: String, context: Context? = null): Bitmap? {
    if (!rawUrl.startsWith("https://")) return null
    val useHighRes = BuildConfig.IS_W_BASE && context != null && isOnUnmeteredWifi(context)
    synchronized(thumbLock) {
      thumbCache[rawUrl]?.takeUnless { it.isRecycled }?.let { return it }
    }
    return withContext(Dispatchers.IO) {
      val fetched = fetchRoundedThumbnailWithFallback(rawUrl, useHighRes)
      if (fetched != null) {
        synchronized(thumbLock) {
          thumbCache[rawUrl] = fetched
        }
      }
      fetched
    }
  }

  internal fun isOnUnmeteredWifi(context: Context): Boolean {
    return runCatching {
      val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
      val network = cm.activeNetwork ?: return false
      val caps = cm.getNetworkCapabilities(network) ?: return false
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)
  }

  internal fun buildThumbCandidates(rawUrl: String, highRes: Boolean): List<String> {
    if (!highRes) return listOf(rawUrl)
    val match = YT_THUMB_REGEX.matchEntire(rawUrl) ?: return listOf(rawUrl)
    val prefix = match.groupValues[1]
    val suffix = match.groupValues[2]
    return listOf("${prefix}maxresdefault$suffix", "${prefix}hqdefault$suffix", rawUrl).distinct()
  }

  private fun fetchRoundedThumbnailWithFallback(rawUrl: String, highRes: Boolean): Bitmap? {
    for (candidate in buildThumbCandidates(rawUrl, highRes)) {
      val bmp = fetchRoundedThumbnail(candidate, highRes)
      if (bmp != null) return bmp
    }
    return null
  }

  private fun postNotification(
    context: Context,
    nm: NotificationManager,
    title: String,
    isPlaying: Boolean,
    thumbnail: Bitmap?,
  ) {
    val contentIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val contentPendingIntent =
      PendingIntent.getActivity(
        context,
        10,
        contentIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val views =
      RemoteViews(context.packageName, R.layout.notification_media_player).apply {
        setTextViewText(R.id.notif_title, title)
        if (thumbnail != null) {
          setImageViewBitmap(R.id.notif_thumbnail, thumbnail)
        } else {
          setImageViewResource(R.id.notif_thumbnail, R.drawable.ic_media_note)
        }
        setImageViewResource(
          R.id.notif_btn_play_pause,
          if (isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
        )
        setOnClickPendingIntent(R.id.notif_btn_prev, buildActionPendingIntent(context, ACTION_PREV, 1))
        setOnClickPendingIntent(
          R.id.notif_btn_play_pause,
          buildActionPendingIntent(context, ACTION_PLAY_PAUSE, 2),
        )
        setOnClickPendingIntent(R.id.notif_btn_next, buildActionPendingIntent(context, ACTION_NEXT, 3))
      }

    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_media_note)
        .setContentIntent(contentPendingIntent)
        .setCustomContentView(views)
        .setCustomBigContentView(views)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(false)
        .setAutoCancel(false)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    runCatching { nm.notify(NOTIFICATION_ID, notification) }
  }

  private fun buildActionPendingIntent(
    context: Context,
    action: String,
    requestCode: Int,
  ): PendingIntent {
    val intent = Intent(action).apply { setPackage(context.packageName) }
    return PendingIntent.getBroadcast(
      context,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun fetchRoundedThumbnail(rawUrl: String, highRes: Boolean = false): Bitmap? {
    if (!rawUrl.startsWith("https://")) return null
    val maxBytes = if (highRes) MAX_HD_THUMB_BYTES else MAX_THUMB_BYTES
    val maxSampleW = if (highRes) 720 else 360
    val maxSampleH = if (highRes) 480 else 240
    val outW = if (highRes) 512 else 256
    val outH = if (highRes) 320 else 160
    val radius = if (highRes) 30f else 18f
    var conn: HttpURLConnection? = null
    return try {
      conn =
        (URL(rawUrl).openConnection() as HttpURLConnection).apply {
          connectTimeout = 4000
          readTimeout = 4000
          instanceFollowRedirects = true
          useCaches = true
          setRequestProperty("Accept", "image/webp,image/jpeg,*/*;q=0.8")
        }
      if (conn.responseCode !in 200..299) return null
      val initialCap = conn.contentLength.takeIf { it > 0 }?.coerceIn(1024, maxBytes) ?: (32 * 1024)
      val bytes =
        conn.inputStream.use { input ->
          val out = java.io.ByteArrayOutputStream(initialCap)
          val buf = ByteArray(8192)
          var total = 0
          while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
          }
          out.toByteArray()
        }
      if (bytes.isEmpty()) return null

      // Downsample cleanly for RAM efficiency
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      var sample = 1
      while (bounds.outWidth / sample > maxSampleW || bounds.outHeight / sample > maxSampleH) {
        sample *= 2
      }
      val opts =
        BitmapFactory.Options().apply {
          inSampleSize = sample
          inPreferredConfig = if (highRes) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
      val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
      if (decoded.width <= 0 || decoded.height <= 0) return null
      cropCenterRoundedRect(decoded, targetWidth = outW, targetHeight = outH, radiusPx = radius)
    } catch (_: Exception) {
      null
    } finally {
      conn?.disconnect()
    }
  }

  private fun cropCenterRoundedRect(
    src: Bitmap,
    targetWidth: Int,
    targetHeight: Int,
    radiusPx: Float,
  ): Bitmap {
    val output = createBitmap(targetWidth, targetHeight)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val dstRectF = RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat())
    canvas.drawRoundRect(dstRectF, radiusPx, radiusPx, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)

    val targetRatio = targetWidth.toFloat() / targetHeight.toFloat()
    val srcRatio = src.width.toFloat() / src.height.toFloat()
    val srcRect =
      if (srcRatio > targetRatio) {
        val cropWidth = (src.height * targetRatio).toInt().coerceAtLeast(1)
        val left = ((src.width - cropWidth) / 2).coerceAtLeast(0)
        Rect(left, 0, left + cropWidth, src.height)
      } else {
        val cropHeight = (src.width / targetRatio).toInt().coerceAtLeast(1)
        val top = ((src.height - cropHeight) / 2).coerceAtLeast(0)
        Rect(0, top, src.width, top + cropHeight)
      }
    canvas.drawBitmap(src, srcRect, Rect(0, 0, targetWidth, targetHeight), paint)
    if (src != output) src.recycle()
    return output
  }
}

package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.util.MediaNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-process command bus connecting [MediaPlaybackService] (lock-screen/Bluetooth/notification
 * controls and call pause/resume events) directly to the active WebView without leaking Activity references.
 */
object MediaPlaybackBus {
  @Volatile private var listener: ((String) -> Unit)? = null
  @Volatile private var focusStateListener: ((Boolean) -> Unit)? = null

  fun setListener(callback: ((String) -> Unit)?) {
    listener = callback
  }

  fun setFocusStateListener(callback: ((Boolean) -> Unit)?) {
    focusStateListener = callback
  }

  fun dispatch(action: String) {
    val target = listener
    if (target != null) {
      target.invoke(action)
    } else {
      BackgroundAudioHolder.dispatchMediaAction(action)
    }
  }

  fun notifyFocusPaused(pausedForCall: Boolean) {
    focusStateListener?.invoke(pausedForCall)
  }
}

/**
 * Durable foreground service (`foregroundServiceType="mediaPlayback"`) backing background audio
 * playback with a native Android [MediaSession], lock-screen / Bluetooth / headset controls,
 * partial WakeLock for screen-off playback, and automatic pause/resume during phone & VoIP calls.
 *
 * Intentionally does NOT call `AudioManager.requestAudioFocus()`: Chromium's internal WebView
 * AudioFocusDelegate already acquires `AUDIOFOCUS_GAIN` for HTML5 `<video>` playback in the same
 * process. Calling `requestAudioFocus()` here steals focus from Chromium and immediately pauses
 * regular videos (while Shorts stay unaffected because they do not run this service).
 * Call pause/resume is handled via permission-free `AudioManager.mode` monitoring instead.
 */
class MediaPlaybackService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var mediaSession: MediaSession? = null
  private var thumbJob: Job? = null
  private var callMonitorJob: Job? = null
  private var callResumeJob: Job? = null
  private var wakeLock: PowerManager.WakeLock? = null
  private var audioManager: AudioManager? = null
  private var modeChangedListener: Any? = null
  @Volatile private var pausedByAudioFocusLoss: Boolean = false

  private var currentTitle: String = ""
  private var currentThumbUrl: String = ""
  private var currentThumbBitmap: Bitmap? = null
  private var currentIsPlaying: Boolean = false
  private var currentPositionMs: Long = 0L
  private var currentDurationMs: Long = 0L

  private fun isCallMode(mode: Int): Boolean {
    return mode == AudioManager.MODE_IN_CALL ||
      mode == AudioManager.MODE_RINGTONE ||
      mode == AudioManager.MODE_IN_COMMUNICATION
  }

  private fun isCallAudioMode(): Boolean {
    return isCallMode(audioManager?.mode ?: AudioManager.MODE_NORMAL)
  }

  private fun handleAudioModeChanged(mode: Int) {
    if (isCallMode(mode)) {
      callResumeJob?.cancel()
      callResumeJob = null
      if (currentIsPlaying) {
        pausedByAudioFocusLoss = true
        currentIsPlaying = false
        releaseWakeLock()
        MediaPlaybackBus.notifyFocusPaused(true)
        MediaPlaybackBus.dispatch("pause_focus")
        updateSessionMetadataAndState()
        val nm = getSystemService(android.app.NotificationManager::class.java)
        runCatching { nm?.notify(MediaNotificationHelper.NOTIFICATION_ID, buildMediaNotification()) }
      }
      if (pausedByAudioFocusLoss && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        startCallMonitorIfNeeded()
      }
    } else if (pausedByAudioFocusLoss) {
      scheduleResumeAfterCallEnd()
    }
  }

  private fun scheduleResumeAfterCallEnd() {
    if (callResumeJob?.isActive == true) return
    callResumeJob =
      serviceScope.launch {
        delay(450L)
        if (pausedByAudioFocusLoss && !isCallAudioMode()) {
          resumeAfterCallEnd()
        }
      }
  }

  private fun resumeAfterCallEnd() {
    callResumeJob = null
    pausedByAudioFocusLoss = false
    MediaPlaybackBus.notifyFocusPaused(false)
    acquireWakeLock()
    currentIsPlaying = true
    MediaPlaybackBus.dispatch("resume_focus")
    updateSessionMetadataAndState()
    runCatching {
      ServiceCompat.startForeground(
        this,
        MediaNotificationHelper.NOTIFICATION_ID,
        buildMediaNotification(),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
          0
        },
      )
    }
    startCallMonitorIfNeeded()
  }

  private fun startCallMonitorIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
    if (callMonitorJob?.isActive == true) return
    callMonitorJob =
      serviceScope.launch {
        while (isActive && (currentIsPlaying || pausedByAudioFocusLoss)) {
          delay(1200L)
          handleAudioModeChanged(audioManager?.mode ?: AudioManager.MODE_NORMAL)
        }
      }
  }

  private fun stopCallMonitor() {
    callMonitorJob?.cancel()
    callMonitorJob = null
    callResumeJob?.cancel()
    callResumeJob = null
  }

  private fun registerAudioModeListener() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val am = audioManager ?: return
    if (modeChangedListener != null) return
    val listener =
      AudioManager.OnModeChangedListener { mode ->
        handleAudioModeChanged(mode)
      }
    modeChangedListener = listener
    runCatching {
      am.addOnModeChangedListener(ContextCompat.getMainExecutor(this), listener)
    }
  }

  private fun unregisterAudioModeListener() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val am = audioManager ?: return
    val listener = modeChangedListener as? AudioManager.OnModeChangedListener ?: return
    runCatching { am.removeOnModeChangedListener(listener) }
    modeChangedListener = null
  }

  private fun acquireWakeLock() {
    val pm = getSystemService(PowerManager::class.java) ?: return
    if (wakeLock == null) {
      wakeLock =
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SonTube:MediaPlayback").apply {
          setReferenceCounted(false)
        }
    }
    runCatching {
      if (wakeLock?.isHeld == false) {
        wakeLock?.acquire(2 * 60 * 60 * 1000L)
      }
    }
  }

  private fun releaseWakeLock() {
    runCatching {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    }
  }

  override fun onCreate() {
    super.onCreate()
    audioManager = getSystemService(AudioManager::class.java)
    registerAudioModeListener()
    MediaNotificationHelper.ensureChannel(this)
    val session =
      MediaSession(this, "SonTubeMediaSession").apply {
        setCallback(
          object : MediaSession.Callback() {
            override fun onPlay() {
              pausedByAudioFocusLoss = false
              stopCallMonitor()
              MediaPlaybackBus.notifyFocusPaused(false)
              acquireWakeLock()
              MediaPlaybackBus.dispatch("play")
            }

            override fun onPause() {
              pausedByAudioFocusLoss = false
              stopCallMonitor()
              MediaPlaybackBus.notifyFocusPaused(false)
              releaseWakeLock()
              MediaPlaybackBus.dispatch("pause")
            }

            override fun onStop() {
              pausedByAudioFocusLoss = false
              stopCallMonitor()
              MediaPlaybackBus.notifyFocusPaused(false)
              releaseWakeLock()
              BackgroundAudioHolder.release()
              MediaPlaybackBus.dispatch("pause")
            }

            override fun onSkipToNext() {
              MediaPlaybackBus.dispatch("next")
            }

            override fun onSkipToPrevious() {
              MediaPlaybackBus.dispatch("prev")
            }

            override fun onSeekTo(pos: Long) {
              val sec = (pos.coerceAtLeast(0L) / 1000f)
              MediaPlaybackBus.dispatch("seek:$sec")
            }
          },
        )
        isActive = true
      }
    mediaSession = session
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_UPDATE -> {
        val playing = intent.getBooleanExtra(EXTRA_IS_PLAYING, false)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val thumbUrl = intent.getStringExtra(EXTRA_THUMB_URL).orEmpty()
        val positionMs = intent.getLongExtra(EXTRA_POSITION_MS, 0L).coerceAtLeast(0L)
        val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L).coerceAtLeast(0L)
        val keepAlive = intent.getBooleanExtra(EXTRA_KEEP_ALIVE, playing)

        val wasPlaying = currentIsPlaying
        currentIsPlaying = playing
        currentTitle = title.ifBlank { getString(R.string.app_name) }
        currentPositionMs = positionMs
        currentDurationMs = durationMs

        if (playing) {
          if (isCallAudioMode()) {
            handleAudioModeChanged(audioManager?.mode ?: AudioManager.MODE_IN_CALL)
          } else {
            pausedByAudioFocusLoss = false
            callResumeJob?.cancel()
            callResumeJob = null
            MediaPlaybackBus.notifyFocusPaused(false)
            acquireWakeLock()
            startCallMonitorIfNeeded()
          }
        } else {
          releaseWakeLock()
          if (wasPlaying && isCallAudioMode()) {
            pausedByAudioFocusLoss = true
            MediaPlaybackBus.notifyFocusPaused(true)
            MediaPlaybackBus.dispatch("pause_focus")
            startCallMonitorIfNeeded()
          } else if (pausedByAudioFocusLoss) {
            if (!isCallAudioMode()) {
              scheduleResumeAfterCallEnd()
            } else {
              startCallMonitorIfNeeded()
            }
          }
        }

        val urlChanged = thumbUrl != currentThumbUrl
        if (urlChanged) {
          currentThumbUrl = thumbUrl
          currentThumbBitmap = null
        }

        updateSessionMetadataAndState()
        val notification = buildMediaNotification()
        if (playing || keepAlive || pausedByAudioFocusLoss) {
          runCatching {
            ServiceCompat.startForeground(
              this,
              MediaNotificationHelper.NOTIFICATION_ID,
              notification,
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
              } else {
                0
              },
            )
          }
        }

        if (urlChanged && thumbUrl.startsWith("https://")) {
          thumbJob?.cancel()
          val targetUrl = thumbUrl
          thumbJob =
            serviceScope.launch {
              val bmp = MediaNotificationHelper.loadThumbnailBitmap(targetUrl, this@MediaPlaybackService)
              if (bmp != null && isActive && currentThumbUrl == targetUrl) {
                currentThumbBitmap = bmp
                updateSessionMetadataAndState()
                withContext(Dispatchers.Main.immediate) {
                  val updated = buildMediaNotification()
                  val nm = getSystemService(android.app.NotificationManager::class.java)
                  runCatching { nm?.notify(MediaNotificationHelper.NOTIFICATION_ID, updated) }
                }
              }
            }
        }

        if (!playing && !pausedByAudioFocusLoss && !keepAlive) {
          stopForegroundCompat(removeNotification = false)
        }
      }
      ACTION_PREV -> MediaPlaybackBus.dispatch("prev")
      ACTION_PLAY_PAUSE -> {
        if (currentIsPlaying) {
          pausedByAudioFocusLoss = false
          stopCallMonitor()
          MediaPlaybackBus.notifyFocusPaused(false)
          releaseWakeLock()
        } else {
          pausedByAudioFocusLoss = false
          stopCallMonitor()
          MediaPlaybackBus.notifyFocusPaused(false)
          acquireWakeLock()
        }
        MediaPlaybackBus.dispatch("toggle")
      }
      ACTION_NEXT -> MediaPlaybackBus.dispatch("next")
      ACTION_STOP -> {
        thumbJob?.cancel()
        stopCallMonitor()
        pausedByAudioFocusLoss = false
        currentIsPlaying = false
        releaseWakeLock()
        BackgroundAudioHolder.release()
        stopForegroundCompat(removeNotification = true)
        stopSelf()
        return START_NOT_STICKY
      }
    }
    return START_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    if (currentIsPlaying || pausedByAudioFocusLoss || BackgroundAudioHolder.isHolding()) {
      // Keep media playing uninterrupted when the user swipes the app away from Recents
      return
    }
    super.onTaskRemoved(rootIntent)
  }

  private fun stopForegroundCompat(removeNotification: Boolean) {
    runCatching {
      ServiceCompat.stopForeground(
        this,
        if (removeNotification) ServiceCompat.STOP_FOREGROUND_REMOVE else ServiceCompat.STOP_FOREGROUND_DETACH,
      )
    }
  }

  private fun updateSessionMetadataAndState() {
    val session = mediaSession ?: return
    val metadataBuilder =
      MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, currentTitle)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.app_name))
    if (currentDurationMs > 0L) {
      metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, currentDurationMs)
    }
    currentThumbBitmap?.let { bmp ->
      metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp)
      metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ART, bmp)
    }
    session.setMetadata(metadataBuilder.build())

    val stateCode = if (currentIsPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
    val actions =
      PlaybackState.ACTION_PLAY or
        PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or
        PlaybackState.ACTION_SKIP_TO_NEXT or
        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
        PlaybackState.ACTION_SEEK_TO
    val state =
      PlaybackState.Builder()
        .setActions(actions)
        .setState(stateCode, currentPositionMs, if (currentIsPlaying) 1.0f else 0f)
        .build()
    session.setPlaybackState(state)
  }

  private fun buildMediaNotification(): Notification {
    val contentIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val contentPendingIntent =
      PendingIntent.getActivity(
        this,
        10,
        contentIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val prevAction =
      Notification.Action.Builder(
        Icon.createWithResource(this, R.drawable.ic_media_prev),
        getString(R.string.cd_notif_prev),
        servicePendingIntent(ACTION_PREV, 101),
      ).build()

    val toggleIcon = if (currentIsPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play
    val toggleAction =
      Notification.Action.Builder(
        Icon.createWithResource(this, toggleIcon),
        getString(R.string.cd_notif_play_pause),
        servicePendingIntent(ACTION_PLAY_PAUSE, 102),
      ).build()

    val nextAction =
      Notification.Action.Builder(
        Icon.createWithResource(this, R.drawable.ic_media_next),
        getString(R.string.cd_notif_next),
        servicePendingIntent(ACTION_NEXT, 103),
      ).build()

    val style =
      Notification.MediaStyle()
        .setShowActionsInCompactView(0, 1, 2)
        .apply { mediaSession?.sessionToken?.let { setMediaSession(it) } }

    val stopDeleteIntent =
      PendingIntent.getService(
        this,
        104,
        Intent(this, MediaPlaybackService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return Notification.Builder(this, MediaNotificationHelper.CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_media_note)
      .setContentTitle(currentTitle)
      .setContentText(getString(R.string.app_name))
      .setContentIntent(contentPendingIntent)
      .setDeleteIntent(stopDeleteIntent)
      .setOnlyAlertOnce(true)
      .setOngoing(currentIsPlaying || pausedByAudioFocusLoss)
      .setVisibility(Notification.VISIBILITY_PUBLIC)
      .setStyle(style)
      .addAction(prevAction)
      .addAction(toggleAction)
      .addAction(nextAction)
      .apply { currentThumbBitmap?.let { setLargeIcon(it) } }
      .build()
  }

  private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
    val intent = Intent(this, MediaPlaybackService::class.java).setAction(action)
    return PendingIntent.getService(
      this,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  override fun onDestroy() {
    thumbJob?.cancel()
    stopCallMonitor()
    unregisterAudioModeListener()
    releaseWakeLock()
    serviceScope.cancel()
    mediaSession?.isActive = false
    mediaSession?.release()
    mediaSession = null
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  companion object {
    const val ACTION_UPDATE = "${BuildConfig.APPLICATION_ID}.service.ACTION_UPDATE"
    const val ACTION_STOP = "${BuildConfig.APPLICATION_ID}.service.ACTION_STOP"
    const val ACTION_PREV = "${BuildConfig.APPLICATION_ID}.service.ACTION_PREV"
    const val ACTION_PLAY_PAUSE = "${BuildConfig.APPLICATION_ID}.service.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "${BuildConfig.APPLICATION_ID}.service.ACTION_NEXT"

    const val EXTRA_IS_PLAYING = "extra_is_playing"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_THUMB_URL = "extra_thumb_url"
    const val EXTRA_POSITION_MS = "extra_position_ms"
    const val EXTRA_DURATION_MS = "extra_duration_ms"
    const val EXTRA_KEEP_ALIVE = "extra_keep_alive"

    fun startOrUpdate(
      context: Context,
      isPlaying: Boolean,
      title: String,
      thumbUrl: String,
      positionMs: Long,
      durationMs: Long,
      keepAlive: Boolean = isPlaying,
    ) {
      val intent =
        Intent(context, MediaPlaybackService::class.java).apply {
          action = ACTION_UPDATE
          putExtra(EXTRA_IS_PLAYING, isPlaying)
          putExtra(EXTRA_TITLE, title)
          putExtra(EXTRA_THUMB_URL, thumbUrl)
          putExtra(EXTRA_POSITION_MS, positionMs)
          putExtra(EXTRA_DURATION_MS, durationMs)
          putExtra(EXTRA_KEEP_ALIVE, keepAlive)
        }
      runCatching {
        context.startForegroundService(intent)
      }
    }

    fun stop(context: Context) {
      runCatching {
        context.stopService(Intent(context, MediaPlaybackService::class.java))
      }
    }
  }
}

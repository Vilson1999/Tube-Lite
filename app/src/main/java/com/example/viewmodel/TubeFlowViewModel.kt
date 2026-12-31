package com.example.viewmodel

import android.app.Application
import android.content.res.Configuration
import android.webkit.CookieManager
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.toColorInt
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.data.AppSettings
import com.example.data.BookmarkItem
import com.example.data.SettingsRepository
import com.example.data.ThemeMode
import com.example.data.VideoQualityPref
import com.example.data.WatchHistoryItem
import com.example.util.CacheCleaner
import com.example.webview.YouTubeUrlGuard
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface WebCommand {
  data class LoadUrl(val url: String) : WebCommand
  data object Reload : WebCommand
  data object GoBack : WebCommand
  data object GoHome : WebCommand
  data object ClearCache : WebCommand
  data object ClearCookies : WebCommand
  data object RefreshInjection : WebCommand
  data class RetryPlayback(val resumeSec: Float) : WebCommand
}

data class TubeFlowUiState(
  val isLoaded: Boolean = false,
  val settings: AppSettings = AppSettings(),
  val pageColor: Color = Color(0xFF0F0F0F),
  val pageIsDark: Boolean = true,
  val hasWebThemeReported: Boolean = false,
  val sessionAdsBlocked: Long = 0L,
  val isVideoPlaying: Boolean = false,
  val isPausedForFocusLoss: Boolean = false,
  val videoWidth: Int = 16,
  val videoHeight: Int = 9,
  val mediaVideoId: String = "",
  val mediaTitle: String = "",
  val mediaThumbUrl: String = "",
  val mediaPositionSec: Float = 0f,
  val mediaDurationSec: Float = 0f,
  val isPopupMode: Boolean = false,
  val lastBrowseUrl: String = AppSettings.DEFAULT_YOUTUBE_URL,
  val isCustomFullscreen: Boolean = false,
  val isLoading: Boolean = true,
  val hasFirstPaint: Boolean = false,
  val loadProgress: Int = 0,
  val hasError: Boolean = false,
  val playbackErrorCode: Int? = null,
  val canGoBack: Boolean = false,
  val currentUrl: String = AppSettings.DEFAULT_YOUTUBE_URL,
  val pendingExternalUrl: String? = null,
  val bookmarks: List<BookmarkItem> = emptyList(),
  val watchHistory: List<WatchHistoryItem> = emptyList(),
  val showBookmarksSheet: Boolean = false,
  val showSettingsSheet: Boolean = false,
  val isSignedInToYouTube: Boolean = false,
  val noticeMessageResId: Int? = null,
)

class TubeFlowViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = SettingsRepository(application.applicationContext)
  // Dedicated non-blocking IO scope so saving on pause/stop/destroy never stalls video playback or main thread
  private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _uiState = MutableStateFlow(TubeFlowUiState())
  val uiState: StateFlow<TubeFlowUiState> = _uiState.asStateFlow()

  private val _webCommands = MutableSharedFlow<WebCommand>(extraBufferCapacity = 16)
  val webCommands: SharedFlow<WebCommand> = _webCommands.asSharedFlow()

  private var pendingBlockedDelta = 0L
  private var flushAdsJob: Job? = null
  private val watchProgressMap = LinkedHashMap<String, Float>()
  private var flushProgressJob: Job? = null
  private var flushHistoryJob: Job? = null
  @Volatile private var lastPeriodicCacheCapMs: Long = 0L

  init {
    val sysDark = isSystemNightMode(application)
    _uiState.update {
      it.copy(
        pageIsDark = sysDark,
        pageColor = if (sysDark) Color(0xFF0F0F0F) else Color(0xFFFFFFFF),
      )
    }

    viewModelScope.launch {
      val snapshot = withContext(Dispatchers.IO) { repository.loadStartupSnapshot() }
      val initial = snapshot.settings
      synchronized(watchProgressMap) {
        watchProgressMap.clear()
        watchProgressMap.putAll(snapshot.watchProgress)
      }
      val initialDark =
        when (initial.themeMode) {
          ThemeMode.DARK -> true
          ThemeMode.LIGHT -> false
          ThemeMode.AUTO -> sysDark
        }
      val homeUrl = YouTubeUrlGuard.normalizeToYouTubeTarget(null)
      _uiState.update { current ->
        val pendingUrl =
          current.pendingExternalUrl?.let {
            YouTubeUrlGuard.normalizeToYouTubeTarget(it)
          }
        val startupUrl = pendingUrl ?: homeUrl
        current.copy(
          isLoaded = true,
          settings = initial,
          currentUrl = startupUrl,
          pendingExternalUrl = pendingUrl,
          pageColor = if (initialDark) Color(0xFF0F0F0F) else Color(0xFFFFFFFF),
          pageIsDark = initialDark,
          lastBrowseUrl = homeUrl,
          bookmarks = snapshot.bookmarks,
          watchHistory = if (BuildConfig.IS_W_BASE) snapshot.watchHistory else emptyList(),
        )
      }
      // Check session cookies asynchronously so CookieManager init never blocks initial WebView load
      refreshYouTubeAuthState()
    }
  }

  private fun hasYouTubeSessionCookie(): Boolean {
    val cookies =
      runCatching { CookieManager.getInstance().getCookie("https://www.youtube.com") }.getOrNull()
        ?: return false
    return cookies.contains("SAPISID=") ||
      cookies.contains("__Secure-3PAPISID=") ||
      cookies.contains("SID=")
  }

  private var authRefreshJob: Job? = null

  fun refreshYouTubeAuthState() {
    if (authRefreshJob?.isActive == true) return
    authRefreshJob =
      viewModelScope.launch {
        val signedIn = withContext(Dispatchers.IO) { hasYouTubeSessionCookie() }
        if (_uiState.value.isSignedInToYouTube != signedIn) {
          _uiState.update { it.copy(isSignedInToYouTube = signedIn) }
        }
      }
  }

  fun onDeviceAccountChosen(email: String) {
    val cleanEmail = email.trim()
    if (cleanEmail.isEmpty()) return
    persistSettings { it.copy(savedAccountEmail = cleanEmail) }
    showNotice(R.string.account_selected_notice)
    requestYouTubeSignIn(cleanEmail)
  }

  fun requestYouTubeSignIn(emailOverride: String? = null) {
    val state = _uiState.value
    val targetEmail = (emailOverride ?: state.settings.savedAccountEmail).trim().ifEmpty { null }
    val signInUrl = YouTubeUrlGuard.buildYouTubeSignInUrl(targetEmail)
    _uiState.update { it.copy(hasError = false, showSettingsSheet = false) }
    _webCommands.tryEmit(WebCommand.LoadUrl(signInUrl))
  }

  fun requestSignOutYouTube() {
    persistSettings { it.copy(savedAccountEmail = "") }
    _uiState.update { it.copy(isSignedInToYouTube = false, showSettingsSheet = false) }
    _webCommands.tryEmit(WebCommand.ClearCookies)
    showNotice(R.string.account_signed_out_notice)
  }

  private fun isSystemNightMode(app: Application): Boolean {
    val uiMode = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return uiMode == Configuration.UI_MODE_NIGHT_YES
  }

  fun onExternalIntentUrl(rawUrl: String?) {
    val state = _uiState.value
    val resolved = YouTubeUrlGuard.extractYouTubeUrlFromText(rawUrl)

    if (resolved != null) {
      _uiState.update {
        it.copy(
          currentUrl = resolved,
          pendingExternalUrl = resolved,
          hasError = false,
          playbackErrorCode = null,
          isPopupMode = false,
          isCustomFullscreen = false,
          showSettingsSheet = false,
          showBookmarksSheet = false,
        )
      }
      if (state.isLoaded) {
        _webCommands.tryEmit(WebCommand.LoadUrl(resolved))
      }
      persistSettings { it.copy(lastUrl = resolved) }
    }
  }

  fun consumePendingExternalUrl(handledUrl: String) {
    _uiState.update { current ->
      if (current.pendingExternalUrl == handledUrl) {
        current.copy(pendingExternalUrl = null)
      } else {
        current
      }
    }
  }

  fun openBookmarks() {
    _uiState.update { it.copy(showBookmarksSheet = true, showSettingsSheet = false) }
  }

  fun closeBookmarks() {
    _uiState.update { it.copy(showBookmarksSheet = false) }
  }

  fun openSettings() {
    _uiState.update { it.copy(showSettingsSheet = true, showBookmarksSheet = false) }
  }

  fun closeSettings() {
    _uiState.update { it.copy(showSettingsSheet = false) }
  }

  fun toggleBookmark(videoId: String, title: String, url: String, thumbUrl: String) {
    val cleanId = videoId.trim()
    if (cleanId.isBlank() || !YouTubeUrlGuard.isYouTubeUrl(url)) return
    val currentList = _uiState.value.bookmarks
    val exists = currentList.any { it.videoId == cleanId }
    val updated =
      if (exists) {
        currentList.filterNot { it.videoId == cleanId }
      } else {
        val safeThumb = thumbUrl.takeIf { it.startsWith("https://") }.orEmpty()
        val entry =
          BookmarkItem(
            videoId = cleanId,
            title = title.trim().ifBlank { "YouTube Video" }.take(180),
            url = url.trim().take(400),
            thumbUrl = safeThumb.take(260),
            addedAtMs = System.currentTimeMillis(),
          )
        (listOf(entry) + currentList).take(SettingsRepository.MAX_BOOKMARKS)
      }
    _uiState.update { it.copy(bookmarks = updated) }
    persistScope.launch { runCatching { repository.saveBookmarks(updated) } }
    showNotice(if (exists) R.string.bookmark_removed_notice else R.string.bookmark_saved_notice)
  }

  fun removeBookmark(videoId: String) {
    val updated = _uiState.value.bookmarks.filterNot { it.videoId == videoId }
    if (updated.size == _uiState.value.bookmarks.size) return
    _uiState.update { it.copy(bookmarks = updated) }
    persistScope.launch { runCatching { repository.saveBookmarks(updated) } }
    showNotice(R.string.bookmark_removed_notice)
  }

  fun clearBookmarks() {
    if (_uiState.value.bookmarks.isEmpty()) return
    _uiState.update { it.copy(bookmarks = emptyList()) }
    persistScope.launch { runCatching { repository.saveBookmarks(emptyList()) } }
    showNotice(R.string.bookmarks_cleared_notice)
  }

  fun playBookmark(item: BookmarkItem) {
    if (!YouTubeUrlGuard.isYouTubeUrl(item.url)) return
    _uiState.update { it.copy(showBookmarksSheet = false, hasError = false, currentUrl = item.url) }
    _webCommands.tryEmit(WebCommand.LoadUrl(item.url))
  }

  fun playHistoryItem(item: WatchHistoryItem) {
    if (!YouTubeUrlGuard.isYouTubeUrl(item.url)) return
    val targetUrl = buildResumeUrl(item.url, item.positionSec, item.durationSec)
    _uiState.update { it.copy(showBookmarksSheet = false, hasError = false, currentUrl = targetUrl) }
    _webCommands.tryEmit(WebCommand.LoadUrl(targetUrl))
  }

  fun removeHistoryItem(videoId: String) {
    val updated = _uiState.value.watchHistory.filterNot { it.videoId == videoId }
    if (updated.size == _uiState.value.watchHistory.size) return
    _uiState.update { it.copy(watchHistory = updated) }
    persistScope.launch { runCatching { repository.saveWatchHistory(updated) } }
  }

  fun clearWatchHistory() {
    if (_uiState.value.watchHistory.isEmpty()) return
    _uiState.update { it.copy(watchHistory = emptyList()) }
    persistScope.launch { runCatching { repository.saveWatchHistory(emptyList()) } }
    showNotice(R.string.history_cleared_notice)
  }

  internal fun buildResumeUrl(rawUrl: String, positionSec: Float, durationSec: Float): String =
    LibraryHelpers.buildResumeUrl(rawUrl, positionSec, durationSec)

  fun onSystemThemeChanged(systemDark: Boolean) {
    if (_uiState.value.settings.themeMode != ThemeMode.AUTO) return
    val current = _uiState.value
    val nextColor = if (systemDark) Color(0xFF0F0F0F) else Color(0xFFFFFFFF)
    if (current.pageIsDark == systemDark && current.pageColor == nextColor) return
    _uiState.update {
      it.copy(
        pageIsDark = systemDark,
        pageColor = nextColor,
      )
    }
  }

  fun setThemeMode(mode: ThemeMode) {
    val sysDark = isSystemNightMode(getApplication())
    val targetDark =
      when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.AUTO -> sysDark
      }
    persistSettings { it.copy(themeMode = mode) }
    _uiState.update {
      it.copy(
        pageColor = if (targetDark) Color(0xFF0F0F0F) else Color(0xFFFFFFFF),
        pageIsDark = targetDark,
      )
    }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun cycleThemeMode() {
    val next =
      when (_uiState.value.settings.themeMode) {
        ThemeMode.AUTO -> ThemeMode.DARK
        ThemeMode.DARK -> ThemeMode.LIGHT
        ThemeMode.LIGHT -> ThemeMode.AUTO
      }
    setThemeMode(next)
  }

  fun setSyncSystemBars(enabled: Boolean) {
    persistSettings { it.copy(syncSystemBars = enabled) }
  }

  fun setLayoutMode(mode: com.example.data.LayoutMode) {
    persistSettings { it.copy(layoutMode = mode) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setAdBlockEnabled(enabled: Boolean) {
    persistSettings { it.copy(adBlockEnabled = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setSkipVideoAds(enabled: Boolean) {
    persistSettings { it.copy(skipVideoAds = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setHideCosmeticAds(enabled: Boolean) {
    persistSettings { it.copy(hideCosmeticAds = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setBlockShortsAds(enabled: Boolean) {
    persistSettings { it.copy(blockShortsAds = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun resetAdStats() {
    flushAdsJob?.cancel()
    synchronized(this) { pendingBlockedDelta = 0L }
    _uiState.update { it.copy(sessionAdsBlocked = 0L) }
    persistSettings { it.copy(totalAdsBlocked = 0L) }
    showNotice(R.string.ad_stats_reset_notice)
  }

  fun setAudioMode(enabled: Boolean) {
    persistSettings { it.copy(audioMode = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setAudioModeFromWeb(enabled: Boolean) {
    if (_uiState.value.settings.audioMode == enabled) return
    persistSettings { it.copy(audioMode = enabled) }
  }

  fun setBackgroundPlayback(enabled: Boolean) {
    // Background playback is always ON for regular videos (Shorts remain excluded)
    persistSettings { it.copy(backgroundPlayback = true) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setBPlayFromWeb(enabled: Boolean) {
    persistSettings { it.copy(backgroundPlayback = true) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setAutoPlayNext(enabled: Boolean) {
    persistSettings { it.copy(autoPlayNext = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun setCloseWhenIdleInBackground(enabled: Boolean) {
    persistSettings { it.copy(closeWhenIdleInBackground = enabled) }
  }

  fun setSaveOnExit(enabled: Boolean) {
    persistSettings { it.copy(saveOnExit = enabled) }
  }

  fun setAutoCleanCache(enabled: Boolean) {
    persistSettings { it.copy(autoCleanCache = enabled) }
  }

  fun setStrictYouTubeLock(enabled: Boolean) {
    persistSettings { it.copy(strictYouTubeLock = enabled) }
  }

  fun setDataSaverMode(enabled: Boolean) {
    persistSettings { it.copy(dataSaverMode = enabled) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
    showNotice(if (enabled) R.string.data_saver_on_notice else R.string.data_saver_off_notice)
  }

  fun setDataSaverFromWeb(enabled: Boolean) {
    if (_uiState.value.settings.dataSaverMode == enabled) return
    persistSettings { it.copy(dataSaverMode = enabled) }
    showNotice(if (enabled) R.string.data_saver_on_notice else R.string.data_saver_off_notice)
  }

  fun setDefaultVideoQuality(pref: VideoQualityPref) {
    if (!BuildConfig.IS_W_BASE) return
    persistSettings { it.copy(defaultVideoQuality = pref) }
    _webCommands.tryEmit(WebCommand.RefreshInjection)
  }

  fun requestHome() {
    _uiState.update { it.copy(hasError = false) }
    _webCommands.tryEmit(WebCommand.GoHome)
  }

  fun requestReload() {
    _uiState.update { it.copy(hasError = false) }
    _webCommands.tryEmit(WebCommand.Reload)
  }

  fun requestBack() {
    _webCommands.tryEmit(WebCommand.GoBack)
  }

  fun requestClearCache() {
    _webCommands.tryEmit(WebCommand.ClearCache)
  }

  fun requestClearCookies() {
    _webCommands.tryEmit(WebCommand.ClearCookies)
  }

  fun onWebThemeDetected(hexColor: String, isDark: Boolean) {
    val parsed = runCatching { Color(hexColor.toColorInt()) }.getOrNull() ?: return
    _uiState.update {
      it.copy(
        pageColor = parsed,
        pageIsDark = isDark,
        hasWebThemeReported = true,
      )
    }
  }

  fun onAdBlocked(count: Int) {
    if (count <= 0) return
    val delta = count.toLong()
    _uiState.update { state ->
      state.copy(
        sessionAdsBlocked = state.sessionAdsBlocked + delta,
        settings = state.settings.copy(totalAdsBlocked = state.settings.totalAdsBlocked + delta),
      )
    }
    // Debounce disk writes to avoid IO contention during video playback startup
    synchronized(this) {
      pendingBlockedDelta += delta
    }
    if (flushAdsJob?.isActive != true) {
      flushAdsJob =
        persistScope.launch {
          delay(3000L)
          val toWrite =
            synchronized(this@TubeFlowViewModel) {
              val d = pendingBlockedDelta
              pendingBlockedDelta = 0L
              d
            }
          if (toWrite > 0L) {
            repository.incrementBlockedAds(toWrite)
          }
        }
    }
  }

  fun onPlaybackChanged(isPlaying: Boolean, width: Int, height: Int) {
    _uiState.update {
      it.copy(
        isVideoPlaying = isPlaying,
        isPausedForFocusLoss = if (isPlaying) false else it.isPausedForFocusLoss,
        playbackErrorCode = if (isPlaying) null else it.playbackErrorCode,
        videoWidth = width.coerceAtLeast(1),
        videoHeight = height.coerceAtLeast(1),
      )
    }
  }

  fun onPlaybackError(code: Int) {
    _uiState.update { state ->
      if (!isMediaPageUrl(state.currentUrl)) state
      else state.copy(playbackErrorCode = code.coerceAtLeast(0), isVideoPlaying = false)
    }
  }

  fun dismissPlaybackError() {
    _uiState.update { it.copy(playbackErrorCode = null) }
  }

  fun retryPlayback() {
    val state = _uiState.value
    val savedSec =
      if (state.mediaVideoId.isNotBlank()) {
        getSavedProgressFor(state.mediaVideoId).coerceAtLeast(state.mediaPositionSec)
      } else {
        state.mediaPositionSec
      }
    _uiState.update { it.copy(playbackErrorCode = null, hasError = false) }
    _webCommands.tryEmit(WebCommand.RetryPlayback(savedSec))
  }

  fun onFocusPausedChanged(pausedForCall: Boolean) {
    _uiState.update { it.copy(isPausedForFocusLoss = pausedForCall) }
  }

  fun onMediaInfoChanged(videoId: String, title: String, thumbUrl: String) {
    val cleanTitle =
      title.trim().takeUnless {
        it.isBlank() || it.equals("YouTube", ignoreCase = true) || it.equals("YouTube Music", ignoreCase = true)
      }.orEmpty()
    _uiState.update { state ->
      val changedVideo = videoId.isNotBlank() && videoId != state.mediaVideoId
      val nextTitle = cleanTitle.ifBlank { if (changedVideo) "" else state.mediaTitle }
      val nextThumb = thumbUrl.ifBlank { if (changedVideo) "" else state.mediaThumbUrl }
      val nextHistory =
        if (
          BuildConfig.IS_W_BASE &&
            videoId.isNotBlank() &&
            YouTubeUrlGuard.isYouTubeUrl(state.currentUrl) &&
            isMediaPageUrl(state.currentUrl) &&
            !isShortsUrl(state.currentUrl) &&
            nextTitle.isNotBlank()
        ) {
          LibraryHelpers.upsertHistoryEntry(
            current = state.watchHistory,
            videoId = videoId,
            title = nextTitle,
            url = state.currentUrl,
            thumbUrl = nextThumb,
            positionSec = if (changedVideo) getSavedProgressFor(videoId) else state.mediaPositionSec,
            durationSec = if (changedVideo) 0f else state.mediaDurationSec,
          )
        } else {
          state.watchHistory
        }
      state.copy(
        mediaVideoId = videoId,
        mediaTitle = nextTitle,
        mediaThumbUrl = nextThumb,
        mediaPositionSec = if (changedVideo) 0f else state.mediaPositionSec,
        mediaDurationSec = if (changedVideo) 0f else state.mediaDurationSec,
        watchHistory = nextHistory,
      )
    }
    if (BuildConfig.IS_W_BASE) scheduleFlushWatchHistory()
  }

  private fun scheduleFlushWatchHistory() {
    if (!BuildConfig.IS_W_BASE || flushHistoryJob?.isActive == true) return
    flushHistoryJob =
      persistScope.launch {
        delay(5000L)
        val snapshot = _uiState.value.watchHistory
        if (snapshot.isNotEmpty()) {
          runCatching { repository.saveWatchHistory(snapshot) }
        }
      }
  }

  fun onPlaybackProgressChanged(currentSec: Float, durationSec: Float) {
    val safeCur = currentSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeDur = durationSec.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val before = _uiState.value
    val vid = before.mediaVideoId
    if (abs(safeCur - before.mediaPositionSec) >= 0.25f || abs(safeDur - before.mediaDurationSec) >= 0.25f) {
      _uiState.update { state ->
        state.copy(
          mediaPositionSec = safeCur,
          mediaDurationSec = safeDur,
        )
      }
    }
    if (vid.isNotBlank() && !isShortsUrl(before.currentUrl)) {
      val changed =
        synchronized(watchProgressMap) {
          when {
            safeDur > 15f && safeCur >= safeDur - 10f -> watchProgressMap.remove(vid) != null
            safeCur >= 5f -> {
              watchProgressMap.remove(vid)
              watchProgressMap[vid] = safeCur
              while (watchProgressMap.size > SettingsRepository.MAX_SAVED_PROGRESS_ENTRIES) {
                val oldest = watchProgressMap.entries.firstOrNull()?.key ?: break
                watchProgressMap.remove(oldest)
              }
              true
            }
            else -> false
          }
        }
      if (changed) scheduleFlushWatchProgress()
      if (BuildConfig.IS_W_BASE && safeCur >= 5f) {
        val existingIdx = before.watchHistory.indexOfFirst { it.videoId == vid }
        if (existingIdx >= 0) {
          val existing = before.watchHistory[existingIdx]
          if (abs(safeCur - existing.positionSec) >= 5f || abs(safeDur - existing.durationSec) >= 2f) {
            _uiState.update { state ->
              val updated =
                state.watchHistory.map { item ->
                  if (item.videoId == vid) {
                    item.copy(
                      positionSec = safeCur,
                      durationSec = if (safeDur > 0f) safeDur else item.durationSec,
                      watchedAtMs = System.currentTimeMillis(),
                    )
                  } else {
                    item
                  }
                }
              state.copy(watchHistory = updated)
            }
            scheduleFlushWatchHistory()
          }
        }
      }
    }
  }

  fun getSavedProgressFor(videoId: String): Float {
    if (videoId.isBlank()) return 0f
    return synchronized(watchProgressMap) { watchProgressMap[videoId] ?: 0f }
  }

  private fun scheduleFlushWatchProgress() {
    if (flushProgressJob?.isActive == true) return
    flushProgressJob =
      persistScope.launch {
        delay(5000L)
        val snapshot = synchronized(watchProgressMap) { LinkedHashMap(watchProgressMap) }
        runCatching { repository.saveWatchProgressMap(snapshot) }
      }
  }

  fun flushWatchProgressNow() {
    flushProgressJob?.cancel()
    val snapshot = synchronized(watchProgressMap) { LinkedHashMap(watchProgressMap) }
    if (snapshot.isEmpty()) return
    persistScope.launch {
      runCatching { repository.saveWatchProgressMap(snapshot) }
    }
  }

  fun onCustomFullscreenChanged(fullscreen: Boolean) {
    _uiState.update {
      it.copy(isCustomFullscreen = fullscreen)
    }
  }

  fun onPageUrlChanged(url: String?, canGoBack: Boolean) {
    if (!url.isNullOrBlank() && YouTubeUrlGuard.isYouTubeUrl(url)) {
      _uiState.update { state ->
        val urlChanged = !state.currentUrl.equals(url, ignoreCase = true)
        state.copy(
          currentUrl = url,
          canGoBack = canGoBack,
          playbackErrorCode = if (urlChanged) null else state.playbackErrorCode,
          lastBrowseUrl = if (!isMediaPageUrl(url)) url else state.lastBrowseUrl,
          settings = state.settings.copy(lastUrl = url),
        )
      }
    } else {
      _uiState.update { it.copy(canGoBack = canGoBack) }
    }
  }

  fun isHomeUrl(url: String?): Boolean {
    return YouTubeUrlGuard.isYouTubeHomeUrl(url)
  }

  fun isShortsUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url.contains("/shorts/") || url.endsWith("/shorts") || url.contains("/shorts?")
  }

  fun isMediaPageUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url.contains("/watch") || url.contains("/shorts/") || url.contains("/live/")
  }

  fun canEnterPopupMode(): Boolean {
    val state = _uiState.value
    return !state.isPopupMode &&
      state.isVideoPlaying &&
      isMediaPageUrl(state.currentUrl) &&
      !isShortsUrl(state.currentUrl)
  }

  fun enterPopupMode() {
    val state = _uiState.value
    if (state.isPopupMode || isShortsUrl(state.currentUrl)) return
    _uiState.update { it.copy(isPopupMode = true, showBookmarksSheet = false, showSettingsSheet = false) }
  }

  fun expandPopupToFullscreen() {
    _uiState.update { it.copy(isPopupMode = false, showBookmarksSheet = false, showSettingsSheet = false) }
  }

  fun closePopupMode(targetBrowseUrl: String? = null) {
    _uiState.update { state ->
      val nextUrl =
        targetBrowseUrl?.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) && !isMediaPageUrl(it) }
          ?: state.lastBrowseUrl.takeIf { YouTubeUrlGuard.isYouTubeUrl(it) && !isMediaPageUrl(it) }
          ?: YouTubeUrlGuard.normalizeToYouTubeTarget(null)
      state.copy(
        isPopupMode = false,
        isVideoPlaying = false,
        mediaPositionSec = 0f,
        mediaDurationSec = 0f,
        currentUrl = nextUrl,
        lastBrowseUrl = nextUrl,
      )
    }
  }

  fun onFirstPaint() {
    if (!_uiState.value.hasFirstPaint) {
      _uiState.update { it.copy(hasFirstPaint = true) }
    }
  }

  fun onLoadProgressChanged(progress: Int) {
    _uiState.update {
      it.copy(
        loadProgress = progress,
        isLoading = progress in 1..99,
        hasFirstPaint = it.hasFirstPaint || progress >= 55,
      )
    }
  }

  fun onPageError() {
    _uiState.update {
      it.copy(hasError = true, playbackErrorCode = null, isLoading = false, hasFirstPaint = true)
    }
  }

  fun clearPageError() {
    _uiState.update { it.copy(hasError = false) }
  }

  fun showNotice(resId: Int) {
    _uiState.update { it.copy(noticeMessageResId = resId) }
  }

  fun consumeNotice() {
    _uiState.update { it.copy(noticeMessageResId = null) }
  }

  fun isMediaActiveForBackground(): Boolean {
    val state = _uiState.value
    if (isShortsUrl(state.currentUrl)) return false
    return state.isVideoPlaying || state.isPausedForFocusLoss
  }

  fun shouldKeepAliveInBackground(): Boolean {
    val state = _uiState.value
    // YouTube Shorts NEVER play in background
    if (isShortsUrl(state.currentUrl)) return false
    return (state.settings.audioMode || state.settings.backgroundPlayback) &&
      (state.isVideoPlaying || state.isPausedForFocusLoss || !state.settings.closeWhenIdleInBackground)
  }

  /**
   * Trims ONLY disposable temp/HTTP/GPU caches off the main thread.
   * Never modifies saved settings, cookies, sign-in, or local storage.
   */
  fun autoCleanCacheIfNeeded(aggressive: Boolean = false) {
    val state = _uiState.value
    if (!state.isLoaded || !state.settings.autoCleanCache) return
    val app = getApplication<Application>()
    persistScope.launch {
      runCatching { CacheCleaner.cleanUnnecessaryCache(app, aggressive) }
    }
  }

  /**
   * Non-aggressive periodic cache cap (at most once every 10 minutes) for long normal SonTube sessions.
   */
  fun maybePeriodicCacheCap(nowMs: Long = System.currentTimeMillis()) {
    if (nowMs - lastPeriodicCacheCapMs < PERIODIC_CACHE_CAP_INTERVAL_MS) return
    lastPeriodicCacheCapMs = nowMs
    autoCleanCacheIfNeeded(aggressive = false)
  }

  /**
   * Non-blocking snapshot save called on onPause/onStop/onDestroy.
   * Strictly skips saving until initial DataStore load completes so saved user settings
   * are NEVER overwritten with defaults.
   */
  fun saveAllBeforeExit() {
    val snapshot = _uiState.value
    val progressSnapshot = synchronized(watchProgressMap) { LinkedHashMap(watchProgressMap) }
    flushProgressJob?.cancel()
    flushHistoryJob?.cancel()
    persistScope.launch {
      // Always flush cookies and save watch video progress even if Save on Exit is toggled off
      runCatching { CookieManager.getInstance().flush() }
      if (snapshot.isLoaded && progressSnapshot.isNotEmpty()) {
        runCatching { repository.saveWatchProgressMap(progressSnapshot) }
      }
      if (BuildConfig.IS_W_BASE && snapshot.isLoaded && snapshot.watchHistory.isNotEmpty()) {
        runCatching { repository.saveWatchHistory(snapshot.watchHistory) }
      }
    }
    if (!snapshot.isLoaded || !snapshot.settings.saveOnExit) return
    val finalSettings =
      snapshot.settings.copy(
        lastUrl =
          if (YouTubeUrlGuard.isYouTubeUrl(snapshot.currentUrl)) {
            snapshot.currentUrl
          } else {
            snapshot.settings.lastUrl
          }
      )
    flushAdsJob?.cancel()
    synchronized(this) { pendingBlockedDelta = 0L }
    persistScope.launch {
      runCatching { repository.saveAll(finalSettings) }
    }
  }

  private fun persistSettings(transform: (AppSettings) -> AppSettings) {
    if (!_uiState.value.isLoaded) return
    val updated = transform(_uiState.value.settings)
    _uiState.update { it.copy(settings = updated) }
    persistScope.launch {
      runCatching { repository.saveAll(updated) }
    }
  }

  companion object {
    const val PERIODIC_CACHE_CAP_INTERVAL_MS = 10L * 60L * 1000L
  }
}

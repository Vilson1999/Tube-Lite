package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.tubeFlowDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "tubeflow_settings")

class SettingsRepository(private val context: Context) {

  private object Keys {
    val SAVED_ACCOUNT_EMAIL = stringPreferencesKey("saved_account_email")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val SYNC_SYSTEM_BARS = booleanPreferencesKey("sync_system_bars")
    val GRID_COLUMNS = intPreferencesKey("grid_columns")
    val LEGACY_GRID_COLUMNS = intPreferencesKey("big_screen_grid_columns")

    val ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
    val SKIP_VIDEO_ADS = booleanPreferencesKey("skip_video_ads")
    val HIDE_COSMETIC_ADS = booleanPreferencesKey("hide_cosmetic_ads")
    val BLOCK_SHORTS_ADS = booleanPreferencesKey("block_shorts_ads")
    val TOTAL_ADS_BLOCKED = longPreferencesKey("total_ads_blocked")

    val AUDIO_MODE = booleanPreferencesKey("audio_mode")
    val BACKGROUND_PLAYBACK = booleanPreferencesKey("b_play_enabled")
    val CLOSE_WHEN_IDLE_BG = booleanPreferencesKey("close_when_idle_bg")
    val RESUME_LAST_PAGE = booleanPreferencesKey("resume_last_page")
    val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
    val DATA_SAVER_MODE = booleanPreferencesKey("data_saver_mode")
    val AUTO_ENTER_PIP = booleanPreferencesKey("auto_enter_pip")
    val DEFAULT_VIDEO_QUALITY = stringPreferencesKey("default_video_quality")

    val SAVE_ON_EXIT = booleanPreferencesKey("save_on_exit")
    val AUTO_CLEAN_CACHE = booleanPreferencesKey("auto_clean_cache")
    val STRICT_YOUTUBE_LOCK = booleanPreferencesKey("strict_youtube_lock")

    val LAST_URL = stringPreferencesKey("last_url")
    val EXPANDED_FOLDERS = stringSetPreferencesKey("expanded_folders")
    val WATCH_PROGRESS_MAP = stringPreferencesKey("watch_progress_map")
    val BOOKMARKS_JSON = stringPreferencesKey("bookmarks_json")
    val WATCH_HISTORY_JSON = stringPreferencesKey("watch_history_json")
  }

  val settingsFlow: Flow<AppSettings> =
    context.tubeFlowDataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { prefs -> prefs.toAppSettings() }

  data class StartupSnapshot(
    val settings: AppSettings,
    val watchProgress: LinkedHashMap<String, Float>,
    val bookmarks: List<BookmarkItem>,
    val watchHistory: List<WatchHistoryItem> = emptyList(),
  )

  suspend fun getCurrentSettings(): AppSettings = settingsFlow.first()

  suspend fun loadStartupSnapshot(): StartupSnapshot {
    val prefs =
      context.tubeFlowDataStore.data
        .catch { exception ->
          if (exception is IOException) {
            emit(emptyPreferences())
          } else {
            throw exception
          }
        }
        .first()
    return StartupSnapshot(
      settings = prefs.toAppSettings(),
      watchProgress = decodeWatchProgress(prefs[Keys.WATCH_PROGRESS_MAP]),
      bookmarks = decodeBookmarks(prefs[Keys.BOOKMARKS_JSON]),
      watchHistory = decodeWatchHistory(prefs[Keys.WATCH_HISTORY_JSON]),
    )
  }

  suspend fun saveAll(settings: AppSettings) {
    context.tubeFlowDataStore.edit { prefs ->
      prefs[Keys.SAVED_ACCOUNT_EMAIL] = settings.savedAccountEmail
      prefs[Keys.THEME_MODE] = settings.themeMode.name
      prefs[Keys.SYNC_SYSTEM_BARS] = settings.syncSystemBars
      prefs[Keys.GRID_COLUMNS] =
        com.example.webview.BigScreenModeScripts.sanitizeGridColumns(settings.gridColumns)

      prefs[Keys.ADBLOCK_ENABLED] = settings.adBlockEnabled
      prefs[Keys.SKIP_VIDEO_ADS] = settings.skipVideoAds
      prefs[Keys.HIDE_COSMETIC_ADS] = settings.hideCosmeticAds
      prefs[Keys.BLOCK_SHORTS_ADS] = settings.blockShortsAds
      prefs[Keys.TOTAL_ADS_BLOCKED] = settings.totalAdsBlocked.coerceAtLeast(0L)

      prefs[Keys.AUDIO_MODE] = settings.audioMode
      prefs[Keys.BACKGROUND_PLAYBACK] = true
      prefs[Keys.CLOSE_WHEN_IDLE_BG] = settings.closeWhenIdleInBackground
      prefs[Keys.RESUME_LAST_PAGE] = settings.resumeLastPage
      prefs[Keys.DESKTOP_MODE] = settings.desktopMode
      prefs[Keys.DATA_SAVER_MODE] = settings.dataSaverMode
      prefs[Keys.AUTO_ENTER_PIP] = settings.autoEnterPip
      prefs[Keys.DEFAULT_VIDEO_QUALITY] = settings.defaultVideoQuality.name

      prefs[Keys.SAVE_ON_EXIT] = settings.saveOnExit
      prefs[Keys.AUTO_CLEAN_CACHE] = settings.autoCleanCache
      prefs[Keys.STRICT_YOUTUBE_LOCK] = settings.strictYouTubeLock

      prefs[Keys.LAST_URL] = settings.lastUrl.ifBlank { AppSettings.DEFAULT_YOUTUBE_URL }
      prefs[Keys.EXPANDED_FOLDERS] = settings.expandedFolders
    }
  }

  suspend fun updateThemeMode(mode: ThemeMode) {
    context.tubeFlowDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun updateLastUrl(url: String) {
    if (url.startsWith("https://")) {
      context.tubeFlowDataStore.edit { it[Keys.LAST_URL] = url }
    }
  }

  suspend fun incrementBlockedAds(count: Long) {
    if (count <= 0L) return
    context.tubeFlowDataStore.edit { prefs ->
      val current = prefs[Keys.TOTAL_ADS_BLOCKED] ?: 0L
      prefs[Keys.TOTAL_ADS_BLOCKED] = current + count
    }
  }

  suspend fun getWatchProgressMap(): LinkedHashMap<String, Float> {
    val raw =
      context.tubeFlowDataStore.data
        .catch { exception ->
          if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { it[Keys.WATCH_PROGRESS_MAP] }
        .first()
    return decodeWatchProgress(raw)
  }

  suspend fun saveWatchProgressMap(map: Map<String, Float>) {
    val encoded = encodeWatchProgress(map)
    context.tubeFlowDataStore.edit { prefs ->
      prefs[Keys.WATCH_PROGRESS_MAP] = encoded
    }
  }

  suspend fun getBookmarks(): List<BookmarkItem> {
    val raw =
      context.tubeFlowDataStore.data
        .catch { exception ->
          if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { it[Keys.BOOKMARKS_JSON] }
        .first()
    return decodeBookmarks(raw)
  }

  suspend fun saveBookmarks(items: List<BookmarkItem>) {
    val encoded = encodeBookmarks(items)
    context.tubeFlowDataStore.edit { prefs ->
      prefs[Keys.BOOKMARKS_JSON] = encoded
    }
  }

  suspend fun saveWatchHistory(items: List<WatchHistoryItem>) {
    val encoded = encodeWatchHistory(items)
    context.tubeFlowDataStore.edit { prefs ->
      prefs[Keys.WATCH_HISTORY_JSON] = encoded
    }
  }

  companion object {
    const val MAX_SAVED_PROGRESS_ENTRIES = 30
    const val MAX_BOOKMARKS = 100
    const val MAX_WATCH_HISTORY = 40
    private val VALID_VIDEO_ID = Regex("""^[A-Za-z0-9_-]{4,24}$""")

    fun encodeBookmarks(items: List<BookmarkItem>): String {
      val arr = JSONArray()
      val seen = HashSet<String>()
      for (item in items) {
        val vid = item.videoId.trim()
        if (!VALID_VIDEO_ID.matches(vid) || !seen.add(vid)) continue
        if (!item.url.startsWith("https://")) continue
        val obj =
          JSONObject().apply {
            put("v", vid)
            put("t", item.title.take(180))
            put("u", item.url.take(400))
            put("i", if (item.thumbUrl.startsWith("https://")) item.thumbUrl.take(260) else "")
            put("a", item.addedAtMs.coerceAtLeast(0L))
          }
        arr.put(obj)
        if (arr.length() >= MAX_BOOKMARKS) break
      }
      return arr.toString()
    }

    fun decodeBookmarks(raw: String?): List<BookmarkItem> {
      if (raw.isNullOrBlank()) return emptyList()
      return runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<BookmarkItem>(arr.length().coerceAtMost(MAX_BOOKMARKS))
        val seen = HashSet<String>()
        for (idx in 0 until arr.length()) {
          val obj = arr.optJSONObject(idx) ?: continue
          val vid = obj.optString("v").trim()
          val url = obj.optString("u").trim()
          if (!VALID_VIDEO_ID.matches(vid) || !url.startsWith("https://") || !seen.add(vid)) continue
          val thumb = obj.optString("i").trim().takeIf { it.startsWith("https://") }.orEmpty()
          out.add(
            BookmarkItem(
              videoId = vid,
              title = obj.optString("t").trim().take(180),
              url = url.take(400),
              thumbUrl = thumb.take(260),
              addedAtMs = obj.optLong("a", 0L).coerceAtLeast(0L),
            ),
          )
          if (out.size >= MAX_BOOKMARKS) break
        }
        out
      }.getOrDefault(emptyList())
    }

    fun encodeWatchHistory(items: List<WatchHistoryItem>): String {
      val arr = JSONArray()
      val seen = HashSet<String>()
      for (item in items) {
        val vid = item.videoId.trim()
        if (!VALID_VIDEO_ID.matches(vid) || !seen.add(vid)) continue
        if (!item.url.startsWith("https://")) continue
        val obj =
          JSONObject().apply {
            put("v", vid)
            put("t", item.title.take(180))
            put("u", item.url.take(400))
            put("i", if (item.thumbUrl.startsWith("https://")) item.thumbUrl.take(260) else "")
            put("p", item.positionSec.takeIf { it.isFinite() && it >= 0f } ?: 0f)
            put("d", item.durationSec.takeIf { it.isFinite() && it >= 0f } ?: 0f)
            put("w", item.watchedAtMs.coerceAtLeast(0L))
          }
        arr.put(obj)
        if (arr.length() >= MAX_WATCH_HISTORY) break
      }
      return arr.toString()
    }

    fun decodeWatchHistory(raw: String?): List<WatchHistoryItem> {
      if (raw.isNullOrBlank()) return emptyList()
      return runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<WatchHistoryItem>(arr.length().coerceAtMost(MAX_WATCH_HISTORY))
        val seen = HashSet<String>()
        for (idx in 0 until arr.length()) {
          val obj = arr.optJSONObject(idx) ?: continue
          val vid = obj.optString("v").trim()
          val url = obj.optString("u").trim()
          if (!VALID_VIDEO_ID.matches(vid) || !url.startsWith("https://") || !seen.add(vid)) continue
          val thumb = obj.optString("i").trim().takeIf { it.startsWith("https://") }.orEmpty()
          val pos = obj.optDouble("p", 0.0).toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f
          val dur = obj.optDouble("d", 0.0).toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f
          out.add(
            WatchHistoryItem(
              videoId = vid,
              title = obj.optString("t").trim().take(180),
              url = url.take(400),
              thumbUrl = thumb.take(260),
              positionSec = pos,
              durationSec = dur,
              watchedAtMs = obj.optLong("w", 0L).coerceAtLeast(0L),
            ),
          )
          if (out.size >= MAX_WATCH_HISTORY) break
        }
        out
      }.getOrDefault(emptyList())
    }

    fun encodeWatchProgress(map: Map<String, Float>): String {
      return map.entries
        .filter { VALID_VIDEO_ID.matches(it.key) && it.value.isFinite() && it.value >= 5f }
        .toList()
        .takeLast(MAX_SAVED_PROGRESS_ENTRIES)
        .joinToString("|") { (vid, sec) -> "$vid:${"%.1f".format(java.util.Locale.US, sec)}" }
    }

    fun decodeWatchProgress(raw: String?): LinkedHashMap<String, Float> {
      val result = LinkedHashMap<String, Float>()
      if (raw.isNullOrBlank()) return result
      for (entry in raw.split("|")) {
        val parts = entry.split(":")
        if (parts.size != 2) continue
        val vid = parts[0].trim()
        val sec = parts[1].trim().toFloatOrNull() ?: continue
        if (VALID_VIDEO_ID.matches(vid) && sec.isFinite() && sec >= 5f) {
          result.remove(vid)
          result[vid] = sec
        }
      }
      while (result.size > MAX_SAVED_PROGRESS_ENTRIES) {
        val firstKey = result.entries.firstOrNull()?.key ?: break
        result.remove(firstKey)
      }
      return result
    }
  }

  private fun Preferences.toAppSettings(): AppSettings {
    val defaultSettings = AppSettings()
    return AppSettings(
      savedAccountEmail = this[Keys.SAVED_ACCOUNT_EMAIL] ?: defaultSettings.savedAccountEmail,
      themeMode = ThemeMode.fromName(this[Keys.THEME_MODE]),
      syncSystemBars = this[Keys.SYNC_SYSTEM_BARS] ?: defaultSettings.syncSystemBars,
      gridColumns =
        com.example.webview.BigScreenModeScripts.sanitizeGridColumns(
          this[Keys.GRID_COLUMNS] ?: this[Keys.LEGACY_GRID_COLUMNS] ?: defaultSettings.gridColumns,
        ),
      adBlockEnabled = this[Keys.ADBLOCK_ENABLED] ?: defaultSettings.adBlockEnabled,
      skipVideoAds = this[Keys.SKIP_VIDEO_ADS] ?: defaultSettings.skipVideoAds,
      hideCosmeticAds = this[Keys.HIDE_COSMETIC_ADS] ?: defaultSettings.hideCosmeticAds,
      blockShortsAds = this[Keys.BLOCK_SHORTS_ADS] ?: defaultSettings.blockShortsAds,
      totalAdsBlocked = this[Keys.TOTAL_ADS_BLOCKED] ?: defaultSettings.totalAdsBlocked,
      audioMode = this[Keys.AUDIO_MODE] ?: defaultSettings.audioMode,
      backgroundPlayback = true,
      closeWhenIdleInBackground =
        this[Keys.CLOSE_WHEN_IDLE_BG] ?: defaultSettings.closeWhenIdleInBackground,
      resumeLastPage = this[Keys.RESUME_LAST_PAGE] ?: defaultSettings.resumeLastPage,
      desktopMode = this[Keys.DESKTOP_MODE] ?: defaultSettings.desktopMode,
      dataSaverMode = this[Keys.DATA_SAVER_MODE] ?: defaultSettings.dataSaverMode,
      autoEnterPip = this[Keys.AUTO_ENTER_PIP] ?: defaultSettings.autoEnterPip,
      defaultVideoQuality =
        this[Keys.DEFAULT_VIDEO_QUALITY]?.let { VideoQualityPref.fromName(it) }
          ?: defaultSettings.defaultVideoQuality,
      saveOnExit = this[Keys.SAVE_ON_EXIT] ?: defaultSettings.saveOnExit,
      autoCleanCache = this[Keys.AUTO_CLEAN_CACHE] ?: defaultSettings.autoCleanCache,
      strictYouTubeLock = this[Keys.STRICT_YOUTUBE_LOCK] ?: defaultSettings.strictYouTubeLock,
      lastUrl = this[Keys.LAST_URL] ?: defaultSettings.lastUrl,
      expandedFolders = this[Keys.EXPANDED_FOLDERS] ?: defaultSettings.expandedFolders,
    )
  }
}

package com.example.data

enum class ThemeMode {
  AUTO,
  LIGHT,
  DARK;

  companion object {
    fun fromName(value: String?): ThemeMode =
      entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: AUTO
  }
}

enum class SettingsFolder {
  ACCOUNT,
  APPEARANCE,
  ADBLOCK,
  PLAYBACK,
  PRIVACY,
  ABOUT,
}

enum class VideoQualityPref(val playerLevel: String, val label: String) {
  AUTO("auto", "Auto"),
  HD1080("hd1080", "1080p"),
  HD720("hd720", "720p"),
  SD480("large", "480p"),
  SD360("medium", "360p");

  companion object {
    fun fromName(value: String?): VideoQualityPref =
      entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SD360
  }
}

data class AppSettings(
  // Account
  val savedAccountEmail: String = "",

  // Appearance
  val themeMode: ThemeMode = ThemeMode.AUTO,
  val syncSystemBars: Boolean = true,
  val bigScreenMode: Boolean = true,

  // YouTube Ad Blocker
  val adBlockEnabled: Boolean = true,
  val skipVideoAds: Boolean = true,
  val hideCosmeticAds: Boolean = true,
  val blockShortsAds: Boolean = true,
  val totalAdsBlocked: Long = 0L,

  // Playback
  val audioMode: Boolean = false,
  val backgroundPlayback: Boolean = true,
  val closeWhenIdleInBackground: Boolean = true,
  val resumeLastPage: Boolean = false,
  val desktopMode: Boolean = false,
  val dataSaverMode: Boolean = !com.example.BuildConfig.IS_W_BASE,
  val autoEnterPip: Boolean = false,
  val defaultVideoQuality: VideoQualityPref = VideoQualityPref.SD360,

  // Privacy & Data
  val saveOnExit: Boolean = true,
  val autoCleanCache: Boolean = true,
  val strictYouTubeLock: Boolean = true,

  // Saved state / menus
  val lastUrl: String = DEFAULT_YOUTUBE_URL,
  val expandedFolders: Set<String> = setOf(SettingsFolder.ADBLOCK.name, SettingsFolder.PLAYBACK.name),
) {
  companion object {
    const val DEFAULT_YOUTUBE_URL = "https://m.youtube.com"
    const val DESKTOP_YOUTUBE_URL = "https://www.youtube.com"
  }
}

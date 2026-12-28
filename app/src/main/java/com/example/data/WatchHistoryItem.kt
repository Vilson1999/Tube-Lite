package com.example.data

/**
 * Local-only watch history entry for quick resume (recorded on normal SonTube).
 */
data class WatchHistoryItem(
  val videoId: String,
  val title: String,
  val url: String,
  val thumbUrl: String,
  val positionSec: Float,
  val durationSec: Float,
  val watchedAtMs: Long,
)

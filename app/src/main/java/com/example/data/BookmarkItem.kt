package com.example.data

/**
 * Local-only Watch Later / Queue entry saved in DataStore.
 */
data class BookmarkItem(
  val videoId: String,
  val title: String,
  val url: String,
  val thumbUrl: String,
  val addedAtMs: Long,
)

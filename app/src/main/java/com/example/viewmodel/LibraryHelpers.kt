package com.example.viewmodel

import com.example.data.SettingsRepository
import com.example.data.WatchHistoryItem

/**
 * Pure helper functions for Watch History & resume timestamp handling extracted from TubeFlowViewModel.
 */
object LibraryHelpers {

  private val TIMESTAMP_PARAM_REGEX = Regex("""([?&])t=\d+s?(&|$)""")

  fun buildResumeUrl(rawUrl: String, positionSec: Float, durationSec: Float): String {
    val sec = positionSec.toInt()
    if (sec < 5 || (durationSec > 15f && positionSec >= durationSec - 10f)) return rawUrl
    val cleanBase =
      rawUrl
        .replace(TIMESTAMP_PARAM_REGEX) { match ->
          if (match.groupValues[1] == "?" && match.groupValues[2] == "&") "?" else match.groupValues[2]
        }
        .trimEnd('?', '&')
    val sep = if (cleanBase.contains("?")) "&" else "?"
    return "$cleanBase${sep}t=${sec}s"
  }

  fun upsertHistoryEntry(
    current: List<WatchHistoryItem>,
    videoId: String,
    title: String,
    url: String,
    thumbUrl: String,
    positionSec: Float,
    durationSec: Float,
  ): List<WatchHistoryItem> {
    val existing = current.firstOrNull { it.videoId == videoId }
    val entry =
      WatchHistoryItem(
        videoId = videoId,
        title = title.ifBlank { existing?.title.orEmpty() }.take(180),
        url = url.take(400),
        thumbUrl = thumbUrl.ifBlank { existing?.thumbUrl.orEmpty() }.take(260),
        positionSec = if (positionSec > 0f) positionSec else (existing?.positionSec ?: 0f),
        durationSec = if (durationSec > 0f) durationSec else (existing?.durationSec ?: 0f),
        watchedAtMs = System.currentTimeMillis(),
      )
    return (listOf(entry) + current.filterNot { it.videoId == videoId })
      .take(SettingsRepository.MAX_WATCH_HISTORY)
  }
}

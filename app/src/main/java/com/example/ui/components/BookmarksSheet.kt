package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.BookmarkItem
import com.example.data.VideoQualityPref
import com.example.data.WatchHistoryItem
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(
  bookmarks: List<BookmarkItem>,
  onDismiss: () -> Unit,
  onPlayBookmark: (BookmarkItem) -> Unit,
  onRemoveBookmark: (String) -> Unit,
  onClearAll: () -> Unit,
  showEnhancedTabs: Boolean = BuildConfig.IS_W_BASE,
  watchHistory: List<WatchHistoryItem> = emptyList(),
  onPlayHistory: (WatchHistoryItem) -> Unit = {},
  onRemoveHistory: (String) -> Unit = {},
  onClearHistory: () -> Unit = {},
  autoEnterPip: Boolean = false,
  onAutoEnterPipChanged: (Boolean) -> Unit = {},
  defaultVideoQuality: VideoQualityPref = VideoQualityPref.SD360,
  onDefaultVideoQualityChanged: (VideoQualityPref) -> Unit = {},
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by remember { mutableIntStateOf(0) }
  val activeTab = if (showEnhancedTabs) selectedTab else 0

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    modifier = Modifier.testTag("bookmarks_sheet"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
    ) {
      val headerTitle =
        when (activeTab) {
          1 -> stringResource(R.string.history_title)
          2 -> stringResource(R.string.prefs_title)
          else -> stringResource(R.string.bookmarks_title)
        }
      val headerSubtitle =
        when (activeTab) {
          1 -> stringResource(R.string.history_count, watchHistory.size)
          2 -> stringResource(R.string.prefs_subtitle)
          else -> stringResource(R.string.bookmarks_count, bookmarks.size)
        }
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = headerTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = headerSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (activeTab == 0 && bookmarks.isNotEmpty()) {
          TextButton(
            onClick = onClearAll,
            modifier = Modifier.testTag("bookmarks_clear_all_button"),
          ) {
            Text(text = stringResource(R.string.bookmarks_clear_all))
          }
        } else if (activeTab == 1 && watchHistory.isNotEmpty()) {
          TextButton(
            onClick = onClearHistory,
            modifier = Modifier.testTag("history_clear_all_button"),
          ) {
            Text(text = stringResource(R.string.bookmarks_clear_all))
          }
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("bookmarks_close_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.cd_close_bookmarks),
          )
        }
      }

      if (showEnhancedTabs) {
        PrimaryTabRow(
          selectedTabIndex = activeTab,
          modifier = Modifier.fillMaxWidth().testTag("library_tabs"),
        ) {
          Tab(
            selected = activeTab == 0,
            onClick = { selectedTab = 0 },
            text = { Text(stringResource(R.string.tab_watch_later)) },
            modifier = Modifier.testTag("tab_watch_later"),
          )
          Tab(
            selected = activeTab == 1,
            onClick = { selectedTab = 1 },
            text = { Text(stringResource(R.string.tab_watch_history)) },
            modifier = Modifier.testTag("tab_watch_history"),
          )
          Tab(
            selected = activeTab == 2,
            onClick = { selectedTab = 2 },
            text = { Text(stringResource(R.string.tab_player_prefs)) },
            modifier = Modifier.testTag("tab_player_prefs"),
          )
        }
      } else {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      }

      when (activeTab) {
        1 ->
          WatchHistoryContent(
            watchHistory = watchHistory,
            onPlayHistory = onPlayHistory,
            onRemoveHistory = onRemoveHistory,
          )
        2 ->
          PlayerPreferencesContent(
            autoEnterPip = autoEnterPip,
            onAutoEnterPipChanged = onAutoEnterPipChanged,
            defaultVideoQuality = defaultVideoQuality,
            onDefaultVideoQualityChanged = onDefaultVideoQualityChanged,
          )
        else ->
          SavedBookmarksContent(
            bookmarks = bookmarks,
            onPlayBookmark = onPlayBookmark,
            onRemoveBookmark = onRemoveBookmark,
          )
      }
    }
  }
}

@Composable
private fun SavedBookmarksContent(
  bookmarks: List<BookmarkItem>,
  onPlayBookmark: (BookmarkItem) -> Unit,
  onRemoveBookmark: (String) -> Unit,
) {
  if (bookmarks.isEmpty()) {
    EmptySheetState(
      title = stringResource(R.string.bookmarks_empty_title),
      description = stringResource(R.string.bookmarks_empty_desc),
    )
    return
  }
  LazyColumn(
    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
    contentPadding = PaddingValues(vertical = 8.dp),
  ) {
    items(items = bookmarks, key = { it.videoId }) { item ->
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onPlayBookmark(item) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("bookmark_item_${item.videoId}"),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(width = 64.dp, height = 42.dp).clip(RoundedCornerShape(12.dp)),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.PlayArrow,
              contentDescription = stringResource(R.string.cd_play_bookmark),
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(24.dp),
            )
          }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = item.title.ifBlank { stringResource(R.string.mini_player_untitled) },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = { onRemoveBookmark(item.videoId) },
          modifier = Modifier.testTag("bookmark_remove_${item.videoId}"),
        ) {
          Icon(
            painter = painterResource(R.drawable.ic_delete_outline),
            contentDescription = stringResource(R.string.cd_remove_bookmark),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun WatchHistoryContent(
  watchHistory: List<WatchHistoryItem>,
  onPlayHistory: (WatchHistoryItem) -> Unit,
  onRemoveHistory: (String) -> Unit,
) {
  if (watchHistory.isEmpty()) {
    EmptySheetState(
      title = stringResource(R.string.history_empty_title),
      description = stringResource(R.string.history_empty_desc),
    )
    return
  }
  LazyColumn(
    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
    contentPadding = PaddingValues(vertical = 8.dp),
  ) {
    items(items = watchHistory, key = { it.videoId }) { item ->
      val ratio =
        if (item.durationSec > 0f && item.positionSec > 0f) {
          (item.positionSec / item.durationSec).coerceIn(0f, 1f)
        } else {
          0f
        }
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onPlayHistory(item) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("history_item_${item.videoId}"),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.secondaryContainer,
          modifier = Modifier.size(width = 64.dp, height = 42.dp).clip(RoundedCornerShape(12.dp)),
        ) {
          Box {
            Icon(
              imageVector = Icons.Rounded.PlayArrow,
              contentDescription = stringResource(R.string.cd_play_bookmark),
              tint = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.align(Alignment.Center).size(24.dp),
            )
            if (ratio > 0.02f) {
              Box(
                modifier =
                  Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f)),
              ) {
                Box(
                  modifier =
                    Modifier.fillMaxWidth(ratio)
                      .height(3.dp)
                      .background(MaterialTheme.colorScheme.primary),
                )
              }
            }
          }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = item.title.ifBlank { stringResource(R.string.mini_player_untitled) },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          if (item.positionSec >= 5f) {
            val formatted =
              if (item.durationSec > 0f) {
                "${formatTimestamp(item.positionSec)} / ${formatTimestamp(item.durationSec)}"
              } else {
                formatTimestamp(item.positionSec)
              }
            Text(
              text = formatted,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        IconButton(
          onClick = { onRemoveHistory(item.videoId) },
          modifier = Modifier.testTag("history_remove_${item.videoId}"),
        ) {
          Icon(
            painter = painterResource(R.drawable.ic_delete_outline),
            contentDescription = stringResource(R.string.cd_remove_history),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun PlayerPreferencesContent(
  autoEnterPip: Boolean,
  onAutoEnterPipChanged: (Boolean) -> Unit,
  defaultVideoQuality: VideoQualityPref,
  onDefaultVideoQualityChanged: (VideoQualityPref) -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .clickable { onAutoEnterPipChanged(!autoEnterPip) }
          .padding(vertical = 4.dp)
          .testTag("pref_auto_enter_pip_row"),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
        Text(
          text = stringResource(R.string.setting_auto_enter_pip),
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
        )
        Text(
          text = stringResource(R.string.setting_auto_enter_pip_desc),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Switch(
        checked = autoEnterPip,
        onCheckedChange = onAutoEnterPipChanged,
        modifier = Modifier.testTag("pref_auto_enter_pip_switch"),
      )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(
        text = stringResource(R.string.setting_default_quality),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
      )
      Text(
        text = stringResource(R.string.setting_default_quality_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        VideoQualityPref.entries.forEach { pref ->
          FilterChip(
            selected = defaultVideoQuality == pref,
            onClick = { onDefaultVideoQualityChanged(pref) },
            label = { Text(pref.label) },
            modifier = Modifier.testTag("pref_quality_${pref.name.lowercase(Locale.ROOT)}"),
          )
        }
      }
    }
  }
}

@Composable
private fun EmptySheetState(
  title: String,
  description: String,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
      Icon(
        painter = painterResource(R.drawable.ic_bookmark_outline),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(16.dp).size(32.dp),
      )
    }
    Spacer(modifier = Modifier.height(16.dp))
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = description,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
  }
}

private fun formatTimestamp(seconds: Float): String {
  val total = seconds.toInt().coerceAtLeast(0)
  val h = total / 3600
  val m = (total % 3600) / 60
  val s = total % 60
  return if (h > 0) {
    String.format(Locale.US, "%d:%02d:%02d", h, m, s)
  } else {
    String.format(Locale.US, "%d:%02d", m, s)
  }
}

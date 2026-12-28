package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.AppSettings
import com.example.data.ThemeMode
import com.example.data.VideoQualityPref
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsModal(
  settings: AppSettings,
  sessionAdsBlocked: Long,
  isSignedInToYouTube: Boolean,
  onDismiss: () -> Unit,
  onThemeModeChanged: (ThemeMode) -> Unit,
  onSyncSystemBarsChanged: (Boolean) -> Unit,
  onGridColumnsChanged: (Int) -> Unit,
  onDataSaverChanged: (Boolean) -> Unit,
  onAudioModeChanged: (Boolean) -> Unit,
  onAutoEnterPipChanged: (Boolean) -> Unit,
  onDefaultVideoQualityChanged: (VideoQualityPref) -> Unit,
  onDesktopModeChanged: (Boolean) -> Unit,
  onCloseWhenIdleChanged: (Boolean) -> Unit,
  onAdBlockEnabledChanged: (Boolean) -> Unit,
  onSkipVideoAdsChanged: (Boolean) -> Unit,
  onHideCosmeticAdsChanged: (Boolean) -> Unit,
  onBlockShortsAdsChanged: (Boolean) -> Unit,
  onResetAdStats: () -> Unit,
  onSaveOnExitChanged: (Boolean) -> Unit,
  onAutoCleanCacheChanged: (Boolean) -> Unit,
  onStrictYouTubeLockChanged: (Boolean) -> Unit,
  onClearCache: () -> Unit,
  onClearCookies: () -> Unit,
  onSignIn: () -> Unit,
  onSignOut: () -> Unit,
  showEnhancedOptions: Boolean = BuildConfig.IS_W_BASE,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    modifier = Modifier.testTag("app_settings_modal"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = stringResource(R.string.prefs_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("settings_close_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.cd_close_settings),
          )
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

      LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        item(key = "appearance") {
          SettingsSectionCard(title = stringResource(R.string.settings_section_appearance)) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = stringResource(R.string.setting_theme),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
              )
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                ThemeChip(
                  label = stringResource(R.string.setting_theme_auto),
                  selected = settings.themeMode == ThemeMode.AUTO,
                  onClick = { onThemeModeChanged(ThemeMode.AUTO) },
                  testTag = "setting_theme_auto",
                )
                ThemeChip(
                  label = stringResource(R.string.setting_theme_light),
                  selected = settings.themeMode == ThemeMode.LIGHT,
                  onClick = { onThemeModeChanged(ThemeMode.LIGHT) },
                  testTag = "setting_theme_light",
                )
                ThemeChip(
                  label = stringResource(R.string.setting_theme_dark),
                  selected = settings.themeMode == ThemeMode.DARK,
                  onClick = { onThemeModeChanged(ThemeMode.DARK) },
                  testTag = "setting_theme_dark",
                )
              }
            }
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_sync_system_bars),
              subtitle = stringResource(R.string.setting_sync_system_bars_desc),
              checked = settings.syncSystemBars,
              onCheckedChange = onSyncSystemBarsChanged,
              testTag = "setting_sync_system_bars",
            )
            SettingsDivider()
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = stringResource(R.string.setting_grid_view),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
              )
              Text(
                text = stringResource(R.string.setting_grid_view_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                listOf(
                  1 to R.string.setting_grid_1_col,
                  2 to R.string.setting_grid_2_col,
                  3 to R.string.setting_grid_3_col,
                ).forEach { (cols, labelRes) ->
                  FilterChip(
                    selected = settings.gridColumns == cols,
                    onClick = { onGridColumnsChanged(cols) },
                    label = { Text(stringResource(labelRes)) },
                    modifier =
                      Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("setting_grid_${cols}_col"),
                  )
                }
              }
            }
          }
        }

        item(key = "playback") {
          SettingsSectionCard(title = stringResource(R.string.settings_section_playback)) {
            SettingsSwitchRow(
              title = stringResource(R.string.setting_data_saver),
              subtitle = stringResource(R.string.setting_data_saver_desc),
              checked = settings.dataSaverMode,
              onCheckedChange = onDataSaverChanged,
              testTag = "setting_data_saver",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_audio_mode),
              subtitle = stringResource(R.string.setting_audio_mode_desc),
              checked = settings.audioMode,
              onCheckedChange = onAudioModeChanged,
              testTag = "setting_audio_mode",
            )
            if (showEnhancedOptions) {
              SettingsDivider()
              SettingsSwitchRow(
                title = stringResource(R.string.setting_auto_enter_pip),
                subtitle = stringResource(R.string.setting_auto_enter_pip_desc),
                checked = settings.autoEnterPip,
                onCheckedChange = onAutoEnterPipChanged,
                testTag = "setting_auto_enter_pip",
              )
              SettingsDivider()
              Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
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
                      selected = settings.defaultVideoQuality == pref,
                      onClick = { onDefaultVideoQualityChanged(pref) },
                      label = { Text(pref.label) },
                      modifier = Modifier.testTag("setting_quality_${pref.name.lowercase(Locale.ROOT)}"),
                    )
                  }
                }
              }
            }
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_desktop_mode),
              subtitle = stringResource(R.string.setting_desktop_mode_desc),
              checked = settings.desktopMode,
              onCheckedChange = onDesktopModeChanged,
              testTag = "setting_desktop_mode",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_close_when_idle),
              subtitle = stringResource(R.string.setting_close_when_idle_desc),
              checked = settings.closeWhenIdleInBackground,
              onCheckedChange = onCloseWhenIdleChanged,
              testTag = "setting_close_when_idle",
            )
          }
        }

        item(key = "adblock") {
          SettingsSectionCard(title = stringResource(R.string.settings_section_adblock)) {
            SettingsSwitchRow(
              title = stringResource(R.string.setting_adblock_master),
              subtitle = stringResource(R.string.setting_adblock_master_desc),
              checked = settings.adBlockEnabled,
              onCheckedChange = onAdBlockEnabledChanged,
              testTag = "setting_adblock_master",
            )
            SettingsDivider()
            Row(
              modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.ad_stats_summary, settings.totalAdsBlocked, sessionAdsBlocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = onResetAdStats,
                modifier = Modifier.testTag("setting_reset_ad_stats"),
              ) {
                Text(stringResource(R.string.action_reset_stats))
              }
            }
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_skip_video_ads),
              subtitle = stringResource(R.string.setting_skip_video_ads_desc),
              checked = settings.skipVideoAds,
              enabled = settings.adBlockEnabled,
              onCheckedChange = onSkipVideoAdsChanged,
              testTag = "setting_skip_video_ads",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_hide_cosmetic_ads),
              subtitle = stringResource(R.string.setting_hide_cosmetic_ads_desc),
              checked = settings.hideCosmeticAds,
              enabled = settings.adBlockEnabled,
              onCheckedChange = onHideCosmeticAdsChanged,
              testTag = "setting_hide_cosmetic_ads",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_block_shorts_ads),
              subtitle = stringResource(R.string.setting_block_shorts_ads_desc),
              checked = settings.blockShortsAds,
              enabled = settings.adBlockEnabled,
              onCheckedChange = onBlockShortsAdsChanged,
              testTag = "setting_block_shorts_ads",
            )
          }
        }

        item(key = "privacy") {
          SettingsSectionCard(title = stringResource(R.string.settings_section_privacy)) {
            SettingsSwitchRow(
              title = stringResource(R.string.setting_save_on_exit),
              subtitle = stringResource(R.string.setting_save_on_exit_desc),
              checked = settings.saveOnExit,
              onCheckedChange = onSaveOnExitChanged,
              testTag = "setting_save_on_exit",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_auto_clean_cache),
              subtitle = stringResource(R.string.setting_auto_clean_cache_desc),
              checked = settings.autoCleanCache,
              onCheckedChange = onAutoCleanCacheChanged,
              testTag = "setting_auto_clean_cache",
            )
            SettingsDivider()
            SettingsSwitchRow(
              title = stringResource(R.string.setting_strict_yt_lock),
              subtitle = stringResource(R.string.setting_strict_yt_lock_desc),
              checked = settings.strictYouTubeLock,
              onCheckedChange = onStrictYouTubeLockChanged,
              testTag = "setting_strict_yt_lock",
            )
            SettingsDivider()
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              OutlinedButton(
                onClick = onClearCache,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("setting_clear_cache"),
              ) {
                Text(stringResource(R.string.action_clear_cache))
              }
              OutlinedButton(
                onClick = onClearCookies,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("setting_clear_cookies"),
              ) {
                Text(stringResource(R.string.action_clear_cookies))
              }
            }
          }
        }

        item(key = "account") {
          SettingsSectionCard(title = stringResource(R.string.settings_section_account)) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text =
                    if (isSignedInToYouTube) {
                      stringResource(R.string.account_status_signed_in)
                    } else {
                      stringResource(R.string.account_status_signed_out)
                    },
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.Medium,
                )
                if (settings.savedAccountEmail.isNotBlank()) {
                  Text(
                    text = settings.savedAccountEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Spacer(modifier = Modifier.width(12.dp))
              if (isSignedInToYouTube) {
                OutlinedButton(
                  onClick = onSignOut,
                  colors =
                    ButtonDefaults.outlinedButtonColors(
                      contentColor = MaterialTheme.colorScheme.error,
                    ),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("setting_sign_out"),
                ) {
                  Text(stringResource(R.string.action_sign_out_youtube))
                }
              } else {
                Button(
                  onClick = onSignIn,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("setting_sign_in"),
                ) {
                  Text(stringResource(R.string.action_sign_in_youtube))
                }
              }
            }
          }
        }

        item(key = "bottom_spacer") {
          Spacer(modifier = Modifier.height(16.dp))
        }
      }
    }
  }
}

@Composable
private fun ThemeChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label) },
    modifier = Modifier.testTag(testTag),
  )
}

@Composable
private fun SettingsSectionCard(
  title: String,
  content: @Composable ColumnScope.() -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(horizontal = 4.dp),
    )
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      tonalElevation = 1.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
  }
}

@Composable
private fun SettingsDivider() {
  HorizontalDivider(
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    modifier = Modifier.padding(horizontal = 16.dp),
  )
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
  enabled: Boolean = true,
) {
  val alpha = if (enabled) 1f else 0.5f
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .heightIn(min = 56.dp)
        .clickable(enabled = enabled) { onCheckedChange(!checked) }
        .padding(horizontal = 16.dp, vertical = 10.dp)
        .testTag("${testTag}_row"),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      enabled = enabled,
      modifier = Modifier.testTag("${testTag}_switch"),
    )
  }
}

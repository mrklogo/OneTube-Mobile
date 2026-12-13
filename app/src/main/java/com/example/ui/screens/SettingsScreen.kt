package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ContractConstants
import com.example.data.model.LocalRootRecord
import com.example.data.model.SyncStateRecord
import com.example.data.model.UserPreferences
import com.example.data.preferences.LocalAppSettings
import com.example.data.preferences.UpscalerStrength
import com.example.domain.CategoryClassifier
import com.example.domain.HomeCategory
import com.example.domain.YtdlpCodec
import com.example.domain.YtdlpCommandGenerator
import com.example.download.OneTokCacheState
import com.example.sync.ServerConnectionStatus
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.FormatUtils
import com.example.ui.components.OneUiCardShape
import com.example.ui.theme.PresetAccentHexColors
import com.example.ui.theme.parseHexColorOrDefault
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    localSettings: LocalAppSettings,
    syncState: SyncStateRecord?,
    connectionStatus: ServerConnectionStatus,
    usedDownloadBytes: Long,
    oneTokCacheState: OneTokCacheState,
    localRoots: List<LocalRootRecord>,
    isScanning: Boolean,
    onSetTheme: (String) -> Unit,
    onSetAccentColor: (String) -> Unit,
    onSetAppLanguage: (String) -> Unit,
    onSetDownloadStorageLimitGb: (Int) -> Unit,
    onSetDownloadPreferredHeight: (Int) -> Unit,
    onCleanupWatchedDownloads: ((Int, Long) -> Unit) -> Unit,
    onClearOneTokCache: (() -> Unit) -> Unit,
    onPickLocalMediaFolder: () -> Unit,
    onPickLocalOneTokFolder: () -> Unit,
    onScanLocalRoots: (Set<String>) -> Unit,
    onRegrantLocalRoot: (LocalRootRecord) -> Unit,
    onRemoveLocalRoot: (String) -> Unit,
    onSetResetProgressAfter10Days: (Boolean) -> Unit,
    onSetBackgroundPlaybackEnabled: (Boolean) -> Unit,
    onSetBatteryFriendlyProfile: (Boolean) -> Unit,
    onSetLoadLocalExternalSrt: (Boolean) -> Unit,
    onSetOneTokAutoNext: (Boolean) -> Unit,
    onSetGpuUpscalerEnabled: (Boolean) -> Unit,
    onSetGpuUpscalerStrength: (UpscalerStrength) -> Unit,
    onSetGpuUpscalerLowResOnly: (Boolean) -> Unit,
    onSetAutoplaySeries: (Boolean) -> Unit,
    onSetVolumeNormalization: (Boolean) -> Unit,
    onSetPreferredMaxHeight: (Int?) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetPreferredSubtitleLanguage: (String?) -> Unit,
    onSetSubtitleDisplayMode: (String) -> Unit,
    onToggleSponsorBlockCategory: (String) -> Unit,
    onAddCategoryKeyword: (HomeCategory, String) -> Unit,
    onRemoveCategoryKeyword: (HomeCategory, String) -> Unit,
    onRequestBackupSqlite: () -> Unit,
    onRequestRestoreSqlite: () -> Unit,
    onRequestExportJson: () -> Unit,
    onRequestImportJson: () -> Unit,
    onResetAlgorithm: (() -> Unit) -> Unit,
    onClearWatchHistory: (() -> Unit) -> Unit,
    onClearThumbnailCache: (() -> Unit) -> Unit,
    onOpenPairing: () -> Unit,
    onUnpair: () -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var subtitleLangInput by remember(preferences.preferredSubtitleLanguage) {
        mutableStateOf(preferences.preferredSubtitleLanguage.orEmpty())
    }
    var selectedKeywordCategory by remember { mutableStateOf(HomeCategory.GAMING) }
    var newKeywordInput by remember { mutableStateOf("") }

    // yt-dlp / YTDLnis generator state
    var ytdlpUrl by remember { mutableStateOf("") }
    var ytdlpMaxHeight by remember { mutableStateOf(720) }
    var ytdlpCodec by remember { mutableStateOf(YtdlpCodec.VP9) }
    val ytdlnisInstalled = remember(context) { YtdlpCommandGenerator.isYtdlnisInstalled(context) }

    var showClearHistoryDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Primary 5th tab header (no back button!)
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .testTag("settings_list")
        ) {
            // 1. Server & Pairing (top section with status pill, last sync, pair, sync now, unpair)
            item(key = "sec_sync") {
                SettingsCard(title = stringResource(R.string.settings_section_sync)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ConnectionStatusPill(
                            status = connectionStatus,
                            isSyncing = false,
                            onClick = onOpenPairing
                        )
                        val lastSyncLabel = remember(syncState?.lastSyncAt) {
                            syncState?.lastSyncAt?.let { ts ->
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ts))
                            }
                        }
                        Text(
                            text = if (lastSyncLabel != null) {
                                stringResource(R.string.settings_last_sync, lastSyncLabel)
                            } else {
                                stringResource(R.string.settings_last_sync_never)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    syncState?.let { st ->
                        st.serverHost?.let { host ->
                            Text(
                                text = stringResource(R.string.settings_server_host, "$host:${st.httpPort}"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${stringResource(R.string.settings_device_id)}: ${st.deviceId}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(R.string.settings_sync_rev, st.lastSyncRev, st.catalogRev),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.settings_clock_offset, st.clockOffsetMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_client_version, ContractConstants.CLIENT_VERSION),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onSyncNow,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("settings_sync_now")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_sync_now), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onOpenPairing,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("settings_open_pairing")
                        ) {
                            Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_pair_server), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!syncState?.serverHost.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onUnpair,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_unpair_button")
                        ) {
                            Text(stringResource(R.string.action_unpair))
                        }
                    }
                }
            }

            // 2. Appearance & Language
            item(key = "sec_appearance") {
                SettingsCard(title = stringResource(R.string.settings_section_appearance_language)) {
                    Text(
                        text = stringResource(R.string.settings_theme),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val themes = listOf(
                        "amoled_dark" to R.string.settings_theme_amoled,
                        "dark" to R.string.settings_theme_dark,
                        "dark_gray" to R.string.settings_theme_dark_gray,
                        "light" to R.string.settings_theme_light,
                        "system" to R.string.settings_theme_system
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        themes.forEach { (key, labelRes) ->
                            FilterChip(
                                selected = preferences.theme == key,
                                onClick = { onSetTheme(key) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("theme_chip_$key")
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_accent_color),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        PresetAccentHexColors.forEach { hex ->
                            val color = parseHexColorOrDefault(hex)
                            val selected = preferences.accentColor.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { onSetAccentColor(hex) }
                                    .testTag("accent_swatch_$hex"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.onBackground else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_language),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val languages = listOf(
                        "system" to R.string.settings_language_system,
                        "nl" to R.string.settings_language_nl,
                        "en" to R.string.settings_language_en
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        languages.forEach { (tag, labelRes) ->
                            FilterChip(
                                selected = localSettings.appLanguage == tag,
                                onClick = { onSetAppLanguage(tag) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("lang_chip_$tag")
                            )
                        }
                    }
                }
            }

            // 2. Offline & Storage (Downloads GB limit, Preferred download resolution, Cleanup, OneTok Cache, SAF Folders)
            item(key = "sec_offline_storage") {
                SettingsCard(title = stringResource(R.string.settings_section_offline_storage)) {
                    val limitBytes = localSettings.downloadStorageLimitGb.toLong() * 1_073_741_824L
                    val usageFrac = if (limitBytes > 0L) (usedDownloadBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f) else 0f

                    Text(
                        text = stringResource(R.string.settings_storage_limit, localSettings.downloadStorageLimitGb),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = localSettings.downloadStorageLimitGb.toFloat(),
                        onValueChange = { onSetDownloadStorageLimitGb(it.roundToInt().coerceIn(1, 128)) },
                        valueRange = 1f..128f,
                        modifier = Modifier.testTag("settings_storage_limit_slider")
                    )
                    Text(
                        text = stringResource(
                            R.string.downloads_storage_usage,
                            FormatUtils.formatBytes(usedDownloadBytes),
                            localSettings.downloadStorageLimitGb
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        progress = { usageFrac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )

                    Text(
                        text = stringResource(R.string.settings_download_resolution),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(240, 360, 480, 720, 1080, 1440, 2160).forEach { h ->
                            FilterChip(
                                selected = localSettings.downloadPreferredHeight == h,
                                onClick = { onSetDownloadPreferredHeight(h) },
                                label = { Text(if (h >= 2160) "4K" else "${h}p") }
                            )
                        }
                    }
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_battery_friendly),
                        checked = localSettings.batteryFriendlyProfile,
                        onCheckedChange = onSetBatteryFriendlyProfile,
                        testTag = "switch_battery_friendly"
                    )

                    OutlinedButton(
                        onClick = {
                            onCleanupWatchedDownloads { removed, freed ->
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.downloads_cleaned_toast, removed, FormatUtils.formatBytes(freed)),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_cleanup_watched_button")
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.downloads_cleanup_watched))
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // Dedicated OneTok Cache (completely separate from Downloads storage cap)
                    Text(
                        text = stringResource(
                            R.string.onetok_cache_summary,
                            oneTokCacheState.cachedCount,
                            FormatUtils.formatBytes(oneTokCacheState.totalBytes)
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = {
                            onClearOneTokCache {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.onetok_cache_cleared),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_clear_onetok_cache")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.onetok_cache_clear))
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // Local SAF Media Folders
                    Text(
                        text = stringResource(R.string.local_roots_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.local_roots_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onPickLocalMediaFolder,
                            modifier = Modifier.weight(1f).testTag("settings_add_media_folder")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.local_roots_add_media), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = onPickLocalOneTokFolder,
                            modifier = Modifier.weight(1f).testTag("settings_add_onetok_folder")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.local_roots_add_onetok), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (localRoots.isEmpty()) {
                        Text(
                            text = stringResource(R.string.local_roots_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        localRoots.forEach { root ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = root.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val kindStr = if (root.kind == "onetok") {
                                        stringResource(R.string.local_roots_kind_onetok)
                                    } else {
                                        stringResource(R.string.local_roots_kind_media)
                                    }
                                    Text(
                                        text = "$kindStr · ${root.status}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (root.status == "offline") {
                                    TextButton(
                                        onClick = { onRegrantLocalRoot(root) },
                                        modifier = Modifier.testTag("local_root_regrant_${root.rootId}")
                                    ) {
                                        Text(stringResource(R.string.local_roots_regrant_access))
                                    }
                                } else if (root.status == "suspect") {
                                    TextButton(onClick = { onScanLocalRoots(setOf(root.rootId)) }) {
                                        Text(stringResource(R.string.local_roots_confirm_removals))
                                    }
                                }
                                IconButton(onClick = { onRemoveLocalRoot(root.rootId) }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_remove))
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { onScanLocalRoots(emptySet()) },
                            enabled = !isScanning,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(if (isScanning) R.string.status_scanning else R.string.action_scan_local))
                        }
                    }
                }
            }

            // 3. Playback, Background, GPU Upscaler (CAS), Subtitles & SponsorBlock
            item(key = "sec_playback_upscaling") {
                SettingsCard(title = stringResource(R.string.settings_section_playback_upscaling)) {
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_background_playback),
                        checked = localSettings.backgroundPlaybackEnabled,
                        onCheckedChange = onSetBackgroundPlaybackEnabled,
                        testTag = "switch_background_playback"
                    )
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_reset_progress_10d),
                        checked = localSettings.resetProgressAfter10Days,
                        onCheckedChange = onSetResetProgressAfter10Days,
                        testTag = "switch_reset_progress_10d"
                    )
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_autoplay_series),
                        checked = preferences.autoplaySeries,
                        onCheckedChange = onSetAutoplaySeries,
                        testTag = "switch_autoplay_series"
                    )
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_onetok_auto_next),
                        checked = localSettings.oneTokAutoNext,
                        onCheckedChange = onSetOneTokAutoNext,
                        testTag = "switch_onetok_auto_next"
                    )
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_volume_normalization),
                        checked = preferences.volumeNormalization,
                        onCheckedChange = onSetVolumeNormalization,
                        testTag = "switch_volume_normalization"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // GPU Upscaler (Catmull-Rom + CAS) — default OFF
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_gpu_upscaler),
                        checked = localSettings.gpuUpscalerEnabled,
                        onCheckedChange = onSetGpuUpscalerEnabled,
                        testTag = "switch_gpu_upscaler"
                    )
                    Text(
                        text = stringResource(R.string.settings_gpu_upscaler_strength),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UpscalerStrength.entries.forEach { strength ->
                            FilterChip(
                                selected = localSettings.gpuUpscalerStrength == strength,
                                onClick = { onSetGpuUpscalerStrength(strength) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (strength) {
                                                UpscalerStrength.LOW -> R.string.settings_strength_low
                                                UpscalerStrength.NORMAL -> R.string.settings_strength_normal
                                                UpscalerStrength.HIGH -> R.string.settings_strength_high
                                            }
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("upscaler_strength_${strength.key}")
                            )
                        }
                    }
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_gpu_upscaler_low_res_only),
                        checked = localSettings.gpuUpscalerLowResOnly,
                        onCheckedChange = onSetGpuUpscalerLowResOnly,
                        testTag = "switch_gpu_upscaler_low_res"
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    Text(
                        text = stringResource(R.string.settings_max_height),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val heights = listOf<Int?>(null, 2160, 1440, 1080, 720, 480, 360, 240)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        heights.forEach { h ->
                            FilterChip(
                                selected = preferences.preferredMaxHeight == h,
                                onClick = { onSetPreferredMaxHeight(h) },
                                label = {
                                    Text(
                                        when {
                                            h == null -> stringResource(R.string.settings_max_height_unlimited)
                                            h >= 2160 -> "4K"
                                            else -> "${h}p"
                                        }
                                    )
                                }
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_playback_speed),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f).forEach { sp ->
                            FilterChip(
                                selected = preferences.playbackSpeed == sp,
                                onClick = { onSetPlaybackSpeed(sp) },
                                label = { Text("${sp}x") }
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // Subtitles
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_local_external_srt),
                        checked = localSettings.loadLocalExternalSrt,
                        onCheckedChange = onSetLoadLocalExternalSrt,
                        testTag = "switch_local_external_srt"
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = subtitleLangInput,
                            onValueChange = { subtitleLangInput = it },
                            label = { Text(stringResource(R.string.settings_subtitle_language)) },
                            placeholder = { Text(stringResource(R.string.settings_subtitle_language_hint)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = { onSetPreferredSubtitleLanguage(subtitleLangInput) }) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_subtitle_display_mode),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = preferences.subtitleDisplayMode == "roll_up_two_lines",
                            onClick = { onSetSubtitleDisplayMode("roll_up_two_lines") },
                            label = { Text(stringResource(R.string.settings_subtitle_mode_rollup)) }
                        )
                        FilterChip(
                            selected = preferences.subtitleDisplayMode == "replace_on_next",
                            onClick = { onSetSubtitleDisplayMode("replace_on_next") },
                            label = { Text(stringResource(R.string.settings_subtitle_mode_replace)) }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    // SponsorBlock
                    Text(
                        text = stringResource(R.string.settings_sponsorblock),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val sbCategories = listOf(
                        "sponsor" to R.string.settings_sb_sponsor,
                        "intro" to R.string.settings_sb_intro,
                        "outro" to R.string.settings_sb_outro,
                        "selfpromo" to R.string.settings_sb_selfpromo,
                        "interaction" to R.string.settings_sb_interaction
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sbCategories.forEach { (cat, labelRes) ->
                            FilterChip(
                                selected = cat in preferences.sponsorblockAutoskip,
                                onClick = { onToggleSponsorBlockCategory(cat) },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                }
            }

            // 4. Categories & Custom Keywords (synced to custom_category_keywords)
            item(key = "sec_categories_keywords") {
                SettingsCard(title = stringResource(R.string.settings_section_categories)) {
                    val editableCategories = listOf(HomeCategory.GAMING, HomeCategory.HISTORY, HomeCategory.NEWS)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        editableCategories.forEach { cat ->
                            FilterChip(
                                selected = selectedKeywordCategory == cat,
                                onClick = { selectedKeywordCategory = cat },
                                label = { Text(categoryLabel(cat)) },
                                modifier = Modifier.testTag("kw_cat_${cat.prefKey}")
                            )
                        }
                    }

                    val defaultKeywords = CategoryClassifier.defaultKeywords[selectedKeywordCategory].orEmpty()
                    Text(
                        text = stringResource(
                            R.string.settings_category_default_keywords,
                            defaultKeywords.take(8).joinToString(", ")
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val userKeywords = preferences.customCategoryKeywords[selectedKeywordCategory.prefKey].orEmpty()
                    if (userKeywords.isEmpty()) {
                        Text(
                            text = stringResource(R.string.settings_category_custom_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            userKeywords.forEach { kw ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemoveCategoryKeyword(selectedKeywordCategory, kw) },
                                    label = { Text(kw) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.action_remove),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("kw_chip_$kw")
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newKeywordInput,
                            onValueChange = { newKeywordInput = it },
                            placeholder = { Text(stringResource(R.string.settings_category_keyword_hint)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_keyword_input")
                        )
                        FilledTonalButton(
                            onClick = {
                                if (newKeywordInput.isNotBlank()) {
                                    onAddCategoryKeyword(selectedKeywordCategory, newKeywordInput)
                                    newKeywordInput = ""
                                }
                            },
                            modifier = Modifier.testTag("settings_keyword_add_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_add))
                        }
                    }
                }
            }

            // 5. yt-dlp / YTDLnis Command Generator
            item(key = "sec_ytdlp") {
                val previewCommand = remember(ytdlpUrl, ytdlpMaxHeight, ytdlpCodec) {
                    YtdlpCommandGenerator.buildFullCommand(ytdlpUrl, ytdlpMaxHeight, ytdlpCodec)
                }
                val optionsOnly = remember(ytdlpUrl, ytdlpMaxHeight, ytdlpCodec) {
                    YtdlpCommandGenerator.buildOptionsOnly(ytdlpMaxHeight, ytdlpCodec, ytdlpUrl)
                }

                SettingsCard(title = stringResource(R.string.settings_section_ytdlp)) {
                    OutlinedTextField(
                        value = ytdlpUrl,
                        onValueChange = { ytdlpUrl = it },
                        placeholder = { Text(stringResource(R.string.ytdlp_url_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ytdlp_url_input")
                    )

                    Text(
                        text = stringResource(R.string.ytdlp_quality_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YtdlpCommandGenerator.SUPPORTED_QUALITIES.forEach { q ->
                            FilterChip(
                                selected = ytdlpMaxHeight == q,
                                onClick = { ytdlpMaxHeight = q },
                                label = { Text("${q}p") },
                                modifier = Modifier.testTag("ytdlp_q_$q")
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.ytdlp_codec_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YtdlpCodec.entries.forEach { codec ->
                            FilterChip(
                                selected = ytdlpCodec == codec,
                                onClick = { ytdlpCodec = codec },
                                label = { Text(codec.label) },
                                modifier = Modifier.testTag("ytdlp_codec_${codec.name}")
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.ytdlp_preview_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = previewCommand,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .padding(12.dp)
                                .testTag("ytdlp_preview_text")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                copyToClipboard(context, "yt-dlp", previewCommand)
                                Toast.makeText(context, context.getString(R.string.ytdlp_copied_toast), Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ytdlp_copy_command")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.ytdlp_copy_command), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                copyToClipboard(context, "yt-dlp-options", optionsOnly)
                                Toast.makeText(context, context.getString(R.string.ytdlp_copied_toast), Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ytdlp_copy_options")
                        ) {
                            Text(stringResource(R.string.ytdlp_copy_options), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (ytdlnisInstalled) {
                        FilledTonalButton(
                            onClick = {
                                val intent = YtdlpCommandGenerator.buildOpenYtdlnisIntent(ytdlpUrl)
                                runCatching { context.startActivity(intent) }
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ytdlp_open_ytdlnis")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.ytdlp_open_ytdlnis))
                        }
                    }

                    Text(
                        text = stringResource(R.string.ytdlp_ytdlnis_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 6. Data Management (VACUUM INTO backup, integrity restore, Open JSON, Reset algorithm, Clear history, Clear thumbnails)
            item(key = "sec_data_management") {
                SettingsCard(title = stringResource(R.string.settings_section_data_management)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onRequestBackupSqlite,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("data_backup_sqlite")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.data_backup_sqlite), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRequestRestoreSqlite,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("data_restore_sqlite")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.data_restore_sqlite), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onRequestExportJson,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("data_export_json")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.data_export_json), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRequestImportJson,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.weight(1f).testTag("data_import_json")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.data_import_json), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            onResetAlgorithm {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.data_algorithm_reset_toast),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("data_reset_algorithm")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_reset_algorithm))
                    }

                    OutlinedButton(
                        onClick = { showClearHistoryDialog = true },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("data_clear_history")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_clear_history))
                    }

                    OutlinedButton(
                        onClick = {
                            onClearThumbnailCache {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.data_thumbnails_cleared_toast),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("data_clear_thumbnails")
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_clear_thumbnails))
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.history_clear_confirm_title)) },
            text = { Text(stringResource(R.string.history_clear_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearWatchHistory {
                            Toast.makeText(
                                context,
                                context.getString(R.string.history_cleared_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.history_clear_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = OneUiCardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ContractConstants
import com.example.data.db.SeriesSummary
import com.example.data.model.PlaylistRecord
import com.example.data.model.VideoWithChannel
import com.example.data.preferences.LocalAppSettings
import com.example.download.DownloadProgress
import com.example.download.OneTokCacheState
import com.example.ui.MainUiState
import com.example.ui.OneTubeViewModel
import com.example.ui.components.BadgePill
import com.example.ui.components.FormatUtils
import com.example.ui.components.OneUiCardShape
import java.util.Locale

@Composable
fun PlaylistsTabScreen(
    uiState: MainUiState,
    localSettings: LocalAppSettings,
    activeDownloads: Map<String, DownloadProgress>,
    oneTokCacheState: OneTokCacheState,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: (String, String) -> Unit,
    onRenamePlaylist: (String, String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlaySeries: (SeriesSummary) -> Unit,
    onVideoClick: (VideoWithChannel) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onTogglePinDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onCleanupWatchedDownloads: ((Int, Long) -> Unit) -> Unit,
    onCacheOneTokBatch: (Int) -> Unit,
    onClearOneTokCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedSubTab by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistRecord?>(null) }

    val watchLater = uiState.playlists.firstOrNull { it.playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID }
    val customPlaylists = uiState.playlists.filter { it.playlistId != ContractConstants.WATCH_LATER_PLAYLIST_ID }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.nav_playlists),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (selectedSubTab == 0) {
                FilledTonalButton(
                    onClick = { showCreateDialog = true },
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.testTag("playlists_create_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.library_create_playlist))
                }
            }
        }

        // 2 Internal sub-tabs: Afspeellijsten | Downloads
        TabRow(selectedTabIndex = selectedSubTab) {
            Tab(
                selected = selectedSubTab == 0,
                onClick = { selectedSubTab = 0 },
                text = { Text(stringResource(R.string.playlists_subtab_playlists)) },
                modifier = Modifier.testTag("playlists_subtab_playlists")
            )
            Tab(
                selected = selectedSubTab == 1,
                onClick = { selectedSubTab = 1 },
                text = { Text(stringResource(R.string.playlists_subtab_downloads)) },
                modifier = Modifier.testTag("playlists_subtab_downloads")
            )
        }

        if (selectedSubTab == 0) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // 1. Fixed Watch Later section
                item(key = "sec_watch_later") {
                    SectionLabel(stringResource(R.string.playlists_section_watch_later))
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = OneUiCardShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .clip(OneUiCardShape)
                            .clickable { onOpenPlaylist(ContractConstants.WATCH_LATER_PLAYLIST_ID) }
                            .testTag("playlist_watch_later_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WatchLater,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = watchLater?.title?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.playlist_watch_later_default),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.action_play_all),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // 2. Liked Videos section (reaction = 1)
                item(key = "sec_liked") {
                    SectionLabel(stringResource(R.string.playlists_section_liked))
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = OneUiCardShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .clip(OneUiCardShape)
                            .clickable { onOpenPlaylist(OneTubeViewModel.LIKED_VIRTUAL_PLAYLIST_ID) }
                            .testTag("playlist_liked_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.playlist_liked_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.playlist_items_count, uiState.likedVideos.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // 3. Saved Folder Series section
                if (uiState.savedFolderSeries.isNotEmpty()) {
                    item(key = "sec_folder_series_header") {
                        SectionLabel(stringResource(R.string.playlists_section_folder_series))
                    }
                    items(uiState.savedFolderSeries, key = { "series_${it.seriesId}" }) { series ->
                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .clip(OneUiCardShape)
                                .clickable { onPlaySeries(series) }
                                .testTag("folder_series_${series.seriesId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderSpecial,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = series.seriesTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${series.channelName} · ${stringResource(R.string.channel_series_episodes_count, series.episodeCount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.action_play_all),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // 4. Custom Playlists section
                item(key = "sec_custom_header") {
                    SectionLabel(stringResource(R.string.playlists_section_custom))
                }
                if (customPlaylists.isEmpty()) {
                    item(key = "sec_custom_empty") {
                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.empty_custom_playlists),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    items(customPlaylists, key = { "pl_${it.playlistId}" }) { pl ->
                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .clip(OneUiCardShape)
                                .clickable { onOpenPlaylist(pl.playlistId) }
                                .testTag("playlist_row_${pl.playlistId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (pl.description.isNotBlank()) {
                                        Text(
                                            text = pl.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { renameTarget = pl },
                                    modifier = Modifier.testTag("playlist_rename_${pl.playlistId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.action_rename),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { deleteTarget = pl },
                                    modifier = Modifier.testTag("playlist_delete_${pl.playlistId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Downloads sub-tab
            val limitBytes = localSettings.downloadStorageLimitGb.toLong() * 1_073_741_824L
            val usageRatio = if (limitBytes > 0L) {
                (uiState.usedDownloadBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f)
            } else 0f

            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .testTag("downloads_list")
            ) {
                // Storage summary & cleanup card
                item(key = "downloads_storage_card") {
                    Surface(
                        shape = OneUiCardShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.downloads_storage_usage,
                                    FormatUtils.formatBytes(uiState.usedDownloadBytes),
                                    localSettings.downloadStorageLimitGb
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(
                                    R.string.downloads_storage_free,
                                    FormatUtils.formatBytes(uiState.freeStorageBytes)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = { usageRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            OutlinedButton(
                                onClick = {
                                    onCleanupWatchedDownloads { removed, freed ->
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.downloads_cleaned_toast,
                                                removed,
                                                FormatUtils.formatBytes(freed)
                                            ),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("downloads_cleanup_watched_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.downloads_cleanup_watched))
                            }
                        }
                    }
                }

                // Active downloads section with live MB/s speed, Pause/Resume & Cancel
                val runningDownloads = activeDownloads.values.filter { it.isRunning || it.isPaused || it.errorMessage != null }
                if (runningDownloads.isNotEmpty()) {
                    item(key = "downloads_active_header") {
                        SectionLabel(stringResource(R.string.downloads_active_section))
                    }
                    items(runningDownloads, key = { "active_${it.videoId}" }) { dl ->
                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .testTag("active_download_${dl.videoId}")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dl.title.ifBlank { dl.videoId },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val statusLine = when {
                                            dl.errorMessage != null -> dl.errorMessage
                                            dl.isPaused -> stringResource(R.string.downloads_paused)
                                            dl.speedBytesPerSec > 0L -> String.format(
                                                Locale.US,
                                                stringResource(R.string.downloads_speed_format),
                                                dl.speedMbPerSec
                                            )
                                            else -> FormatUtils.formatBytes(dl.bytesDownloaded)
                                        }
                                        Text(
                                            text = "$statusLine · ${FormatUtils.formatBytes(dl.bytesDownloaded)} / ${FormatUtils.formatBytes(dl.totalBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (dl.isPaused) {
                                        IconButton(onClick = { onResumeDownload(dl.videoId) }) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = stringResource(R.string.downloads_resume),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    } else {
                                        IconButton(onClick = { onPauseDownload(dl.videoId) }) {
                                            Icon(
                                                imageVector = Icons.Default.Pause,
                                                contentDescription = stringResource(R.string.downloads_pause),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onCancelDownload(dl.videoId) }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.action_cancel),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { dl.fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }
                }

                // OneTok quick offline batch cache card (10 / 25 / 50)
                item(key = "downloads_onetok_cache_card") {
                    Surface(
                        shape = OneUiCardShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.downloads_onetok_batches),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(
                                    R.string.onetok_cache_summary,
                                    oneTokCacheState.cachedCount,
                                    FormatUtils.formatBytes(oneTokCacheState.totalBytes)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(10, 25, 50).forEach { batchSize ->
                                    FilledTonalButton(
                                        onClick = { onCacheOneTokBatch(batchSize) },
                                        enabled = !oneTokCacheState.isCaching,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("downloads_cache_onetok_$batchSize")
                                    ) {
                                        Text("$batchSize")
                                    }
                                }
                            }
                            if (oneTokCacheState.cachedCount > 0) {
                                TextButton(
                                    onClick = onClearOneTokCache,
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text(stringResource(R.string.onetok_cache_clear))
                                }
                            }
                        }
                    }
                }

                if (uiState.downloadedVideos.isEmpty()) {
                    item(key = "downloads_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.empty_downloads),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(uiState.downloadedVideos, key = { "dl_${it.video.videoId}" }) { item ->
                        val isPinned = item.video.videoId in localSettings.pinnedDownloadIds
                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .clip(OneUiCardShape)
                                .clickable { onVideoClick(item) }
                                .testTag("download_item_${item.video.videoId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DownloadDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.video.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = item.channelName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isPinned) {
                                            BadgePill(
                                                text = stringResource(R.string.status_pinned_badge),
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { onTogglePinDownload(item.video.videoId) },
                                    modifier = Modifier.testTag("download_pin_${item.video.videoId}")
                                ) {
                                    Icon(
                                        imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = stringResource(
                                            if (isPinned) R.string.action_unpin_download else R.string.action_pin_download
                                        ),
                                        tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteDownload(item.video.videoId) },
                                    modifier = Modifier.testTag("download_delete_${item.video.videoId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.action_delete_download),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistEditDialog(
            dialogTitle = stringResource(R.string.library_create_playlist),
            confirmLabel = stringResource(R.string.action_create),
            initialTitle = "",
            initialDescription = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, desc ->
                onCreatePlaylist(title, desc)
                showCreateDialog = false
            }
        )
    }

    renameTarget?.let { target ->
        PlaylistEditDialog(
            dialogTitle = stringResource(R.string.playlist_rename_title),
            confirmLabel = stringResource(R.string.action_save),
            initialTitle = target.title,
            initialDescription = target.description,
            onDismiss = { renameTarget = null },
            onConfirm = { title, desc ->
                onRenamePlaylist(target.playlistId, title, desc)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.playlist_delete_confirm_title)) },
            text = { Text(stringResource(R.string.playlist_delete_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePlaylist(target.playlistId)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    playlist: PlaylistRecord?,
    videos: List<VideoWithChannel>,
    onBack: () -> Unit,
    onPlayVideo: (VideoWithChannel) -> Unit,
    onPlayAll: () -> Unit,
    onDownloadAllOffline: () -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: () -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLikedVirtual = playlistId == OneTubeViewModel.LIKED_VIRTUAL_PLAYLIST_ID
    val isWatchLater = playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID
    val isCustom = !isLikedVirtual && !isWatchLater

    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val title = when {
        isLikedVirtual -> stringResource(R.string.playlist_liked_title)
        isWatchLater -> stringResource(R.string.playlist_watch_later_default)
        else -> playlist?.title.orEmpty()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("playlist_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            },
            actions = {
                if (isCustom && playlist != null) {
                    IconButton(
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.testTag("playlist_detail_rename")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_rename))
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("playlist_detail_delete")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                    }
                }
            }
        )

        if (videos.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPlayAll,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("playlist_play_all_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_play_all))
                }
                OutlinedButton(
                    onClick = onDownloadAllOffline,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("playlist_download_all_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_download_offline))
                }
            }
        }

        if (videos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(if (isLikedVirtual) R.string.empty_liked_videos else R.string.empty_playlist_items),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                items(videos, key = { it.video.videoId }) { item ->
                    Surface(
                        shape = OneUiCardShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .clip(OneUiCardShape)
                            .clickable(enabled = item.isPlayable) { onPlayVideo(item) }
                            .testTag("playlist_item_${item.video.videoId}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.video.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.channelName} · ${FormatUtils.formatDuration(item.video.durationMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!isLikedVirtual) {
                                IconButton(onClick = { onMoveUp(item.video.videoId) }) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up))
                                }
                                IconButton(onClick = { onMoveDown(item.video.videoId) }) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down))
                                }
                                IconButton(onClick = { onRemoveItem(item.video.videoId) }) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_remove))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && playlist != null) {
        PlaylistEditDialog(
            dialogTitle = stringResource(R.string.playlist_rename_title),
            confirmLabel = stringResource(R.string.action_save),
            initialTitle = playlist.title,
            initialDescription = playlist.description,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle, newDesc ->
                onRenamePlaylist(newTitle, newDesc)
                showRenameDialog = false
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.playlist_delete_confirm_title)) },
            text = { Text(stringResource(R.string.playlist_delete_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeletePlaylist()
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp)
            .padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun PlaylistEditDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialDescription: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = OneUiCardShape,
        title = { Text(dialogTitle) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.playlist_title_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_title_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.playlist_description_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_desc_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = title.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed, description.trim())
                },
                enabled = title.trim().isNotEmpty(),
                modifier = Modifier.testTag("playlist_dialog_confirm")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

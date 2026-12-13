package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import coil.ImageLoader
import com.example.R
import com.example.data.model.ChannelRecord
import com.example.data.model.VideoWithChannel
import com.example.ui.components.ChannelAvatar
import com.example.ui.components.OneUiCardShape
import com.example.ui.components.VideoThumbnailCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelDetailScreen(
    channel: ChannelRecord?,
    videos: List<VideoWithChannel>,
    isSubscribed: Boolean,
    imageLoader: ImageLoader,
    buildThumbnailUrl: (String) -> String?,
    buildAvatarUrl: (String) -> String?,
    onBack: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onVideoClick: (VideoWithChannel) -> Unit,
    onLikeVideo: (String) -> Unit,
    onWatchLater: (String) -> Unit,
    onAddToPlaylistRequest: (String) -> Unit,
    onDownloadVideo: (String) -> Unit,
    onNotInterested: (String) -> Unit,
    onSaveSeriesAsPlaylist: (String, List<VideoWithChannel>, (Int) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }

    val seriesGroups = remember(videos) {
        videos
            .filter { !it.video.seriesId.isNullOrBlank() }
            .groupBy { it.video.seriesId!! }
            .values
            .map { eps ->
                eps.sortedWith(
                    compareBy<VideoWithChannel> { it.video.seriesPosition ?: Int.MAX_VALUE }
                        .thenBy { it.video.title.lowercase() }
                )
            }
            .sortedBy { it.firstOrNull()?.video?.seriesTitle?.lowercase() ?: "" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = { Text(channel?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("channel_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            }
        )

        if (channel != null) {
            // Channel Header card
            Surface(
                shape = OneUiCardShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 960.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ChannelAvatar(
                        channelId = channel.channelId,
                        channelName = channel.name,
                        avatarUrl = buildAvatarUrl(channel.channelId),
                        hasAvatar = channel.avatarExt != null,
                        imageLoader = imageLoader,
                        size = 58.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.channel_videos_count, videos.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isSubscribed) {
                        OutlinedButton(
                            onClick = onToggleSubscribe,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("channel_subscribe_button")
                        ) {
                            Text(stringResource(R.string.action_subscribed))
                        }
                    } else {
                        Button(
                            onClick = onToggleSubscribe,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("channel_subscribe_button")
                        ) {
                            Text(stringResource(R.string.action_subscribe))
                        }
                    }
                }
            }
        }

        // Tabs: Video's + Afspeellijsten (Series)
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.channel_tab_videos)) },
                modifier = Modifier.testTag("channel_tab_videos")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.channel_tab_playlists)) },
                modifier = Modifier.testTag("channel_tab_series")
            )
        }

        if (selectedTab == 0) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = when {
                    maxWidth >= 1200.dp -> 4
                    maxWidth >= 860.dp -> 3
                    maxWidth >= 560.dp -> 2
                    else -> 1
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                ) {
                    items(videos, key = { it.video.videoId }) { item ->
                        VideoThumbnailCard(
                            item = item,
                            thumbnailUrl = buildThumbnailUrl(item.video.videoId),
                            avatarUrl = buildAvatarUrl(item.video.channelId),
                            imageLoader = imageLoader,
                            onClick = { onVideoClick(item) },
                            onChannelClick = {},
                            onLike = { onLikeVideo(item.video.videoId) },
                            onWatchLater = { onWatchLater(item.video.videoId) },
                            onAddToPlaylist = { onAddToPlaylistRequest(item.video.videoId) },
                            onDownloadVideo = { onDownloadVideo(item.video.videoId) },
                            onNotInterested = { onNotInterested(item.video.videoId) }
                        )
                    }
                }
            }
        } else {
            if (seriesGroups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.channel_no_series),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                ) {
                    items(seriesGroups, key = { it.first().video.seriesId ?: it.first().video.videoId }) { episodes ->
                        val title = episodes.first().video.seriesTitle ?: episodes.first().video.title
                        val nextEpisode = episodes.firstOrNull { !it.watchCompleted && it.isPlayable }
                            ?: episodes.firstOrNull { it.isPlayable }
                            ?: episodes.first()

                        Surface(
                            shape = OneUiCardShape,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .clip(OneUiCardShape)
                                .clickable { onVideoClick(nextEpisode) }
                                .testTag("channel_series_${episodes.first().video.seriesId}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = stringResource(R.string.channel_series_episodes_count, episodes.size),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = stringResource(R.string.action_play_all),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        onSaveSeriesAsPlaylist(title, episodes) { _ ->
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.series_saved_toast),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("channel_save_series_${episodes.first().video.seriesId}")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_save_series))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

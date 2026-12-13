package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotInterested
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Button
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.ChannelRecord
import com.example.data.model.VideoWithChannel
import com.example.sync.ServerConnectionStatus
import java.util.Locale
import kotlin.math.abs

val OneUiCardShape = RoundedCornerShape(24.dp)

object FormatUtils {
    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSec = durationMs / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatCompactCount(count: Long): String {
        return when {
            count >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", count / 1_000_000_000.0)
            count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
            count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
            else -> count.toString()
        }
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", safe / 1_073_741_824.0)
            safe >= 1_048_576L -> String.format(Locale.US, "%.1f MB", safe / 1_048_576.0)
            safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }

    fun formatUploadDate(uploadDate: String?): String? {
        if (uploadDate == null || uploadDate.length != 8) return null
        return "${uploadDate.substring(0, 4)}-${uploadDate.substring(4, 6)}-${uploadDate.substring(6, 8)}"
    }

    /**
     * §7.13.2 Deterministic fallback avatar color derived from channel_id.
     */
    fun avatarColorForChannelId(channelId: String): Color {
        val palette = listOf(
            Color(0xFFD92D20),
            Color(0xFFDC6803),
            Color(0xFF039855),
            Color(0xFF0086C9),
            Color(0xFF444CE7),
            Color(0xFF7F56D9),
            Color(0xFFC11574),
            Color(0xFF0E9384)
        )
        val idx = (channelId.hashCode() and 0x7fffffff) % palette.size
        return palette[idx]
    }
}

@Composable
fun ChannelAvatar(
    channelId: String,
    channelName: String,
    avatarUrl: String?,
    hasAvatar: Boolean,
    imageLoader: ImageLoader,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier
) {
    val bgColor = remember(channelId) { FormatUtils.avatarColorForChannelId(channelId) }
    val initial = remember(channelName) {
        channelName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
        if (hasAvatar && !avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(avatarUrl)
                    .crossfade(true)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = channelName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun ChannelSearchCard(
    channel: ChannelRecord,
    avatarUrl: String?,
    isSubscribed: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onToggleSubscribe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    Surface(
        shape = OneUiCardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .clip(OneUiCardShape)
            .border(
                width = if (isHovered) 1.5.dp else 0.dp,
                color = if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else Color.Transparent,
                shape = OneUiCardShape
            )
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .testTag("search_channel_${channel.channelId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChannelAvatar(
                channelId = channel.channelId,
                channelName = channel.name,
                avatarUrl = avatarUrl,
                hasAvatar = channel.avatarExt != null,
                imageLoader = imageLoader,
                size = 46.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.channel_videos_count, channel.videoCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isSubscribed) {
                OutlinedButton(
                    onClick = onToggleSubscribe,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.testTag("search_subscribe_${channel.channelId}")
                ) {
                    Text(stringResource(R.string.action_subscribed))
                }
            } else {
                Button(
                    onClick = onToggleSubscribe,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.testTag("search_subscribe_${channel.channelId}")
                ) {
                    Text(stringResource(R.string.action_subscribe))
                }
            }
        }
    }
}

@Composable
fun ContinueWatchingCard(
    item: VideoWithChannel,
    thumbnailUrl: String?,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    Surface(
        shape = OneUiCardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .width(220.dp)
            .clip(OneUiCardShape)
            .border(
                width = if (isHovered) 1.5.dp else 0.dp,
                color = if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else Color.Transparent,
                shape = OneUiCardShape
            )
            .hoverable(interactionSource)
            .clickable(enabled = item.isPlayable, onClick = onClick)
            .testTag("continue_card_${item.video.videoId}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (item.video.hasThumbnail && !thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(thumbnailUrl)
                            .crossfade(true)
                            .build(),
                        imageLoader = imageLoader,
                        contentDescription = item.video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.Center)
                    )
                }

                if (item.video.durationMs > 0L) {
                    val ratio = (item.watchPositionMs.toFloat() / item.video.durationMs.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { ratio },
                        color = Color(0xFFFF0000),
                        trackColor = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .align(Alignment.BottomCenter)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = item.video.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoThumbnailCard(
    item: VideoWithChannel,
    thumbnailUrl: String?,
    avatarUrl: String?,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onChannelClick: () -> Unit,
    onLike: () -> Unit = {},
    onWatchLater: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadVideo: () -> Unit = {},
    onNotInterested: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val playable = item.isPlayable
    val isOfflineAvailable = item.hasDownloadVariant || item.hasLocalVariant
    val cardAlpha = if (playable) 1f else 0.45f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(cardAlpha)
            .clip(OneUiCardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = if (isHovered) 1.5.dp else 0.dp,
                color = if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else Color.Transparent,
                shape = OneUiCardShape
            )
            .hoverable(interactionSource)
            .pointerInput(item.video.videoId) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                            menuExpanded = true
                        }
                    }
                }
            }
            .combinedClickable(
                enabled = playable,
                onClick = onClick,
                onLongClick = { menuExpanded = true }
            )
            .testTag("video_card_${item.video.videoId}")
    ) {
        // 16:9 Thumbnail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        ) {
            if (item.video.hasThumbnail && !thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(thumbnailUrl)
                        .crossfade(true)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = item.video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .size(44.dp)
                        .align(Alignment.Center)
                )
            }

            // Origin / Status badges top-left
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!playable) {
                    BadgePill(
                        text = stringResource(R.string.status_unavailable_badge),
                        containerColor = Color.Black.copy(alpha = 0.8f),
                        contentColor = Color(0xFFFFB4AB)
                    )
                } else {
                    if (isOfflineAvailable) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.OfflinePin,
                                    contentDescription = stringResource(R.string.status_downloaded_badge),
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (item.hasDownloadVariant) R.string.status_downloaded_badge
                                        else R.string.status_local_badge
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                    if (item.video.seriesPosition != null) {
                        BadgePill(
                            text = stringResource(R.string.status_series_badge, item.video.seriesPosition),
                            containerColor = Color.Black.copy(alpha = 0.75f),
                            contentColor = Color.White
                        )
                    }
                }
            }

            // Resolution / Codec badge top-right (e.g., "720p AV1", "1080p")
            item.qualityBadgeText?.let { qualityText ->
                Surface(
                    color = Color.Black.copy(alpha = 0.76f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = qualityText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            // Duration badge bottom-right
            if (item.video.durationMs > 0L) {
                Surface(
                    color = Color.Black.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = FormatUtils.formatDuration(item.video.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            // Red watch progress bar at very bottom of thumbnail
            if (item.video.durationMs > 0L && (item.watchPositionMs > 0L || item.watchCompleted)) {
                val ratio = if (item.watchCompleted) 1f else {
                    (item.watchPositionMs.toFloat() / item.video.durationMs.toFloat()).coerceIn(0f, 1f)
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    color = Color(0xFFFF0000),
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .align(Alignment.BottomCenter)
                )
            }
        }

        // Metadata row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onChannelClick),
                contentAlignment = Alignment.Center
            ) {
                ChannelAvatar(
                    channelId = item.video.channelId,
                    channelName = item.channelName,
                    avatarUrl = avatarUrl,
                    hasAvatar = item.channelAvatarExt != null,
                    imageLoader = imageLoader,
                    size = 38.dp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.video.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val metaParts = buildList {
                    add(item.channelName)
                    item.video.viewCount?.let {
                        add(stringResource(R.string.video_views_format, FormatUtils.formatCompactCount(it)))
                    }
                    FormatUtils.formatUploadDate(item.video.uploadDate)?.let { add(it) }
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("video_menu_${item.video.videoId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.action_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.ThumbUp, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_like)) },
                        onClick = {
                            menuExpanded = false
                            onLike()
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.WatchLater, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_watch_later)) },
                        onClick = {
                            menuExpanded = false
                            onWatchLater()
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_add_to_playlist)) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist()
                        }
                    )
                    if (!item.hasDownloadVariant && item.video.inServerCatalog) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                            text = { Text(stringResource(R.string.action_download_offline)) },
                            onClick = {
                                menuExpanded = false
                                onDownloadVideo()
                            }
                        )
                    }
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.NotInterested, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_not_interested)) },
                        onClick = {
                            menuExpanded = false
                            onNotInterested()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ConnectionStatusPill(
    status: ServerConnectionStatus,
    isSyncing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (labelRes, dotColor) = when {
        isSyncing -> R.string.pill_syncing to MaterialTheme.colorScheme.primary
        status is ServerConnectionStatus.Online -> R.string.pill_lan_connected to Color(0xFF22C55E)
        status is ServerConnectionStatus.Offline -> R.string.pill_offline to Color(0xFFF59E0B)
        status is ServerConnectionStatus.AuthRevoked || status is ServerConnectionStatus.VersionUnsupported ->
            R.string.pill_offline to MaterialTheme.colorScheme.error
        else -> R.string.pill_unpaired to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isHovered) 0.92f else 0.72f),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = if (isHovered) 1.dp else 0.dp,
                color = if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.Transparent,
                shape = RoundedCornerShape(20.dp)
            )
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .testTag("connection_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isSyncing) {
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = null,
                    tint = dotColor,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun ConnectionStatusBanner(
    status: ServerConnectionStatus,
    isSyncing: Boolean,
    onPairClick: () -> Unit,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (status) {
        is ServerConnectionStatus.Online -> {
            if (isSyncing) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.status_syncing),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        is ServerConnectionStatus.Offline -> {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.status_offline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetrySync) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
            }
        }
        ServerConnectionStatus.VersionUnsupported -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.status_version_unsupported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
        ServerConnectionStatus.AuthRevoked -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.status_auth_revoked),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onPairClick) {
                        Text(stringResource(R.string.action_pair_server))
                    }
                }
            }
        }
        ServerConnectionStatus.Unpaired -> Unit
    }
}

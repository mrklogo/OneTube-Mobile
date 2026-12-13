package com.example.ui.screens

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.example.R
import com.example.core.ContractConstants
import com.example.data.model.PlaylistRecord
import com.example.data.model.VideoWithChannel
import com.example.domain.HomeCategory
import com.example.sync.ServerConnectionStatus
import com.example.ui.MainUiState
import com.example.ui.components.ChannelSearchCard
import com.example.ui.components.ConnectionStatusBanner
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.OneUiCardShape
import com.example.ui.components.VideoThumbnailCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: MainUiState,
    connectionStatus: ServerConnectionStatus,
    isSyncing: Boolean,
    isRefreshing: Boolean,
    imageLoader: ImageLoader,
    searchFocusRequester: FocusRequester,
    buildThumbnailUrl: (String) -> String?,
    buildAvatarUrl: (String) -> String?,
    onSearchQueryChange: (String) -> Unit,
    onSelectCategory: (HomeCategory) -> Unit,
    onVideoClick: (VideoWithChannel) -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onLikeVideo: (String) -> Unit,
    onWatchLater: (String) -> Unit,
    onAddToPlaylistRequest: (String) -> Unit,
    onDownloadVideo: (String) -> Unit,
    onNotInterested: (String) -> Unit,
    onOpenPairing: () -> Unit,
    onPickLocalFolder: () -> Unit,
    onSyncNow: () -> Unit,
    onPullToRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isServerOnline = connectionStatus is ServerConnectionStatus.Online
    val isFirstRunUnconfigured = uiState.syncState?.serverId.isNullOrBlank() && uiState.localRoots.isEmpty()
    val categories = buildList {
        add(HomeCategory.ALL)
        add(HomeCategory.SUBSCRIBED)
        add(HomeCategory.GAMING)
        add(HomeCategory.HISTORY)
        add(HomeCategory.NEWS)
        add(HomeCategory.OTHER)
        if (!isServerOnline) {
            add(HomeCategory.OFFLINE_ONLY)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
    ) {
        // Edge-to-edge top bar with statusBarsPadding & 16.dp safezone; clickable status pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.action_search)
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("home_clear_search")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_clear_search)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester)
                    .testTag("home_search_input")
            )

            ConnectionStatusPill(
                status = connectionStatus,
                isSyncing = isSyncing,
                onClick = onOpenPairing
            )
        }

        // Category chips directly below Home top bar (hidden while typing search)
        if (uiState.searchQuery.isBlank()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_category_chips")
            ) {
                items(categories, key = { it.name }) { category ->
                    val selected = uiState.selectedCategory == category
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCategory(category) },
                        label = { Text(categoryLabel(category)) },
                        shape = RoundedCornerShape(18.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("category_chip_${category.prefKey}")
                    )
                }
            }
        }

        ConnectionStatusBanner(
            status = connectionStatus,
            isSyncing = isSyncing,
            onPairClick = onOpenPairing,
            onRetrySync = onSyncNow
        )

        if (uiState.searchQuery.isNotBlank()) {
            HomeSearchResultsContent(
                uiState = uiState,
                imageLoader = imageLoader,
                buildThumbnailUrl = buildThumbnailUrl,
                buildAvatarUrl = buildAvatarUrl,
                onVideoClick = onVideoClick,
                onChannelClick = onChannelClick,
                onToggleSubscribe = onToggleSubscribe,
                onPlaylistClick = onPlaylistClick,
                onLikeVideo = onLikeVideo,
                onWatchLater = onWatchLater,
                onAddToPlaylistRequest = onAddToPlaylistRequest,
                onDownloadVideo = onDownloadVideo,
                onNotInterested = onNotInterested,
                modifier = Modifier.weight(1f)
            )
        } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing || isSyncing,
                onRefresh = onPullToRefresh,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (uiState.homeVideos.isEmpty() && uiState.continueWatching.isEmpty()) {
                    HomeEmptyState(
                        isFirstRunUnconfigured = isFirstRunUnconfigured,
                        isCategoryFiltered = uiState.selectedCategory != HomeCategory.ALL,
                        onOpenPairing = onOpenPairing,
                        onPickLocalFolder = onPickLocalFolder,
                        onResetCategory = { onSelectCategory(HomeCategory.ALL) },
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val columns = when {
                            maxWidth >= 1200.dp -> 4
                            maxWidth >= 860.dp -> 3
                            maxWidth >= 560.dp -> 2
                            else -> 1
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 120.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding()
                                .testTag("home_video_grid")
                        ) {
                            if (uiState.continueWatching.isNotEmpty() && uiState.selectedCategory == HomeCategory.ALL) {
                                item(
                                    key = "section_continue_watching",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = stringResource(R.string.home_section_continue_watching),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            items(
                                                items = uiState.continueWatching,
                                                key = { "cw_${it.video.videoId}" }
                                            ) { item ->
                                                ContinueWatchingCard(
                                                    item = item,
                                                    thumbnailUrl = buildThumbnailUrl(item.video.videoId),
                                                    imageLoader = imageLoader,
                                                    onClick = { onVideoClick(item) }
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                }
                            }

                            items(
                                items = uiState.homeVideos,
                                key = { it.video.videoId }
                            ) { item ->
                                VideoThumbnailCard(
                                    item = item,
                                    thumbnailUrl = buildThumbnailUrl(item.video.videoId),
                                    avatarUrl = buildAvatarUrl(item.video.channelId),
                                    imageLoader = imageLoader,
                                    onClick = { onVideoClick(item) },
                                    onChannelClick = { onChannelClick(item.video.channelId) },
                                    onLike = { onLikeVideo(item.video.videoId) },
                                    onWatchLater = { onWatchLater(item.video.videoId) },
                                    onAddToPlaylist = { onAddToPlaylistRequest(item.video.videoId) },
                                    onDownloadVideo = { onDownloadVideo(item.video.videoId) },
                                    onNotInterested = { onNotInterested(item.video.videoId) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSearchResultsContent(
    uiState: MainUiState,
    imageLoader: ImageLoader,
    buildThumbnailUrl: (String) -> String?,
    buildAvatarUrl: (String) -> String?,
    onVideoClick: (VideoWithChannel) -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onLikeVideo: (String) -> Unit,
    onWatchLater: (String) -> Unit,
    onAddToPlaylistRequest: (String) -> Unit,
    onDownloadVideo: (String) -> Unit,
    onNotInterested: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val noResults = uiState.searchChannels.isEmpty() &&
        uiState.homeVideos.isEmpty() &&
        uiState.searchPlaylists.isEmpty()

    if (noResults) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = stringResource(R.string.empty_search_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.empty_search_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag("home_search_results")
    ) {
        // 1. Channels section at the very top of search results
        if (uiState.searchChannels.isNotEmpty()) {
            item(key = "search_header_channels") {
                Text(
                    text = stringResource(R.string.search_section_channels),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(uiState.searchChannels, key = { "ch_${it.channelId}" }) { ch ->
                val isSub = ch.channelId in uiState.subscribedChannelIds
                ChannelSearchCard(
                    channel = ch,
                    avatarUrl = buildAvatarUrl(ch.channelId),
                    isSubscribed = isSub,
                    imageLoader = imageLoader,
                    onClick = { onChannelClick(ch.channelId) },
                    onToggleSubscribe = { onToggleSubscribe(ch.channelId, isSub) }
                )
            }
        }

        // 2. Matching Videos section (FTS5)
        if (uiState.homeVideos.isNotEmpty()) {
            item(key = "search_header_videos") {
                Text(
                    text = stringResource(R.string.search_section_videos),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(uiState.homeVideos, key = { "vid_${it.video.videoId}" }) { item ->
                VideoThumbnailCard(
                    item = item,
                    thumbnailUrl = buildThumbnailUrl(item.video.videoId),
                    avatarUrl = buildAvatarUrl(item.video.channelId),
                    imageLoader = imageLoader,
                    onClick = { onVideoClick(item) },
                    onChannelClick = { onChannelClick(item.video.channelId) },
                    onLike = { onLikeVideo(item.video.videoId) },
                    onWatchLater = { onWatchLater(item.video.videoId) },
                    onAddToPlaylist = { onAddToPlaylistRequest(item.video.videoId) },
                    onDownloadVideo = { onDownloadVideo(item.video.videoId) },
                    onNotInterested = { onNotInterested(item.video.videoId) }
                )
            }
        }

        // 3. Matching Playlists section
        if (uiState.searchPlaylists.isNotEmpty()) {
            item(key = "search_header_playlists") {
                Text(
                    text = stringResource(R.string.search_section_playlists),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(uiState.searchPlaylists, key = { "pl_${it.playlistId}" }) { pl ->
                SearchPlaylistRow(
                    playlist = pl,
                    onClick = { onPlaylistClick(pl.playlistId) }
                )
            }
        }
    }
}

@Composable
private fun SearchPlaylistRow(
    playlist: PlaylistRecord,
    onClick: () -> Unit
) {
    val displayTitle = if (playlist.playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID) {
        stringResource(R.string.playlist_watch_later_default)
    } else playlist.title

    Surface(
        shape = OneUiCardShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiCardShape)
            .clickable(onClick = onClick)
            .testTag("search_playlist_${playlist.playlistId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (playlist.description.isNotBlank()) {
                    Text(
                        text = playlist.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeEmptyState(
    isFirstRunUnconfigured: Boolean,
    isCategoryFiltered: Boolean,
    onOpenPairing: () -> Unit,
    onPickLocalFolder: () -> Unit,
    onResetCategory: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isFirstRunUnconfigured && !isCategoryFiltered) {
            Surface(
                shape = OneUiCardShape,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .testTag("home_welcome_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lan,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = stringResource(R.string.welcome_card_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.welcome_card_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onOpenPairing,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("empty_home_pair_button")
                    ) {
                        Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_pair_pc_server))
                    }
                    OutlinedButton(
                        onClick = onPickLocalFolder,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("empty_home_local_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_choose_local_folder))
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Lan,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(54.dp)
                )
                Text(
                    text = stringResource(
                        if (isCategoryFiltered) R.string.empty_category_title else R.string.empty_home_title
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(
                        if (isCategoryFiltered) R.string.empty_category_subtitle else R.string.empty_home_subtitle
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (isCategoryFiltered) {
                    Button(onClick = onResetCategory) {
                        Text(stringResource(R.string.category_all))
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onOpenPairing,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("empty_home_pair_button")
                        ) {
                            Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_pair_pc_server))
                        }
                        OutlinedButton(
                            onClick = onPickLocalFolder,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("empty_home_local_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_choose_local_folder))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun categoryLabel(category: HomeCategory): String {
    return when (category) {
        HomeCategory.ALL -> stringResource(R.string.category_all)
        HomeCategory.SUBSCRIBED -> stringResource(R.string.category_subscribed)
        HomeCategory.GAMING -> stringResource(R.string.category_gaming)
        HomeCategory.HISTORY -> stringResource(R.string.category_history)
        HomeCategory.NEWS -> stringResource(R.string.category_news)
        HomeCategory.OTHER -> stringResource(R.string.category_other)
        HomeCategory.OFFLINE_ONLY -> stringResource(R.string.category_offline_only)
    }
}

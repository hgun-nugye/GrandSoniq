package ntu.ntth.grandsoniq.feature.library.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.common.LocalAudioPermissionHelper
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.LocalDeviceSong
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.ErrorStateView
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomNavBar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHeader
import ntu.ntth.grandsoniq.core.ui.LibraryLoadingSkeleton
import ntu.ntth.grandsoniq.core.ui.MainNavTab
import ntu.ntth.grandsoniq.core.ui.MiniPlayerBar
import ntu.ntth.grandsoniq.core.ui.OfflineEmptyState
import ntu.ntth.grandsoniq.core.ui.SongListItem
import ntu.ntth.grandsoniq.core.ui.SongSkeleton
import ntu.ntth.grandsoniq.feature.library.viewmodel.LibraryFilter
import ntu.ntth.grandsoniq.feature.library.viewmodel.LibraryUiState
import ntu.ntth.grandsoniq.feature.library.viewmodel.LibraryViewModel
import ntu.ntth.grandsoniq.feature.offline.data.StorageManager
import ntu.ntth.grandsoniq.feature.player.service.PlaybackUiSnapshot
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqArtworkBg
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.text.Normalizer
import java.util.regex.Pattern


@Composable
fun LibraryScreen(
    playbackSnapshot: PlaybackUiSnapshot,
    onPlaylistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onOpenOffline: () -> Unit = {},
    onOpenAuth: () -> Unit = {},
    onAvatarClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAccountDialog by remember { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onSystemLocalPermissionResult(granted)
    }

    val requestOrOpenSettings: () -> Unit = {
        val canAskSystem = !state.hasAskedSystemLocalPermission ||
            LocalAudioPermissionHelper.shouldShowRationale(context)
        if (canAskSystem) {
            viewModel.markSystemLocalPermissionAsked()
            audioPermissionLauncher.launch(LocalAudioPermissionHelper.requiredPermission())
        } else {
            viewModel.dismissLocalPermissionDialog(markDenied = false)
            LocalAudioPermissionHelper.openAppPermissionSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.syncLocalPermissionOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showFeedback(msg)
            viewModel.clearFeedback()
        }
    }

    LaunchedEffect(state.newlyCreatedPlaylistId) {
        val createdId = state.newlyCreatedPlaylistId ?: return@LaunchedEffect
        viewModel.consumeNewlyCreatedPlaylist()
        onPlaylistClick(createdId)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        val listState = rememberLazyListState()
        androidx.compose.runtime.LaunchedEffect(resetTrigger) {
            if (resetTrigger > 0) {
                if (state.isSearchActive) {
                    viewModel.toggleSearch()
                }
                listState.animateScrollToItem(0)
            }
        }
        LibraryContent(
            state = state,
            currentPlayingSongId = playbackSnapshot.currentSong?.id,
            onToggleSearch = viewModel::toggleSearch,
            onSearchQueryChange = viewModel::onSearchQueryChange,
            onFilterSelect = viewModel::selectFilter,
            onOpenCreatePlaylist = { viewModel.setCreatePlaylistDialogVisible(true) },
            onRetry = viewModel::refresh,
            onPlayFavorites = viewModel::playFavorites,
            onPlaySong = viewModel::playSong,
            onPlayLocalSong = { song -> viewModel.playLocalSong(song) },
            onToggleFavoriteSong = viewModel::toggleFavoriteSong,
            onScanLocal = viewModel::onScanLocalActionClicked,
            onRequestLocalPermission = requestOrOpenSettings,
            onOpenAppSettings = { LocalAudioPermissionHelper.openAppPermissionSettings(context) },
            onPlaylistClick = onPlaylistClick,
            onAlbumClick = onAlbumClick,
            onArtistClick = onArtistClick,
            onOpenOffline = onOpenOffline,
            listState = listState,
            onAvatarClick = {
                if (onAvatarClick != null) {
                    onAvatarClick()
                } else if (state.isSignedIn) {
                    showAccountDialog = true
                } else {
                    onOpenAuth()
                }
            }
        )

        GrandSoniqSnackbarHost(
            hostState = snackbarHostState,
            showIcon = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }

    if (state.showLocalPermissionDialog) {
        LocalMusicPermissionDialog(
            permanentlyDenied = state.hasAskedSystemLocalPermission &&
                !LocalAudioPermissionHelper.shouldShowRationale(context),
            onDismiss = { viewModel.dismissLocalPermissionDialog(markDenied = true) },
            onConfirm = requestOrOpenSettings
        )
    }

    if (state.showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            isSubmitting = state.isCreatingPlaylist,
            onDismiss = { viewModel.setCreatePlaylistDialogVisible(false) },
            onConfirm = viewModel::createPlaylist
        )
    }

    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            containerColor = GrandSoniqPanel,
            titleContentColor = GrandSoniqTextPrimary,
            textContentColor = GrandSoniqTextMuted,
            title = {
                Text(
                    text = state.user.displayName.ifBlank { stringResource(R.string.library_account_title) },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val userEmail = state.user.email.trim()
                    if (userEmail.isNotEmpty()) {
                        Text(
                            text = userEmail,
                            fontSize = 13.sp
                        )
                    }
                    TextButton(
                        onClick = {
                            showAccountDialog = false
                            onOpenAuth()
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.library_switch_account), color = GrandSoniqAccent)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccountDialog = false
                        viewModel.signOut()
                    }
                ) {
                    Text(
                        stringResource(R.string.common_sign_out),
                        color = GrandSoniqAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text(stringResource(R.string.common_close), color = GrandSoniqTextMuted)
                }
            }
        )
    }
}

@Composable
internal fun LibraryContent(
    state: LibraryUiState,
    currentPlayingSongId: String?,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelect: (LibraryFilter) -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onRetry: () -> Unit,
    onPlayFavorites: () -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onPlayLocalSong: (LocalDeviceSong) -> Unit,
    onToggleFavoriteSong: (Song) -> Unit,
    onScanLocal: () -> Unit,
    onRequestLocalPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onOpenOffline: () -> Unit = {},
    onAvatarClick: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val query = remember(state.searchQuery) { state.searchQuery.removeAccents() }

    val filteredPlaylists = remember(state.playlists, query) {
        if (query.isEmpty()) state.playlists
        else state.playlists.filter {
            it.name.removeAccents().contains(query) ||
                it.ownerName.removeAccents().contains(query)
        }
    }
    val filteredAlbums = remember(state.savedAlbums, query) {
        if (query.isEmpty()) state.savedAlbums
        else state.savedAlbums.filter {
            it.title.removeAccents().contains(query) ||
                it.artistName.removeAccents().contains(query)
        }
    }
    val filteredArtists = remember(state.followingArtists, query) {
        if (query.isEmpty()) state.followingArtists
        else state.followingArtists.filter {
            it.name.removeAccents().contains(query)
        }
    }
    val filteredFavorites = remember(state.favoriteSongs, query) {
        if (query.isEmpty()) state.favoriteSongs
        else state.favoriteSongs.filter {
            it.title.removeAccents().contains(query) ||
                it.artistName.removeAccents().contains(query)
        }
    }
    val filteredRecent = remember(state.recentSongs, query) {
        if (query.isEmpty()) state.recentSongs
        else state.recentSongs.filter {
            it.title.removeAccents().contains(query) ||
                it.artistName.removeAccents().contains(query)
        }
    }
    val filteredLocal = remember(state.localDeviceSongs, query) {
        if (query.isEmpty()) state.localDeviceSongs
        else state.localDeviceSongs.filter {
            it.title.removeAccents().contains(query) ||
                it.artistName.removeAccents().contains(query)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        GrandSoniqHeader(
            title = stringResource(R.string.nav_library),
            modifier = Modifier.align(Alignment.CenterHorizontally),
            avatar = {
                GrandSoniqArtwork(
                    url = state.user.avatarUrl,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onAvatarClick),
                    shape = CircleShape,
                    fallbackIcon = Icons.Rounded.Person,
                    iconSizeFraction = 0.55f
                )
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {

                    IconButton(onClick = onToggleSearch) {
                        Icon(
                            imageVector = if (state.isSearchActive) Icons.Filled.Close else Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.library_search_desc),
                            tint = GrandSoniqTextPrimary
                        )
                    }
                    IconButton(onClick = onOpenCreatePlaylist) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.library_create_playlist_desc),
                            tint = GrandSoniqTextPrimary
                        )
                    }
                }
            }
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {

        if (state.isSearchActive) {
            item {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = {
                        Text(
                            stringResource(R.string.library_search_placeholder),
                            color = GrandSoniqTextMuted
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = GrandSoniqTextMuted)
                    },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.common_delete),
                                    tint = GrandSoniqTextMuted
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GrandSoniqAccent,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedContainerColor = GrandSoniqPanel,
                        unfocusedContainerColor = GrandSoniqPanel,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary,
                        cursorColor = GrandSoniqAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryFilter.entries) { filter ->
                    val selected = filter == state.selectedFilter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) GrandSoniqAccent else GrandSoniqPanel)
                            .clickable { onFilterSelect(filter) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(filter.labelRes),
                            color = if (selected) GrandSoniqOnAccent else GrandSoniqTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (state.isLoading && !state.hasAnyContent && state.selectedFilter != LibraryFilter.LOCAL) {
            item {
                LibraryLoadingSkeleton(
                    showRoundItems = state.selectedFilter == LibraryFilter.ALL ||
                        state.selectedFilter == LibraryFilter.ARTISTS,
                    showSquareItems = state.selectedFilter != LibraryFilter.ARTISTS,
                    songOnly = state.selectedFilter == LibraryFilter.FAVORITES,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            return@LazyColumn
        }

        val showAll = state.selectedFilter == LibraryFilter.ALL

        if (state.errorMessage != null && state.selectedFilter != LibraryFilter.LOCAL) {
            if (showAll) {
                item {
                    DownloadsSummaryCard(
                        downloadedCount = state.downloadedCount,
                        downloadingCount = state.downloadingCount,
                        downloadedBytes = state.downloadedBytes,
                        onClick = onOpenOffline
                    )
                }
            }
            item {
                if (state.isOfflineError) {
                    OfflineEmptyState(
                        onOpenDownloads = onOpenOffline,
                        onRetry = onRetry,
                        title = stringResource(R.string.library_offline_title),
                        subtitle = stringResource(R.string.library_offline_subtitle)
                    )
                } else {
                    ErrorStateView(
                        message = state.errorMessage,
                        onRetry = onRetry,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            return@LazyColumn
        }

        if (showAll || state.selectedFilter == LibraryFilter.FAVORITES) {
            item {
                LikedSongsCard(
                    count = state.favoriteSongs.size,
                    onClick = {
                        if (showAll) onFilterSelect(LibraryFilter.FAVORITES) else onPlayFavorites()
                    },
                    onPlay = onPlayFavorites
                )
            }
        }

        if (showAll) {
            item {
                DownloadsSummaryCard(
                    downloadedCount = state.downloadedCount,
                    downloadingCount = state.downloadingCount,
                    downloadedBytes = state.downloadedBytes,
                    onClick = onOpenOffline
                )
            }
        }

        if (showAll || state.selectedFilter == LibraryFilter.PLAYLISTS) {
            item {
                LibrarySectionHeader(
                    title = stringResource(R.string.library_filter_playlists),
                    trailingAction = stringResource(R.string.library_create_new_action),
                    onTrailingClick = onOpenCreatePlaylist
                )
            }
            if (filteredPlaylists.isEmpty()) {
                item {
                    EmptyFilterMessage(
                        if (query.isNotBlank()) {
                            stringResource(R.string.library_empty_playlist_filter)
                        } else {
                            stringResource(R.string.library_empty_playlist)
                        }
                    )
                }
            } else {
                items(filteredPlaylists, key = { "pl_${it.id}" }) { playlist ->
                    PlaylistRowItem(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist.id) }
                    )
                }
            }
        }

        if ((showAll || state.selectedFilter == LibraryFilter.ALBUMS) && filteredAlbums.isNotEmpty()) {
            item { LibrarySectionHeader(title = stringResource(R.string.library_section_saved_albums)) }
            items(filteredAlbums, key = { "alb_${it.id}" }) { album ->
                AlbumRowItem(
                    album = album,
                    onClick = { onAlbumClick(album.id) }
                )
            }
        }

        if ((showAll || state.selectedFilter == LibraryFilter.ARTISTS) && filteredArtists.isNotEmpty()) {
            item { LibrarySectionHeader(title = stringResource(R.string.library_section_following_artists)) }
            items(filteredArtists, key = { "art_${it.id}" }) { artist ->
                ArtistRowItem(
                    artist = artist,
                    onClick = { onArtistClick(artist.id) }
                )
            }
        }

        if (state.selectedFilter == LibraryFilter.FAVORITES) {
            if (filteredFavorites.isEmpty()) {
                item {
                    EmptyFilterMessage(stringResource(R.string.library_empty_favorites))
                }
            } else {
                items(filteredFavorites, key = { "fav_${it.id}" }) { song ->
                    val downloaded = song.id in state.downloadedSongIds
                    SongListItem(
                        song = song,
                        isPlaying = song.id == currentPlayingSongId,
                        isDownloaded = downloaded,
                        onClick = { onPlaySong(song, filteredFavorites) },
                        onMoreClick = { onToggleFavoriteSong(song) }
                    )
                }
            }
        }

        if (showAll && filteredRecent.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.library_recent_title),
                        color = GrandSoniqTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            items(filteredRecent.take(8), key = { "rec_${it.id}" }) { song ->
                val downloaded = song.id in state.downloadedSongIds
                SongListItem(
                    song = song,
                    isPlaying = song.id == currentPlayingSongId,
                    isDownloaded = downloaded,
                    onClick = { onPlaySong(song, filteredRecent) },
                    onMoreClick = { onToggleFavoriteSong(song) }
                )
            }
        }

        if (state.selectedFilter == LibraryFilter.LOCAL) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = GrandSoniqAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.library_local_title, filteredLocal.size),
                            color = GrandSoniqTextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = onScanLocal,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GrandSoniqElevated,
                            contentColor = GrandSoniqAccent
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (state.hasLocalAudioPermission) {
                                stringResource(R.string.library_scan_device)
                            } else {
                                stringResource(R.string.library_grant_permission)
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (!state.hasLocalAudioPermission) {
                item {
                    LocalMusicPermissionCard(
                        isPreviouslyDenied = state.isLocalPermissionDenied,
                        onRequestPermission = onRequestLocalPermission,
                        onOpenSettings = onOpenAppSettings
                    )
                }
            } else if (state.isScanningLocal && filteredLocal.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        repeat(5) {
                            SongSkeleton(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                artworkSize = 46.dp
                            )
                        }
                    }
                }
            } else if (filteredLocal.isEmpty()) {
                item {
                    EmptyFilterMessage(
                        if (state.hasScannedLocal) {
                            stringResource(R.string.library_local_empty_found)
                        } else {
                            stringResource(R.string.library_local_empty_prompt)
                        }
                    )
                }
            } else {
                items(filteredLocal, key = { "loc_${it.localId}" }) { localSong ->
                    val isPlaying = currentPlayingSongId == "local_${localSong.localId}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayLocalSong(localSong) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(GrandSoniqArtworkBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = GrandSoniqAccent
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = localSong.title,
                                color = if (isPlaying) GrandSoniqAccent else GrandSoniqTextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${localSong.artistName} · ${DateTimeUtils.formatTrackDuration(localSong.durationMs)}",
                                color = GrandSoniqTextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isPlaying) {
                            Icon(
                                imageVector = Icons.Filled.Equalizer,
                                contentDescription = stringResource(R.string.common_playing),
                                tint = GrandSoniqAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
private fun String.removeAccents(): String {
    val normalized = Normalizer.normalize(this, Normalizer.Form.NFD)
    val pattern = Pattern.compile("\\p{InCombiningDiacriticalMarks}+")
    return pattern.matcher(normalized)
        .replaceAll("")
        .replace('đ', 'd')
        .replace('Đ', 'D')
        .lowercase()
        .trim()
}

@Composable
internal fun LocalMusicPermissionDialog(
    permanentlyDenied: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = {
            Text(
                text = stringResource(R.string.library_local_perm_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = if (permanentlyDenied) {
                    stringResource(R.string.library_local_perm_permanently_denied)
                } else {
                    stringResource(R.string.library_local_perm_rationale)
                },
                color = GrandSoniqTextPrimary,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent
                )
            ) {
                Text(
                    text = if (permanentlyDenied) {
                        stringResource(R.string.library_open_settings)
                    } else {
                        stringResource(R.string.library_allow)
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_later), color = GrandSoniqTextMuted)
            }
        }
    )
}

@Composable
private fun LocalMusicPermissionCard(
    isPreviouslyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(GrandSoniqPanel)
            .border(1.dp, GrandSoniqDivider, RoundedCornerShape(16.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(GrandSoniqElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = if (isPreviouslyDenied) {
                    stringResource(R.string.library_local_card_title_denied)
                } else {
                    stringResource(R.string.library_local_card_title_needed)
                },
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Text(
            text = stringResource(R.string.library_local_card_desc),
            color = GrandSoniqTextMuted,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    stringResource(R.string.library_grant_permission),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GrandSoniqTextPrimary)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.library_settings_btn), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun LikedSongsCard(
    count: Int,
    onClick: () -> Unit,
    onPlay: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GrandSoniqPanel)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(GrandSoniqElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(26.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.library_liked_songs_title),
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.home_album_tracks_count, count),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp
            )
        }
        if (count > 0) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(GrandSoniqAccent)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.library_play_liked_desc),
                    tint = GrandSoniqOnAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun DownloadsSummaryCard(
    downloadedCount: Int,
    downloadingCount: Int,
    downloadedBytes: Long,
    onClick: () -> Unit
) {
    val countText = stringResource(R.string.home_album_tracks_count, downloadedCount)
    val downloadingText = if (downloadingCount > 0) {
        stringResource(R.string.library_downloading_inline, downloadingCount)
    } else {
        ""
    }
    val subtitle = buildString {
        append(countText)
        if (downloadedBytes > 0L) {
            append(" · ")
            append(StorageManager.formatSize(downloadedBytes))
        }
        append(downloadingText)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GrandSoniqPanel)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(GrandSoniqElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(26.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.library_downloaded_music_title),
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = stringResource(R.string.library_open_downloads_desc),
            tint = GrandSoniqTextMuted,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun LibrarySectionHeader(
    title: String,
    trailingAction: String? = null,
    onTrailingClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = GrandSoniqTextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        if (trailingAction != null && onTrailingClick != null) {
            Text(
                text = trailingAction,
                color = GrandSoniqAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onTrailingClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun PlaylistRowItem(
    playlist: Playlist,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GrandSoniqArtwork(
            url = playlist.coverUrl,
            modifier = Modifier.size(56.dp),
            shape = RoundedCornerShape(10.dp),
            fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = playlist.name,
                color = GrandSoniqTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (playlist.isCollaborative) {
                    Icon(
                        imageVector = Icons.Outlined.Group,
                        contentDescription = stringResource(R.string.library_collab_desc),
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                val visibilityLabel = stringResource(
                    if (playlist.isPublic) R.string.playlist_visibility_public else R.string.playlist_visibility_private
                )
                Icon(
                    imageVector = if (playlist.isPublic) Icons.Outlined.Public else Icons.Outlined.Lock,
                    contentDescription = visibilityLabel,
                    tint = GrandSoniqTextMuted,
                    modifier = Modifier.size(13.dp)
                )
                val countLabel = stringResource(R.string.home_playlist_songs_count, playlist.songIds.size)
                Text(
                    text = "$visibilityLabel · $countLabel",
                    color = GrandSoniqTextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = GrandSoniqTextMuted
        )
    }
}

@Composable
private fun AlbumRowItem(
    album: Album,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GrandSoniqArtwork(
            url = album.coverUrl,
            modifier = Modifier.size(56.dp),
            shape = RoundedCornerShape(10.dp),
            fallbackIcon = Icons.Rounded.Album
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = album.title,
                color = GrandSoniqTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.library_album_subtitle, album.artistName, album.songIds.size),
                color = GrandSoniqTextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = GrandSoniqTextMuted
        )
    }
}

@Composable
private fun ArtistRowItem(
    artist: Artist,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GrandSoniqArtwork(
            url = artist.avatarUrl,
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            fallbackIcon = Icons.Rounded.Person
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = artist.name,
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (artist.isVerified) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = stringResource(R.string.album_verified_artist_desc),
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Text(
                text = stringResource(
                    R.string.library_artist_subtitle,
                    DateTimeUtils.formatFollowerCount(LocalContext.current, artist.followerCount)
                ),
                color = GrandSoniqTextMuted,
                fontSize = 12.sp
            )
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = GrandSoniqTextMuted
        )
    }
}

@Composable
private fun EmptyFilterMessage(text: String) {
    Text(
        text = text,
        color = GrandSoniqTextMuted,
        fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, heightDp = 820)
@Composable
private fun LibraryScreenPreview() {
    val sampleSongs = listOf(
        Song(id = "s1", title = "Sau cơn mưa", artistName = "An Nhiên", duration = 225_000L),
        Song(id = "s2", title = "Đèn phố", artistName = "Hải Nam", duration = 210_000L)
    )
    val sampleState = LibraryUiState(
        isLoading = false,
        user = User(uid = "u1", displayName = "Minh Anh"),
        playlists = listOf(
            Playlist(
                id = "pl_1",
                name = "Đường về nhà",
                ownerName = "Minh Anh",
                songIds = List(14) { "s$it" },
                isCollaborative = true
            ),
            Playlist(
                id = "pl_2",
                name = "Nhạc chill code đêm",
                ownerName = "GrandSoniq",
                songIds = List(20) { "s$it" }
            )
        ),
        savedAlbums = listOf(
            Album(id = "alb_1", title = "Phố đêm", artistName = "Hải Nam", songIds = List(8) { "s$it" })
        ),
        followingArtists = listOf(
            Artist(id = "art_1", name = "An Nhiên", followerCount = 124_500L, isVerified = true)
        ),
        favoriteSongs = sampleSongs,
        recentSongs = sampleSongs
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(GrandSoniqBackground)
        ) {
            LibraryContent(
                state = sampleState,
                currentPlayingSongId = "s1",
                onToggleSearch = {},
                onSearchQueryChange = {},
                onFilterSelect = {},
                onOpenCreatePlaylist = {},
                onRetry = {},
                onPlayFavorites = {},
                onPlaySong = { _, _ -> },
                onPlayLocalSong = {},
                onToggleFavoriteSong = {},
                onScanLocal = {},
                onRequestLocalPermission = {},
                onOpenAppSettings = {},
                onPlaylistClick = {},
                onAlbumClick = {},
                onArtistClick = {},
                modifier = Modifier.weight(1f)
            )
            MiniPlayerBar(
                song = sampleSongs.first(),
                isPlaying = true,
                progress = 0.32f,
                onTogglePlayPause = {},
                onNext = {},
                onClick = {}
            )
            GrandSoniqBottomNavBar(
                selectedTab = MainNavTab.LIBRARY,
                onTabSelected = {}
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, heightDp = 820)
@Composable
private fun LibraryLocalPermissionDeniedPreview() {
    val sampleState = LibraryUiState(
        isLoading = false,
        selectedFilter = LibraryFilter.LOCAL,
        hasLocalAudioPermission = false,
        isLocalPermissionDenied = true
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(GrandSoniqBackground)
        ) {
            LibraryContent(
                state = sampleState,
                currentPlayingSongId = null,
                onToggleSearch = {},
                onSearchQueryChange = {},
                onFilterSelect = {},
                onOpenCreatePlaylist = {},
                onRetry = {},
                onPlayFavorites = {},
                onPlaySong = { _, _ -> },
                onPlayLocalSong = {},
                onToggleFavoriteSong = {},
                onScanLocal = {},
                onRequestLocalPermission = {},
                onOpenAppSettings = {},
                onPlaylistClick = {},
                onAlbumClick = {},
                onArtistClick = {}
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514)
@Composable
private fun LocalMusicPermissionDialogPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        LocalMusicPermissionDialog(
            permanentlyDenied = false,
            onDismiss = {},
            onConfirm = {}
        )
    }
}

package ntu.ntth.grandsoniq.feature.discover.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.common.GrandSoniqShareLinks
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.ui.ErrorStateView
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomBar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.MainTab
import ntu.ntth.grandsoniq.core.ui.MiniPlayerBar
import ntu.ntth.grandsoniq.core.ui.PlayerDockLayout
import ntu.ntth.grandsoniq.core.ui.PublisherAvatar
import ntu.ntth.grandsoniq.core.ui.SongListItem
import ntu.ntth.grandsoniq.core.ui.SongSwipeOptionsRow
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.showQueueAddedSnackbar
import ntu.ntth.grandsoniq.feature.discover.viewmodel.AlbumDetailUiState
import ntu.ntth.grandsoniq.feature.discover.viewmodel.AlbumDetailViewModel
import ntu.ntth.grandsoniq.feature.player.service.PlaybackUiSnapshot
import ntu.ntth.grandsoniq.feature.player.ui.PublisherInfoDialog
import ntu.ntth.grandsoniq.feature.player.ui.SongGlassSheet
import ntu.ntth.grandsoniq.feature.player.ui.SongMenuActionItem
import ntu.ntth.grandsoniq.feature.player.ui.SongMenuRequest
import ntu.ntth.grandsoniq.feature.player.ui.SongSheetHeader
import ntu.ntth.grandsoniq.feature.player.ui.PlaylistPickerSheet
import ntu.ntth.grandsoniq.ui.theme.CatalogDetailDesign
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumDetailScreen(
    onOpenSongMenu: (SongMenuRequest) -> Unit,
    playbackSnapshot: PlaybackUiSnapshot,
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit,
    onPremiumRequired: () -> Unit,
    onNavigatePublisher: (String) -> Unit = {},
    viewModel: AlbumDetailViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shareChooser = stringResource(R.string.album_share_chooser)
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var selectedPublisherForDialog by remember { mutableStateOf<Publisher?>(null) }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showFeedback(msg)
            viewModel.clearFeedback()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CatalogDetailDesign.Background)
    ) {
        AlbumDetailContent(
            state = state,
            playbackSnapshot = playbackSnapshot,
            onBack = onBack,
            onRetry = { viewModel.load() },
            onArtistClick = onArtistClick,
            onPublisherClick = { publisher ->
                if (publisher.id.isNotBlank()) {
                    onNavigatePublisher(publisher.id)
                } else {
                    selectedPublisherForDialog = publisher
                }
            },
            onToggleSave = viewModel::toggleSaveAlbum,
            onAddAlbumToPlaylist = viewModel::openPlaylistPicker,
            onToggleDownload = { viewModel.toggleDownloadAlbum(onPremiumRequired) },
            onShare = {
                val shareText = GrandSoniqShareLinks.albumShareText(
                    context = context,
                    title = state.album.title,
                    artistName = state.album.artistName,
                    albumId = state.album.id
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, state.album.title)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                }
                context.startActivity(
                    Intent.createChooser(sendIntent, shareChooser)
                )
            },
            onToggleShuffle = viewModel::toggleShuffle,
            onPlayAll = { viewModel.playAll(shuffle = playbackSnapshot.isShuffle) },
            onSongClick = viewModel::playSong,
            onSongMoreClick = { song ->
                onOpenSongMenu(
                    SongMenuRequest(
                        song = song.copy(
                            publisher = song.publisher ?: state.album.publisher?.takeIf { song.publisherId.isNotBlank() }
                        ),
                        onPlay = { viewModel.playSong(song) },
                        onToggleFavorite = { viewModel.toggleFavoriteSong(song) },
                        onToggleDownload = { viewModel.toggleDownloadSong(song, onPremiumRequired) }
                    )
                )
            },
            onAddSongToQueue = { song ->
                val result = viewModel.enqueueSong(song)
                coroutineScope.launch {
                    showQueueAddedSnackbar(context, snackbarHostState, song, result) {
                        viewModel.undoEnqueueSong(song.id)
                    }
                }
            }
        )

        GrandSoniqSnackbarHost(
            hostState = snackbarHostState,
            showIcon = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = if (playbackSnapshot.currentSong != null) HomeDesign.DockContentPadding
                    else HomeDesign.NavHeight + 12.dp
                )
        )
    }

    if (state.showPlaylistPicker) {
        PlaylistPickerSheet(
            title = stringResource(R.string.album_add_to_playlist),
            playlists = state.editablePlaylists,
            isLoading = state.isLoadingEditablePlaylists || state.isAddingAlbumToPlaylist,
            error = state.playlistPickerError,
            onSelectPlaylist = viewModel::addAlbumToPlaylist,
            onRetry = viewModel::loadEditablePlaylists,
            onDismiss = viewModel::closePlaylistPicker
        )
    }

    selectedPublisherForDialog?.let { publisher ->
        PublisherInfoDialog(
            publisher = publisher,
            onDismiss = { selectedPublisherForDialog = null }
        )
    }
}

@Composable
internal fun AlbumDetailContent(
    state: AlbumDetailUiState,
    playbackSnapshot: PlaybackUiSnapshot,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onArtistClick: (String) -> Unit,
    onToggleSave: () -> Unit,
    onToggleDownload: () -> Unit,
    onShare: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPlayAll: () -> Unit,
    onSongClick: (Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onAddSongToQueue: (Song) -> Unit = {},
    onPublisherClick: (Publisher) -> Unit = {},
    onAddAlbumToPlaylist: () -> Unit = {}
) {
    var showMenu by remember { mutableStateOf(false) }

    if (state.isLoading && state.album.id.isBlank() && state.songs.isEmpty()) {
        Box(modifier.fillMaxSize().background(CatalogDetailDesign.Background)) {
            CatalogDetailSkeleton(artist = false)
            CatalogTopBar(
                onBack = onBack,
                trailingIcon = null,
                modifier = Modifier.statusBarsPadding()
            )
        }
        return
    }
    if (state.errorMessage != null) {
        Column(modifier.fillMaxSize().background(CatalogDetailDesign.Background).statusBarsPadding()) {
            CatalogTopBar(onBack = onBack, trailingIcon = null)
            ErrorStateView(
                message = state.errorMessage,
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val album = state.album
    val artist = state.artist
    val accent = rememberCatalogAccent(album.coverUrl)
    val totalMinutes = DateTimeUtils.formatTotalMinutes(state.songs.sumOf { it.duration })
    val releaseYear = DateTimeUtils.formatYear(album.releaseDate)
    val allDownloaded = state.songs.isNotEmpty() &&
        state.songs.all { it.id in state.downloadedSongIds }

    if (showMenu) {
        fun select(action: () -> Unit) {
            showMenu = false
            action()
        }

        SongGlassSheet(
            title = stringResource(R.string.album_menu_desc),
            onDismiss = { showMenu = false }
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SongSheetHeader(
                    coverUrl = album.coverUrl,
                    title = album.title,
                    subtitle = album.artistName.ifBlank { artist?.name ?: stringResource(R.string.common_artist) },
                    fallbackIcon = GrandSoniqIcons.Album
                )
                if (album.artistId.isNotBlank()) {
                    SongMenuActionItem(
                        icon = GrandSoniqIcons.Person,
                        label = stringResource(R.string.album_view_artist),
                        tint = GrandSoniqAccent,
                        chevron = true,
                        onClick = { select { onArtistClick(album.artistId) } }
                    )
                }
                SongMenuActionItem(
                    icon = if (state.isSaved) GrandSoniqIcons.BookmarkAdded else GrandSoniqIcons.BookmarkAdd,
                    label = stringResource(if (state.isSaved) R.string.album_unsave else R.string.album_save_to_library),
                    onClick = { select(onToggleSave) }
                )
                SongMenuActionItem(
                    icon = GrandSoniqIcons.PlaylistAdd,
                    label = stringResource(R.string.album_add_to_playlist),
                    chevron = true,
                    enabled = state.songs.isNotEmpty() && !state.isAddingAlbumToPlaylist,
                    onClick = { select(onAddAlbumToPlaylist) }
                )
                SongMenuActionItem(
                    icon = GrandSoniqIcons.Share,
                    label = stringResource(R.string.common_share),
                    onClick = { select(onShare) }
                )
                SongMenuActionItem(
                    icon = if (allDownloaded) GrandSoniqIcons.ArrowCircleDownFilled else GrandSoniqIcons.DownloadCircleOutline,
                    label = stringResource(
                        if (allDownloaded) R.string.song_action_delete_download else R.string.album_download_desc
                    ),
                    tint = if (allDownloaded) GrandSoniqAccent else Color.White,
                    enabled = state.songs.isNotEmpty(),
                    onClick = { select(onToggleDownload) }
                )
            }
        }
    }

    val listState = rememberLazyListState()
    val headerState = rememberCollapsingHeaderState(
        listState = listState,
        heroTitleItemIndex = 0,
        heroPlayItemIndex = 0
    )

    CatalogDetailList(
        modifier = modifier.then(headerState.trackRoot()),
        listState = listState,
        overlayContent = {
            CatalogStickyHeader(
                title = album.title,
                accent = accent,
                titleProgress = headerState.titleProgress,
                playProgress = headerState.playProgress,
                showPlayButton = state.songs.isNotEmpty(),
                onBack = onBack,
                onPlayClick = onPlayAll,
                onTrailingClick = { showMenu = true },
                headerState = headerState,
                trailingIcon = GrandSoniqIcons.MoreVert,
                trailingContentDescription = stringResource(R.string.album_menu_desc),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f)
            )
        }
    ) {
        item {
            Box(
                modifier = Modifier.fillMaxWidth().catalogHeroGradient(accent, artist = false)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.statusBarsPadding().height(52.dp))

                    Box(
                        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        GrandSoniqArtwork(
                            url = album.coverUrl,
                            modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(1f)
                                .dropShadow(
                                    AlbumCoverShape,
                                    Shadow(
                                        radius = 48.dp,
                                        color = lerp(accent, Color.Black, 0.92f).copy(alpha = 0.55f),
                                        offset = DpOffset(0.dp, 24.dp)
                                    )
                                ),
                            shape = AlbumCoverShape,
                            fallbackIcon = GrandSoniqIcons.Album,
                            iconSizeFraction = 0.36f
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = album.title,
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 32.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .then(headerState.trackHeroTitle())
                        )

                    val appDisplayName = stringResource(R.string.app_name)
                    val displayPublisher = remember(album.publisher, album.publisherId, appDisplayName) {
                        CatalogHydrator.resolveAlbumPublisher(
                            publisherId = album.publisherId,
                            existing = album.publisher,
                            fetched = null,
                            appName = appDisplayName
                        )
                    }
                    displayPublisher?.takeIf { it.name.isNotBlank() }?.let { pub ->
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { onPublisherClick(pub) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PublisherAvatar(
                                name = pub.name,
                                logoUrl = pub.logoUrl,
                                size = 20.dp
                            )
                            Text(
                                text = stringResource(R.string.album_released_by, pub.name),
                                color = GrandSoniqTextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = album.artistId.isNotBlank()) {
                                    onArtistClick(album.artistId)
                                }
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                                name = album.artistName.ifBlank { artist?.name.orEmpty() },
                                avatarUrl = artist?.avatarUrl.orEmpty(),
                                size = 32.dp
                            )
                            Text(
                                text = album.artistName.ifBlank {
                                    artist?.name ?: stringResource(R.string.common_artist)
                                },
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (artist?.isVerified == true) CatalogVerifiedBadge()
                        }

                        Spacer(Modifier.height(8.dp))

                        val albumTypeLabel = stringResource(R.string.home_album_fallback)
                        val tracksCountLabel = stringResource(R.string.home_album_tracks_count, state.songs.size)
                        val minutesLabel = if (totalMinutes > 0L) {
                            stringResource(R.string.album_minutes_count, totalMinutes)
                        } else {
                            null
                        }
                        Text(
                            text = buildList {
                                add(albumTypeLabel)
                                if (releaseYear.isNotBlank()) add(releaseYear)
                                add(tracksCountLabel)
                                if (minutesLabel != null) add(minutesLabel)
                            }.joinToString(" · "),
                            color = CatalogDetailDesign.Muted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )

                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = onToggleSave, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = if (state.isSaved) {
                                            GrandSoniqIcons.BookmarkAdded
                                        } else {
                                            GrandSoniqIcons.BookmarkAdd
                                        },
                                        contentDescription = stringResource(R.string.album_save_desc),
                                        tint = if (state.isSaved) GrandSoniqAccent else Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                IconButton(onClick = onToggleDownload, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = if (allDownloaded) {
                                            GrandSoniqIcons.ArrowCircleDownFilled
                                        } else {
                                            GrandSoniqIcons.DownloadCircleOutline
                                        },
                                        contentDescription = stringResource(R.string.album_download_desc),
                                        tint = if (allDownloaded) GrandSoniqAccent else Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                IconButton(onClick = onShare, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.Share,
                                        contentDescription = stringResource(R.string.common_share),
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            CatalogPlaybackButtons(
                                isShuffle = playbackSnapshot.isShuffle,
                                onToggleShuffle = onToggleShuffle,
                                onPlay = onPlayAll,
                                modifier = headerState.trackHeroPlay()
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }

        if (state.songs.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.album_empty_songs),
                    color = CatalogDetailDesign.Muted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp)
                )
            }
        } else {
            itemsIndexed(state.songs, key = { _, s -> s.id }) { index, song ->
                SongSwipeOptionsRow(
                    song = song,
                    onPlayClick = { onSongClick(song) },
                    onAddToQueue = { onAddSongToQueue(song) },
                    onMoreClick = { onSongMoreClick(song) }
                ) {
                    SongListItem(
                        song = song,
                        isPlaying = playbackSnapshot.currentSong?.id == song.id,
                        isPlaybackActive = playbackSnapshot.currentSong?.id == song.id && playbackSnapshot.isPlaying,
                        isDownloaded = song.id in state.downloadedSongIds,
                        trackNumber = song.trackNumber.takeIf { it > 0 } ?: (index + 1),
                        subtitleOverride = "${song.artistName} · ${DateTimeUtils.formatTrackDuration(song.duration)}",
                        showArtwork = true,
                        onClick = { onSongClick(song) },
                        onMoreClick = { onSongMoreClick(song) },
                        onLongClick = { onAddSongToQueue(song) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                        catalogDetailStyle = true
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0E0D14, widthDp = 390, heightDp = 820, locale = "vi")
@Composable
private fun AlbumDetailScreenPreview() {
    val sampleSongs = listOf(
        Song(id = "s1", title = "Sau cơn mưa", artistName = "An Nhiên", duration = 225_000L),
        Song(id = "s2", title = "Đi qua tháng mười", artistName = "An Nhiên", duration = 230_000L),
        Song(id = "s3", title = "Phố vắng", artistName = "An Nhiên", duration = 198_000L),
        Song(id = "s4", title = "Đêm bình yên", artistName = "An Nhiên", duration = 242_000L)
    )
    val state = AlbumDetailUiState(
        isLoading = false,
        album = Album(
            id = "alb_1",
            title = "Sau Cơn Mưa",
            artistId = "art_1",
            artistName = "An Nhiên",
            publisherId = "pub_grandsoniq",
            songIds = sampleSongs.map { it.id },
            releaseDate = 1_735_689_600_000L,
            publisher = Publisher(
                id = "pub_grandsoniq",
                name = "GrandSoniq Music",
                isVerified = true,
                status = PublisherStatus.ACTIVE
            )
        ),
        artist = Artist(id = "art_1", name = "An Nhiên", isVerified = true),
        songs = sampleSongs,
        downloadedSongIds = setOf("s1"),
        isSaved = true
    )
    val playback = PlaybackUiSnapshot(
        currentSong = sampleSongs.first(),
        queue = sampleSongs,
        currentIndex = 0,
        isPlaying = true,
        progress = 0.4f
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        PlayerDockLayout(
            overlay = true,
            content = {
                AlbumDetailContent(
                    state = state,
                    playbackSnapshot = playback,
                    onBack = {},
                    onRetry = {},
                    onArtistClick = {},
                    onToggleSave = {},
                    onToggleDownload = {},
                    onShare = {},
                    onToggleShuffle = {},
                    onPlayAll = {},
                    onSongClick = {},
                    onSongMoreClick = {}
                )
            },
            dock = {
                Column {
                    MiniPlayerBar(
                        song = sampleSongs.first(),
                        isPlaying = true,
                        progress = 0.4f,
                        onTogglePlayPause = {},
                        onNext = {},
                        onClick = {}
                    )
                    GrandSoniqBottomBar(
                        selectedTab = MainTab.Home,
                        enabledTabs = MainTab.entries.toSet(),
                        onTabSelected = {}
                    )
                }
            }
        )
    }
}

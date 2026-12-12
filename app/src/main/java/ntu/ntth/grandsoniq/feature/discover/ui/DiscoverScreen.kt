package ntu.ntth.grandsoniq.feature.discover.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.SwipeToQueueRow
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.dispatchSongPlaybackAction
import ntu.ntth.grandsoniq.core.ui.resolveSongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.ui.AssetSvgIcon
import ntu.ntth.grandsoniq.core.ui.DiscoverGenresSkeleton
import ntu.ntth.grandsoniq.core.ui.DiscoverReleasesSkeleton
import ntu.ntth.grandsoniq.core.ui.DiscoverSongListSkeleton
import ntu.ntth.grandsoniq.core.ui.ErrorStateView
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHeader
import ntu.ntth.grandsoniq.core.ui.OfflineEmptyState
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverGenre
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverList
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverViewModel
import ntu.ntth.grandsoniq.feature.discover.viewmodel.SearchViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private val Background = Color(0xFF101311)
private val Panel = Color(0xFF191E1B)
private val Tile = Color(0xFF242B26)
private val Border = Color(0xFF343D36)
private val Foreground = Color(0xFFF3F5EF)
private val Muted = Color(0xFFB2BBB4)
private val Accent = Color(0xFFD5F47A)
private val SidePadding = 20.dp
private val ChartPreviewSize = 2

@Composable
internal fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onPlaySong: (Song, List<Song>) -> Unit = { _, _ -> },
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    onOpenOffline: () -> Unit = {},
    openRecognitionTrigger: Int = 0,
    onOpenPlayer: () -> Unit = {},
    onAddToQueue: ((Song) -> Unit)? = null
) {
    var showChart by rememberSaveable { mutableStateOf(false) }
    var genreId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showRecognitionSheet by remember { mutableStateOf(false) }
    var autoStartRecognition by remember { mutableStateOf(false) }
    val searchViewModel: SearchViewModel = hiltViewModel()
    val overviewScroll = rememberLazyListState()
    val selectedGenre = viewModel.genres.items.firstOrNull { it.id == genreId }
    val showDetail = showChart || selectedGenre != null
    val closeDetail = {
        showChart = false
        genreId = null
    }
    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            showSearch = false
            showRecognitionSheet = false
            closeDetail()
            overviewScroll.animateScrollToItem(0)
        }
    }
    LaunchedEffect(openRecognitionTrigger) {
        if (openRecognitionTrigger > 0) {
            showSearch = false
            closeDetail()
            autoStartRecognition = true
            showRecognitionSheet = true
        }
    }
    val playbackEnvironment = LocalSongPlaybackEnvironment.current
    val playbackActions = LocalSongPlaybackActions.current
    val handleSongTap: (Song, List<Song>) -> Unit = { song, queue ->
        dispatchSongPlaybackAction(
            resolveSongPlaybackAvailability(
                isOnline = playbackEnvironment.isOnline,
                isDownloaded = song.id in playbackEnvironment.downloadedSongIds ||
                    song.id in viewModel.downloadedSongIds,
                offlineResult = playbackEnvironment.offlinePlaybackAccess?.result
            ),
            playbackActions
        ) { onPlaySong(song, queue) }
    }

    BackHandler(enabled = showSearch) { showSearch = false }
    BackHandler(enabled = !showSearch && showDetail, onBack = closeDetail)
    LaunchedEffect(selectedGenre?.id) {
        if (selectedGenre != null && viewModel.genreSongsId != selectedGenre.id) {
            viewModel.loadGenre(selectedGenre.id)
        }
    }

    Box(
        Modifier.fillMaxSize().background(Background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxSize()) {
            if (showSearch) {
                SearchScreen(
                    viewModel = searchViewModel,
                    onBack = { showSearch = false },
                    onSongClick = { song ->
                        handleSongTap(song, searchViewModel.uiState.songs)
                    },
                    onArtistClick = { artist ->
                        onArtistClick(artist.id)
                    },
                    onAlbumClick = { album ->
                        onAlbumClick(album.id)
                    },
                    onPlaylistClick = { playlist ->
                        onPlaylistClick(playlist.id)
                    },
                    onLocalSongClick = { localSong ->
                        val mappedSong = Song(
                            id = "local_${localSong.localId.ifBlank { localSong.title.hashCode().toString() }}",
                            title = localSong.title,
                            artistName = localSong.artistName,
                            audioUrl = localSong.filePath,
                            duration = localSong.durationMs
                        )
                        onPlaySong(mappedSong, listOf(mappedSong))
                    }

                )
            } else if (showDetail) {
                val state = when {
                    selectedGenre == null -> viewModel.chart
                    viewModel.genreSongsId == selectedGenre.id -> viewModel.genreSongs
                    else -> DiscoverList<Song>()
                }
                val sortedItems = remember(state.items, selectedGenre?.id) {
                    if (selectedGenre != null) {
                        state.items
                            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
                            .take(50)
                    } else {
                        state.items
                    }
                }
                SongListDetail(
                    title = if (selectedGenre != null) {
                        stringResource(R.string.discover_top_50_genre, selectedGenre.name)
                    } else {
                        stringResource(R.string.discover_chart)
                    },
                    subtitle = if (selectedGenre != null) {
                        stringResource(R.string.discover_featured_songs_count, sortedItems.size)
                    } else {
                        null
                    },
                    state = state.copy(items = sortedItems),
                    ranked = showChart || selectedGenre != null,
                    isOfflineMode = viewModel.isOfflineMode,
                    downloadedSongIds = viewModel.downloadedSongIds,
                    onBack = closeDetail,
                    onRetry = {
                        if (selectedGenre == null) viewModel.loadChart()
                        else viewModel.loadGenre(selectedGenre.id)
                    },
                    onOpenOffline = onOpenOffline,
                    onSongClick = { song -> handleSongTap(song, sortedItems) },
                    onAddToQueue = onAddToQueue,
                    modifier = Modifier.weight(1f)
                )
            } else {
                GrandSoniqHeader(
                    title = stringResource(R.string.nav_discover),
                    avatar = {
                        GrandSoniqArtwork(
                            url = userAvatarUrl,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (onAvatarClick != null) Modifier.clickable(onClick = onAvatarClick) else Modifier),
                            shape = CircleShape,
                            fallbackIcon = Icons.Rounded.Person,
                            iconSizeFraction = 0.55f
                        )
                    }
                )
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = overviewScroll,
                    contentPadding = PaddingValues(start = SidePadding, end = SidePadding, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    item { DiscoverSearchEntry(
                        onSearchClick = { showSearch = true },
                        onVoiceClick = {
                            autoStartRecognition = true
                            showRecognitionSheet = true
                        }
                    ) }
                    if (viewModel.isOfflineOverviewEmpty) {
                        item {
                            OfflineEmptyState(
                                onOpenDownloads = onOpenOffline,
                                onRetry = viewModel::retryAll,
                                title = stringResource(R.string.discover_offline_title),
                                subtitle = stringResource(R.string.discover_offline_subtitle),
                                modifier = Modifier.padding(horizontal = 0.dp)
                            )
                        }
                    } else {
                        item {
                            ChartPreview(
                                state = viewModel.chart,
                                isOfflineMode = viewModel.isOfflineMode,
                                downloadedSongIds = viewModel.downloadedSongIds,
                                onSeeMore = { showChart = true },
                                onRetry = viewModel::loadChart,
                                onSongClick = { song -> handleSongTap(song, viewModel.chart.items) },
                                onAddToQueue = onAddToQueue
                            )
                        }
                        item {
                            NewReleases(
                                state = viewModel.releases,
                                isOfflineMode = viewModel.isOfflineMode,
                                downloadedSongIds = viewModel.downloadedSongIds,
                                onRetry = viewModel::loadReleases,
                                onSongClick = { song -> handleSongTap(song, viewModel.releases.items) }
                            )
                        }
                        item {
                            DiscoverGenreGrid(
                                state = viewModel.genres,
                                onRetry = viewModel::loadGenres,
                                onSelect = { genre ->
                                    viewModel.loadGenre(genre.id)
                                    genreId = genre.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    if (showRecognitionSheet) {
        AmbientRecognitionSheet(
            autoStartListening = autoStartRecognition,
            onDismiss = {
                showRecognitionSheet = false
                autoStartRecognition = false
            },
            onOpenPlayer = onOpenPlayer
        )
    }
}

@Composable
private fun DiscoverSearchEntry(
    onSearchClick: () -> Unit,
    onVoiceClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .clip(shape)
                .background(Panel, shape)
                .border(1.dp, Border, shape)
                .clickable(role = Role.Button, onClick = onSearchClick)
                .padding(horizontal = 17.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssetSvgIcon("discover/search.svg", 22.dp)
            Text(
                stringResource(R.string.discover_search_hint), color = Muted,
                fontSize = 16.sp, lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Box(Modifier.size(52.dp).clip(shape).background(Tile, shape).border(1.dp, Border, shape).clickable(role = Role.Button, onClick = onVoiceClick), Alignment.Center) {
            AssetSvgIcon("discover/recognize.svg", 24.dp, stringResource(R.string.discover_recognize))
        }
    }
}

private val GenreCardColors = listOf(
    Color(0xFF7D7262),
    Color(0xFF148380),
    Color(0xFFC48B11),
    Color(0xFF183B66),
    Color(0xFF2F363D),
    Color(0xFF7E9A92),
    Color(0xFFC9338F),
    Color(0xFFD13B34),
    Color(0xFF9E3C1A),
    Color(0xFF47203E)
)

@Composable
internal fun DiscoverGenreGrid(
    state: DiscoverList<DiscoverGenre>,
    onRetry: () -> Unit,
    onSelect: (DiscoverGenre) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DiscoverHeading(stringResource(R.string.discover_genres))
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            emptyMessage = R.string.discover_genres_empty,
            errorMessage = R.string.discover_genres_load_failed,
            loadingSkeleton = { DiscoverGenresSkeleton() }
        )
        state.items.chunked(2).forEachIndexed { rowIndex, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { colIndex, genre ->
                    val paletteIndex = rowIndex * 2 + colIndex
                    val cardColor = GenreCardColors[paletteIndex % GenreCardColors.size]
                    GenreShowcaseCard(
                        genre = genre,
                        backgroundColor = cardColor,
                        onClick = { onSelect(genre) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GenreShowcaseCard(
    genre: DiscoverGenre,
    backgroundColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(94.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(backgroundColor)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        // Vòng sóng đồng tâm tỏa nhẹ từ bên phải giống mẫu tham khảo
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val rippleCenter = Offset(w * 0.78f, h * 0.50f)
            val baseRadius = h * 0.42f
            listOf(1.9f, 1.45f, 1.05f).forEachIndexed { idx, scale ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.055f + idx * 0.015f),
                    radius = baseRadius * scale,
                    center = rippleCenter
                )
            }
        }

        // Ảnh thể loại bo tròn đặt bên phải
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 3.dp)
                .size(72.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            if (genre.coverUrl.isNotBlank()) {
                Artwork(
                    url = genre.coverUrl,
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        // Tên thể loại màu trắng nổi bật ở góc trên bên trái
        Text(
            text = genre.name,
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 12.dp, end = 86.dp)
        )
    }
}

@Composable
private fun ChartPreview(
    state: DiscoverList<Song>,
    isOfflineMode: Boolean,
    downloadedSongIds: Set<String>,
    onSeeMore: () -> Unit,
    onRetry: () -> Unit,
    onSongClick: (Song) -> Unit,
    onAddToQueue: ((Song) -> Unit)? = null
) {
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DiscoverHeading(stringResource(R.string.discover_chart), Modifier.weight(1f))
            Box(
                Modifier.heightIn(min = 32.dp).clickable(role = Role.Button, onClick = onSeeMore),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.discover_more), color = Muted, fontSize = 12.sp,
                    lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            loadingSkeleton = { DiscoverSongListSkeleton(count = ChartPreviewSize, ranked = true) }
        )
        state.items.take(ChartPreviewSize).forEachIndexed { index, song ->
            if (index > 0) SongDivider()
            val downloaded = song.id in downloadedSongIds
            if (onAddToQueue != null) {
                SwipeToQueueRow(onSwipeToQueue = { onAddToQueue(song) }) {
                    DiscoverSongRow(
                        song = song,
                        rank = index + 1,
                        isDownloaded = downloaded,
                        onClick = { onSongClick(song) }
                    )
                }
            } else {
                DiscoverSongRow(
                    song = song,
                    rank = index + 1,
                    isDownloaded = downloaded,
                    onClick = { onSongClick(song) }
                )
            }
        }
    }
}

@Composable
private fun NewReleases(
    state: DiscoverList<Song>,
    isOfflineMode: Boolean,
    downloadedSongIds: Set<String>,
    onRetry: () -> Unit,
    onSongClick: (Song) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DiscoverHeading(stringResource(R.string.discover_releases))
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            loadingSkeleton = { DiscoverReleasesSkeleton() }
        )
        if (state.items.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                state.items.forEach { song ->
                    val downloaded = song.id in downloadedSongIds
                    val availability = songPlaybackAvailability(song, downloaded)
                    val playClick = songPlaybackAvailabilityClick(song, downloaded) { onSongClick(song) }
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = playClick)
                            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Artwork(
                            song.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(8.dp)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DiscoverSongText(song, modifier = Modifier.weight(1f), isDownloaded = downloaded)
                            SongPlaybackStatusIcon(availability)
                        }
                    }
                }
                if (state.items.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SongListDetail(
    title: String,
    subtitle: String? = null,
    state: DiscoverList<Song>,
    ranked: Boolean,
    isOfflineMode: Boolean,
    downloadedSongIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenOffline: () -> Unit,
    onSongClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    onAddToQueue: ((Song) -> Unit)? = null
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = SidePadding, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.discover_back), tint = Foreground
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                DiscoverHeading(title)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = Muted,
                        fontSize = 12.sp
                    )
                }
            }
            if (ranked && state.items.isNotEmpty()) {
                Button(
                    onClick = {
                        val firstPlayable = state.items.firstOrNull { !isOfflineMode || it.id in downloadedSongIds }
                            ?: state.items.first()
                        onSongClick(firstPlayable)
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Background
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Nghe", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = SidePadding)) {
            if (state.items.isEmpty()) {
                item {
                    if (state.hasError && (isOfflineMode || state.isOfflineError)) {
                        OfflineEmptyState(
                            onOpenDownloads = onOpenOffline,
                            onRetry = onRetry,
                            modifier = Modifier.padding(horizontal = 0.dp)
                        )
                    } else {
                        DiscoverListStatus(
                            state = state,
                            onRetry = onRetry,
                            loadingSkeleton = {
                                DiscoverSongListSkeleton(count = 8, ranked = ranked)
                            }
                        )
                    }
                }
            }
            itemsIndexed(state.items) { index, song ->
                if (index > 0) SongDivider()
                val downloaded = song.id in downloadedSongIds
                if (onAddToQueue != null) {
                    SwipeToQueueRow(onSwipeToQueue = { onAddToQueue(song) }) {
                        DiscoverSongRow(
                            song = song,
                            rank = if (ranked) index + 1 else null,
                            isDownloaded = downloaded,
                            onClick = { onSongClick(song) }
                        )
                    }
                } else {
                    DiscoverSongRow(
                        song = song,
                        rank = if (ranked) index + 1 else null,
                        isDownloaded = downloaded,
                        onClick = { onSongClick(song) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverSongRow(
    song: Song,
    rank: Int?,
    isDownloaded: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val availability = songPlaybackAvailability(song, isDownloaded)
    val playClick = songPlaybackAvailabilityClick(song, isDownloaded) { onClick?.invoke() }
    val effectiveAvailability = availability
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = playClick) else Modifier)
            .alpha(if (effectiveAvailability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rank != null) {
            Text(
                rank.toString(), Modifier.width(24.dp), color = if (rank == 1) Accent else Muted,
                fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
        }
        Artwork(song.coverUrl, Modifier.size(52.dp), RoundedCornerShape(8.dp))
        DiscoverSongText(
            song = song,
            modifier = Modifier.weight(1f),
            emphasized = rank == null || rank == 1,
            isDownloaded = isDownloaded
        )
        SongPlaybackStatusIcon(effectiveAvailability)
    }
}

@Composable
private fun DiscoverSongText(
    song: Song,
    modifier: Modifier = Modifier,
    emphasized: Boolean = true,
    isDownloaded: Boolean = false
) {
    Column(modifier) {
        Text(
            song.title.ifBlank { song.id }, color = Foreground, fontSize = 16.sp, lineHeight = 24.sp,
            fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (song.artistName.isNotBlank() || isDownloaded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isDownloaded) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(R.string.common_downloaded),
                            tint = Background,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }
                if (song.artistName.isNotBlank()) {
                    Text(
                        song.artistName, color = Muted, fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverListStatus(
    state: DiscoverList<*>,
    onRetry: () -> Unit,
    @StringRes emptyMessage: Int = R.string.discover_empty,
    @StringRes errorMessage: Int = R.string.discover_load_failed,
    loadingSkeleton: @Composable () -> Unit
) {
    when {
        state.isLoading && state.items.isEmpty() -> loadingSkeleton()
        state.hasError && state.items.isEmpty() -> ErrorStateView(
            message = state.errorMessage ?: stringResource(errorMessage),
            onRetry = onRetry,
            modifier = Modifier.fillMaxWidth()
        )
        !state.isLoading && !state.hasError && state.items.isEmpty() ->
            Text(stringResource(emptyMessage), color = Muted, fontSize = 14.sp)
    }
}

@Composable
private fun DiscoverHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        title, modifier.semantics { heading() }, color = Foreground,
        fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun SongDivider() {
    HorizontalDivider(color = Border.copy(alpha = 0.4f))
}

@Preview(name = "Khám phá thể loại", showBackground = true, backgroundColor = 0xFF101311, widthDp = 390)
@Composable
private fun DiscoverGenreGridPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Box(
            modifier = Modifier
                .background(Background)
                .padding(16.dp)
        ) {
            DiscoverGenreGrid(
                state = DiscoverList(
                    items = listOf(
                        DiscoverGenre("gen_z", "Gen Z Hits"),
                        DiscoverGenre("tiktok", "TikTok Thịnh Hành"),
                        DiscoverGenre("kpop", "K-Pop"),
                        DiscoverGenre("cpop", "Nhạc Trung"),
                        DiscoverGenre("hiphop_vn", "Hip-Hop Việt"),
                        DiscoverGenre("vpop", "V-Pop Thịnh Hành"),
                        DiscoverGenre("remix", "Remix Việt"),
                        DiscoverGenre("us_uk", "Nhạc Âu Mỹ")
                    ),
                    isLoading = false
                ),
                onRetry = {},
                onSelect = {}
            )
        }
    }
}

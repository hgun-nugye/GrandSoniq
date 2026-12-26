package ntu.ntth.grandsoniq.feature.discover.ui

import androidx.activity.compose.BackHandler
import ntu.ntth.grandsoniq.feature.discover.data.untilNextChart
import ntu.ntth.grandsoniq.feature.discover.data.CHART_RECHECK_MS
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.contentDescription
import ntu.ntth.grandsoniq.core.audio.availableAudioQualities
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.AiPlaylistDiscoverHeroBanner
import ntu.ntth.grandsoniq.core.ui.BrowseEmptyState
import ntu.ntth.grandsoniq.core.ui.BrowseSectionHeader
import ntu.ntth.grandsoniq.core.ui.DiscoverGenresSkeleton
import ntu.ntth.grandsoniq.core.ui.DiscoverReleasesSkeleton
import ntu.ntth.grandsoniq.core.ui.DiscoverSongListSkeleton
import ntu.ntth.grandsoniq.core.ui.ErrorStateView
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHeader
import ntu.ntth.grandsoniq.core.ui.GrandSoniqTabLayout
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.OfflineEmptyState
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.SongSwipeOptionsRow
import ntu.ntth.grandsoniq.core.ui.browseSurface
import ntu.ntth.grandsoniq.core.ui.dispatchSongPlaybackAction
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.core.ui.rememberSongLongPressFeedback
import ntu.ntth.grandsoniq.core.ui.resolveSongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.ui.songRowInteractive
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverGenre
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverList
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverViewModel
import ntu.ntth.grandsoniq.feature.discover.viewmodel.SearchViewModel
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons

private val Background = BrowseDesign.Background
private val Foreground = Color.White
private val Muted = BrowseDesign.Muted
private val Accent = BrowseDesign.Lime
private val ChartPreviewSize = 5

@Composable
internal fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onPlaySong: (Song, List<Song>) -> Unit = { _, _ -> },
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onPublisherClick: (String) -> Unit = {},
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    unreadNotificationCount: Int = 0,
    onNotificationsClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    onOpenOffline: () -> Unit = {},
    onOpenAiPlaylist: (() -> Unit)? = {},
    openRecognitionTrigger: Int = 0,
    onOpenPlayer: () -> Unit = {},
    onAddToQueue: ((Song) -> Unit)? = null,
    onQueueChart: (List<Song>) -> Unit,
    onToggleFavorite: ((Song) -> Unit)? = null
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
    val handleToggleFavorite: (Song) -> Unit = { song ->
        onToggleFavorite?.invoke(song) ?: viewModel.toggleFavorite(song)
    }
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, showChart, selectedGenre?.id, showSearch) {
        if (showSearch) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (selectedGenre != null) {
                viewModel.loadGenre(selectedGenre.id)
            } else {
                while (true) {
                    viewModel.setChartExpanded(showChart)
                    delay(minOf(CHART_RECHECK_MS, untilNextChart(System.currentTimeMillis())))
                }
            }
        }
    }

    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxSize().then(
                if (showSearch) Modifier.padding(bottom = HomeDesign.DockContentPadding)
                else Modifier
            )
        ) {
            if (showSearch) {
                SearchScreen(
                    viewModel = searchViewModel,
                    onBack = { showSearch = false },
                    onSongClick = { song ->
                        handleSongTap(song, listOf(song))
                    },
                    onArtistClick = { artist ->
                        onArtistClick(artist.id)
                    },
                    onPublisherClick = { publisher ->
                        onPublisherClick(publisher.id)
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
                    },
                    onAddToQueue = onAddToQueue

                )
            } else if (showDetail) {
                val genre = selectedGenre.takeUnless { showChart }
                val state = when {
                    genre == null -> viewModel.chart
                    viewModel.genreSongsId == genre.id -> viewModel.genreSongs
                    else -> DiscoverList<Song>()
                }
                key(genre?.id) {
                    SongListDetail(
                        genre = genre,
                        state = state,
                        isOfflineMode = viewModel.isOfflineMode || !playbackEnvironment.isOnline,
                        downloadedSongIds = viewModel.downloadedSongIds + playbackEnvironment.downloadedSongIds,
                        favoriteSongIds = viewModel.favoriteSongIds,
                        onBack = closeDetail,
                        onRetry = {
                            if (genre == null) viewModel.loadChart() else viewModel.loadGenre(genre.id)
                        },
                        onOpenOffline = onOpenOffline,
                        onPlay = handleSongTap,
                        onQueueAll = onQueueChart,
                        onAddToQueue = onAddToQueue,
                        onToggleFavorite = handleToggleFavorite,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                GrandSoniqTabLayout(
                    header = {
                        GrandSoniqHeader(
                            title = stringResource(R.string.nav_discover),
                            avatarUrl = userAvatarUrl,
                            onAvatarClick = onAvatarClick,
                            browseStyle = true,
                            unreadNotificationCount = unreadNotificationCount,
                            onNotificationsClick = onNotificationsClick
                        )
                    }
                ) { headerHeight ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().homeScrollBlur(),
                        state = overviewScroll,
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = headerHeight + 16.dp,
                            bottom = HomeDesign.DockContentPadding
                        ),
                    ) {
                        item { DiscoverSearchEntry(
                            onSearchClick = { showSearch = true },
                            onVoiceClick = {
                                autoStartRecognition = true
                                showRecognitionSheet = true
                            }
                        ) }
                        if (onOpenAiPlaylist != null) {
                            item {
                                Spacer(Modifier.height(12.dp))
                                AiPlaylistDiscoverHeroBanner(onClick = onOpenAiPlaylist)
                            }
                        }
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
                                    downloadedSongIds = viewModel.downloadedSongIds,
                                    favoriteSongIds = viewModel.favoriteSongIds,
                                    onSeeMore = { showChart = true },
                                    onRetry = viewModel::loadChart,
                                    onSongClick = { song -> handleSongTap(song, viewModel.chart.items.take(ChartPreviewSize)) },
                                    onAddToQueue = onAddToQueue,
                                    onToggleFavorite = handleToggleFavorite
                                )
                            }
                            item {
                                NewReleases(
                                    state = viewModel.releases,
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
                                        genreId = genre.id
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (showRecognitionSheet) {
        AmbientRecognitionSheet(
            onSearch = { query ->
                searchViewModel.onQueryChange(query, openAllImmediately = true)
                showSearch = true
            },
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
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .browseSurface(CircleShape, BrowseDesign.Surface2)
                .clickable(role = Role.Button, onClick = onSearchClick)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(GrandSoniqIcons.Search, null, tint = Muted, modifier = Modifier.size(24.dp))
            Text(
                stringResource(R.string.discover_search_hint), color = Muted,
                fontSize = 15.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.size(52.dp).browseSurface(CircleShape, BrowseDesign.Surface2)
                .clickable(role = Role.Button, onClick = onVoiceClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(GrandSoniqIcons.Mic, stringResource(R.string.discover_recognize), tint = Accent, modifier = Modifier.size(24.dp))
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
        BrowseSectionHeader(stringResource(R.string.discover_genres), Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp))
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            emptyMessage = R.string.discover_genres_empty,
            errorMessage = R.string.discover_genres_load_failed,
            loadingSkeleton = { DiscoverGenresSkeleton() }
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 300.dp) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                state.items.chunked(columns).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEachIndexed { columnIndex, genre ->
                            val index = (rowIndex * columns + columnIndex) % GenreCardColors.size
                            key(genre.id) {
                                GenreShowcaseCard(genre, GenreCardColors[index], { onSelect(genre) }, Modifier.weight(1f))
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GenreShowcaseCard(genre: DiscoverGenre, fallback: Color, onClick: () -> Unit, modifier: Modifier) {
    BoxWithConstraints(
        modifier.aspectRatio(2f).clip(RoundedCornerShape(9.dp))
            .background(fallback)
            .drawWithCache {
                val center = Offset(size.width - size.height * 0.36f, size.height / 2)
                onDrawBehind {
                    drawCircle(Color.White.copy(alpha = 0.075f), size.height * 1.22f, center)
                    drawCircle(Color.White.copy(alpha = 0.085f), size.height * 0.82f, center)
                }
            }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Artwork(genre.coverUrl, Modifier.align(Alignment.CenterEnd)
            .offset(x = maxHeight * 0.075f).size(maxHeight * 0.85f),
            CircleShape, placeholderColor = fallback.copy(alpha = 0.6f))
        Text(genre.name, Modifier.fillMaxWidth(0.61f).padding(start = 12.dp, top = 12.dp, end = 2.dp),
            color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp,
            lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChartPreview(
    state: DiscoverList<Song>,
    downloadedSongIds: Set<String>,
    favoriteSongIds: Set<String> = emptySet(),
    onSeeMore: () -> Unit,
    onRetry: () -> Unit,
    onSongClick: (Song) -> Unit,
    onAddToQueue: ((Song) -> Unit)? = null,
    onToggleFavorite: ((Song) -> Unit)? = null
) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.discover_chart),
                Modifier.weight(1f).semantics { heading() }, color = Foreground,
                fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold)
            Row(
                Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onSeeMore)
                    .heightIn(min = 44.dp).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.discover_more), color = Accent,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            emptyMessage = R.string.chart_pending,
            loadingSkeleton = { DiscoverSongListSkeleton(count = ChartPreviewSize, ranked = true) }
        )
        if (state.items.isNotEmpty()) {
            state.items.take(ChartPreviewSize).forEach { song ->
                key(song.id) {
                    SongListRow(song, song.id in downloadedSongIds, song.id in favoriteSongIds,
                        { onSongClick(song) }, onAddToQueue, onToggleFavorite)
                }
            }
            SongListDivider()
        }
    }
}

@Composable
private fun SongListBar(
    title: String,
    scroll: LazyListState,
    onBack: () -> Unit,
    canShuffle: Boolean,
    onShuffle: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val collapsed by remember(scroll) {
        derivedStateOf {
            val header = scroll.layoutInfo.visibleItemsInfo.firstOrNull()
            header != null && (header.index > 0 || -header.offset >= header.size * 0.45f)
        }
    }
    Box(Modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = collapsed, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().background(BrowseDesign.Surface2)
                    .padding(horizontal = 8.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(48.dp))
                Text(
                    title,
                    modifier = Modifier.weight(1f).clickable {
                        scope.launch { scroll.animateScrollToItem(0) }
                    }.padding(horizontal = 4.dp, vertical = 14.dp).semantics { heading() },
                    color = Foreground, fontSize = 18.sp, lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onShuffle, enabled = canShuffle) {
                    Box(
                        Modifier.size(36.dp).background(HomeDesign.Surface, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(GrandSoniqIcons.Shuffle, stringResource(R.string.weekly_chart_shuffle),
                            Modifier.size(21.dp), tint = if (canShuffle) Accent else Muted)
                    }
                }
            }
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.padding(start = 8.dp, top = 4.dp).size(48.dp)
        ) {
            Box(
                Modifier.size(42.dp).background(
                    if (collapsed) Color.Transparent else Color.Black.copy(alpha = 0.48f), CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(GrandSoniqIcons.Back, stringResource(R.string.discover_back), tint = Foreground)
            }
        }
    }
}

@Composable
private fun SongListHeader(
    title: String,
    genre: DiscoverGenre?,
    songs: List<Song>,
    playable: List<Song>,
    onShuffle: () -> Unit,
    onPlay: (Song, List<Song>) -> Unit,
    onQueue: (List<Song>) -> Unit
) {
    val leader = if (genre == null) songs.firstOrNull { it.weeklyRank?.rank == 1 } else null
    val cover = (genre?.coverUrl ?: leader?.coverUrl)?.takeIf { it.isNotBlank() }
        ?: songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
    val updated = leader?.weeklyRank?.date
    val enabled = playable.isNotEmpty()
    Box(Modifier.fillMaxWidth().background(Color(0xFF926C42))) {
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -0.45f),
                modifier = Modifier.matchParentSize()
            )
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.12f),
            0.30f to Color.Black.copy(alpha = 0.26f),
            0.55f to Background.copy(alpha = 0.83f),
            0.84f to Background,
            1f to Background
        )))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(54.dp))
            Spacer(Modifier.fillMaxWidth().aspectRatio(3.5f))
            val label = if (genre != null)
                stringResource(R.string.song_info_genre).uppercase()
            else stringResource(R.string.weekly_chart_label)
            Text(label, color = Accent,
                fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
            Text(title,
                Modifier.padding(top = 6.dp).semantics { heading() }, color = Foreground,
                fontSize = 32.sp, lineHeight = 39.sp, fontWeight = FontWeight.Black)
            if (!updated.isNullOrBlank()) {
                Text(stringResource(R.string.weekly_chart_date, updated),
                    Modifier.padding(top = 7.dp), color = Color(0xFFE6E5EC), fontSize = 14.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp)
                    .alpha(if (enabled) 1f else 0.45f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Accent)
                        .clickable(enabled = enabled, role = Role.Button, onClick = onShuffle)
                        .heightIn(min = 52.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(GrandSoniqIcons.Shuffle, null, Modifier.size(21.dp), tint = BrowseDesign.OnLime)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.weekly_chart_shuffle), color = BrowseDesign.OnLime,
                        fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(
                    onClick = { onPlay(playable.first(), playable) },
                    enabled = enabled,
                    modifier = Modifier.size(52.dp).background(Color.White.copy(alpha = 0.035f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                ) {
                    Icon(GrandSoniqIcons.Play, stringResource(R.string.common_play),
                        Modifier.size(24.dp), tint = Accent)
                }
            }
        }
    }
    if (songs.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_playlist_songs_count, songs.size),
                Modifier.weight(1f), color = Muted, fontSize = 14.sp)
            IconButton(onClick = { onQueue(playable) }, enabled = enabled) {
                Icon(GrandSoniqIcons.PlaylistAdd, stringResource(
                    if (genre == null) R.string.weekly_chart_queue else R.string.song_menu_add_to_queue
                ),
                    Modifier.size(23.dp), tint = if (enabled) Foreground else Muted)
            }
        }
    }
}

@Composable
private fun SongListDivider() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.075f)))
}

@Composable
private fun SongListRow(
    song: Song,
    downloaded: Boolean,
    favorite: Boolean,
    onPlay: () -> Unit,
    onQueue: ((Song) -> Unit)?,
    onFavorite: ((Song) -> Unit)?,
    showRank: Boolean = true
) {
    var showOptions by remember(song.id) { mutableStateOf(false) }
    val enqueue = onQueue?.let { add -> { add(song) } }
    Column {
        SongListDivider()
        SongSwipeOptionsRow(
            song = song, onPlayClick = onPlay, onAddToQueue = enqueue,
            onMoreClick = { showOptions = true }
        ) {
            DiscoverSongRow(
                song = song, showRank = showRank, isDownloaded = downloaded,
                onClick = onPlay, onLongClick = { showOptions = true }
            )
        }
        DropdownMenu(expanded = showOptions, onDismissRequest = { showOptions = false }) {
            if (onFavorite != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (favorite) R.string.player_action_unfavorite
                        else R.string.player_action_favorite)) },
                    onClick = { showOptions = false; onFavorite(song) }
                )
            }
            if (enqueue != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.song_menu_add_to_queue)) },
                    onClick = { showOptions = false; enqueue() })
            }
        }
    }
}

@Composable
private fun NewReleases(
    state: DiscoverList<Song>,
    downloadedSongIds: Set<String>,
    onRetry: () -> Unit,
    onSongClick: (Song) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BrowseSectionHeader(
            stringResource(R.string.discover_releases), Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp)
        )
        DiscoverListStatus(
            state = state,
            onRetry = onRetry,
            loadingSkeleton = { DiscoverReleasesSkeleton() }
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.items, key = { it.id }) { song ->
                val downloaded = song.id in downloadedSongIds
                val availability = songPlaybackAvailability(song, downloaded)
                val playClick = songPlaybackAvailabilityClick(song, downloaded) { onSongClick(song) }
                Column(
                    Modifier.fillParentMaxWidth(0.43f).clickable(onClick = playClick)
                        .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
                ) {
                    Artwork(song.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(18.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        song.title.ifBlank { song.id }, color = Foreground,
                        fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(artistLabel(song), color = Muted, fontSize = 13.sp, lineHeight = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SongListDetail(
    genre: DiscoverGenre?,
    state: DiscoverList<Song>,
    isOfflineMode: Boolean,
    downloadedSongIds: Set<String>,
    favoriteSongIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenOffline: () -> Unit,
    onPlay: (Song, List<Song>) -> Unit,
    onQueueAll: (List<Song>) -> Unit,
    onAddToQueue: ((Song) -> Unit)?,
    onToggleFavorite: (Song) -> Unit,
    modifier: Modifier = Modifier
) {
    val title = genre?.name ?: stringResource(R.string.weekly_chart_title)
    val playable = if (isOfflineMode) state.items.filter { it.id in downloadedSongIds } else state.items
    val scroll = rememberLazyListState()
    val shuffle: () -> Unit = {
        val shuffled = playable.shuffled()
        shuffled.firstOrNull()?.let { onPlay(it, shuffled) }
    }
    Box(modifier.fillMaxWidth().background(Background)) {
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = HomeDesign.DockContentPadding)
        ) {
            item(key = "song-list-header") {
                SongListHeader(title, genre, state.items, playable, shuffle, onPlay, onQueueAll)
            }
            if (state.items.isEmpty()) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        if (state.hasError && (isOfflineMode || state.isOfflineError)) {
                            OfflineEmptyState(onOpenDownloads = onOpenOffline, onRetry = onRetry)
                        } else {
                            DiscoverListStatus(
                                state = state,
                                onRetry = onRetry,
                                emptyMessage = if (genre == null) R.string.chart_pending else R.string.discover_empty,
                                loadingSkeleton = { DiscoverSongListSkeleton(count = 8, ranked = genre == null) }
                            )
                        }
                    }
                }
            }
            items(state.items, key = { it.id }) { song ->
                Box(Modifier.padding(horizontal = 18.dp)) {
                    SongListRow(
                        song = song,
                        downloaded = song.id in downloadedSongIds,
                        favorite = song.id in favoriteSongIds,
                        onPlay = { onPlay(song, state.items) },
                        onQueue = onAddToQueue,
                        onFavorite = onToggleFavorite,
                        showRank = genre == null
                    )
                }
            }
        }
        SongListBar(title, scroll, onBack, playable.isNotEmpty(), shuffle)
    }
}

@Composable
private fun DiscoverSongRow(
    song: Song,
    showRank: Boolean,
    isDownloaded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val rank = song.weeklyRank?.rank?.takeIf { showRank }
    val availability = songPlaybackAvailability(song, isDownloaded)
    val playClick = songPlaybackAvailabilityClick(song, isDownloaded, onClick)
    val longPressFeedback = rememberSongLongPressFeedback(onLongClick)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .songRowInteractive(
                onClick = playClick,
                feedback = longPressFeedback,
                shape = RoundedCornerShape(10.dp)
            )
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rank != null) {
            val current = rank
            val previous = song.weeklyRank?.previous
            val (symbol, tint, label) = when {
                previous == null -> Triple("—", Muted, R.string.chart_no_previous)
                previous > current -> Triple("▲", Accent, R.string.chart_up)
                previous < current -> Triple("▼", Color(0xFFFF626E), R.string.chart_down)
                else -> Triple("—", Muted, R.string.chart_same)
            }
            val description = stringResource(label)
            Column(Modifier.width(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(current.toString(), color = if (current <= 3) Accent else Foreground,
                    fontSize = 22.sp, lineHeight = 27.sp,
                    fontWeight = FontWeight.Black)
                Text(symbol, Modifier.semantics { contentDescription = description }, color = tint,
                    fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Artwork(song.coverUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(song.title.ifBlank { song.id }, color = Foreground, fontSize = 15.sp, lineHeight = 19.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (AudioQuality.LOSSLESS in song.availableAudioQualities()) {
                    Text("Lossless", Modifier.background(Color(0xFFDBDCE2), RoundedCornerShape(3.dp))
                        .padding(horizontal = 4.dp), color = Background, fontSize = 10.sp,
                        lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(5.dp))
                }
                Text(artistLabel(song), color = Color(0xFFCECDD6), fontSize = 13.sp, lineHeight = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            song.publisher?.takeIf { it.name.isNotBlank() }?.let { publisher ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ntu.ntth.grandsoniq.core.ui.PublisherAvatar(
                        name = publisher.name,
                        logoUrl = publisher.logoUrl,
                        size = 16.dp
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(publisher.name, color = Muted, fontSize = 11.sp, lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun artistLabel(song: Song): String =
    song.resolvedArtistNames().joinToString(", ").ifBlank { stringResource(R.string.search_unknown_artist) }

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
            BrowseEmptyState(stringResource(emptyMessage), GrandSoniqIcons.MusicNote)
    }
}

@Preview(name = "Khám phá thể loại", showBackground = true, backgroundColor = 0xFF0E0D14, widthDp = 390, locale = "vi")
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

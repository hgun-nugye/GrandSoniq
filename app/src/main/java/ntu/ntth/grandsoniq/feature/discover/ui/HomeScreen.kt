package ntu.ntth.grandsoniq.feature.discover.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.ui.EqualizerWaveBars
import ntu.ntth.grandsoniq.core.ui.ErrorStateView
import ntu.ntth.grandsoniq.core.ui.MiniPlayerBar
import ntu.ntth.grandsoniq.core.ui.OfflineEmptyState
import ntu.ntth.grandsoniq.core.ui.SwipeToQueueRow
import ntu.ntth.grandsoniq.feature.discover.data.WeeklyMusicDna
import ntu.ntth.grandsoniq.feature.discover.domain.HomePersonalization
import ntu.ntth.grandsoniq.feature.discover.domain.HomePersonalizationSignals
import ntu.ntth.grandsoniq.feature.discover.domain.PersonalizedPlaylistItem
import ntu.ntth.grandsoniq.feature.discover.domain.PlaylistMatchReason
import ntu.ntth.grandsoniq.feature.discover.viewmodel.HomeUiState
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomBar
import ntu.ntth.grandsoniq.core.ui.MainTab
import ntu.ntth.grandsoniq.core.ui.PlayerDockLayout
import ntu.ntth.grandsoniq.core.ui.SkeletonBox
import ntu.ntth.grandsoniq.core.ui.homeBackdrop
import ntu.ntth.grandsoniq.core.ui.homeEdgeTint
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.core.ui.rememberShimmerProgress
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import java.util.Calendar
import kotlin.time.Duration.Companion.minutes

private val Background = HomeDesign.Background
private val Panel = HomeDesign.Artwork
private val Foreground = HomeDesign.Text
private val Muted = HomeDesign.Muted
private val Accent = HomeDesign.Lime
private val Divider = HomeDesign.Outline
private val SidePadding = HomeDesign.Gutter
private const val MAX_LATEST_SONGS = 9
private const val MAX_FEATURED_ITEMS = 5
private const val MAX_FEATURED_ALBUMS = 10

@Composable
internal fun HomeScreen(
    state: HomeUiState,
    onRetry: () -> Unit,
    currentSongId: String? = null,
    isPlaying: Boolean = false,
    onPlaySong: ((Song) -> Unit)? = null,
    onMoreClick: ((Song) -> Unit)? = null,
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    onOpenOffline: () -> Unit = {},
    onOpenMusicDna: () -> Unit = {},
    onAddToQueue: ((Song) -> Unit)? = null
) {
    val listState = rememberLazyListState()
    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            listState.animateScrollToItem(0)
        }
    }
    val recommendedSongs = remember(state.songs, state.personalizationSignals) {
        HomePersonalization.selectPersonalizedSongs(
            songs = state.songs,
            signals = state.personalizationSignals,
            limit = MAX_LATEST_SONGS
        )
    }
    val featuredPlaylists = remember(
        state.playlists,
        state.songs,
        state.artists,
        state.personalizationSignals
    ) {
        HomePersonalization.selectPersonalizedPlaylists(
            playlists = state.playlists,
            songs = state.songs,
            artists = state.artists,
            signals = state.personalizationSignals,
            limit = MAX_FEATURED_ITEMS
        )
    }
    val featuredAlbums = remember(state.albums, state.songs, state.personalizationSignals) {
        HomePersonalization.selectPersonalizedAlbums(
            albums = state.albums,
            songs = state.songs,
            signals = state.personalizationSignals,
            limit = MAX_FEATURED_ALBUMS
        )
    }
    val allAlbumsSorted = remember(state.albums, state.songs, state.personalizationSignals) {
        HomePersonalization.selectPersonalizedAlbums(
            albums = state.albums,
            songs = state.songs,
            signals = state.personalizationSignals,
            limit = state.albums.size.coerceAtLeast(1)
        )
    }
    val featuredArtists = remember(state.artists, state.songs, state.personalizationSignals) {
        HomePersonalization.selectPersonalizedArtists(
            artists = state.artists,
            songs = state.songs,
            signals = state.personalizationSignals,
            limit = MAX_FEATURED_ITEMS
        )
    }
    var showAllAlbumsSheet by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageWidth = minOf(HomeDesign.SongPage, (maxWidth - 58.dp).coerceAtLeast(1.dp))
        val density = LocalDensity.current
        var headerHeight by remember { mutableStateOf(HomeDesign.Header) }
        val songSectionTitle = stringResource(
            if (state.personalizationSignals.hasSignals) R.string.home_section_for_you else R.string.home_section_start_listening
        )
        val playlistSectionTitle = stringResource(
            if (featuredPlaylists.any { it.matchScore > 0 }) R.string.home_playlists_for_you else R.string.home_playlists_suggested
        )
        val artistSectionTitle = stringResource(
            if (state.personalizationSignals.preferredArtistIds.isNotEmpty()) R.string.home_artists_for_you else R.string.home_artists_section
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().homeScrollBlur(),
            contentPadding = PaddingValues(top = headerHeight + 22.dp, bottom = HomeDesign.DockContentPadding),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            if (state.isLoading && !state.hasAnyContent) {
                item {
                    HomeFeedSkeleton(pageWidth)
                }
            } else if (state.isOfflineEmpty) {
                item {
                    OfflineEmptyState(
                        onOpenDownloads = onOpenOffline,
                        onRetry = onRetry,
                        title = stringResource(R.string.offline_empty_title),
                        subtitle = stringResource(R.string.home_offline_subtitle)
                    )
                }
            } else if (state.errorMessage != null && !state.hasAnyContent) {
                item {
                    ErrorStateView(
                        message = state.errorMessage,
                        onRetry = onRetry,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else if (!state.isLoading && !state.isOfflineEmpty &&
                state.errorMessage == null && !state.hasAnyContent
            ) {
                item {
                    Text(
                        stringResource(R.string.home_all_empty),
                        Modifier.padding(horizontal = SidePadding),
                        color = Muted
                    )
                }
            }
            if (state.hasAnyContent && !state.isOfflineEmpty) {
                item {
                    WeeklyMusicDnaBanner(
                        dna = state.musicDnaSummary,
                        onClick = onOpenMusicDna
                    )
                }
            }
            if (recommendedSongs.isNotEmpty()) {
                item {
                    HomeSection(songSectionTitle, snap = true, headerSpacing = 12.dp) {
                        items(recommendedSongs.chunked(3)) { songs ->
                            Column(Modifier.width(pageWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                songs.forEach { song ->
                                    val downloaded = song.id in state.downloadedSongIds
                                    if (onAddToQueue != null) {
                                        SwipeToQueueRow(
                                            onSwipeToQueue = { onAddToQueue(song) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            SongTile(
                                                song = song,
                                                current = currentSongId == song.id,
                                                isPlaying = isPlaying,
                                                isDownloaded = downloaded,
                                                onPlaySong = onPlaySong,
                                                onMoreClick = onMoreClick
                                            )
                                        }
                                    } else {
                                        SongTile(
                                            song = song,
                                            current = currentSongId == song.id,
                                            isPlaying = isPlaying,
                                            isDownloaded = downloaded,
                                            onPlaySong = onPlaySong,
                                            onMoreClick = onMoreClick
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (state.hasAnyContent && !state.isOfflineEmpty && recommendedSongs.isEmpty()) {
                item {
                    EmptyHomeSection(
                        stringResource(
                            if (state.personalizationSignals.hasSignals) R.string.home_section_for_you else R.string.home_section_start_listening
                        ),
                        R.string.discover_empty
                    )
                }
            }
            if (featuredPlaylists.isNotEmpty()) {
                item {
                    HomeSection(playlistSectionTitle) {
                        items(featuredPlaylists, key = { it.playlist.id }) { item ->
                            PersonalizedPlaylistCard(
                                item = item,
                                onClick = { onPlaylistClick(item.playlist.id) }
                            )
                        }
                    }
                }
            }
            if (featuredArtists.isNotEmpty()) {
                item {
                    HomeSection(artistSectionTitle, itemSpacing = 16.dp) {
                        itemsIndexed(featuredArtists, key = { _, artist -> artist.id }) { index, artist ->
                            val isPreferred = artist.id in state.personalizationSignals.preferredArtistIds
                            ArtworkCard(
                                title = artist.name,
                                subtitle = stringResource(
                                    if (isPreferred) R.string.home_artist_preferred else R.string.common_artist
                                ),
                                url = artist.avatarUrl.ifBlank { artist.coverUrl },
                                gradientIndex = index,
                                fallbackIcon = Icons.Rounded.Person,
                                onClick = { onArtistClick(artist.id) }
                            )
                        }
                    }
                }
            }
            if (state.hasAnyContent && !state.isOfflineEmpty && featuredArtists.isEmpty()) {
                item { EmptyHomeSection(stringResource(R.string.home_artists_section), R.string.home_artists_empty) }
            }
            if (featuredAlbums.isNotEmpty()) {
                item {
                    HomeSection(
                        title = stringResource(R.string.home_albums_featured),
                        itemSpacing = 14.dp,
                        actionLabel = if (state.albums.size > 3) stringResource(R.string.home_see_all) else null,
                        onActionClick = { showAllAlbumsSheet = true }
                    ) {
                        items(featuredAlbums, key = { it.id }) { album ->
                            HomeAlbumCard(
                                album = album,
                                onClick = { onAlbumClick(album.id) }
                            )
                        }
                    }
                }
            }
            if (state.hasAnyContent && !state.isOfflineEmpty && featuredAlbums.isEmpty()) {
                item { EmptyHomeSection(stringResource(R.string.home_albums_featured), R.string.home_albums_empty) }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(HomeDesign.DockFade).homeEdgeTint(top = false))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(maxOf(HomeDesign.HeaderFade, headerHeight + 32.dp))
            .homeEdgeTint(top = true))
        HomeHeader(
            avatarUrl = userAvatarUrl,
            onAvatarClick = onAvatarClick,
            modifier = Modifier.align(Alignment.TopCenter).onSizeChanged {
                headerHeight = with(density) { it.height.toDp() }
            }
        )
    }

    if (showAllAlbumsSheet && allAlbumsSorted.isNotEmpty()) {
        AllAlbumsBottomSheet(
            albums = allAlbumsSorted,
            onDismiss = { showAllAlbumsSheet = false },
            onAlbumClick = { albumId ->
                showAllAlbumsSheet = false
                onAlbumClick(albumId)
            }
        )
    }
}

@Composable
private fun WeeklyMusicDnaBanner(
    dna: WeeklyMusicDna?,
    onClick: () -> Unit
) {
    val topArtistName = dna?.topArtist?.artistName?.takeIf { it.isNotBlank() }
    val minutes = dna?.totalMinutes ?: 0L
    val subtitle = when {
        dna == null || !dna.hasData -> stringResource(R.string.home_dna_empty_subtitle)
        topArtistName != null && minutes > 0L ->
            stringResource(R.string.home_dna_minutes_artist, minutes, topArtistName)
        topArtistName != null ->
            stringResource(R.string.home_dna_plays_artist, dna.totalPlays, topArtistName)
        else ->
            stringResource(R.string.home_dna_plays_story, dna.totalPlays)
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = SidePadding)
            .heightIn(min = HomeDesign.DnaHeight).clip(HomeDesign.DnaShape)
            .drawWithCache {
                val gradient = Brush.linearGradient(
                    listOf(Accent, HomeDesign.DnaMint), end = Offset(size.width, size.height * 1.4f)
                )
                val bar = 8.dp.toPx()
                val gap = 5.dp.toPx()
                val heights = floatArrayOf(20f, 36f, 54f, 68f, 51f, 33f, 19f)
                onDrawBehind {
                    drawRect(gradient)
                    val left = size.width - 30.dp.toPx() - (bar + gap) * heights.size
                    heights.forEachIndexed { index, height ->
                        val pixels = height.dp.toPx()
                        drawRoundRect(
                            Color.White.copy(alpha = 0.5f),
                            topLeft = Offset(left + index * (bar + gap), (size.height - pixels) / 2f),
                            size = Size(bar, pixels), cornerRadius = CornerRadius(bar / 2f)
                        )
                    }
                }
            }
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(56.dp).background(HomeDesign.OnLime, HomeDesign.IconTileShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Accent, modifier = Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.nav_source_music_dna), color = HomeDesign.OnLime, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = HomeDesign.DnaMuted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(34.dp).background(HomeDesign.OnLime, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.ChevronRight, stringResource(R.string.home_dna_view_desc), tint = Accent)
        }
    }
}

@Composable
private fun HomeHeader(
    avatarUrl: String,
    onAvatarClick: (() -> Unit)?,
    modifier: Modifier
) {
    val greeting by produceState(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        while (true) {
            value = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            delay(1.minutes)
        }
    }
    val profileLabel = stringResource(R.string.home_profile)
    val avatarRing = remember { Brush.linearGradient(listOf(Accent, HomeDesign.Violet)) }
    Row(
        modifier.fillMaxWidth().heightIn(min = HomeDesign.Header)
            .padding(start = SidePadding, end = SidePadding, top = 26.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(avatarRing)
            .then(if (onAvatarClick == null) Modifier else Modifier.clickable(onClick = onAvatarClick)
                .semantics { contentDescription = profileLabel })
            .padding(2.dp).background(HomeDesign.Artwork, CircleShape)) {
            HomeArtwork(avatarUrl, Modifier.fillMaxSize(), CircleShape, Icons.Rounded.Person)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(when (greeting) {
                in 0..11 -> R.string.home_greeting_morning
                in 12..17 -> R.string.home_greeting_afternoon
                else -> R.string.home_greeting_evening
            }), color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
            Text(stringResource(R.string.home_title), Modifier.semantics { heading() },
                color = Foreground, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(44.dp).background(Color.White.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Notifications, stringResource(R.string.header_notifications),
                tint = Foreground, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun EmptyHomeSection(title: String, message: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = SidePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeHeading(title)
        Text(stringResource(message), color = Muted, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().background(HomeDesign.Surface, HomeDesign.SongShape).padding(14.dp))
    }
}

@Composable
private fun HomeFeedSkeleton(pageWidth: Dp) {
    val shimmer = rememberShimmerProgress()
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        SkeletonBox(Modifier.fillMaxWidth().padding(horizontal = SidePadding).height(HomeDesign.DnaHeight),
            HomeDesign.DnaShape, shimmer)
        Column(Modifier.padding(horizontal = SidePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkeletonBox(Modifier.size(132.dp, 22.dp), shimmerProgress = shimmer)
            repeat(3) {
                SkeletonBox(Modifier.width(pageWidth).height(HomeDesign.SongHeight), HomeDesign.SongShape, shimmer)
            }
        }
        listOf(HomeDesign.ArtistCover to CircleShape, HomeDesign.AlbumCover to HomeDesign.AlbumShape).forEach { (size, shape) ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SkeletonBox(Modifier.padding(horizontal = SidePadding).size(120.dp, 22.dp), shimmerProgress = shimmer)
                LazyRow(contentPadding = PaddingValues(horizontal = SidePadding),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), userScrollEnabled = false) {
                    items(3) { SkeletonBox(Modifier.size(size), shape, shimmer) }
                }
            }
        }
    }
}

@Composable
private fun PersonalizedPlaylistCard(
    item: PersonalizedPlaylistItem,
    onClick: () -> Unit
) {
    val playlist = item.playlist
    val owner = playlist.ownerName.ifBlank { stringResource(R.string.app_name) }
    val countLabel = if (item.songCount > 0) {
        stringResource(R.string.home_playlist_songs_count, item.songCount)
    } else {
        stringResource(R.string.home_playlist_fallback)
    }
    val reasonLabel = when (val reason = item.matchReason) {
        is PlaylistMatchReason.Artist -> stringResource(R.string.home_match_artist, reason.artistName)
        PlaylistMatchReason.FavoriteSongs -> stringResource(R.string.home_match_favorites)
        PlaylistMatchReason.RecentSongs -> stringResource(R.string.home_match_recent)
        is PlaylistMatchReason.Genre -> stringResource(R.string.home_match_genre, reason.genreName)
        PlaylistMatchReason.Taste -> stringResource(R.string.home_match_taste)
        null -> null
    }
    val subtitle = reasonLabel ?: "$owner · $countLabel"

    Column(
        modifier = Modifier
            .width(152.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(RoundedCornerShape(10.dp))
        ) {
            HomeArtwork(
                url = item.displayCoverUrl,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(10.dp),
                fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic
            )
            if (item.matchScore > 0) {
                Surface(
                    color = Background.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_playlist_match_badge),
                        color = Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(top = 7.dp)) {
            MediaText(
                title = playlist.name,
                subtitle = subtitle
            )
        }
    }
}

internal fun selectFeaturedPlaylists(
    playlists: List<Playlist>,
    limit: Int = MAX_FEATURED_ITEMS
): List<Playlist> = HomePersonalization.selectPersonalizedPlaylists(
    playlists = playlists,
    songs = emptyList(),
    artists = emptyList(),
    signals = HomePersonalizationSignals(),
    limit = limit
).map { it.playlist }

@Composable
private fun HomeSection(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    itemSpacing: Dp = 12.dp,
    headerSpacing: Dp = 14.dp,
    snap: Boolean = false,
    content: LazyListScope.() -> Unit
) {
    val rowState = rememberLazyListState()
    val snapBehavior = rememberSnapFlingBehavior(rowState)
    Column(verticalArrangement = Arrangement.spacedBy(headerSpacing)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SidePadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomeHeading(title, Modifier.weight(1f))
            if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                TextButton(
                    onClick = onActionClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = actionLabel,
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = SidePadding),
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            flingBehavior = if (snap) snapBehavior else androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior(),
            content = content
        )
    }
}

@Composable
private fun HomeHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, color = Foreground,
        fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
}

@Composable
private fun HomeAlbumCard(
    album: Album,
    onClick: () -> Unit
) {
    val year = remember(album.releaseDate) { DateTimeUtils.formatYear(album.releaseDate) }
    val trackCountText = if (album.songIds.isNotEmpty()) {
        stringResource(R.string.home_album_tracks_count, album.songIds.size)
    } else {
        stringResource(R.string.home_album_fallback)
    }
    val subtitle = listOf(album.artistName, trackCountText, year)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    Column(
        modifier = Modifier
            .width(HomeDesign.AlbumCover)
            .clip(HomeDesign.AlbumShape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(HomeDesign.AlbumCover)
                .clip(HomeDesign.AlbumShape)
        ) {
            HomeArtwork(
                url = album.coverUrl,
                modifier = Modifier.fillMaxSize(),
                shape = HomeDesign.AlbumShape,
                fallbackIcon = Icons.Rounded.Album
            )
            if (year.isNotBlank()) {
                Surface(
                    color = Background.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = year,
                        color = Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(top = 8.dp)) {
            MediaText(
                title = album.title,
                subtitle = subtitle, compactTitle = true
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllAlbumsBottomSheet(
    albums: List<Album>,
    onDismiss: () -> Unit,
    onAlbumClick: (String) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        contentColor = Foreground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = stringResource(R.string.home_all_albums_title, albums.size),
                color = Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            HorizontalDivider(
                color = Divider,
                modifier = Modifier.padding(vertical = 6.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(albums, key = { it.id }) { album ->
                    val year = DateTimeUtils.formatYear(album.releaseDate)
                    val trackLabel = if (album.songIds.isNotEmpty()) {
                        stringResource(R.string.home_album_tracks_count, album.songIds.size)
                    } else {
                        stringResource(R.string.home_album_fallback)
                    }
                    val meta = listOf(album.artistName, trackLabel, year)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAlbumClick(album.id) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HomeArtwork(
                            url = album.coverUrl,
                            modifier = Modifier.size(54.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = Icons.Rounded.Album
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = album.title,
                                color = Foreground,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = meta,
                                color = Muted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = Muted
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun SongTile(
    song: Song,
    current: Boolean,
    isPlaying: Boolean,
    isDownloaded: Boolean = false,
    onPlaySong: ((Song) -> Unit)?,
    onMoreClick: ((Song) -> Unit)? = null
) {
    val playing = current && isPlaying
    val titleColor by animateColorAsState(if (current) Accent else Foreground, label = "Song title")
    val playbackDescription = stringResource(if (playing) R.string.home_now_playing else R.string.home_paused)
    val availability = songPlaybackAvailability(song, isDownloaded)
    val effectiveAvailability = availability
    val playClick = songPlaybackAvailabilityClick(song, isDownloaded) { onPlaySong?.invoke(song) }
    val clickModifier = if (onPlaySong != null || effectiveAvailability != SongPlaybackAvailability.AVAILABLE) {
        Modifier.clickable(onClick = playClick)
    } else Modifier
    val moreLabel = stringResource(R.string.home_song_menu)
    val moreModifier = if (onMoreClick != null) {
        Modifier.size(46.dp).clip(CircleShape).clickable { onMoreClick(song) }
            .semantics { contentDescription = moreLabel }
    } else {
        Modifier.size(22.dp)
    }

    Row(
        Modifier.fillMaxWidth().heightIn(min = HomeDesign.SongHeight).clip(HomeDesign.SongShape)
            .background(HomeDesign.Surface).border(1.dp, HomeDesign.Outline, HomeDesign.SongShape)
            .then(clickModifier)
            .semantics { if (current) stateDescription = playbackDescription }
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        HomeArtwork(
            url = song.coverUrl,
            modifier = Modifier.size(HomeDesign.SongCover).alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.65f),
            shape = HomeDesign.CoverShape,
            fallbackIcon = Icons.Rounded.MusicNote
        )
        Box(Modifier.weight(1f)) {
            MediaText(song.title, song.artistName, titleColor, isDownloaded = isDownloaded)
        }
        SongPlaybackStatusIcon(effectiveAvailability)
        Box(modifier = moreModifier, contentAlignment = Alignment.Center) {
            PlaybackIndicator(playing)
        }
    }
}

@Composable
private fun PlaybackIndicator(playing: Boolean) {
    val transition = updateTransition(playing, label = "Playback icon")
    val equalizerAlpha by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 220) },
        label = "Equalizer alpha"
    ) { if (it) 1f else 0f }

    Box(
        modifier = Modifier
            .size(24.dp)
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.MoreHoriz,
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(22.dp).graphicsLayer { alpha = 1f - equalizerAlpha }
        )
        if (transition.currentState || transition.targetState) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = equalizerAlpha
                        scaleY = 0.65f + 0.35f * equalizerAlpha
                    },
                contentAlignment = Alignment.Center
            ) {
                EqualizerWaveBars(
                    isAnimating = playing,
                    color = Accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ArtworkCard(
    title: String,
    subtitle: String,
    url: String,
    gradientIndex: Int,
    fallbackIcon: ImageVector,
    onClick: () -> Unit
) {
    val ring = remember(gradientIndex) {
        val colors = when (gradientIndex % 3) {
            0 -> listOf(Accent, HomeDesign.Coral)
            1 -> listOf(HomeDesign.Coral, HomeDesign.Violet)
            else -> listOf(HomeDesign.Violet, Accent)
        }
        Brush.linearGradient(colors)
    }
    Column(
        Modifier.width(HomeDesign.ArtistCover).clip(HomeDesign.CoverShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(HomeDesign.ArtistCover).background(ring, CircleShape)
            .padding(3.dp).background(Background, CircleShape).padding(3.dp)) {
            HomeArtwork(url, Modifier.fillMaxSize(), CircleShape, fallbackIcon)
        }
        Spacer(Modifier.height(10.dp))
        MediaText(title, subtitle, horizontalAlignment = Alignment.CenterHorizontally)
    }
}

@Composable
private fun HomeArtwork(url: String, modifier: Modifier, shape: Shape, fallbackIcon: ImageVector) {
    Artwork(url, modifier, shape, fallbackIcon, HomeDesign.Artwork, HomeDesign.Muted)
}

@Composable
internal fun Artwork(
    url: String,
    modifier: Modifier,
    shape: Shape,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    placeholderColor: Color = Color(0xFF191919),
    placeholderTint: Color = Color(0xFFB2BBB4)
) {
    Box(modifier.clip(shape).background(placeholderColor), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = fallbackIcon,
            contentDescription = null,
            tint = placeholderTint,
            modifier = Modifier.size(28.dp)
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

@Composable
private fun MediaText(
    title: String,
    subtitle: String,
    titleColor: Color = Foreground,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    isDownloaded: Boolean = false,
    compactTitle: Boolean = false
) {
    Column(horizontalAlignment = horizontalAlignment) {
        Text(
            title,
            color = titleColor,
            fontSize = if (compactTitle) 14.sp else 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank() || isDownloaded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isDownloaded) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(Accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(R.string.common_downloaded),
                            tint = Background,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        color = Muted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Preview(name = "Trang chủ", widthDp = 390, heightDp = 820)
@Preview(name = "Chữ lớn", widthDp = 360, heightDp = 640, fontScale = 1.3f)
@Composable
private fun HomeScreenPreview() {
    val sampleSongs = listOf(
        Song(id = "s1", title = "Sau cơn mưa", artistName = "An Nhiên", genre = "Indie"),
        Song(id = "s2", title = "Đèn phố", artistName = "Hải Nam", genre = "Ballad"),
        Song(id = "s3", title = "Một ngày nhẹ tênh", artistName = "Mây Xanh", genre = "Lofi")
    )
    val sampleState = HomeUiState(
        isLoading = false,
        songs = sampleSongs,
        playlists = listOf(
            Playlist(
                id = "pl_1",
                name = "Đường về nhà",
                ownerName = "GrandSoniq",
                category = "mood",
                isPublic = true,
                songIds = List(14) { "s$it" }
            )
        ),
        albums = listOf(
            Album(
                id = "alb_1",
                title = "Sau Cơn Mưa",
                artistName = "An Nhiên",
                songIds = listOf("s1", "s2", "s3"),
                releaseDate = 1_715_000_000_000L
            ),
            Album(
                id = "alb_2",
                title = "Sky Tour",
                artistName = "Sơn Tùng M-TP",
                songIds = listOf("s1", "s2", "s3", "s4", "s5"),
                releaseDate = 1_685_000_000_000L
            )
        ),
        artists = listOf(
            Artist(id = "art_1", name = "An Nhiên", isVerified = true)
        )
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Box(Modifier.fillMaxSize().homeBackdrop()) {
            PlayerDockLayout(overlay = true, content = {
                HomeScreen(state = sampleState, onRetry = {}, currentSongId = "s1", isPlaying = true)
            }, dock = {
                Column {
                    MiniPlayerBar(
                        song = sampleSongs.first(), isPlaying = true, progress = 0.3f,
                        onTogglePlayPause = {}, onNext = {}, onClick = {}, homeStyle = true
                    )
                    GrandSoniqBottomBar(MainTab.Home, MainTab.entries.toSet(), {}, homeStyle = true)
                }
            })
        }
    }
}

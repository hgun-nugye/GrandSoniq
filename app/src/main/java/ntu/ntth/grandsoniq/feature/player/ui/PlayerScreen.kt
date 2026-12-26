package ntu.ntth.grandsoniq.feature.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtist
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtwork
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerSurface
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerTitle
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiEvent
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiState
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import ntu.ntth.grandsoniq.feature.player.service.RepeatMode
import ntu.ntth.grandsoniq.feature.player.service.demoAdPosterUrl
import ntu.ntth.grandsoniq.feature.player.service.playbackRenderersFactory

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.key
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpOffset
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.ui.rememberCoverColor
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepositoryImpl
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardMode
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardShareRenderer
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardShareSheet
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerRoute(
    viewModel: PlayerViewModel,
    onCollapse: () -> Unit,
    onOpenLyrics: () -> Unit,
    onNavigateArtist: (String) -> Unit,
    onNavigateAlbum: (String) -> Unit,
    onNavigatePublisher: (String) -> Unit = {},
    allowFollow: Boolean = true,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val context = LocalContext.current
    var notificationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        viewModel.refreshAudioOutputDevice()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationPermissionRequested) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionRequested = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val isDemoAdPlaying by viewModel.isDemoAdPlaying.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.setNowPlayingVisible(true)
        onPauseOrDispose { viewModel.setNowPlayingVisible(false) }
    }
    if (isDemoAdPlaying) {
        val playback by viewModel.playbackSnapshot.collectAsStateWithLifecycle()
        DemoAdPlayer(
            isPlaying = playback.isPlaying,
            isBuffering = playback.isBuffering,
            aspectRatio = playback.demoAdVideoAspectRatio,
            positionMs = playback.demoAdPositionMs,
            durationMs = playback.demoAdDurationMs,
            onCollapse = onCollapse,
            onTogglePlayPause = viewModel::togglePlayPause,
            onAttachVideo = viewModel::attachDemoAdVideo,
            onDetachVideo = viewModel::detachDemoAdVideo
        )
        return
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val shareChooser = stringResource(R.string.share_song_chooser)
    val snackbarHostState = remember { SnackbarHostState() }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }
    var showArtistsSheet by remember { mutableStateOf(false) }
    var selectedPublisherForDialog by remember { mutableStateOf<Publisher?>(null) }
    var lyricCardInitialMode by remember { mutableStateOf<LyricCardMode?>(null) }

    LaunchedEffect(state.currentSong?.id) {
        val song = state.currentSong ?: return@LaunchedEffect
        if (song.lyrics.isBlank()) {
            viewModel.refreshCurrentSongDetails(song.id)
        }
    }

    LaunchedEffect(showArtistsSheet, showSongInfoDialog, state.currentSong?.id) {
        val activeSong = state.currentSong ?: return@LaunchedEffect
        val alreadyLoading = state.isLoadingSongArtists && state.songArtistsSongId == activeSong.id
        val forceRefresh = showArtistsSheet || showSongInfoDialog
        if (!alreadyLoading && (
                forceRefresh ||
                    activeSong.resolvedArtistIds().isNotEmpty() ||
                    activeSong.publisherId.isNotBlank() ||
                    activeSong.publisher != null
                )
        ) {
            viewModel.loadArtistsForSong(activeSong, forceRefresh = forceRefresh)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is PlayerUiEvent.ShowMessage -> snackbarHostState.showFeedback(event.message)
                is PlayerUiEvent.ShareSong -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, event.shareText)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, shareChooser))
                }
            }
        }
    }

    val queueBlurRadius by animateDpAsState(
        targetValue = if (showQueueSheet) 10.dp else 0.dp,
        animationSpec = tween(220),
        label = "player_queue_backdrop_blur"
    )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { GrandSoniqSnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        PlayerScreen(
            state = state,
            onCollapse = onCollapse,
            onOpenMenu = { showMenuSheet = true },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSeekTo = viewModel::seekTo,
            onSkipNext = viewModel::skipNext,
            onSkipPrevious = viewModel::skipPrevious,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeatMode = viewModel::cycleRepeatMode,
            onToggleFavorite = { viewModel.toggleFavorite(state.currentSong) },
            onOpenLyrics = onOpenLyrics,
            onOpenSleepTimer = { showSleepTimerSheet = true },
            onOpenQueue = { showQueueSheet = true },
            onOpenOutputDevice = { viewModel.openAudioOutputPicker(context) },
            onArtistClick = onNavigateArtist,
            onOpenArtists = { showArtistsSheet = true },
            onPublisherClick = { publisher ->
                if (publisher.id.isNotBlank()) {
                    onNavigatePublisher(publisher.id)
                } else {
                    selectedPublisherForDialog = publisher
                }
            },
            onShareCard = { lyricCardInitialMode = LyricCardMode.SONG },
            onShareLyricsCard = { lyricCardInitialMode = LyricCardMode.LYRICS },
            onToggleFollowArtist = if (allowFollow) viewModel::toggleFollowArtist else null,
            onDismissError = viewModel::clearError,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = Modifier
                .padding(innerPadding)
                .then(if (queueBlurRadius > 0.dp) Modifier.blur(queueBlurRadius) else Modifier)
        )
    }

    val currentSong = state.currentSong
    if (showMenuSheet && currentSong != null) {
        val isCurrentDownloaded = currentSong.id in state.downloadedSongIds
        val isCurrentDownloading = currentSong.id in state.downloadingSongIds
        SongMenuSheet(
            song = currentSong,
            isFavorite = state.isFavorite,
            isDownloaded = isCurrentDownloaded,
            isDownloading = isCurrentDownloading,
            onDismiss = { showMenuSheet = false },
            onToggleFavorite = {
                viewModel.toggleFavorite(currentSong)
                showMenuSheet = false
            },
            onAddToPlaylist = {
                showMenuSheet = false
                viewModel.loadUserPlaylists()
                showAddToPlaylistDialog = true
            },
            onPlayNext = {
                viewModel.playNextInQueue(currentSong)
                showMenuSheet = false
            },
            onAddToQueue = {
                viewModel.addToQueue(currentSong)
                showMenuSheet = false
            },
            onDownloadClick = {
                showMenuSheet = false
                if (isCurrentDownloaded) {
                    viewModel.deleteDownloadedSong(currentSong)
                } else {
                    viewModel.downloadSong(currentSong)
                }
            },
            onOpenLyrics = {
                showMenuSheet = false
                onOpenLyrics()
            },
            onOpenSleepTimer = {
                showMenuSheet = false
                showSleepTimerSheet = true
            },
            onOpenArtistById = if (currentSong.resolvedArtistIds().isNotEmpty()) {
                { artistId ->
                    showMenuSheet = false
                    onNavigateArtist(artistId)
                }
            } else {
                null
            },
            onOpenCredits = {
                showMenuSheet = false
                showArtistsSheet = true
            },
            onOpenAlbum = if (currentSong.albumId.isNotBlank()) {
                {
                    showMenuSheet = false
                    onNavigateAlbum(currentSong.albumId)
                }
            } else {
                null
            },
            onShare = {
                showMenuSheet = false
                lyricCardInitialMode = LyricCardMode.SONG
            },
            onShowSongInfo = {
                showMenuSheet = false
                showSongInfoDialog = true
            }
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerSheet(
            sleepTimer = state.sleepTimer,
            currentQuality = state.audioQuality,
            currentSong = state.currentSong,
            onSelectPreset = viewModel::selectSleepTimerPreset,
            onSelectQuality = viewModel::setAudioQuality,
            onDismiss = { showSleepTimerSheet = false },
            effectiveQuality = state.effectiveQuality,
            dataSaverEnabled = state.dataSaverEnabled
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            queue = state.queue,
            currentIndex = state.currentIndex,
            userQueuedSongIds = state.userQueuedSongIds,
            autoplaySongIds = state.autoplaySongIds,
            sourceTitle = state.sourceTitle,
            isPlaying = state.isPlaying,
            autoplayEnabled = state.autoplayEnabled,
            canReorderQueue = state.canReorderQueue,
            onPlayAt = { index ->
                viewModel.playQueueAt(index)
            },
            onRemoveAt = viewModel::removeFromQueue,
            onMoveAt = viewModel::moveQueueItem,
            onReorderRestricted = {
                showQueueSheet = false
                viewModel.requestQueueReorderAccess()
            },
            onToggleAutoplay = viewModel::setAutoplayEnabled,
            onSaveQueueAsPlaylist = {
                showQueueSheet = false
                showSaveQueueDialog = true
            },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showSaveQueueDialog) {
        val defaultName = state.sourceTitle.takeIf { it.isNotBlank() }
            ?.let { stringResource(R.string.player_queue_source, it) }
            ?: stringResource(R.string.player_queue_fallback_source)
        val savableQueue = state.queue.filter { it.id !in state.autoplaySongIds }
        val previewCoverUrl = state.currentSong?.coverUrl?.takeIf { it.isNotBlank() }
            ?: savableQueue.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
        SaveQueueAsPlaylistDialog(
            songCount = savableQueue.size,
            defaultName = defaultName,
            coverUrl = previewCoverUrl,
            onDismiss = { showSaveQueueDialog = false },
            onConfirm = { name, desc, isPublic ->
                showSaveQueueDialog = false
                viewModel.saveQueueAsPlaylist(name, desc, isPublic)
            }
        )
    }

    if (showAddToPlaylistDialog && currentSong != null) {
        PlaylistPickerSheet(
            title = stringResource(R.string.song_menu_add_to_playlist),
            songId = currentSong.id,
            playlists = state.userPlaylists,
            isLoading = state.isLoadingPlaylists,
            onSelectPlaylist = { playlist ->
                viewModel.addSongToPlaylist(playlist, currentSong)
                showAddToPlaylistDialog = false
            },
            onDismiss = { showAddToPlaylistDialog = false }
        )
    }

    if (showSongInfoDialog && currentSong != null) {
        SongInfoDialog(
            song = currentSong,
            currentQuality = state.effectiveQuality,
            resolvedArtists = state.songArtists.takeIf { state.songArtistsSongId == currentSong.id }.orEmpty(),
            resolvedCredits = state.songArtistCredits.takeIf { state.songArtistsSongId == currentSong.id }.orEmpty(),
            onDismiss = { showSongInfoDialog = false }
        )
    }

    selectedPublisherForDialog?.let { publisher ->
        PublisherInfoDialog(
            publisher = publisher,
            onDismiss = { selectedPublisherForDialog = null }
        )
    }

    if (showArtistsSheet && currentSong != null) {
        SongArtistsBottomSheet(
            song = currentSong,
            artists = state.songArtists,
            publisher = state.songPublisher ?: currentSong.publisher,
            isLoading = state.isLoadingSongArtists,
            followingArtistIds = state.followingArtistIds,
            followingPublisherIds = state.followingPublisherIds,
            onSelectArtist = { artistId ->
                showArtistsSheet = false
                onNavigateArtist(artistId)
            },
            onSelectPublisherProfile = { publisherId ->
                showArtistsSheet = false
                onNavigatePublisher(publisherId)
            },
            onToggleFollow = if (allowFollow) viewModel::toggleFollowArtist else null,
            onToggleFollowPublisher = if (allowFollow) viewModel::toggleFollowPublisher else null,
            artistCredits = state.songArtistCredits.takeIf { state.songArtistsSongId == currentSong.id }.orEmpty(),
            onDismiss = { showArtistsSheet = false }
        )
    }

    lyricCardInitialMode?.let { mode ->
        if (currentSong != null) {
            val fallbackArtistName = stringResource(R.string.common_artist)
            val loadedArtists = state.songArtists.takeIf { state.songArtistsSongId == currentSong.id }.orEmpty()
            val resolvedArtist = remember(currentSong, loadedArtists, fallbackArtistName) {
                LyricCardShareRenderer.resolveArtistDisplayName(currentSong, fallbackArtistName, loadedArtists)
            }
            val lyricLines = remember(currentSong.id, state.lyrics, currentSong.lyrics) {
                LyricCardShareRenderer.resolveSongLyricLines(currentSong, state.lyrics)
            }
            val cardColor = rememberCoverColor(currentSong, PlayerDesign.DefaultBase)
            LyricCardShareSheet(
                songId = currentSong.id,
                songTitle = currentSong.title,
                artistName = resolvedArtist,
                coverUrl = currentSong.coverUrl,
                albumPrimaryColor = cardColor,
                allLyricLines = lyricLines,
                activeLyricIndex = state.activeLyricIndex,
                initialMode = mode,
                onDismiss = { lyricCardInitialMode = null }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    onCollapse: () -> Unit,
    onOpenMenu: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenQueue: () -> Unit,
    onArtistClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenArtists: () -> Unit = {},
    onPublisherClick: (Publisher) -> Unit = {},
    onOpenOutputDevice: () -> Unit = {},
    onCycleRepeatMode: () -> Unit = {},
    onShareCard: () -> Unit = {},
    onShareLyricsCard: () -> Unit = {},
    onDismissError: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onToggleFollowArtist: ((Artist) -> Unit)? = null
) {
    val song = state.currentSong
    val cover = rememberCoverColor(song, PlayerDesign.DefaultBase)
    val targetColor = remember(cover) { readableLyricsColor(cover) }
    val base by animateColorAsState(targetColor, tween(360), label = "Now Playing cover color")
    val videoUrl = song?.shortVideoUrl?.trim().orEmpty()
    val scrollState = rememberScrollState()
    var useVinylDisc by rememberSaveable { mutableStateOf(true) }
    val isScreenVisible = animatedVisibilityScope == null ||
        animatedVisibilityScope.transition.targetState == EnterExitState.Visible
    Box(
        modifier = modifier.fillMaxSize()
            .sharedPlayerSurface(sharedTransitionScope, animatedVisibilityScope)
            .background(HomeDesign.Background)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { translationY = -scrollState.value.toFloat() }
                .drawWithCache {
                    val coverHeight = (size.width - (PlayerDesign.Gutter * 2).toPx()).coerceAtLeast(0f)
                    val fadeStart = 76.dp.toPx() + coverHeight * 0.75f
                    val fadeEnd = maxOf(size.height, fadeStart + 160.dp.toPx())
                    val holdFraction = fadeStart / fadeEnd
                    val brush = Brush.verticalGradient(
                        0f to lerp(base, Color.Black, 0.12f),
                        holdFraction to lerp(base, Color.Black, 0.24f),
                        (holdFraction + (1f - holdFraction) * 0.55f) to lerp(base, HomeDesign.Background, 0.68f),
                        1f to HomeDesign.Background,
                        endY = fadeEnd
                    )
                    onDrawBehind { drawRect(brush) }
                }
        )
        if (videoUrl.isNotBlank() && song != null) {
            val videoKey = "${song.id}|$videoUrl"
            key(videoKey) {
                NowPlayingVideo(
                    videoKey = videoKey,
                    videoUrl = videoUrl,
                    isPlaying = state.isPlaying && isScreenVisible,
                    base = base,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer { translationY = -scrollState.value.toFloat() }
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PlayerTopBar(
                songTitle = song?.title.orEmpty(),
                hasSong = song != null,
                onCollapse = onCollapse,
                onOpenMenu = onOpenMenu
            )

            val offlineMessage = state.offlinePlaybackNotice?.let { notice ->
                stringResource(
                    when (notice) {
                        OfflinePlaybackNotice.NOT_SIGNED_IN -> R.string.offline_notice_not_signed_in
                        OfflinePlaybackNotice.REAUTHENTICATE -> R.string.offline_notice_reauthenticate
                        OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED -> R.string.offline_notice_premium_may_expire
                        OfflinePlaybackNotice.PREMIUM_EXPIRED -> R.string.offline_notice_premium_expired
                        OfflinePlaybackNotice.NETWORK_REQUIRED -> R.string.song_needs_network
                        OfflinePlaybackNotice.STREAM_UNAVAILABLE -> R.string.offline_notice_stream_unavailable
                    }
                )
            }
            val visibleError = state.errorMessage ?: offlineMessage
            if (!visibleError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.50f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PlayerDesign.CardMargin)
                        .clickable(onClick = onDismissError)
                ) {
                    Text(
                        text = visibleError,
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            if (song == null) {
                EmptyPlayerContent(
                    onCollapse = onCollapse,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 80.dp)
                )
                return@Column
            }

            if (videoUrl.isNotBlank()) {
                Spacer(
                    Modifier.fillMaxWidth().padding(top = 12.dp)
                        .padding(horizontal = PlayerDesign.Gutter).aspectRatio(1f)
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = 12.dp)
                        .padding(horizontal = PlayerDesign.Gutter)
                        .aspectRatio(1f),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = useVinylDisc,
                        transitionSpec = {
                            fadeIn(tween(220)) togetherWith fadeOut(tween(180))
                        },
                        label = "PlayerArtworkStyle",
                        modifier = Modifier.fillMaxSize()
                    ) { showVinyl ->
                        if (showVinyl) {
                            VinylDiscArtwork(
                                songId = song.id,
                                coverUrl = song.coverUrl,
                                isPlaying = state.isPlaying && isScreenVisible,
                                base = base,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .sharedPlayerArtwork(song.id, sharedTransitionScope, animatedVisibilityScope)
                            )
                        } else {
                            GrandSoniqArtwork(
                                url = song.coverUrl,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .sharedPlayerArtwork(song.id, sharedTransitionScope, animatedVisibilityScope)
                                    .dropShadow(
                                        PlayerDesign.CoverShape,
                                        Shadow(radius = 48.dp, color = lerp(base, Color.Black, 0.92f).copy(alpha = 0.55f), offset = DpOffset(0.dp, 24.dp))
                                    ),
                                shape = PlayerDesign.CoverShape,
                                fallbackIcon = GrandSoniqIcons.MusicNote,
                                iconSizeFraction = 0.34f
                            )
                        }
                    }
                    val toggleDesc = stringResource(R.string.player_artwork_toggle_desc)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = toggleDesc,
                                onClick = { useVinylDisc = !useVinylDisc }
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("player_artwork_mode_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = GrandSoniqIcons.Album,
                            contentDescription = toggleDesc,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(
                                if (useVinylDisc) R.string.player_artwork_cover_mode
                                else R.string.player_artwork_vinyl_mode
                            ),
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            val fallbackArtistName = stringResource(R.string.common_artist)
            val loadedArtists = state.songArtists.takeIf { state.songArtistsSongId == song.id }.orEmpty()
            val loadedCredits = state.songArtistCredits.takeIf { state.songArtistsSongId == song.id }.orEmpty()
            val artists = remember(song, loadedArtists, fallbackArtistName) {
                loadedArtists.ifEmpty { PlayerRepositoryImpl.mergeResolvedArtists(song, emptyMap()) }
                    .filter { it.name.isNotBlank() && it.name != "Nghệ sĩ" && it.name != fallbackArtistName }
            }
            val songPublisher = state.songPublisher ?: song.publisher
            val displayArtists = remember(song, artists, loadedCredits, fallbackArtistName) {
                val creditsById = loadedCredits.ifEmpty { song.resolvedArtistCredits() }.associateBy { it.artistId }
                val performingNames = artists.filter { artist ->
                    val role = artist.id.takeIf { it.isNotBlank() }?.let { creditsById[it]?.role }
                    role == null || role.isPerforming
                }.map { it.name }
                performingNames
                    .ifEmpty { artists.map { it.name } }
                    .ifEmpty { song.resolvedArtistNames().filterNot { it == "Nghệ sĩ" || it == fallbackArtistName } }
                    .distinct()
                    .joinToString(", ")
            }

            val lyricIndex = state.activeLyricIndex
            val lyric = state.lyrics.getOrNull(lyricIndex)?.text
            if (state.hasSyncedLyrics) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp)
                        .padding(horizontal = PlayerDesign.Gutter)
                        .height(52.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    if (!lyric.isNullOrBlank()) {
                        key(song.id) { NowPlayingLyric(lyricIndex, lyric) }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (state.hasSyncedLyrics) 8.dp else 20.dp)
                    .padding(horizontal = PlayerDesign.Gutter),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    PingPongMarqueeText(
                        text = song.title,
                        style = TextStyle(
                            color = Color.White,
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_song_title")
                            .sharedPlayerTitle(song.id, sharedTransitionScope, animatedVisibilityScope)
                    )
                    if (displayArtists.isNotBlank()) {
                        Box(
                            Modifier.padding(top = 4.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onOpenArtists)
                                .testTag("player_artist_line"),
                            contentAlignment = Alignment.TopStart
                        ) {
                            PingPongMarqueeText(
                                text = displayArtists,
                                style = TextStyle(
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    lineHeight = 19.sp
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .sharedPlayerArtist(song.id, sharedTransitionScope, animatedVisibilityScope)
                            )
                        }
                    }
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.testTag("player_favorite_button")) {
                    Icon(
                        imageVector = if (state.isFavorite) GrandSoniqIcons.FavoriteFilled else GrandSoniqIcons.FavoriteOutline,
                        contentDescription = stringResource(if (state.isFavorite) R.string.player_action_unfavorite else R.string.player_action_favorite),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // The slider's touch area already adds space above its track.
            Spacer(Modifier.height(8.dp))

            val effectiveDurationMs = if (state.durationMs > 0L) state.durationMs else song.duration
            var isDragging by remember(song.id) { mutableStateOf(false) }
            var dragFraction by remember(song.id) { mutableFloatStateOf(0f) }

            val playbackFraction = if (effectiveDurationMs > 0L) {
                (state.currentPositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val sliderFraction = if (isDragging) dragFraction else playbackFraction
            val displayedPositionMs = if (isDragging) {
                (dragFraction * effectiveDurationMs).toLong()
            } else {
                state.currentPositionMs
            }

            Slider(
                value = sliderFraction,
                onValueChange = { fraction ->
                    if (effectiveDurationMs > 0L) {
                        isDragging = true
                        dragFraction = fraction.coerceIn(0f, 1f)
                    }
                },
                onValueChangeFinished = {
                    if (effectiveDurationMs > 0L) {
                        val targetMs = (dragFraction * effectiveDurationMs)
                            .toLong()
                            .coerceIn(0L, effectiveDurationMs)
                        onSeekTo(targetMs)
                    }
                    isDragging = false
                },
                enabled = effectiveDurationMs > 0L,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlayerDesign.Gutter)
                    .testTag("player_seek_slider"),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(
                                if (effectiveDurationMs > 0L) Color.White else Color.White.copy(alpha = 0.5f),
                                CircleShape
                            )
                    )
                },
                track = { sliderState ->
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                    ) {
                        val y = size.height / 2

                        drawLine(
                            color = Color.White.copy(alpha = 0.22f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = size.height,
                            cap = StrokeCap.Round
                        )

                        drawLine(
                            color = Color.White,
                            start = Offset(0f, y),
                            end = Offset(size.width * sliderState.value.coerceIn(0f, 1f), y),
                            strokeWidth = size.height,
                            cap = StrokeCap.Round
                        )
                    }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PlayerDesign.Gutter),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = DateTimeUtils.formatTrackDuration(displayedPositionMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Text(
                    text = DateTimeUtils.formatTrackDuration(effectiveDurationMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }

            PlayerTransportControls(
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                isShuffle = state.isShuffle,
                canGoBack = state.currentIndex > 0,
                canGoForward = state.currentIndex < state.queue.lastIndex || state.autoplayEnabled,
                repeatMode = state.repeatMode,
                playIconColor = lerp(base, Color.Black, 0.30f),
                onToggleShuffle = onToggleShuffle,
                onSkipPrevious = onSkipPrevious,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onCycleRepeatMode = onCycleRepeatMode
            )

            PlayerUtilityRow(
                outputDeviceLabel = state.outputDeviceLabel,
                isExternalOutputDevice = state.isExternalOutputDevice,
                isBluetoothOutputDevice = state.isBluetoothOutputDevice,
                sleepTimerActive = state.sleepTimer.isActive,
                onOpenOutputDevice = onOpenOutputDevice,
                onOpenSleepTimer = onOpenSleepTimer,
                onShareCard = onShareCard,
                onOpenQueue = onOpenQueue
            )

            key(song.id) {
                LyricsPreviewCard(
                    lyrics = state.lyrics,
                    activeIndex = state.activeLyricIndex,
                    color = base,
                    onOpenLyrics = onOpenLyrics,
                    onShareLyrics = onShareLyricsCard
                )
            }

            if (artists.isNotEmpty() || songPublisher != null) {
                PlayerCreditsCard(
                    artists = artists,
                    artistCredits = loadedCredits.ifEmpty { song.resolvedArtistCredits() },
                    publisher = songPublisher,
                    followingArtistIds = state.followingArtistIds,
                    base = base,
                    onViewAll = onOpenArtists,
                    onArtistClick = onArtistClick,
                    onPublisherClick = onPublisherClick,
                    onToggleFollow = onToggleFollowArtist
                )
            }
        }
    }
}

@Composable
private fun PingPongMarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(text, scrollState.maxValue) {
        scrollState.scrollTo(0)
        val maxOffset = scrollState.maxValue
        if (maxOffset <= 0) return@LaunchedEffect
        val durationMs = (maxOffset * 14L).toInt().coerceAtLeast(1400)
        while (true) {
            delay(1200)
            scrollState.animateScrollTo(
                value = maxOffset,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
            delay(1200)
            scrollState.animateScrollTo(
                value = 0,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .horizontalScroll(scrollState, enabled = false)
    ) {
        Text(
            text = text,
            style = style,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun NowPlayingLyric(index: Int, line: String) {
    AnimatedContent(
        targetState = index to line,
        contentKey = { it.first },
        transitionSpec = {
            (slideInVertically { it / 2 } + fadeIn()) togetherWith
                (slideOutVertically { -it / 2 } + fadeOut())
        },
        contentAlignment = Alignment.BottomStart,
        modifier = Modifier.fillMaxWidth().clipToBounds(),
        label = "Now Playing synced lyric"
    ) { (_, text) ->
        Text(
            text = text,
            color = Color.White,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private var cachedVideoKey: String? = null
private var cachedVideoPositionMs: Long = 0L

@android.annotation.SuppressLint("InflateParams") // AndroidView supplies the layout constraints.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun NowPlayingVideo(
    videoKey: String,
    videoUrl: String,
    isPlaying: Boolean,
    base: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var hasFrame by remember { mutableStateOf(false) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    DisposableEffect(context, videoKey, videoUrl) {
        val videoPlayer = ExoPlayer.Builder(context, playbackRenderersFactory(context)).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { hasFrame = true }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onPlayerError(error: PlaybackException) { hasFrame = false }
        }
        videoPlayer.addListener(listener)
        videoPlayer.setMediaItem(MediaItem.fromUri(videoUrl))
        if (cachedVideoKey == videoKey && cachedVideoPositionMs > 0L) {
            videoPlayer.seekTo(cachedVideoPositionMs)
        }
        videoPlayer.prepare()
        player = videoPlayer
        onDispose {
            cachedVideoKey = videoKey
            cachedVideoPositionMs = videoPlayer.currentPosition.coerceAtLeast(0L)
            videoPlayer.removeListener(listener)
            videoPlayer.release()
        }
    }
    player?.let { videoPlayer ->
        LifecycleStartEffect(videoPlayer, isPlaying) {
            videoPlayer.playWhenReady = isPlaying
            onStopOrDispose { videoPlayer.playWhenReady = false }
        }
    }
    Box(modifier.clipToBounds()) {
        AndroidView(
            factory = { viewContext ->
                (LayoutInflater.from(viewContext)
                    .inflate(R.layout.view_now_playing_video, null) as PlayerView).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    clipChildren = true
                    clipToPadding = true
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            },
            update = { view ->
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                view.clipChildren = true
                view.clipToPadding = true
                view.player = player
                view.alpha = if (hasFrame) 1f else 0f
                val layoutKey = "${videoSize.width}x${videoSize.height}@${videoSize.pixelWidthHeightRatio}:$hasFrame"
                if (view.tag != layoutKey) {
                    view.tag = layoutKey
                    view.post {
                        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        view.videoSurfaceView?.requestLayout()
                        view.requestLayout()
                    }
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.matchParentSize().clipToBounds()
        )
        if (hasFrame) {
            Box(
                Modifier.matchParentSize().drawWithCache {
                    val coverHeight = (size.width - (PlayerDesign.Gutter * 2).toPx()).coerceAtLeast(0f)
                    val fadeEnd = (76.dp.toPx() + coverHeight + 250.dp.toPx())
                        .coerceIn(1f, size.height.coerceAtLeast(1f))
                    val gradient = Brush.verticalGradient(
                        0f to lerp(base, Color.Black, 0.35f).copy(alpha = 0.48f),
                        0.38f to lerp(base, HomeDesign.Background, 0.45f).copy(alpha = 0.25f),
                        0.62f to HomeDesign.Background.copy(alpha = 0.68f),
                        0.82f to HomeDesign.Background.copy(alpha = 0.88f),
                        1f to HomeDesign.Background,
                        endY = fadeEnd
                    )
                    onDrawBehind { drawRect(gradient) }
                }
            )
        }
    }
}

private object PlayerDesign {
    val DefaultBase = Color(0xFF5C3436)
    val Progress = Color(0xFFFFE2B0)
    val Credits = Color(0xFF36312F)
    val CreditsMuted = Color(0xFFBDB3B0)
    val CreditsLink = Color(0xFFFFC9A8)
    val Gutter = 24.dp
    val CardMargin = 16.dp
    val CoverShape = RoundedCornerShape(20.dp)
    val CardShape = RoundedCornerShape(24.dp)
}

private fun readableLyricsColor(cover: Color): Color {
    var color = cover
    while ((Color.White.copy(alpha = 0.70f).compositeOver(color).luminance() + 0.05f) /
        (color.luminance() + 0.05f) < 4.5f
    ) {
        color = lerp(color, Color.Black, 0.08f)
    }
    return color
}

@Composable
internal fun DemoAdPlayer(
    isPlaying: Boolean,
    isBuffering: Boolean,
    aspectRatio: Float,
    positionMs: Long,
    durationMs: Long,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onAttachVideo: (SurfaceView) -> Unit,
    onDetachVideo: (SurfaceView) -> Unit
) {
    val cover = rememberCoverColor(demoAdPosterUrl, PlayerDesign.DefaultBase)
    val base by animateColorAsState(readableLyricsColor(cover), tween(360), label = "Advertisement color")
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Box(Modifier.fillMaxSize().background(HomeDesign.Background).testTag("player_ad_screen")) {
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
            val videoWidth = maxOf(maxWidth, maxHeight * aspectRatio)
            AndroidView(
                factory = { context -> SurfaceView(context).also(onAttachVideo) },
                modifier = Modifier.requiredSize(videoWidth, videoWidth / aspectRatio).align(Alignment.Center),
                onReset = null,
                onRelease = onDetachVideo
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.22f),
                    0.4f to Color.Transparent,
                    0.68f to lerp(base, HomeDesign.Background, 0.65f).copy(alpha = 0.72f),
                    1f to HomeDesign.Background
                )
            )
        )
        Column(Modifier.fillMaxSize()) {
            PlayerTopBar(
                songTitle = stringResource(R.string.player_demo_ad_title),
                hasSong = false,
                onCollapse = onCollapse,
                onOpenMenu = null
            )
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Bottom
            ) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(bottom = 40.dp)
                ) {
                    Text(
                        text = stringResource(R.string.player_demo_ad_title),
                        color = Color.White,
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = PlayerDesign.Gutter)
                            .testTag("player_song_title")
                    )
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = PlayerDesign.Gutter, vertical = 18.dp)
                            .height(4.dp).testTag("player_ad_progress")
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = PlayerDesign.Gutter),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            DateTimeUtils.formatTrackDuration(positionMs),
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("player_ad_elapsed")
                        )
                        Text(
                            DateTimeUtils.formatTrackDuration(durationMs),
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("player_ad_duration")
                        )
                    }
                    PlayerTransportControls(
                        isPlaying = isPlaying,
                        isBuffering = isBuffering,
                        isShuffle = false,
                        repeatMode = RepeatMode.OFF,
                        playIconColor = lerp(base, Color.Black, 0.30f),
                        onToggleShuffle = {},
                        onSkipPrevious = {},
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = {},
                        onCycleRepeatMode = {},
                        trackControlsEnabled = false
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerTopBar(
    songTitle: String,
    hasSong: Boolean,
    onCollapse: () -> Unit,
    onOpenMenu: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onCollapse, modifier = Modifier.testTag("player_collapse_button")) {
            Icon(GrandSoniqIcons.ChevronDown, stringResource(R.string.player_collapse_desc), Modifier.size(24.dp), tint = Color.White)
        }
        Text(
            text = songTitle.ifBlank { "GrandSoniq" },
            modifier = Modifier.weight(1f).testTag("player_header_title"),
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (onOpenMenu == null) {
            Spacer(Modifier.size(48.dp))
        } else {
            IconButton(onClick = onOpenMenu, enabled = hasSong, modifier = Modifier.testTag("player_menu_button")) {
                Icon(GrandSoniqIcons.MoreVert, stringResource(R.string.player_song_options_desc), Modifier.size(22.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun PlayerTransportControls(
    isPlaying: Boolean,
    isBuffering: Boolean,
    isShuffle: Boolean,
    repeatMode: RepeatMode,
    playIconColor: Color,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    canGoBack: Boolean = true,
    canGoForward: Boolean = true,
    trackControlsEnabled: Boolean = true
) {
    val trackTint = Color.White.copy(alpha = if (trackControlsEnabled) 1f else 0.35f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp).padding(horizontal = 16.dp)) {
        val compact = maxWidth < 276.dp
        val skipTouch = if (compact) 44.dp else 52.dp
        val playSize = if (compact) 60.dp else 76.dp
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(onClick = onToggleShuffle, enabled = trackControlsEnabled, modifier = Modifier.size(48.dp).testTag("player_shuffle_button")) {
                Icon(GrandSoniqIcons.Shuffle, stringResource(if (isShuffle) R.string.player_shuffle_off_desc else R.string.player_shuffle_on_desc),
                    Modifier.size(24.dp), tint = if (isShuffle) PlayerDesign.Progress else trackTint)
            }
            IconButton(onClick = onSkipPrevious, enabled = trackControlsEnabled && canGoBack, modifier = Modifier.size(skipTouch).testTag("player_prev_button")) {
                Icon(GrandSoniqIcons.SkipPrevious, stringResource(R.string.lyrics_prev_desc), Modifier.size(30.dp), tint = if (canGoBack) trackTint else Color.White.copy(alpha = 0.35f))
            }
            Surface(
                onClick = onTogglePlayPause, shape = CircleShape,
                color = Color.White, contentColor = playIconColor,
                modifier = Modifier.size(playSize).testTag("player_play_pause_button")
                    .dropShadow(CircleShape, Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.38f), offset = DpOffset(0.dp, 10.dp)))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        isBuffering -> CircularProgressIndicator(color = playIconColor, strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp))
                        isPlaying -> Icon(GrandSoniqIcons.Pause, stringResource(R.string.common_pause), Modifier.size(30.dp))
                        else -> Icon(painterResource(R.drawable.ic_play), stringResource(R.string.common_play), Modifier.size(30.dp))
                    }
                }
            }
            IconButton(onClick = onSkipNext, enabled = trackControlsEnabled && canGoForward, modifier = Modifier.size(skipTouch).testTag("player_next_button")) {
                Icon(GrandSoniqIcons.SkipNext, stringResource(R.string.common_next_track), Modifier.size(30.dp), tint = if (canGoForward) trackTint else Color.White.copy(alpha = 0.35f))
            }
            val repeatActive = repeatMode != RepeatMode.OFF
            val repeatIcon = if (repeatMode == RepeatMode.ONE) GrandSoniqIcons.RepeatOne else GrandSoniqIcons.Repeat
            val repeatDescRes = when (repeatMode) {
                RepeatMode.OFF -> R.string.player_repeat_all_desc
                RepeatMode.ALL -> R.string.player_repeat_one_desc
                RepeatMode.ONE -> R.string.player_repeat_off_desc
            }
            IconButton(
                onClick = onCycleRepeatMode,
                enabled = trackControlsEnabled,
                modifier = Modifier.size(48.dp).testTag("player_repeat_button")
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = stringResource(repeatDescRes),
                        modifier = Modifier.size(24.dp),
                        tint = if (repeatActive) PlayerDesign.Progress else trackTint
                    )
                    if (repeatActive) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .background(PlayerDesign.Progress, CircleShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerUtilityRow(
    outputDeviceLabel: String,
    isExternalOutputDevice: Boolean,
    isBluetoothOutputDevice: Boolean,
    sleepTimerActive: Boolean,
    onOpenOutputDevice: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onShareCard: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp).padding(horizontal = PlayerDesign.Gutter),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val deviceIcon = when {
            isBluetoothOutputDevice -> GrandSoniqIcons.BluetoothAudio
            isExternalOutputDevice -> GrandSoniqIcons.Headphones
            else -> GrandSoniqIcons.Phone
        }
        Surface(onClick = onOpenOutputDevice, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(44.dp).testTag("player_output_device_button")) {
            Box(contentAlignment = Alignment.Center) {
                Icon(deviceIcon, stringResource(R.string.now_playing_output, outputDeviceLabel.ifBlank { stringResource(R.string.audio_output_phone) }),
                    Modifier.size(20.dp), tint = PlayerDesign.Progress)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(onClick = onOpenSleepTimer, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
                modifier = Modifier.size(44.dp).testTag("player_sleep_timer_button")) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        GrandSoniqIcons.Alarm,
                        stringResource(R.string.player_sleep_timer_desc),
                        Modifier.size(20.dp),
                        tint = if (sleepTimerActive) PlayerDesign.Progress else Color.White
                    )
                }
            }
            Surface(onClick = onShareCard, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
                modifier = Modifier.size(44.dp).testTag("player_share_button")) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(GrandSoniqIcons.Share, stringResource(R.string.lyric_share_btn_desc), Modifier.size(20.dp), tint = Color.White)
                }
            }
            Surface(onClick = onOpenQueue, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
                modifier = Modifier.size(44.dp).testTag("player_queue_button")) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(GrandSoniqIcons.QueueMusic, stringResource(R.string.player_queue_desc), Modifier.size(22.dp), tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun LyricsPreviewCard(
    lyrics: List<LyricLine>,
    activeIndex: Int,
    color: Color,
    onOpenLyrics: () -> Unit,
    onShareLyrics: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    val activeOffset = with(LocalDensity.current) { 36.dp.roundToPx() }
    LaunchedEffect(activeIndex, lyrics.size, activeOffset) {
        if (lyrics.isNotEmpty()) {
            listState.animateScrollToItem(activeIndex.coerceIn(0, lyrics.lastIndex), -activeOffset)
        }
    }
    val headerFade = remember(color) {
        Brush.verticalGradient(0f to color, 0.48f to color, 0.70f to color.copy(alpha = 0.75f),
            1f to color.copy(alpha = 0f))
    }
    val bottomFade = remember(color) { Brush.verticalGradient(listOf(color.copy(alpha = 0f), color)) }
    Box(
        Modifier.fillMaxWidth().padding(top = 24.dp).padding(horizontal = PlayerDesign.CardMargin).height(300.dp)
            .dropShadow(PlayerDesign.CardShape, Shadow(radius = 32.dp, color = Color.Black.copy(alpha = 0.35f), offset = DpOffset(0.dp, 16.dp)))
            .clip(PlayerDesign.CardShape).background(color)
    ) {
        if (lyrics.isEmpty()) {
            Text(
                stringResource(R.string.lyrics_empty_title),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 90.dp),
                color = Color.White, fontSize = 15.sp
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = false,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 54.dp, bottom = 214.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(lyrics) { index, line ->
                    Text(line.text, color = Color.White.copy(alpha = if (index == activeIndex) 1f else 0.70f),
                        fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(40.dp).background(bottomFade))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(92.dp).background(headerFade))
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.lyrics_title), Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {

                IconButton(onClick = onOpenLyrics, modifier = Modifier.size(44.dp).testTag("player_lyrics_card")) {
                    Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.22f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(GrandSoniqIcons.OpenInFull, stringResource(R.string.now_playing_expand_lyrics),
                            Modifier.size(14.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerCreditsCard(
    artists: List<Artist>,
    artistCredits: List<SongArtistCredit> = emptyList(),
    publisher: Publisher?,
    followingArtistIds: Set<String>,
    base: Color,
    onViewAll: () -> Unit,
    onArtistClick: (String) -> Unit,
    onPublisherClick: (Publisher) -> Unit,
    onToggleFollow: ((Artist) -> Unit)?
) {
    val creditsByArtistId = remember(artistCredits) {
        artistCredits.associateBy { it.artistId }
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp).padding(horizontal = PlayerDesign.CardMargin)
            .background(PlayerDesign.Credits, PlayerDesign.CardShape).padding(20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.now_playing_credits), Modifier.weight(1f),
                color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(onClick = onViewAll)
                .padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                Text(stringResource(R.string.now_playing_credits_all), color = PlayerDesign.CreditsLink,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            artists.take(4).forEachIndexed { index, artist ->
                val hasProfile = artist.id.isNotBlank()
                val canFollow = hasProfile && onToggleFollow != null
                val profileLink = if (hasProfile) {
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable { onArtistClick(artist.id) }
                        .testTag("player_credit_artist_${artist.id}")
                } else {
                    Modifier
                }
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(profileLink),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                        name = artist.name,
                        avatarUrl = artist.avatarUrl,
                        size = 44.dp
                    )
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = artist.name,
                                color = Color.White,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (artist.isVerified) {
                                Icon(
                                    imageVector = GrandSoniqIcons.Verified,
                                    contentDescription = stringResource(R.string.album_verified_artist_desc),
                                    tint = PlayerDesign.Progress,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        val roleLabel = when (artist.id.takeIf { it.isNotBlank() }?.let { creditsByArtistId[it]?.role }) {
                            SongArtistRole.PRODUCER -> stringResource(R.string.gov_artist_role_producer)
                            SongArtistRole.COMPOSER -> stringResource(R.string.gov_artist_role_composer)
                            SongArtistRole.FEATURED -> "${stringResource(R.string.now_playing_performer)} · ${stringResource(R.string.gov_artist_role_featured)}"
                            SongArtistRole.MAIN, null -> stringResource(R.string.now_playing_performer)
                        }
                        Text(roleLabel, color = PlayerDesign.CreditsMuted,
                            fontSize = 13.sp, lineHeight = 16.sp)
                    }
                    if (canFollow) {
                        val following = artist.id in followingArtistIds
                        Box(Modifier.heightIn(min = 44.dp).clip(CircleShape)
                            .clickable { onToggleFollow(artist) }, contentAlignment = Alignment.Center) {
                            Box(Modifier.heightIn(min = 34.dp).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                .padding(horizontal = 14.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(if (following) R.string.now_playing_following else R.string.now_playing_follow),
                                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            if (publisher != null && publisher.name.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPublisherClick(publisher) }
                        .testTag("player_credit_publisher_${publisher.id}"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ntu.ntth.grandsoniq.core.ui.PublisherAvatar(
                        name = publisher.name,
                        logoUrl = publisher.logoUrl,
                        size = 44.dp
                    )
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = publisher.name,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.song_credits_publisher_section),
                            color = PlayerDesign.CreditsMuted,
                            fontSize = 13.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPlayerContent(
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = GrandSoniqIcons.MusicNote,
            contentDescription = null,
            tint = GrandSoniqAccent,
            modifier = Modifier.size(56.dp)
        )
        Text(
            text = stringResource(R.string.player_empty_title),
            modifier = Modifier.testTag("player_empty_title"),
            color = GrandSoniqTextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.player_empty_desc),
            color = GrandSoniqTextMuted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
        Surface(
            onClick = onCollapse,
            shape = RoundedCornerShape(50),
            color = GrandSoniqAccent
        ) {
            Text(
                text = stringResource(R.string.common_back),
                color = GrandSoniqOnAccent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )
        }
    }
}

@Preview(name = "Nhiều nghệ sĩ & Credits", widthDp = 390, heightDp = 1240)
@Composable
private fun PlayerScreenMultiArtistCreditsPreview() {
    val publisher = Publisher(
        id = "pub_1",
        name = "M-TP Entertainment",
        isVerified = true
    )
    val artists = listOf(
        Artist(id = "art_1", name = "Sơn Tùng M-TP", followerCount = 2_400_000L, isVerified = true),
        Artist(id = "art_2", name = "HIEUTHUHAI", followerCount = 890_000L, isVerified = true)
    )
    val sampleSong = Song(
        id = "s_preview_multi",
        title = "Sống Cho Hết Đời Thanh Xuân",
        artistId = "art_1",
        artistIds = listOf("art_1", "art_2"),
        artistName = "Sơn Tùng M-TP, HIEUTHUHAI",
        artistNames = listOf("Sơn Tùng M-TP", "HIEUTHUHAI"),
        publisherId = "pub_1",
        publisher = publisher,
        duration = 245_000L
    )
    val state = PlayerUiState(
        currentSong = sampleSong,
        queue = listOf(sampleSong),
        currentIndex = 0,
        isPlaying = true,
        isShuffle = true,
        currentPositionMs = 74_000L,
        durationMs = 245_000L,
        progress = 74_000f / 245_000f,
        songArtists = artists,
        songPublisher = publisher,
        songArtistsSongId = sampleSong.id,
        followingArtistIds = setOf("art_1"),
        isFavorite = true,
        lyrics = listOf(
            LyricLine(0L, "Thanh xuân như cơn mưa rào"),
            LyricLine(5_000L, "Đi qua chẳng kịp ngoái lại"),
            LyricLine(10_000L, "Chỉ mong giữ mãi những ngày bình yên")
        ),
        hasSyncedLyrics = true,
        activeLyricIndex = 1
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        PlayerScreen(
            state = state,
            onCollapse = {},
            onOpenMenu = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onToggleShuffle = {},
            onToggleFavorite = {},
            onOpenLyrics = {},
            onOpenSleepTimer = {},
            onOpenQueue = {},
            onArtistClick = {}
        )
    }
}

@Composable
private fun VinylDiscArtwork(
    songId: String,
    coverUrl: String,
    isPlaying: Boolean,
    base: Color,
    modifier: Modifier = Modifier
) {
    val rotation = remember(songId) { Animatable(0f) }

    LaunchedEffect(songId, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            val startAngle = rotation.value % 360f
            rotation.snapTo(startAngle)
            rotation.animateTo(
                targetValue = startAngle + 360f,
                animationSpec = tween(durationMillis = 16_000, easing = LinearEasing)
            )
        }
    }

    val labelRingColor = remember(base) {
        lerp(base, Color.White, 0.25f).copy(alpha = 0.45f)
    }

    Box(
        modifier = modifier
            .padding(6.dp)
            .dropShadow(
                CircleShape,
                Shadow(
                    radius = 44.dp,
                    color = lerp(base, Color.Black, 0.92f).copy(alpha = 0.62f),
                    offset = DpOffset(0.dp, 20.dp)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .graphicsLayer { rotationZ = rotation.value }
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f
                    val bodyBrush = Brush.radialGradient(
                        0f to Color(0xFF1C1C22),
                        0.55f to Color(0xFF141418),
                        0.82f to Color(0xFF0E0E12),
                        1f to Color(0xFF0A0A0D),
                        center = center,
                        radius = radius
                    )
                    val grooveStroke = Stroke(width = 1.dp.toPx())
                    val rimStroke = Stroke(width = 2.dp.toPx())
                    val accentRingStroke = Stroke(width = 1.5.dp.toPx())
                    val grooveFractions = floatArrayOf(
                        0.54f, 0.58f, 0.62f, 0.66f, 0.70f, 0.74f,
                        0.78f, 0.82f, 0.86f, 0.90f, 0.94f
                    )
                    onDrawBehind {
                        drawCircle(brush = bodyBrush, radius = radius, center = center)
                        grooveFractions.forEachIndexed { idx, frac ->
                            val alpha = if (idx % 2 == 0) 0.085f else 0.045f
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = radius * frac,
                                center = center,
                                style = grooveStroke
                            )
                        }
                        drawCircle(
                            color = base.copy(alpha = 0.30f),
                            radius = radius * 0.575f,
                            center = center,
                            style = accentRingStroke
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = (radius - 1.dp.toPx()).coerceAtLeast(1f),
                            center = center,
                            style = rimStroke
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            GrandSoniqArtwork(
                url = coverUrl,
                modifier = Modifier
                    .fillMaxSize(0.56f)
                    .border(2.dp, labelRingColor, CircleShape),
                shape = CircleShape,
                fallbackIcon = GrandSoniqIcons.MusicNote,
                iconSizeFraction = 0.38f
            )
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2B2B32))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0A0D))
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val sheenBrush = Brush.sweepGradient(
                        0.00f to Color.Transparent,
                        0.09f to Color.White.copy(alpha = 0.13f),
                        0.16f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.59f to Color.White.copy(alpha = 0.11f),
                        0.66f to Color.Transparent,
                        1.00f to Color.Transparent,
                        center = center
                    )
                    onDrawBehind {
                        drawCircle(brush = sheenBrush)
                    }
                }
        )
    }
}

@Preview(name = "Đĩa quay Vinyl", widthDp = 390, heightDp = 840)
@Composable
private fun PlayerScreenVinylDiscPreview() {
    val sampleSong = Song(
        id = "s_preview_vinyl",
        title = "Sống Cho Hết Đời Thanh Xuân",
        artistId = "art_1",
        artistName = "Bùi Công Nam",
        duration = 245_000L
    )
    val state = PlayerUiState(
        currentSong = sampleSong,
        queue = listOf(sampleSong),
        currentIndex = 0,
        isPlaying = true,
        isShuffle = false,
        currentPositionMs = 45_000L,
        durationMs = 245_000L,
        progress = 45_000f / 245_000f,
        sourceTitle = "Đường về nhà",
        isFavorite = true
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        PlayerScreen(
            state = state,
            onCollapse = {},
            onOpenMenu = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onToggleShuffle = {},
            onToggleFavorite = {},
            onOpenLyrics = {},
            onOpenSleepTimer = {},
            onOpenQueue = {},
            onArtistClick = {}
        )
    }
}

@Preview(name = "Đang phát", widthDp = 390, heightDp = 840)
@Preview(name = "Chữ lớn", widthDp = 360, heightDp = 780, fontScale = 1.3f)
@Composable
private fun PlayerScreenPreview() {
    val sampleSong = Song(
        id = "s_preview_1",
        title = "Sống Cho Hết Đời Thanh Xuân",
        artistId = "art_1",
        artistName = "Bùi Công Nam",
        duration = 245_000L
    )
    val state = PlayerUiState(
        currentSong = sampleSong,
        queue = listOf(sampleSong),
        currentIndex = 0,
        isPlaying = true,
        isShuffle = true,
        currentPositionMs = 74_000L,
        durationMs = 245_000L,
        progress = 74_000f / 245_000f,
        sourceTitle = "Đường về nhà",
        isFavorite = true,
        lyrics = listOf(
            LyricLine(0L, "Thanh xuân như cơn mưa rào"),
            LyricLine(5_000L, "Đi qua chẳng kịp ngoái lại"),
            LyricLine(10_000L, "Chỉ mong giữ mãi những ngày bình yên")
        ),
        hasSyncedLyrics = true,
        activeLyricIndex = 1
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        PlayerScreen(
            state = state,
            onCollapse = {},
            onOpenMenu = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onToggleShuffle = {},
            onToggleFavorite = {},
            onOpenLyrics = {},
            onOpenSleepTimer = {},
            onOpenQueue = {},
            onArtistClick = {}
        )
    }
}

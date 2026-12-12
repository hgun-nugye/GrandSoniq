package ntu.ntth.grandsoniq.feature.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtist
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtwork
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerSurface
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerTitle
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.player.service.RepeatMode
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiEvent
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiState
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerViewModel
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardCreatorSheet
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackgroundGlow
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.PhoneAndroid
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerRoute(
    viewModel: PlayerViewModel,
    onCollapse: () -> Unit,
    onOpenLyrics: () -> Unit,
    onNavigateArtist: (String) -> Unit,
    onNavigateAlbum: (String) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }
    var showArtistsSheet by remember { mutableStateOf(false) }
    var showLyricCardSheet by remember { mutableStateOf(false) }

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

    LaunchedEffect(state.currentSong?.id) {
        val song = state.currentSong ?: return@LaunchedEffect
        if (song.lyrics.isBlank()) {
            viewModel.refreshCurrentSongDetails(song.id)
        }
    }

    LaunchedEffect(showArtistsSheet, state.currentSong?.id) {
        val activeSong = state.currentSong ?: return@LaunchedEffect
        val alreadyLoading = state.isLoadingSongArtists && state.songArtistsSongId == activeSong.id
        if (!alreadyLoading && (showArtistsSheet || activeSong.resolvedArtistIds().isNotEmpty())) {
            viewModel.loadArtistsForSong(activeSong)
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
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_song_chooser)))
                }
            }
        }
    }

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
            onOpenEqualizer = { showEqualizerSheet = true },
            onOpenQueue = { showQueueSheet = true },
            onOpenOutputDevice = { viewModel.openAudioOutputPicker(context) },
            onArtistClick = onNavigateArtist,
            onOpenArtists = { showArtistsSheet = true },
            onToggleFollowArtist = viewModel::toggleFollowArtist,
            onDismissError = viewModel::clearError,
            onOpenLyricCard = { showLyricCardSheet = true },
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = Modifier.padding(innerPadding)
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
                viewModel.shareSong(currentSong)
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

    if (showEqualizerSheet) {
        EqualizerSheet(
            eqState = state.equalizerState,
            crossfadeSeconds = state.crossfadeSeconds,
            gaplessEnabled = state.gaplessEnabled,
            replayGainState = state.replayGainState,
            onToggleEqEnabled = viewModel::setEqualizerEnabled,
            onSelectPreset = viewModel::selectEqualizerPreset,
            onChangeBandLevel = viewModel::setEqualizerBandLevel,
            onResetFlat = viewModel::resetEqualizerFlat,
            onCrossfadeChange = viewModel::setCrossfadeSeconds,
            onToggleGapless = viewModel::setGaplessEnabled,
            onToggleReplayGain = viewModel::setReplayGainEnabled,
            onDismiss = { showEqualizerSheet = false }
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            queue = state.queue,
            currentIndex = state.currentIndex,
            isPlaying = state.isPlaying,
            autoplayEnabled = state.autoplayEnabled,
            onPlayAt = { index ->
                viewModel.playQueueAt(index)
            },
            onRemoveAt = viewModel::removeFromQueue,
            onMoveAt = viewModel::moveQueueItem,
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
        SaveQueueAsPlaylistDialog(
            songCount = state.queue.size,
            defaultName = defaultName,
            onDismiss = { showSaveQueueDialog = false },
            onConfirm = { name, desc, isPublic ->
                showSaveQueueDialog = false
                viewModel.saveQueueAsPlaylist(name, desc, isPublic)
            }
        )
    }

    if (showAddToPlaylistDialog && currentSong != null) {
        AddToPlaylistDialog(
            song = currentSong,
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
            onDismiss = { showSongInfoDialog = false }
        )
    }

    if (showArtistsSheet && currentSong != null) {
        SongArtistsBottomSheet(
            song = currentSong,
            artists = state.songArtists,
            isLoading = state.isLoadingSongArtists,
            followingArtistIds = state.followingArtistIds,
            onSelectArtist = { artistId ->
                showArtistsSheet = false
                onNavigateArtist(artistId)
            },
            onToggleFollow = viewModel::toggleFollowArtist,
            onDismiss = { showArtistsSheet = false }
        )
    }
    if (showLyricCardSheet && currentSong != null) {
        LyricCardCreatorSheet(
            songId = currentSong.id,
            songTitle = currentSong.title,
            artistName = currentSong.artistName.ifBlank { stringResource(R.string.common_artist) },
            allLyricLines = state.lyrics.map { it.text }.ifEmpty {
                currentSong.lyrics.lines().filter { it.isNotBlank() }
            },
            onDismiss = { showLyricCardSheet = false }
        )
    }
}

@Suppress("UNUSED_PARAMETER")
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
    onCycleRepeatMode: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenQueue: () -> Unit,
    onArtistClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenArtists: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onOpenOutputDevice: () -> Unit = {},
    onDismissError: () -> Unit = {},
    onOpenLyricCard: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onToggleFollowArtist: ((Artist) -> Unit)? = null
) {
    val song = state.currentSong
    val cover = rememberCoverColor(song, PlayerDesign.DefaultBase)
    val targetColor = remember(cover) { readableLyricsColor(cover) }
    val base by animateColorAsState(targetColor, tween(360), label = "Now Playing cover color")
    Column(
        modifier = modifier.fillMaxSize()
            .sharedPlayerSurface(sharedTransitionScope, animatedVisibilityScope)
            .drawWithCache {
                val coverHeight = (size.width - (PlayerDesign.Gutter * 2).toPx()).coerceAtLeast(0f)
                val fadeStart = 76.dp.toPx() + coverHeight * 0.75f
                val fadeEnd = maxOf(size.height, fadeStart + 160.dp.toPx())
                val holdFraction = fadeStart / fadeEnd
                val brush = Brush.verticalGradient(
                    0f to lerp(base, Color.Black, 0.12f),
                    holdFraction to lerp(base, Color.Black, 0.18f),
                    (holdFraction + (1f - holdFraction) * 0.65f) to lerp(base, Color.Black, 0.56f),
                    1f to lerp(base, Color.Black, 0.86f),
                    endY = fadeEnd
                )
                onDrawBehind { drawRect(brush) }
            }
            .verticalScroll(rememberScrollState())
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
            return
        }

        GrandSoniqArtwork(
            url = song.coverUrl,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                .padding(horizontal = PlayerDesign.Gutter)
                .aspectRatio(1f)
                .sharedPlayerArtwork(song.id, sharedTransitionScope, animatedVisibilityScope)
                .dropShadow(
                    PlayerDesign.CoverShape,
                    Shadow(radius = 48.dp, color = lerp(base, Color.Black, 0.92f).copy(alpha = 0.55f), offset = DpOffset(0.dp, 24.dp))
                ),
            shape = PlayerDesign.CoverShape,
            fallbackIcon = Icons.Rounded.MusicNote,
            iconSizeFraction = 0.34f
        )

        val fallbackArtistName = stringResource(R.string.common_artist)
        val loadedArtists = state.songArtists.takeIf { state.songArtistsSongId == song.id }.orEmpty()
        val artists = remember(song, loadedArtists, fallbackArtistName) {
            PlayerRepositoryImpl.mergeResolvedArtists(song, loadedArtists.associateBy { it.id })
                .filter { it.name.isNotBlank() && it.name != "Nghệ sĩ" && it.name != fallbackArtistName }
        }
        val displayArtists = song.resolvedArtistNames().filterNot { it == "Nghệ sĩ" || it == fallbackArtistName }
            .ifEmpty { artists.map { it.name } }.joinToString(", ")

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp).padding(horizontal = PlayerDesign.Gutter),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("player_song_title")
                        .sharedPlayerTitle(song.id, sharedTransitionScope, animatedVisibilityScope)
                )
                if (displayArtists.isNotBlank()) {
                    Box(
                        Modifier.padding(top = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenArtists)
                            .testTag("player_artist_line"),
                        contentAlignment = Alignment.TopStart
                    ) {
                        Text(
                            text = displayArtists,
                            color = PlayerDesign.WarmText,
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.sharedPlayerArtist(song.id, sharedTransitionScope, animatedVisibilityScope)
                        )
                    }
                }
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.testTag("player_favorite_button")) {
                Icon(
                    imageVector = if (state.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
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
            sleepTimerActive = state.sleepTimer.isActive,
            playIconColor = lerp(base, Color.Black, 0.30f),
            onToggleShuffle = onToggleShuffle,
            onSkipPrevious = onSkipPrevious,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onOpenSleepTimer = onOpenSleepTimer
        )

        PlayerUtilityRow(
            outputDeviceLabel = state.outputDeviceLabel,
            isExternalOutputDevice = state.isExternalOutputDevice,
            isBluetoothOutputDevice = state.isBluetoothOutputDevice,
            onOpenOutputDevice = onOpenOutputDevice,
            onOpenQueue = onOpenQueue
        )

        key(song.id) {
            LyricsPreviewCard(
                lyrics = state.lyrics,
                activeIndex = state.activeLyricIndex,
                color = base,
                onOpenLyrics = onOpenLyrics
            )
        }

        if (artists.isNotEmpty()) {
            PlayerCreditsCard(
                artists = artists,
                followingArtistIds = state.followingArtistIds,
                base = base,
                onViewAll = onOpenArtists,
                onToggleFollow = onToggleFollowArtist
            )
        }
    }
}

private object PlayerDesign {
    val DefaultBase = Color(0xFF5C3436)
    val WarmText = Color(0xFFF6D9D2)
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
private fun PlayerTopBar(
    songTitle: String,
    hasSong: Boolean,
    onCollapse: () -> Unit,
    onOpenMenu: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onCollapse, modifier = Modifier.testTag("player_collapse_button")) {
            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.player_collapse_desc), Modifier.size(24.dp), tint = Color.White)
        }
        Text(
            text = songTitle.ifBlank { "GrandSoniq" },
            modifier = Modifier.weight(1f).testTag("player_header_title"),
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        IconButton(onClick = onOpenMenu, enabled = hasSong, modifier = Modifier.testTag("player_menu_button")) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.player_song_options_desc), Modifier.size(22.dp), tint = Color.White)
        }
    }
}

@Composable
private fun PlayerTransportControls(
    isPlaying: Boolean,
    isBuffering: Boolean,
    isShuffle: Boolean,
    sleepTimerActive: Boolean,
    playIconColor: Color,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp).padding(horizontal = 16.dp)) {
        val compact = maxWidth < 276.dp
        val skipTouch = if (compact) 44.dp else 52.dp
        val playSize = if (compact) 60.dp else 76.dp
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(onClick = onToggleShuffle, modifier = Modifier.size(48.dp).testTag("player_shuffle_button")) {
                Icon(Icons.Rounded.Shuffle, stringResource(if (isShuffle) R.string.player_shuffle_off_desc else R.string.player_shuffle_on_desc),
                    Modifier.size(24.dp), tint = if (isShuffle) PlayerDesign.Progress else Color.White)
            }
            IconButton(onClick = onSkipPrevious, modifier = Modifier.size(skipTouch).testTag("player_prev_button")) {
                Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.lyrics_prev_desc), Modifier.size(30.dp), tint = Color.White)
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
                        isPlaying -> Icon(Icons.Rounded.Pause, stringResource(R.string.common_pause), Modifier.size(30.dp))
                        else -> Icon(painterResource(R.drawable.ic_play), stringResource(R.string.common_play), Modifier.size(30.dp))
                    }
                }
            }
            IconButton(onClick = onSkipNext, modifier = Modifier.size(skipTouch).testTag("player_next_button")) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.common_next_track), Modifier.size(30.dp), tint = Color.White)
            }
            IconButton(onClick = onOpenSleepTimer, modifier = Modifier.size(48.dp).testTag("player_sleep_timer_button")) {
                Icon(Icons.Outlined.Alarm, stringResource(R.string.player_sleep_timer_desc), Modifier.size(24.dp),
                    tint = if (sleepTimerActive) PlayerDesign.Progress else Color.White)
            }
        }
    }
}

@Composable
private fun PlayerUtilityRow(
    outputDeviceLabel: String,
    isExternalOutputDevice: Boolean,
    isBluetoothOutputDevice: Boolean,
    onOpenOutputDevice: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp).padding(horizontal = PlayerDesign.Gutter),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val deviceIcon = when {
            isBluetoothOutputDevice -> Icons.Rounded.BluetoothAudio
            isExternalOutputDevice -> Icons.Rounded.Headphones
            else -> Icons.Outlined.PhoneAndroid
        }
        Surface(onClick = onOpenOutputDevice, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(44.dp).testTag("player_output_device_button")) {
            Box(contentAlignment = Alignment.Center) {
                Icon(deviceIcon, stringResource(R.string.now_playing_output, outputDeviceLabel.ifBlank { stringResource(R.string.audio_output_phone) }),
                    Modifier.size(20.dp), tint = PlayerDesign.Progress)
            }
        }
        Surface(onClick = onOpenQueue, shape = CircleShape, color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(44.dp).testTag("player_queue_button")) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.player_queue_desc), Modifier.size(22.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun LyricsPreviewCard(
    lyrics: List<LyricLine>,
    activeIndex: Int,
    color: Color,
    onOpenLyrics: () -> Unit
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
            IconButton(onClick = onOpenLyrics, modifier = Modifier.size(44.dp).testTag("player_lyrics_card")) {
                Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.OpenInFull, stringResource(R.string.now_playing_expand_lyrics),
                        Modifier.size(14.dp), tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun PlayerCreditsCard(
    artists: List<Artist>,
    followingArtistIds: Set<String>,
    base: Color,
    onViewAll: () -> Unit,
    onToggleFollow: ((Artist) -> Unit)?
) {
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
            artists.take(3).forEachIndexed { index, artist ->
                val canFollow = artist.id.isNotBlank() && onToggleFollow != null
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val url = artist.avatarUrl.ifBlank { artist.coverUrl }
                    if (url.isNotBlank()) {
                        GrandSoniqArtwork(url, Modifier.size(44.dp), CircleShape)
                    } else {
                        val initials = artist.name.trim().split(Regex("\\s+")).take(2)
                            .joinToString("") { it.take(1) }.uppercase()
                        Box(Modifier.size(44.dp).background(lerp(base, Color.Black, 0.12f + index * 0.12f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Text(initials, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        Text(artist.name, color = Color.White, fontSize = 15.sp, lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.now_playing_performer), color = PlayerDesign.CreditsMuted,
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
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = GrandSoniqAccent,
            modifier = Modifier.size(56.dp)
        )
        Text(
            text = stringResource(R.string.player_empty_title),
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
            onCycleRepeatMode = {},
            onToggleFavorite = {},
            onOpenLyrics = {},
            onOpenSleepTimer = {},
            onOpenQueue = {},
            onArtistClick = {}
        )
    }
}

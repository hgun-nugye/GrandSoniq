package ntu.ntth.grandsoniq.feature.media.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiEvent
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiState
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

@Composable
fun KaraokeLyricsRoute(
    viewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is PlayerUiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is PlayerUiEvent.ShareSong -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, event.shareText)
                    }
                    context.startActivity(
                        Intent.createChooser(shareIntent, context.getString(R.string.share_song_chooser))
                    )
                }
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        KaraokeLyricsScreen(
            state = state,
            onBack = onBack,
            onSeekTo = viewModel::seekTo,
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipPrevious = viewModel::skipPrevious,
            onSkipNext = viewModel::skipNext,
            onShare = { viewModel.shareSong(state.currentSong) },
            modifier = Modifier.padding(innerPadding)
        )
    }
}

@Composable
fun KaraokeLyricsScreen(
    state: PlayerUiState,
    onBack: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = state.currentSong
    var showLyricCardSheet by remember { mutableStateOf(false) }
    var autoScrollPaused by remember(song?.id) { mutableStateOf(false) }
    val hasSyncedLyrics by rememberUpdatedState(state.hasSyncedLyrics)
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val isActiveLineVisible by remember(state.activeLyricIndex) {
        derivedStateOf {
            val activeIdx = state.activeLyricIndex
            if (activeIdx < 0) return@derivedStateOf true
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) return@derivedStateOf true
            visibleItems.any { it.index == activeIdx }
        }
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && hasSyncedLyrics) {
                autoScrollPaused = true
            }
        }
    }

    LaunchedEffect(state.activeLyricIndex, autoScrollPaused, state.lyrics.size, isActiveLineVisible) {
        if (!autoScrollPaused && state.activeLyricIndex in state.lyrics.indices) {
            val targetIndex = (state.activeLyricIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(targetIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("lyrics_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.lyrics_back_to_player),
                    tint = GrandSoniqTextPrimary
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = song?.title ?: stringResource(R.string.lyrics_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (song != null) {
                    Text(
                        text = song.artistName,
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.size(48.dp))
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.lyrics.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.lyrics_empty_title),
                        color = GrandSoniqTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.lyrics_empty_desc),
                        color = GrandSoniqTextMuted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("lyrics_list")
                ) {
                    itemsIndexed(
                        items = state.lyrics,
                        key = { index, line -> "${index}_${line.timeMs}_${line.text.hashCode()}" }
                    ) { index, line ->
                        val isActive = index == state.activeLyricIndex
                        LyricLineRow(
                            line = line,
                            isActive = isActive,
                            currentPositionMs = state.currentPositionMs,
                            onClick = {
                                if (line.timeMs >= 0L) {
                                    autoScrollPaused = false
                                    onSeekTo(line.timeMs)
                                }
                            }
                        )
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = autoScrollPaused &&
                    state.hasSyncedLyrics &&
                    state.activeLyricIndex >= 0 &&
                    !isActiveLineVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            ) {
                Surface(
                    onClick = {
                        autoScrollPaused = false
                        val target = (state.activeLyricIndex - 2).coerceAtLeast(0)
                        coroutineScope.launch {
                            listState.animateScrollToItem(target)
                        }
                    },
                    shape = RoundedCornerShape(50),
                    color = GrandSoniqElevated
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_jump_to_current),
                        color = GrandSoniqAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        LyricsMiniTransportBar(
            songId = song?.id,
            currentPositionMs = state.currentPositionMs,
            durationMs = if (state.durationMs > 0L) state.durationMs else song?.duration ?: 0L,
            progress = state.progress,
            isPlaying = state.isPlaying,
            hasLyrics = state.lyrics.isNotEmpty(),
            onSeekTo = { positionMs ->
                autoScrollPaused = false
                onSeekTo(positionMs)
            },
            onTogglePlayPause = onTogglePlayPause,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onShare = onShare,
            onOpenLyricCard = { showLyricCardSheet = true }
        )
    }
    if (showLyricCardSheet && song != null) {
        ntu.ntth.grandsoniq.feature.social.ui.LyricCardCreatorSheet(
            songId = song.id,
            songTitle = song.title,
            artistName = song.artistName.ifBlank { "Nghệ sĩ" },
            allLyricLines = state.lyrics.map { it.text },
            onDismiss = { showLyricCardSheet = false }
        )
    }
}

@Composable
private fun LyricLineRow(
    line: LyricLine,
    isActive: Boolean,
    currentPositionMs: Long,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = line.timeMs >= 0L, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(if (isActive) 28.dp else 18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isActive) GrandSoniqAccent else Color.Transparent)
        )
        Spacer(modifier = Modifier.width(12.dp))

        if (isActive && line.hasWordSync) {
            // Chạy chữ từng từ (Word-by-word)
            val annotatedText = buildAnnotatedString {
                line.words.forEachIndexed { idx, wordItem ->
                    val isSung = currentPositionMs >= wordItem.startMs
                    withStyle(
                        SpanStyle(
                            color = if (isSung) GrandSoniqAccent else GrandSoniqTextPrimary.copy(alpha = 0.45f),
                            fontWeight = if (isSung) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    ) {
                        append(wordItem.word)
                    }
                    if (idx < line.words.lastIndex) append(" ")
                }
            }
            Text(
                text = annotatedText,
                fontSize = 21.sp,
                lineHeight = 28.sp
            )
        } else {
            // Fallback tự động về highlight cả dòng khi không có timestamp từng từ
            Text(
                text = line.text,
                color = if (isActive) GrandSoniqAccent else GrandSoniqTextMuted,
                fontSize = if (isActive) 21.sp else 17.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                lineHeight = if (isActive) 28.sp else 24.sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsMiniTransportBar(
    songId: String?,
    currentPositionMs: Long,
    durationMs: Long,
    progress: Float,
    isPlaying: Boolean,
    hasLyrics: Boolean = false,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onShare: () -> Unit,
    onOpenLyricCard: () -> Unit = {}
) {
    var isDragging by remember(songId) { mutableStateOf(false) }
    var dragFraction by remember(songId) { mutableFloatStateOf(0f) }

    val playbackFraction = if (durationMs > 0L) {
        (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        progress.coerceIn(0f, 1f)
    }
    val sliderFraction = if (isDragging) dragFraction else playbackFraction
    val displayedPositionMs = if (isDragging) {
        (dragFraction * durationMs).toLong()
    } else {
        currentPositionMs
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(GrandSoniqPanel)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Slider(
            value = sliderFraction,
            onValueChange = { fraction ->
                if (durationMs > 0L) {
                    isDragging = true
                    dragFraction = fraction.coerceIn(0f, 1f)
                }
            },
            onValueChangeFinished = {
                if (durationMs > 0L) {
                    val targetMs = (dragFraction * durationMs)
                        .toLong()
                        .coerceIn(0L, durationMs)
                    onSeekTo(targetMs)
                }
                isDragging = false
            },
            enabled = durationMs > 0L,
            colors = SliderDefaults.colors(
                thumbColor = GrandSoniqAccent,
                activeTrackColor = GrandSoniqAccent,
                inactiveTrackColor = GrandSoniqDivider
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lyrics_seek_slider"),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(
                            if (durationMs > 0L) GrandSoniqAccent else GrandSoniqTextMuted,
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
                        color = GrandSoniqDivider,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = size.height,
                        cap = StrokeCap.Round
                    )

                    drawLine(
                        color = GrandSoniqAccent,
                        start = Offset(0f, y),
                        end = Offset(size.width * sliderState.value.coerceIn(0f, 1f), y),
                        strokeWidth = size.height,
                        cap = StrokeCap.Round
                    )
                }
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = DateTimeUtils.formatTrackDuration(displayedPositionMs),
                color = GrandSoniqTextMuted,
                fontSize = 11.sp
            )
            Text(
                text = DateTimeUtils.formatTrackDuration(durationMs),
                color = GrandSoniqTextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = stringResource(R.string.common_share),
                    tint = GrandSoniqTextMuted
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onSkipPrevious) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.lyrics_prev_desc),
                        tint = GrandSoniqTextPrimary
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent,
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) {
                                stringResource(R.string.common_pause)
                            } else {
                                stringResource(R.string.common_play)
                            },
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(onClick = onSkipNext) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.common_next_track),
                        tint = GrandSoniqTextPrimary
                    )
                }
            }

//            Spacer(modifier = Modifier.width(48.dp))
            if (hasLyrics) {
                Surface(
                    onClick = onOpenLyricCard,
                    shape = RoundedCornerShape(50),
                    color = GrandSoniqAccent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "Lyric Card",
                        color = GrandSoniqAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(48.dp))
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, heightDp = 820)
@Composable
private fun KaraokeLyricsScreenPreview() {
    val song = Song(
        id = "s_lyrics",
        title = "Sau cơn mưa",
        artistName = "An Nhiên",
        duration = 220_000L
    )
    val state = PlayerUiState(
        currentSong = song,
        isPlaying = true,
        currentPositionMs = 42_000L,
        durationMs = 220_000L,
        progress = 42_000f / 220_000f,
        lyrics = listOf(
            LyricLine(0L, "Phố vắng đêm nay mưa rơi nhẹ nhàng"),
            LyricLine(18_000L, "Ánh đèn khuya hắt lên vệt nắng tàn"),
            LyricLine(38_000L, "Sau cơn mưa bầu trời lại trong xanh"),
            LyricLine(60_000L, "Gửi lại câu hát theo gió mây bay")
        ),
        hasSyncedLyrics = true,
        activeLyricIndex = 2
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        KaraokeLyricsScreen(
            state = state,
            onBack = {},
            onSeekTo = {},
            onTogglePlayPause = {},
            onSkipPrevious = {},
            onSkipNext = {},
            onShare = {}
        )
    }
}

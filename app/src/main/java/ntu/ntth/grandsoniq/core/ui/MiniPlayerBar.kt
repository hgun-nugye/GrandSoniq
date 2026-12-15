package ntu.ntth.grandsoniq.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtist
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerArtwork
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerSurface
import ntu.ntth.grandsoniq.core.ui.PlayerSharedTransition.sharedPlayerTitle
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons

private val MiniPlayerShape = RoundedCornerShape(14.dp)
private val MiniPlayerArtworkShape = RoundedCornerShape(8.dp)

private enum class MiniPlayerDragAxis {
    NONE,
    HORIZONTAL,
    VERTICAL_DOWN
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MiniPlayerBar(
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onDismiss: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    isDownloadLocked: Boolean = false,
) {
    val cover = rememberCoverColor(song, HomeDesign.PlayerDefault)
    val playerColor = remember(cover) {
        if (cover == HomeDesign.PlayerDefault) cover else accessiblePlayerColor(cover.toArgb())
    }
    val animatedColor by animateColorAsState(playerColor, tween(400), label = "Mini player artwork color")
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val horizontalThresholdPx = with(density) { 68.dp.toPx() }
    val maxHorizontalOffsetPx = with(density) { 120.dp.toPx() }
    val dismissThresholdPx = with(density) { 46.dp.toPx() }
    val maxVerticalOffsetPx = with(density) { 92.dp.toPx() }

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    val contentAlpha = remember { Animatable(1f) }
    val dismissHintAlpha = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }

    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(song.id) {
        isDismissing = false
        offsetX.snapTo(0f)
        offsetY.snapTo(0f)
        contentAlpha.snapTo(1f)
        dismissHintAlpha.snapTo(0f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(MiniPlayerShape)
    ) {
        val showPrevHint = offsetX.value > 18f
        val showNextHint = offsetX.value < -18f
        val showDismissHint = offsetY.value > 10f && dismissHintAlpha.value > 0.01f
        val backdropAlpha = when {
            showDismissHint -> dismissHintAlpha.value
            showPrevHint -> (offsetX.value / horizontalThresholdPx).coerceIn(0f, 1f)
            showNextHint -> (-offsetX.value / horizontalThresholdPx).coerceIn(0f, 1f)
            else -> 0f
        }

        if (backdropAlpha > 0.01f && (showPrevHint || showNextHint || showDismissHint)) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = backdropAlpha }
                    .background(GrandSoniqPanel.copy(alpha = 0.7f))
                    .padding(horizontal = 16.dp),
                contentAlignment = when {
                    showDismissHint -> Alignment.Center
                    showPrevHint -> Alignment.CenterStart
                    else -> Alignment.CenterEnd
                }
            ) {
                when {
                    showDismissHint -> Icon(
                        imageVector = GrandSoniqIcons.Close,
                        contentDescription = null,
                        tint = if (offsetY.value >= dismissThresholdPx) {
                            GrandSoniqAccent
                        } else {
                            GrandSoniqTextMuted
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    showPrevHint -> Icon(
                        imageVector = GrandSoniqIcons.SkipPrevious,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    else -> Icon(
                        imageVector = GrandSoniqIcons.SkipNext,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                .graphicsLayer {
                    alpha = contentAlpha.value
                    val settleScale = 0.96f + 0.04f * contentAlpha.value
                    scaleX = settleScale
                    scaleY = settleScale
                }
                .sharedPlayerSurface(sharedTransitionScope, animatedVisibilityScope)
                .clip(MiniPlayerShape)
                .drawWithCache {
                    val base = animatedColor
                    val brush = Brush.linearGradient(
                        listOf(base, lerp(base, Color.Black, 0.62f)), end = Offset(size.width, size.height)
                    )
                    onDrawBehind { drawRect(brush) }
                }
                .border(1.dp, Color.White.copy(alpha = 0.16f), MiniPlayerShape)
                .pointerInput(Unit) {
                    var dragAxis = MiniPlayerDragAxis.NONE
                    detectDragGestures(
                        onDragStart = {
                            dragAxis = MiniPlayerDragAxis.NONE
                        },
                        onDragCancel = {
                            dragAxis = MiniPlayerDragAxis.NONE
                            scope.launch {
                                launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                launch { contentAlpha.animateTo(1f, tween(150)) }
                                launch { dismissHintAlpha.animateTo(0f, tween(150)) }
                            }
                        },
                        onDragEnd = {
                            val currentX = offsetX.value
                            val currentY = offsetY.value
                            val resolvedAxis = dragAxis
                            dragAxis = MiniPlayerDragAxis.NONE

                            scope.launch {
                                when (resolvedAxis) {
                                    MiniPlayerDragAxis.HORIZONTAL -> {
                                        if (currentX <= -horizontalThresholdPx) {
                                            offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                            currentOnNext()
                                        } else if (currentX >= horizontalThresholdPx) {
                                            offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                            currentOnPrevious()
                                        } else {
                                            offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                        }
                                    }
                                    MiniPlayerDragAxis.VERTICAL_DOWN -> {
                                        if (currentY >= dismissThresholdPx) {
                                            isDismissing = true
                                            val offsetJob = launch {
                                                offsetY.animateTo(
                                                    maxVerticalOffsetPx * 0.65f,
                                                    tween(210, easing = FastOutSlowInEasing)
                                                )
                                            }
                                            val hintFadeJob = launch {
                                                dismissHintAlpha.animateTo(
                                                    0f,
                                                    tween(210, easing = FastOutSlowInEasing)
                                                )
                                            }
                                            contentAlpha.animateTo(
                                                0f,
                                                tween(210, easing = FastOutSlowInEasing)
                                            )
                                            offsetJob.join()
                                            hintFadeJob.join()
                                            currentOnDismiss()
                                        } else {
                                            launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                            launch { dismissHintAlpha.animateTo(0f, tween(150)) }
                                            contentAlpha.animateTo(1f, tween(150))
                                        }
                                    }
                                    MiniPlayerDragAxis.NONE -> Unit
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            if (isDismissing) return@detectDragGestures
                            if (dragAxis == MiniPlayerDragAxis.NONE) {
                                val dx = abs(dragAmount.x)
                                val dy = dragAmount.y
                                dragAxis = when {
                                    dy > abs(dragAmount.x) && dy > 2f -> MiniPlayerDragAxis.VERTICAL_DOWN
                                    dx >= abs(dragAmount.y) && dx > 2f -> MiniPlayerDragAxis.HORIZONTAL
                                    else -> MiniPlayerDragAxis.NONE
                                }
                            }
                            when (dragAxis) {
                                MiniPlayerDragAxis.HORIZONTAL -> {
                                    change.consume()
                                    val nextX = (offsetX.value + dragAmount.x)
                                        .coerceIn(-maxHorizontalOffsetPx, maxHorizontalOffsetPx)
                                    scope.launch { offsetX.snapTo(nextX) }
                                }
                                MiniPlayerDragAxis.VERTICAL_DOWN -> {
                                    change.consume()
                                    val nextY = (offsetY.value + dragAmount.y)
                                        .coerceIn(0f, maxVerticalOffsetPx)
                                    val dragFraction = (nextY / dismissThresholdPx).coerceIn(0f, 1f)
                                    val nextAlpha = (1f - (nextY / maxVerticalOffsetPx) * 0.65f)
                                        .coerceIn(0.35f, 1f)
                                    scope.launch {
                                        offsetY.snapTo(nextY)
                                        contentAlpha.snapTo(nextAlpha)
                                        dismissHintAlpha.snapTo(dragFraction)
                                    }
                                }
                                MiniPlayerDragAxis.NONE -> Unit
                            }
                        }
                    )
                }
                .clickable(onClick = onClick)
        ) {
            val controls = miniPlayerAccent(animatedColor)
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = HomeDesign.PlayerHeight - 3.dp)
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedContent(
                    targetState = song,
                    contentKey = { it.id },
                    transitionSpec = {
                        // Nội dung cũ mờ dần hoàn toàn trước khi nội dung mới xuất hiện để tránh chồng chéo/nhấp nháy.
                        fadeIn(
                            animationSpec = tween(
                                durationMillis = 180,
                                delayMillis = 120,
                                easing = LinearOutSlowInEasing
                            )
                        ) togetherWith fadeOut(
                            animationSpec = tween(
                                durationMillis = 120,
                                easing = FastOutLinearInEasing
                            )
                        ) using SizeTransform(clip = false)
                    },
                    modifier = Modifier.weight(1f),
                    label = "mini_player_track_transition"
                ) { activeSong ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GrandSoniqArtwork(
                            url = activeSong.coverUrl,
                            modifier = Modifier
                                .size(48.dp)
                                .sharedPlayerArtwork(
                                    songId = activeSong.id,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope
                                ),
                            shape = MiniPlayerArtworkShape,
                            fallbackIcon = GrandSoniqIcons.MusicNote
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeSong.title,
                                color = HomeDesign.Text,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.sharedPlayerTitle(
                                    songId = activeSong.id,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope
                                )
                            )
                            val artistDisplay = activeSong.artistName
                                .ifBlank { activeSong.resolvedArtistNames().joinToString(", ") }
                            if (artistDisplay.isNotBlank()) {
                                Text(
                                    text = artistDisplay,
                                    color = HomeDesign.Text.copy(alpha = 0.90f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.sharedPlayerArtist(
                                        songId = activeSong.id,
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope
                                    )
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onTogglePlayPause) {
                    if (isDownloadLocked) {
                        SongPlaybackStatusIcon(
                            availability = SongPlaybackAvailability.PERMISSION_LOCKED,
                            tint = Color.White
                        )
                    } else if (isPlaying) {
                        Icon(
                            imageVector = if (isFavorite) {
                                GrandSoniqIcons.FavoriteFilled
                            } else {
                                GrandSoniqIcons.FavoriteOutline
                            },
                            contentDescription = stringResource(
                                if (isFavorite) R.string.player_action_unfavorite
                                else R.string.player_action_favorite
                            ),
                            tint = if (isFavorite) controls else HomeDesign.Text.copy(alpha = 0.85f),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(40.dp)
                    ) {
                        if (isPlaying) {
                            Icon(
                                imageVector = GrandSoniqIcons.Pause,
                                contentDescription = stringResource(R.string.common_pause),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_play),
                                contentDescription = stringResource(R.string.common_play),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = GrandSoniqIcons.SkipNext,
                            contentDescription = stringResource(R.string.common_next_track),
                            tint = HomeDesign.Text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(controls)
                )
            }
        }
    }
}

private fun accessiblePlayerColor(argb: Int): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[1] *= 0.72f
    hsl[2] = hsl[2].coerceAtMost(0.42f)
    var result = Color(ColorUtils.HSLToColor(hsl))
    while (result.luminance() > 0.105f) {
        result = lerp(result, Color.Black, 0.12f)
    }
    return result
}

private fun miniPlayerAccent(background: Color): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(background.toArgb(), hsl)
    val nearLime = hsl[0] in 65f..105f && hsl[1] >= 0.28f
    return if (nearLime || background.luminance() > 0.15f) Color.White else HomeDesign.Lime
}

@Preview(showBackground = true, backgroundColor = 0xFF111514)
@Composable
private fun MiniPlayerBarPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(
            modifier = Modifier
                .background(GrandSoniqBackground)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MiniPlayerBar(
                song = Song(
                    id = "song_01",
                    title = "Sau cơn mưa",
                    artistName = "An Nhiên"
                ),
                isPlaying = true,
                isFavorite = false,
                progress = 0.35f,
                onTogglePlayPause = {},
                onNext = {},
                onClick = {}
            )
            MiniPlayerBar(
                song = Song(
                    id = "song_02",
                    title = "Đèn phố đêm",
                    artistName = "Hải Nam"
                ),
                isPlaying = false,
                isFavorite = true,
                progress = 0.62f,
                onTogglePlayPause = {},
                onNext = {},
                onClick = {}
            )
        }
    }
}

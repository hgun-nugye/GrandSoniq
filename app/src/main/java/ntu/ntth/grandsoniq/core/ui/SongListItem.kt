package ntu.ntth.grandsoniq.core.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

@Composable
fun SongListItem(
    song: Song,
    isPlaying: Boolean,
    isPlaybackActive: Boolean = isPlaying,
    isDownloaded: Boolean = false,
    trackNumber: Int? = null,
    subtitleOverride: String? = null,
    showArtwork: Boolean = trackNumber == null,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val availability = songPlaybackAvailability(song, isDownloaded)
    val playbackActions = LocalSongPlaybackActions.current
    val handleClick = { dispatchSongPlaybackAction(availability, playbackActions, onClick) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = handleClick)
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (trackNumber != null) {
            Text(
                text = trackNumber.toString(),
                color = if (isPlaying) GrandSoniqAccent else GrandSoniqTextMuted,
                fontSize = 14.sp,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(if (showArtwork) 20.dp else 24.dp)
            )
        }
        if (showArtwork || trackNumber == null) {
            GrandSoniqArtwork(
                url = song.coverUrl,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(8.dp),
                fallbackIcon = Icons.Rounded.MusicNote
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = song.title,
                color = if (isPlaying) GrandSoniqAccent else GrandSoniqTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isDownloaded) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(GrandSoniqAccent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(R.string.common_downloaded),
                            tint = GrandSoniqOnAccent,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }
                Text(
                    text = subtitleOverride ?: song.artistName,
                    color = GrandSoniqTextMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isPlaying) {
            val playingDesc = stringResource(R.string.common_playing)
            val pausedDesc = stringResource(R.string.common_paused)
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .semantics {
                        contentDescription = if (isPlaybackActive) playingDesc else pausedDesc
                    },
                contentAlignment = Alignment.Center
            ) {
                EqualizerWaveBars(
                    isAnimating = isPlaybackActive,
                    color = GrandSoniqAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        SongPlaybackStatusIcon(availability, Modifier.size(18.dp))

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.common_more_options),
                tint = GrandSoniqTextMuted,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
fun EqualizerWaveBars(
    isAnimating: Boolean,
    color: Color = GrandSoniqAccent,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "equalizer_wave_bars")
    val barFractions = listOf(
        infiniteTransition.animateFloat(
            initialValue = 0.30f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_1"
        ),
        infiniteTransition.animateFloat(
            initialValue = 0.92f,
            targetValue = 0.28f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 540, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_2"
        ),
        infiniteTransition.animateFloat(
            initialValue = 0.40f,
            targetValue = 1.00f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_3"
        ),
        infiniteTransition.animateFloat(
            initialValue = 0.78f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar_4"
        )
    )

    Canvas(modifier = modifier) {
        val barCount = barFractions.size
        val gap = size.width * 0.14f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

        barFractions.forEachIndexed { index, state ->
            val fraction = if (isAnimating) state.value else 0.35f
            val barHeight = (size.height * fraction).coerceAtLeast(barWidth)
            val left = index * (barWidth + gap)
            val top = size.height - barHeight
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514)
@Composable
private fun SongListItemPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground)) {
            SongListItem(
                song = Song(id = "1", title = "Sau cơn mưa", artistName = "An Nhiên"),
                isPlaying = true,
                isDownloaded = true,
                onClick = {},
                onMoreClick = {}
            )
            SongListItem(
                song = Song(id = "2", title = "Đèn phố", artistName = "Hải Nam"),
                isPlaying = false,
                isDownloaded = false,
                onClick = {},
                onMoreClick = {}
            )
        }
    }
}

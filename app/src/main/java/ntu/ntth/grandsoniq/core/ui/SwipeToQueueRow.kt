package ntu.ntth.grandsoniq.core.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import kotlin.math.roundToInt

/**
 * Container hỗ trợ thao tác vuốt sang phải (Start-to-End) để thêm nhanh bài hát vào hàng đợi.
 * Chỉ nhận cử chỉ vuốt phải để không xung đột với cuộn dọc [LazyColumn] hoặc cuộn ngang sang trái của [LazyRow].
 */
@Composable
fun SwipeToQueueRow(
    onSwipeToQueue: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val triggerThresholdPx = with(density) { 68.dp.toPx() }
    val maxDragPx = with(density) { 108.dp.toPx() }

    val offsetX = remember { Animatable(0f) }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnSwipeToQueue by rememberUpdatedState(onSwipeToQueue)

    val thresholdReached = offsetX.value >= triggerThresholdPx
    val iconScale by animateFloatAsState(
        targetValue = if (thresholdReached) 1.2f else 0.92f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "swipe_queue_icon_scale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        if (offsetX.value > 2f) {
            val fraction = (offsetX.value / triggerThresholdPx).coerceIn(0f, 1f)
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .background(GrandSoniqAccent.copy(alpha = 0.22f + 0.72f * fraction))
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "",
                    tint = if (thresholdReached) GrandSoniqOnAccent else GrandSoniqAccent,
                    modifier = Modifier
                        .size(22.dp)
                        .scale(iconScale)
                )
                if (fraction >= 0.45f) {
                    Text(
                        text = "",
                        color = if (thresholdReached) GrandSoniqOnAccent else GrandSoniqAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .background(GrandSoniqBackground.copy(alpha = if (offsetX.value > 0f) 1f else 0f))
                .pointerInput(currentEnabled) {
                    if (!currentEnabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var startedRightSwipe = false
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            if (overSlop > 0f) {
                                startedRightSwipe = true
                                change.consume()
                                val initialOffset = overSlop.coerceIn(0f, maxDragPx)
                                scope.launch { offsetX.snapTo(initialOffset) }
                            }
                        }
                        if (drag == null || !startedRightSwipe) return@awaitEachGesture

                        val completed = horizontalDrag(drag.id) { change ->
                            val deltaX = change.positionChange().x
                            change.consume()
                            val next = (offsetX.value + deltaX).coerceIn(0f, maxDragPx)
                            scope.launch { offsetX.snapTo(next) }
                        }

                        val shouldTrigger = completed && offsetX.value >= triggerThresholdPx
                        scope.launch {
                            if (shouldTrigger) {
                                offsetX.animateTo(maxDragPx * 0.75f, tween(80))
                                currentOnSwipeToQueue()
                            }
                            offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                        }
                    }
                }
        ) {
            content()
        }
    }
}

suspend fun showQueueAddedSnackbar(
    context: Context,
    snackbarHostState: SnackbarHostState,
    song: Song,
    result: QueueAddResult,
    onUndo: () -> Unit
) {
    val (message, type, actionLabel) = when (result) {
        QueueAddResult.ADDED_TO_QUEUE -> Triple(
            context.getString(R.string.queue_added),
            FeedbackType.SUCCESS,
            context.getString(R.string.common_undo)
        )
        QueueAddResult.STARTED_PLAYBACK -> Triple(
            context.getString(R.string.queue_started_playback, song.title),
            FeedbackType.INFO,
            null
        )
        QueueAddResult.ALREADY_IN_QUEUE -> Triple(
            context.getString(R.string.queue_already_in_queue, song.title),
            FeedbackType.WARNING,
            null
        )
    }
    val snackbarResult = snackbarHostState.showFeedback(
        message = message,
        type = type,
        actionLabel = actionLabel
    )
    if (snackbarResult == SnackbarResult.ActionPerformed && result == QueueAddResult.ADDED_TO_QUEUE) {
        onUndo()
    }
}

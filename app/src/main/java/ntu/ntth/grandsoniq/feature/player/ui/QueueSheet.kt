package ntu.ntth.grandsoniq.feature.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.stepVerticalDragSwap
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: List<Song>,
    currentIndex: Int,
    isPlaying: Boolean,
    onPlayAt: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onDismiss: () -> Unit,
    autoplayEnabled: Boolean = true,
    onToggleAutoplay: (Boolean) -> Unit = {},
    onMoveAt: (fromIndex: Int, toIndex: Int) -> Unit = { _, _ -> },
    onSaveQueueAsPlaylist: () -> Unit = {}
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        QueueSheetContent(
            queue = queue,
            currentIndex = currentIndex,
            isPlaying = isPlaying,
            autoplayEnabled = autoplayEnabled,
            onPlayAt = onPlayAt,
            onRemoveAt = onRemoveAt,
            onMoveAt = onMoveAt,
            onToggleAutoplay = onToggleAutoplay,
            onSaveQueueAsPlaylist = onSaveQueueAsPlaylist
        )
    }
}

@Composable
internal fun QueueSheetContent(
    queue: List<Song>,
    currentIndex: Int,
    isPlaying: Boolean,
    autoplayEnabled: Boolean,
    onPlayAt: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onMoveAt: (Int, Int) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onSaveQueueAsPlaylist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestQueue by rememberUpdatedState(queue)
    var draggedIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(168f) }

    val handleDragDelta: (Float) -> Unit = { deltaY ->
        val step = stepVerticalDragSwap(
            currentIndex = draggedIndex,
            itemCount = latestQueue.size,
            dragOffsetY = dragOffsetY + deltaY,
            rowHeightPx = rowHeightPx,
            onSwap = onMoveAt
        )
        draggedIndex = step.nextIndex
        dragOffsetY = step.remainingOffsetY
    }

    val resetDrag: () -> Unit = {
        draggedIndex = -1
        dragOffsetY = 0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.queue_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (queue.isEmpty()) stringResource(R.string.queue_empty_short)
                    else stringResource(R.string.queue_drag_hint, queue.size),
                    color = GrandSoniqTextMuted,
                    fontSize = 12.sp
                )
            }
            if (queue.isNotEmpty()) {
                Surface(
                    onClick = onSaveQueueAsPlaylist,
                    shape = RoundedCornerShape(50),
                    color = GrandSoniqElevated,
                    modifier = Modifier.testTag("queue_save_playlist_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = GrandSoniqAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.queue_save_playlist_btn),
                            color = GrandSoniqAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(GrandSoniqElevated)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = if (autoplayEnabled) GrandSoniqAccent else GrandSoniqTextMuted,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.queue_autoplay_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.queue_autoplay_subtitle),
                    color = GrandSoniqTextMuted,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = autoplayEnabled,
                onCheckedChange = onToggleAutoplay,
                modifier = Modifier.testTag("queue_autoplay_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = GrandSoniqOnAccent,
                    checkedTrackColor = GrandSoniqAccent,
                    uncheckedTrackColor = GrandSoniqPanel
                )
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (queue.isEmpty()) {
            Text(
                text = stringResource(R.string.queue_empty_card),
                color = GrandSoniqTextMuted,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            val activeSong = queue.getOrNull(currentIndex)
            if (activeSong != null) {
                val activeAvailability = songPlaybackAvailability(activeSong)
                val activeClick = songPlaybackAvailabilityClick(activeSong) { onPlayAt(currentIndex) }
                Text(
                    text = stringResource(R.string.common_playing),
                    color = GrandSoniqAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    onClick = activeClick,
                    shape = RoundedCornerShape(12.dp),
                    color = GrandSoniqElevated,
                    modifier = Modifier.fillMaxWidth().alpha(
                        if (activeAvailability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GrandSoniqArtwork(
                            url = activeSong.coverUrl,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = Icons.Rounded.MusicNote
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeSong.title,
                                color = GrandSoniqAccent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeSong.artistName,
                                color = GrandSoniqTextMuted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                            contentDescription = stringResource(if (isPlaying) R.string.common_playing else R.string.common_paused),
                            tint = GrandSoniqAccent,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        SongPlaybackStatusIcon(activeAvailability)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = stringResource(R.string.queue_heading_count, queue.size),
                color = GrandSoniqTextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))

            val occurrenceCounts = remember(queue) {
                val seen = HashMap<String, Int>()
                queue.map { song ->
                    val occ = seen.getOrDefault(song.id, 0)
                    seen[song.id] = occ + 1
                    "${song.id}#$occ"
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(
                    items = queue,
                    key = { index, _ -> occurrenceCounts.getOrElse(index) { index.toString() } }
                ) { index, song ->
                    val isDragging = index == draggedIndex
                    val availability = songPlaybackAvailability(song)
                    val playClick = songPlaybackAvailabilityClick(song) { onPlayAt(index) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                if (isDragging) {
                                    translationY = dragOffsetY
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                            }
                            .onSizeChanged { size ->
                                if (size.height > 0) rowHeightPx = size.height.toFloat()
                            }
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDragging) GrandSoniqElevated else GrandSoniqPanel)
                            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
                            .pointerInput(index, queue.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggedIndex = index
                                        dragOffsetY = 0f
                                    },
                                    onDragEnd = { resetDrag() },
                                    onDragCancel = { resetDrag() },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        handleDragDelta(dragAmount.y)
                                    }
                                )
                            }
                            .clickable(onClick = playClick)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = stringResource(R.string.playlist_drag_reorder_desc),
                            tint = if (isDragging) GrandSoniqAccent else GrandSoniqTextMuted,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(24.dp)
                                .pointerInput(index, queue.size) {
                                    detectDragGestures(
                                        onDragStart = {
                                            draggedIndex = index
                                            dragOffsetY = 0f
                                        },
                                        onDragEnd = { resetDrag() },
                                        onDragCancel = { resetDrag() },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            handleDragDelta(dragAmount.y)
                                        }
                                    )
                                }
                        )
                        GrandSoniqArtwork(
                            url = song.coverUrl,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(44.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = Icons.Rounded.MusicNote
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = song.title,
                                color = if (index == currentIndex) GrandSoniqAccent else GrandSoniqTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.artistName,
                                color = GrandSoniqTextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SongPlaybackStatusIcon(availability)
                        if (index != currentIndex) {
                            IconButton(onClick = { onPlayAt(index) }) {
                                Text(
                                    text = stringResource(R.string.common_play),
                                    color = GrandSoniqAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        IconButton(onClick = { onRemoveAt(index) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.queue_remove_item_desc),
                                tint = GrandSoniqTextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SaveQueueAsPlaylistDialog(
    songCount: Int,
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String, isPublic: Boolean) -> Unit
) {
    var name by remember(defaultName) { mutableStateOf(defaultName) }
    var description by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(true) }
    var localSubmitted by remember(defaultName) { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = GrandSoniqAccent,
        unfocusedBorderColor = GrandSoniqDivider,
        focusedTextColor = GrandSoniqTextPrimary,
        unfocusedTextColor = GrandSoniqTextPrimary,
        cursorColor = GrandSoniqAccent,
        focusedLabelColor = GrandSoniqAccent,
        unfocusedLabelColor = GrandSoniqTextMuted
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = {
            Text(
                text = stringResource(R.string.queue_save_title, songCount),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.queue_playlist_name_label)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.queue_playlist_desc_label)) },
                    maxLines = 2,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = GrandSoniqDivider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.queue_public_switch), color = GrandSoniqTextPrimary, fontSize = 14.sp)
                    Switch(
                        checked = isPublic,
                        onCheckedChange = { isPublic = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = GrandSoniqOnAccent,
                            checkedTrackColor = GrandSoniqAccent,
                            uncheckedTrackColor = GrandSoniqElevated
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!localSubmitted && name.isNotBlank()) {
                        localSubmitted = true
                        onConfirm(name, description, isPublic)
                    }
                },
                enabled = name.isNotBlank() && !localSubmitted,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent
                )
            ) {
                Text(stringResource(R.string.queue_save_playlist_btn), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
            }
        }
    )
}


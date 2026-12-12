package ntu.ntth.grandsoniq.feature.discover.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.RecognitionRecord
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.feature.discover.viewmodel.RecognitionPhase
import ntu.ntth.grandsoniq.feature.discover.viewmodel.RecognitionUiEvent
import ntu.ntth.grandsoniq.feature.discover.viewmodel.RecognitionUiState
import ntu.ntth.grandsoniq.feature.discover.viewmodel.RecognitionViewModel
import ntu.ntth.grandsoniq.feature.player.ui.AddToPlaylistDialog
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmbientRecognitionSheet(
    onDismiss: () -> Unit,
    onOpenPlayer: () -> Unit = {},
    autoStartListening: Boolean = false,
    viewModel: RecognitionViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startMicrophoneRecognition()
        }
    }

    val startWithPermission: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startMicrophoneRecognition()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(autoStartListening) {
        if (autoStartListening && state.phase == RecognitionPhase.IDLE) {
            startWithPermission()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RecognitionUiEvent.ShowMessage -> snackbarHostState.showFeedback(event.message)
                RecognitionUiEvent.OpenPlayer -> {
                    onDismiss()
                    onOpenPlayer()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.cancelRecognition()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AmbientRecognitionSheetContent(
                state = state,
                onStartListening = startWithPermission,
                onStopEarly = viewModel::stopListeningEarly,
                onCancel = viewModel::cancelRecognition,
                onQueryChange = viewModel::updateQueryText,
                onSubmitQuery = { viewModel.recognizeByQuery() },
                onPlayRecord = viewModel::playRecord,
                onAddToPlaylist = viewModel::requestAddToPlaylist,
                onDeleteHistoryItem = viewModel::deleteHistoryItem,
                onClearHistory = viewModel::clearHistory,
                onClose = onDismiss
            )
            GrandSoniqSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
            )
        }
    }

    state.pendingPlaylistRecord?.let { targetRecord ->
        AddToPlaylistDialog(
            song = Song(
                id = targetRecord.songId,
                title = targetRecord.title,
                artistName = targetRecord.artistName,
                coverUrl = targetRecord.coverUrl
            ),
            playlists = state.editablePlaylists,
            isLoading = state.isLoadingPlaylists,
            onSelectPlaylist = viewModel::confirmAddToPlaylist,
            onDismiss = viewModel::dismissPlaylistPicker
        )
    }
}

@Composable
internal fun AmbientRecognitionSheetContent(
    state: RecognitionUiState,
    onStartListening: () -> Unit,
    onStopEarly: () -> Unit,
    onCancel: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: () -> Unit,
    onPlayRecord: (RecognitionRecord) -> Unit,
    onAddToPlaylist: (RecognitionRecord) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onClearHistory: () -> Unit,
    onClose: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.rec_source_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = GrandSoniqTextMuted
                )
            }
        }

        // Hai tab: Nhận diện | Lịch sử
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(GrandSoniqElevated)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RecognitionTabButton(
                label = stringResource(R.string.rec_tab_recognize),
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier.weight(1f)
            )
            RecognitionTabButton(
                label = stringResource(R.string.rec_tab_history, state.history.size),
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier.weight(1f)
            )
        }

        if (selectedTab == 0) {
            RecognitionCapturePane(
                state = state,
                onStartListening = onStartListening,
                onStopEarly = onStopEarly,
                onCancel = onCancel,
                onQueryChange = onQueryChange,
                onSubmitQuery = onSubmitQuery,
                onPlayRecord = onPlayRecord,
                onAddToPlaylist = onAddToPlaylist
            )
        } else {
            RecognitionHistoryPane(
                history = state.history,
                onPlayRecord = onPlayRecord,
                onAddToPlaylist = onAddToPlaylist,
                onDeleteHistoryItem = onDeleteHistoryItem,
                onClearHistory = onClearHistory
            )
        }
    }
}

@Composable
private fun RecognitionTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) GrandSoniqAccent else GrandSoniqElevated,
        modifier = modifier
    ) {
        Text(
            text = label,
            color = if (selected) GrandSoniqOnAccent else GrandSoniqTextMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
        )
    }
}

@Composable
private fun RecognitionCapturePane(
    state: RecognitionUiState,
    onStartListening: () -> Unit,
    onStopEarly: () -> Unit,
    onCancel: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: () -> Unit,
    onPlayRecord: (RecognitionRecord) -> Unit,
    onAddToPlaylist: (RecognitionRecord) -> Unit
) {
    val isListening = state.phase == RecognitionPhase.LISTENING
    val isMatching = state.phase == RecognitionPhase.MATCHING
    val animatedScale by animateFloatAsState(
        targetValue = if (isListening) 1f + (state.amplitude * 0.42f) else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "MicPulseScale"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(136.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .scale(animatedScale)
                    .clip(CircleShape)
                    .background(
                        GrandSoniqAccent.copy(
                            alpha = if (isListening) 0.18f else 0.08f
                        )
                    )
            )
            Surface(
                onClick = {
                    if (isListening) onStopEarly() else if (!isMatching) onStartListening()
                },
                shape = CircleShape,
                color = if (isListening) GrandSoniqAccent else GrandSoniqElevated,
                modifier = Modifier
                    .size(84.dp)
                    .border(
                        width = 1.5.dp,
                        color = GrandSoniqAccent.copy(alpha = 0.7f),
                        shape = CircleShape
                    )
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isMatching) {
                        CircularProgressIndicator(
                            color = GrandSoniqAccent,
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Outlined.Mic,
                            contentDescription = if (isListening) {
                                stringResource(R.string.rec_stop_listening_desc)
                            } else {
                                stringResource(R.string.rec_start_listening_desc)
                            },
                            tint = if (isListening) GrandSoniqOnAccent else GrandSoniqAccent,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }

        Text(
            text = state.statusHint.ifBlank { stringResource(R.string.rec_hint_idle) },
            color = if (state.phase == RecognitionPhase.ERROR) GrandSoniqError else GrandSoniqTextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )

        if (isListening) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onCancel) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextPrimary)
                }
                Button(
                    onClick = onStopEarly,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GrandSoniqAccent,
                        contentColor = GrandSoniqOnAccent
                    )
                ) {
                    Text(stringResource(R.string.rec_find_now), fontWeight = FontWeight.Bold)
                }
            }
        }

        state.matchedRecord?.let { match ->
            MatchedSongResultCard(
                record = match,
                onPlayNow = { onPlayRecord(match) },
                onAddToPlaylist = { onAddToPlaylist(match) }
            )
        }

        HorizontalDivider(color = GrandSoniqDivider)

        // Đối chiếu nhanh bằng đoạn lời bài hát hoặc tên giai điệu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.queryText,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        stringResource(R.string.rec_lyrics_placeholder),
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmitQuery() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = GrandSoniqTextPrimary,
                    unfocusedTextColor = GrandSoniqTextPrimary,
                    focusedBorderColor = GrandSoniqAccent,
                    unfocusedBorderColor = GrandSoniqDivider
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onSubmitQuery,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqAccent)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.rec_match_by_lyrics_desc),
                    tint = GrandSoniqOnAccent
                )
            }
        }
    }
}

@Composable
private fun MatchedSongResultCard(
    record: RecognitionRecord,
    onPlayNow: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GrandSoniqElevated,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GrandSoniqArtwork(
                    url = record.coverUrl,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = matchSourceLabel(record.matchSource),
                        color = GrandSoniqAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = record.title,
                        color = GrandSoniqTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = record.artistName.ifBlank { stringResource(R.string.common_artist) },
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPlayNow,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GrandSoniqAccent,
                        contentColor = GrandSoniqOnAccent
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.rec_listen_now), fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = null,
                        tint = GrandSoniqTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Playlist", color = GrandSoniqTextPrimary, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RecognitionHistoryPane(
    history: List<RecognitionRecord>,
    onPlayRecord: (RecognitionRecord) -> Unit,
    onAddToPlaylist: (RecognitionRecord) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onClearHistory: () -> Unit
) {
    if (history.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = GrandSoniqTextMuted,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = stringResource(R.string.rec_history_empty_title),
                color = GrandSoniqTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.rec_history_empty_desc),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.rec_history_count, history.size),
            color = GrandSoniqTextMuted,
            fontSize = 13.sp
        )
        TextButton(onClick = onClearHistory) {
            Text(
                stringResource(R.string.search_clear_all),
                color = GrandSoniqAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    val historyContext = LocalContext.current
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = history, key = { it.id }) { record ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqElevated)
                    .clickable { onPlayRecord(record) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = record.coverUrl,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val artistText = record.artistName.ifBlank { stringResource(R.string.common_artist) }
                    Text(
                        text = "$artistText · ${DateTimeUtils.formatRelativeTime(historyContext, record.recognizedAt)}",
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { onPlayRecord(record) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.rec_listen_now),
                        tint = GrandSoniqAccent
                    )
                }
                IconButton(
                    onClick = { onAddToPlaylist(record) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = stringResource(R.string.rec_add_to_playlist_desc),
                        tint = GrandSoniqTextPrimary
                    )
                }
                IconButton(
                    onClick = { onDeleteHistoryItem(record.id) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = GrandSoniqTextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun matchSourceLabel(source: String): String = when (source) {
    "audd", "audd_catalog" -> stringResource(R.string.rec_source_audd)
    "lyrics_match" -> stringResource(R.string.rec_source_lyrics)
    else -> stringResource(R.string.rec_source_catalog)
}

package ntu.ntth.grandsoniq.feature.governance.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.common.normalizeForMatching
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.governance.data.ArtistSearchMatcher
import ntu.ntth.grandsoniq.ui.theme.CatalogDetailDesign.Surface
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign.Surface

internal fun AudioUrls.bestFallbackUrl(legacyUrl: String = ""): String =
    high.ifBlank { normal }.ifBlank { lossless }.ifBlank { legacyUrl }.trim()

@Composable
internal fun ArtistAutocompleteField(
    artists: List<Artist>,
    label: String,
    selectedArtistId: String? = null,
    excludeIds: Set<String> = emptySet(),
    clearQueryOnPick: Boolean = false,
    showSelectedPreview: Boolean = false,
    showLeadingSearchIcon: Boolean = false,
    onSelectArtist: (Artist) -> Unit,
    onCreateArtistFromQuery: ((String) -> Unit)? = null,
    onPendingQueryChange: ((String) -> Unit)? = null,
    resetQueryNonce: Int = 0
) {
    val selectedArtist = remember(selectedArtistId, artists) {
        selectedArtistId?.takeIf { it.isNotBlank() }?.let { id -> artists.firstOrNull { it.id == id } }
    }
    var query by remember { mutableStateOf(if (!clearQueryOnPick) selectedArtist?.name.orEmpty() else "") }
    var isEditingQuery by remember { mutableStateOf(false) }

    LaunchedEffect(selectedArtist?.id, clearQueryOnPick) {
        if (!clearQueryOnPick) {
            query = selectedArtist?.name.orEmpty()
            isEditingQuery = false
            onPendingQueryChange?.invoke("")
        }
    }
    LaunchedEffect(resetQueryNonce) {
        if (resetQueryNonce > 0) {
            query = ""
            isEditingQuery = false
            onPendingQueryChange?.invoke("")
        }
    }

    val suggestions = remember(query, artists, excludeIds) {
        ArtistSearchMatcher.suggestArtists(
            query = query,
            artists = artists,
            excludeIds = excludeIds,
            limit = 6
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showSelectedPreview && selectedArtist != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GrandSoniqAccent.copy(alpha = 0.12f))
                    .border(1.dp, GrandSoniqAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                    name = selectedArtist.name,
                    avatarUrl = selectedArtist.avatarUrl,
                    size = 28.dp
                )
                Text(
                    text = selectedArtist.name,
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusBadge(label = stringResource(R.string.gov_artist_role_primary), isPositive = true)
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                isEditingQuery = true
                onPendingQueryChange?.invoke(it.trim())
            },
            label = { Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    val doneTrimmed = query.trim()
                    if (doneTrimmed.isNotBlank()) {
                        val exact = ArtistSearchMatcher.findExactMatch(
                            doneTrimmed,
                            artists.filter { it.id !in excludeIds }
                        )
                        if (exact != null) {
                            onSelectArtist(exact)
                            query = if (clearQueryOnPick) "" else exact.name
                            isEditingQuery = false
                            onPendingQueryChange?.invoke("")
                        } else if (onCreateArtistFromQuery != null) {
                            onCreateArtistFromQuery.invoke(doneTrimmed)
                            query = if (clearQueryOnPick) "" else doneTrimmed
                            isEditingQuery = false
                            onPendingQueryChange?.invoke("")
                        }
                    }
                }
            ),
            leadingIcon = if (showLeadingSearchIcon) {
                {
                    Icon(GrandSoniqIcons.Search, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(18.dp))
                }
            } else {
                null
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = {
                        query = ""
                        isEditingQuery = true
                        onPendingQueryChange?.invoke("")
                    }) {
                        Icon(GrandSoniqIcons.Close, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            } else {
                null
            },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = GrandSoniqTextPrimary,
                unfocusedTextColor = GrandSoniqTextPrimary,
                focusedBorderColor = GrandSoniqAccent,
                unfocusedBorderColor = GrandSoniqDivider,
                focusedLabelColor = GrandSoniqAccent,
                unfocusedLabelColor = GrandSoniqTextMuted,
                cursorColor = GrandSoniqAccent,
                focusedContainerColor = GrandSoniqBackground,
                unfocusedContainerColor = GrandSoniqBackground
            ),
            modifier = Modifier.fillMaxWidth()
        )

        val trimmedQuery = query.trim()
        val canCreateCustom = onCreateArtistFromQuery != null &&
            trimmedQuery.isNotEmpty() &&
            ArtistSearchMatcher.findExactMatch(trimmedQuery, artists) == null
        val shouldShowSuggestions = query.isNotBlank() &&
            (clearQueryOnPick || isEditingQuery || selectedArtist == null || !trimmedQuery.equals(selectedArtist.name.trim(), ignoreCase = true))
        if (shouldShowSuggestions) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqBackground)
                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(12.dp))
            ) {
                if (suggestions.isEmpty() && !canCreateCustom) {
                    Text(
                        text = stringResource(R.string.gov_artist_no_match),
                        color = GrandSoniqTextMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    suggestions.forEachIndexed { idx, art ->
                        if (idx > 0) HorizontalDivider(color = GrandSoniqDivider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectArtist(art)
                                    query = if (clearQueryOnPick) "" else art.name
                                    isEditingQuery = false
                                    onPendingQueryChange?.invoke("")
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                                name = art.name,
                                avatarUrl = art.avatarUrl,
                                size = 32.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = art.name,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (art.bio.isNotBlank()) {
                                    Text(
                                        text = art.bio,
                                        color = GrandSoniqTextMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (art.id == selectedArtistId) GrandSoniqIcons.CheckCircle else GrandSoniqIcons.AddCircle,
                                contentDescription = null,
                                tint = GrandSoniqAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (canCreateCustom) {
                        if (suggestions.isNotEmpty()) HorizontalDivider(color = GrandSoniqDivider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onCreateArtistFromQuery.invoke(trimmedQuery)
                                    query = if (clearQueryOnPick) "" else trimmedQuery
                                    isEditingQuery = false
                                    onPendingQueryChange?.invoke("")
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = GrandSoniqIcons.AddCircle,
                                contentDescription = null,
                                tint = GrandSoniqAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.gov_pub_create_artist_option, trimmedQuery),
                                color = GrandSoniqAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Stable
internal class GovernanceAudioPreviewState {
    var activeAudioKey by mutableStateOf<String?>(null)
    var isAudioPreparing by mutableStateOf(false)
    var isAudioPlaying by mutableStateOf(false)
    var audioPosMs by mutableLongStateOf(0L)
    var audioTotalMs by mutableLongStateOf(0L)
    var audioPreviewFailedKey by mutableStateOf<String?>(null)
    private var mediaPlayer: MediaPlayer? = null

    fun stop() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        activeAudioKey = null
        isAudioPreparing = false
        isAudioPlaying = false
        audioPosMs = 0L
        audioTotalMs = 0L
    }

    fun syncProgress() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) {
                    audioPosMs = mp.currentPosition.toLong().coerceAtLeast(0L)
                    if (mp.duration > 0) audioTotalMs = mp.duration.toLong()
                }
            }
        }
    }

    fun seekTo(targetMs: Long) {
        val mp = mediaPlayer ?: return
        if (isAudioPreparing) return
        val maxMs = audioTotalMs.takeIf { it > 0L } ?: targetMs
        val clamped = targetMs.coerceIn(0L, maxMs)
        runCatching {
            mp.seekTo(clamped.toInt())
            audioPosMs = clamped
        }
    }

    fun toggle(key: String, url: String) {
        val cleanUrl = url.trim()
        if (activeAudioKey == key) {
            val mp = mediaPlayer
            if (mp != null && !isAudioPreparing) {
                runCatching {
                    if (mp.isPlaying) {
                        mp.pause()
                        isAudioPlaying = false
                    } else {
                        mp.start()
                        isAudioPlaying = true
                    }
                }
            } else {
                stop()
            }
        } else if (cleanUrl.isNotBlank()) {
            stop()
            activeAudioKey = key
            isAudioPreparing = true
            audioPreviewFailedKey = null
            runCatching {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setDataSource(cleanUrl)
                    setOnPreparedListener { prepared ->
                        isAudioPreparing = false
                        audioTotalMs = prepared.duration.toLong().coerceAtLeast(0L)
                        prepared.start()
                        isAudioPlaying = true
                    }
                    setOnCompletionListener { completed ->
                        isAudioPlaying = false
                        audioPosMs = 0L
                        runCatching { completed.seekTo(0) }
                    }
                    setOnErrorListener { _, _, _ ->
                        isAudioPreparing = false
                        isAudioPlaying = false
                        audioPreviewFailedKey = key
                        true
                    }
                    prepareAsync()
                }
                mediaPlayer = mp
            }.onFailure {
                isAudioPreparing = false
                isAudioPlaying = false
                audioPreviewFailedKey = key
            }
        }
    }
}

@Composable
internal fun rememberGovernanceAudioPreviewState(isVisible: Boolean = true): GovernanceAudioPreviewState {
    val state = remember { GovernanceAudioPreviewState() }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(isVisible, lifecycleOwner) {
        if (!isVisible) state.stop()
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                state.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            state.stop()
        }
    }
    LaunchedEffect(state.activeAudioKey, state.isAudioPlaying) {
        while (state.activeAudioKey != null && state.isAudioPlaying) {
            state.syncProgress()
            delay(300L)
        }
    }
    return state
}

@Composable
internal fun SubmissionAudioPreviewBar(
    audioUrl: String,
    durationMs: Long,
    positionMs: Long,
    isActive: Boolean,
    isPlaying: Boolean,
    isPreparing: Boolean,
    hasError: Boolean,
    onTogglePlay: () -> Unit,
    onSeekTo: ((Long) -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GrandSoniqPanel)
            .border(
                1.dp,
                if (isActive) GrandSoniqAccent.copy(alpha = 0.45f) else GrandSoniqDivider,
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            onClick = onTogglePlay,
            enabled = audioUrl.isNotBlank() && !isPreparing,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = if (isPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                contentDescription = stringResource(if (isPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio),
                tint = if (audioUrl.isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (audioUrl.isBlank()) {
                Text(
                    text = stringResource(R.string.gov_editor_audio_missing),
                    fontSize = 11.sp,
                    color = GrandSoniqError
                )
            } else {
                val safeTotal = durationMs.coerceAtLeast(1L)
                var isDragging by remember(audioUrl, isActive) { mutableStateOf(false) }
                var dragFraction by remember(audioUrl, isActive) { mutableFloatStateOf(0f) }
                val playbackFraction = if (isActive) (positionMs.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f) else 0f
                val sliderFraction = if (isDragging) dragFraction else playbackFraction
                val displayedPosMs = if (isDragging) (dragFraction * safeTotal).toLong() else positionMs

                if (onSeekTo != null) {
                    Slider(
                        value = sliderFraction,
                        onValueChange = { frac ->
                            isDragging = true
                            dragFraction = frac.coerceIn(0f, 1f)
                        },
                        onValueChangeFinished = {
                            val targetMs = (dragFraction * safeTotal).toLong().coerceIn(0L, safeTotal)
                            if (isActive && !isPreparing) {
                                onSeekTo(targetMs)
                            }
                            isDragging = false
                        },
                        enabled = isActive && !isPreparing && durationMs > 0L,
                        colors = SliderDefaults.colors(
                            thumbColor = GrandSoniqAccent,
                            activeTrackColor = GrandSoniqAccent,
                            inactiveTrackColor = GrandSoniqDivider,
                            disabledThumbColor = GrandSoniqTextMuted.copy(alpha = 0.45f),
                            disabledActiveTrackColor = GrandSoniqTextMuted.copy(alpha = 0.45f),
                            disabledInactiveTrackColor = GrandSoniqDivider
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { playbackFraction },
                        color = GrandSoniqAccent,
                        trackColor = GrandSoniqDivider,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            isPreparing -> stringResource(R.string.gov_uploading_media)
                            hasError -> stringResource(R.string.gov_editor_audio_missing)
                            isPlaying -> stringResource(R.string.gov_editor_pause_audio)
                            else -> stringResource(R.string.gov_editor_play_audio)
                        },
                        fontSize = 10.sp,
                        color = if (hasError) GrandSoniqError else GrandSoniqAccent,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${formatGovernanceDuration(displayedPosMs)} / ${formatGovernanceDuration(durationMs)}",
                        fontSize = 10.sp,
                        color = GrandSoniqTextMuted
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ParticipatingArtistsPicker(
    label: String,
    allArtists: List<Artist>,
    selectedArtistIds: List<String>,
    lockedPrimaryArtist: Artist? = null,
    allowReorderPrimary: Boolean = true,
    onSelectedArtistIdsChange: (List<String>) -> Unit,
    onCreateArtistFromQuery: ((String) -> Unit)? = null,
    selectedCredits: List<SongArtistCredit>? = null,
    onSelectedCreditsChange: ((List<SongArtistCredit>) -> Unit)? = null,
    onPendingQueryChange: ((String) -> Unit)? = null,
    resetQueryNonce: Int = 0
) {
    val activeCredits = remember(selectedCredits, selectedArtistIds, lockedPrimaryArtist?.id) {
        if (selectedCredits != null) {
            val map = linkedMapOf<String, SongArtistCredit>()
            if (lockedPrimaryArtist != null && lockedPrimaryArtist.id.isNotBlank()) {
                map[lockedPrimaryArtist.id] = SongArtistCredit(
                    artistId = lockedPrimaryArtist.id,
                    role = SongArtistRole.MAIN,
                    position = 1
                )
            }
            selectedCredits.forEach { credit ->
                val aid = credit.artistId.trim()
                if (aid.isNotBlank() && aid !in map) {
                    map[aid] = credit.copy(artistId = aid)
                }
            }
            map.values.toList()
        } else {
            val ids = buildList {
                lockedPrimaryArtist?.id?.takeIf { it.isNotBlank() }?.let(::add)
                selectedArtistIds.filter { it.isNotBlank() }.forEach(::add)
            }.distinct()
            ids.mapIndexed { idx, aid ->
                SongArtistCredit(
                    artistId = aid,
                    role = if (idx == 0) SongArtistRole.MAIN else SongArtistRole.FEATURED,
                    position = idx + 1
                )
            }
        }
    }
    val orderedRows = remember(activeCredits, allArtists, lockedPrimaryArtist) {
        activeCredits.mapNotNull { credit ->
            val artist = if (credit.artistId == lockedPrimaryArtist?.id) {
                lockedPrimaryArtist
            } else {
                allArtists.firstOrNull { it.id == credit.artistId }
            }
            artist?.let { credit to it }
        }
    }
    val excludeIds = remember(activeCredits) {
        activeCredits.map { it.artistId }.toSet()
    }

    val emitCredits: (List<SongArtistCredit>) -> Unit = { updated ->
        val normalized = updated.mapIndexed { idx, c -> c.copy(position = idx + 1) }
        onSelectedCreditsChange?.invoke(normalized)
        onSelectedArtistIdsChange(
            normalized.map { it.artistId }.filter { it != lockedPrimaryArtist?.id }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerLabelText(label)
        if (orderedRows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                orderedRows.forEach { (credit, art) ->
                    val isLockedPrimary = lockedPrimaryArtist != null && art.id == lockedPrimaryArtist.id
                    val isMain = credit.role == SongArtistRole.MAIN
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GrandSoniqBackground)
                            .border(
                                1.dp,
                                if (isMain) GrandSoniqAccent.copy(alpha = 0.45f) else GrandSoniqDivider,
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                                name = art.name,
                                avatarUrl = art.avatarUrl,
                                size = 30.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = art.name,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                StatusBadge(
                                    label = stringResource(credit.role.labelRes()),
                                    isPositive = isMain
                                )
                            }
                            if (onSelectedCreditsChange == null && allowReorderPrimary && !isMain) {
                                TextButton(
                                    onClick = {
                                        val reordered = listOf(art.id) + selectedArtistIds.filter { it != art.id }
                                        onSelectedArtistIdsChange(reordered)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.gov_artist_make_primary),
                                        color = GrandSoniqAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (!isLockedPrimary) {
                                IconButton(
                                    onClick = {
                                        if (onSelectedCreditsChange != null) {
                                            emitCredits(activeCredits.filterNot { it.artistId == art.id })
                                        } else {
                                            onSelectedArtistIdsChange(selectedArtistIds.filter { it != art.id })
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(GrandSoniqIcons.Close, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                        if (onSelectedCreditsChange != null && !isLockedPrimary) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SongArtistRole.entries.forEach { candidateRole ->
                                    GovernanceChip(
                                        label = stringResource(candidateRole.labelRes()),
                                        selected = credit.role == candidateRole,
                                        onClick = {
                                            emitCredits(
                                                activeCredits.map { existing ->
                                                    if (existing.artistId == art.id) existing.copy(role = candidateRole) else existing
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        ArtistAutocompleteField(
            artists = allArtists,
            label = stringResource(R.string.gov_artist_search_hint),
            excludeIds = excludeIds,
            clearQueryOnPick = true,
            onSelectArtist = { picked ->
                if (onSelectedCreditsChange != null) {
                    val defaultRole = if (activeCredits.none { it.role == SongArtistRole.MAIN }) {
                        SongArtistRole.MAIN
                    } else {
                        SongArtistRole.FEATURED
                    }
                    emitCredits(
                        activeCredits + SongArtistCredit(
                            artistId = picked.id,
                            role = defaultRole,
                            position = activeCredits.size + 1
                        )
                    )
                } else {
                    onSelectedArtistIdsChange((selectedArtistIds + picked.id).distinct())
                }
            },
            onCreateArtistFromQuery = onCreateArtistFromQuery,
            onPendingQueryChange = onPendingQueryChange,
            resetQueryNonce = resetQueryNonce
        )
    }
}

@Composable
internal fun UploadedImageDemoCard(
    imageUrl: String,
    label: String,
    isCircle: Boolean = false,
    isWide: Boolean = false,
    onClear: (() -> Unit)? = null
) {
    if (imageUrl.isBlank()) return
    var showFullPreview by remember(imageUrl) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GrandSoniqBackground)
            .border(1.dp, GrandSoniqAccent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .clickable { showFullPreview = true }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when {
            isCircle -> GrandSoniqArtwork(
                url = imageUrl,
                modifier = Modifier
                    .size(60.dp)
                    .border(1.5.dp, GrandSoniqAccent, CircleShape),
                shape = CircleShape,
                fallbackIcon = GrandSoniqIcons.Person
            )
            isWide -> GrandSoniqArtwork(
                url = imageUrl,
                modifier = Modifier
                    .width(104.dp)
                    .height(60.dp),
                shape = RoundedCornerShape(8.dp),
                fallbackIcon = GrandSoniqIcons.Album
            )
            else -> GrandSoniqArtwork(
                url = imageUrl,
                modifier = Modifier.size(60.dp),
                shape = RoundedCornerShape(8.dp),
                fallbackIcon = GrandSoniqIcons.Album
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = GrandSoniqIcons.CheckCircle,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(R.string.gov_media_upload_image_success),
                    color = GrandSoniqAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    color = GrandSoniqTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(R.string.gov_media_preview_tap_hint),
                color = GrandSoniqTextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onClear != null) {
            IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = GrandSoniqIcons.Close,
                    contentDescription = stringResource(R.string.gov_media_clear_image_btn),
                    tint = GrandSoniqTextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
    if (showFullPreview) {
        ImageDemoPreviewDialog(
            imageUrl = imageUrl,
            title = label.ifBlank { stringResource(R.string.gov_media_image_preview_title) },
            onDismiss = { showFullPreview = false }
        )
    }
}

@Composable
internal fun ImageDemoPreviewDialog(
    imageUrl: String,
    title: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = GrandSoniqPanel,
            border = BorderStroke(1.dp, GrandSoniqDivider)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = GrandSoniqIcons.CheckCircle,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = title.ifBlank { stringResource(R.string.gov_media_image_preview_title) },
                            color = GrandSoniqTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.gov_media_upload_image_success),
                            color = GrandSoniqAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = GrandSoniqIcons.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 420.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GrandSoniqBackground),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.common_close),
                        color = GrandSoniqTextPrimary,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@android.annotation.SuppressLint("InflateParams")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun InlineCanvasDemoVideoPlayer(
    videoUrl: String,
    isActive: Boolean,
    onExpand: () -> Unit
) {
    val context = LocalContext.current
    var player by remember(videoUrl) { mutableStateOf<ExoPlayer?>(null) }
    var hasFrame by remember(videoUrl) { mutableStateOf(false) }
    var hasError by remember(videoUrl) { mutableStateOf(false) }
    var videoSize by remember(videoUrl) { mutableStateOf(VideoSize.UNKNOWN) }

    DisposableEffect(context, videoUrl) {
        val exoPlayer = ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasFrame = true
                hasError = false
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
            }

            override fun onPlayerError(error: PlaybackException) {
                hasError = true
                hasFrame = false
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.setMediaItem(MediaItem.fromUri(videoUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = isActive
        player = exoPlayer
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            player = null
        }
    }

    LaunchedEffect(player, isActive) {
        player?.playWhenReady = isActive
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(10.dp))
            .clipToBounds()
            .background(GrandSoniqElevated)
            .clickable(onClick = onExpand),
        contentAlignment = Alignment.Center
    ) {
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
                view.player = player
                view.alpha = if (hasFrame) 1f else 0f
                val layoutKey = "${videoSize.width}x${videoSize.height}:$hasFrame"
                if (view.tag != layoutKey) {
                    view.tag = layoutKey
                    view.post {
                        view.videoSurfaceView?.requestLayout()
                        view.requestLayout()
                    }
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        )
        if (hasError) {
            Text(
                text = stringResource(R.string.cloudinary_err_video_unreadable),
                color = GrandSoniqError,
                fontSize = 11.sp,
                modifier = Modifier.padding(12.dp)
            )
        } else if (!hasFrame) {
            LinearProgressIndicator(
                color = GrandSoniqAccent,
                trackColor = GrandSoniqBackground,
                modifier = Modifier.fillMaxWidth(0.55f)
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = GrandSoniqIcons.Play,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = stringResource(R.string.gov_media_video_preview_tap_hint),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ShortVideoCanvasPicker(
    shortVideoUrl: String,
    durationMs: Long,
    displayName: String,
    isUploading: Boolean,
    onPickVideo: () -> Unit,
    onClearVideo: () -> Unit,
    errorMessage: String? = null
) {
    var showPreviewDialog by remember(shortVideoUrl) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PickerLabelText(stringResource(R.string.gov_canvas_picker_label))
        Text(
            text = stringResource(R.string.gov_canvas_picker_hint),
            fontSize = 11.sp,
            color = GrandSoniqTextMuted
        )
        if (isUploading) {
            LinearProgressIndicator(
                color = GrandSoniqAccent,
                trackColor = GrandSoniqElevated,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(R.string.gov_canvas_uploading),
                fontSize = 11.sp,
                color = GrandSoniqAccent
            )
        } else if (shortVideoUrl.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqBackground)
                    .border(1.dp, GrandSoniqAccent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = GrandSoniqIcons.CheckCircle,
                        contentDescription = null,
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = stringResource(R.string.gov_media_upload_video_success),
                            color = GrandSoniqAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val titlePart = displayName.ifBlank { stringResource(R.string.gov_canvas_ready_badge) }
                        val metaText = if (durationMs > 0L) {
                            "$titlePart · ${formatGovernanceDuration(durationMs)}"
                        } else {
                            titlePart
                        }
                        Text(
                            text = metaText,
                            color = GrandSoniqTextPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onClearVideo, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = GrandSoniqIcons.Close,
                            contentDescription = stringResource(R.string.gov_canvas_clear_btn),
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                InlineCanvasDemoVideoPlayer(
                    videoUrl = shortVideoUrl,
                    isActive = !showPreviewDialog,
                    onExpand = { showPreviewDialog = true }
                )
            }
            if (showPreviewDialog) {
                CanvasVideoPreviewDialog(
                    videoUrl = shortVideoUrl,
                    title = displayName.ifBlank { stringResource(R.string.gov_canvas_preview_title) },
                    onDismiss = { showPreviewDialog = false }
                )
            }
        }
        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                color = GrandSoniqError,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(GrandSoniqError.copy(alpha = 0.12f))
                    .border(1.dp, GrandSoniqError.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        OutlinedButton(
            onClick = onPickVideo,
            enabled = !isUploading,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(if (shortVideoUrl.isBlank()) R.string.gov_canvas_pick_btn else R.string.gov_canvas_replace_btn),
                fontSize = 12.sp,
                color = GrandSoniqAccent
            )
        }
    }
}

@Composable
internal fun SongParticipatingArtistsEditorCard(
    songs: List<Song>,
    artists: List<Artist>,
    preselectedSongId: String?,
    onSaveSongArtists: (songId: String, songTitle: String, artistIds: List<String>, artistCredits: List<SongArtistCredit>) -> Unit
) {
    var songQuery by remember { mutableStateOf("") }
    var selectedSongId by remember(preselectedSongId, songs) {
        mutableStateOf(preselectedSongId?.takeIf { sid -> songs.any { it.id == sid } }.orEmpty())
    }
    val selectedSong = remember(selectedSongId, songs) {
        selectedSongId.takeIf { it.isNotBlank() }?.let { id -> songs.firstOrNull { it.id == id } }
    }
    var editedCredits by remember(selectedSong?.id, selectedSong?.artistCredits, selectedSong?.artistIds) {
        mutableStateOf(selectedSong?.resolvedArtistCredits().orEmpty())
    }

    val filteredSongs = remember(songs, songQuery) {
        val rawQuery = songQuery.trim().lowercase()
        val normQuery = rawQuery.normalizeForMatching()
        if (rawQuery.isEmpty()) emptyList()
        else songs.filter {
            it.title.lowercase().contains(rawQuery) ||
                it.artistName.lowercase().contains(rawQuery) ||
                (normQuery.isNotEmpty() && (
                    it.title.normalizeForMatching().contains(normQuery) ||
                        it.artistName.normalizeForMatching().contains(normQuery)
                    ))
        }
    }
    var songsPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(songQuery) { songsPage = 0 }
    val songPageSize = 10
    val totalSongPages = ((filteredSongs.size + songPageSize - 1) / songPageSize).coerceAtLeast(1)
    val safeSongsPage = songsPage.coerceIn(0, totalSongPages - 1)
    val pagedFilteredSongs = remember(filteredSongs, safeSongsPage) {
        filteredSongs.drop(safeSongsPage * songPageSize).take(songPageSize)
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_song_artists_editor_header, songs.size)) {
        PickerLabelText(stringResource(R.string.gov_select_song_label))
        GovernanceField(
            value = songQuery,
            onValueChange = { songQuery = it },
            label = stringResource(R.string.gov_search_songs_hint),
            leadingIcon = GrandSoniqIcons.Search,
            trailingIcon = if (songQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { songQuery = "" }) {
                        Icon(
                            imageVector = GrandSoniqIcons.Close,
                            contentDescription = null,
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                null
            }
        )
        if (songQuery.isNotBlank()) {
            if (filteredSongs.isEmpty()) {
                GovernanceItemCard {
                    Text(
                        text = stringResource(R.string.gov_search_no_results),
                        fontSize = 12.sp,
                        color = GrandSoniqTextMuted
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pagedFilteredSongs.forEach { song ->
                        val isSelected = song.id == selectedSongId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) GrandSoniqAccent.copy(alpha = 0.12f)
                                    else GrandSoniqBackground
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) GrandSoniqAccent.copy(alpha = 0.55f) else GrandSoniqDivider,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    selectedSongId = song.id
                                    songQuery = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GrandSoniqArtwork(
                                url = song.coverUrl,
                                modifier = Modifier.size(38.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.MusicNote
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = song.title,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (song.artistName.isNotBlank()) {
                                    Text(
                                        text = song.artistName,
                                        color = GrandSoniqTextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = GrandSoniqIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = GrandSoniqAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    GovernancePaginationBar(
                        currentPage = safeSongsPage,
                        totalPages = totalSongPages,
                        totalItems = filteredSongs.size,
                        onPageChange = { songsPage = it }
                    )
                }
            }
        } else if (selectedSong == null) {
            Text(stringResource(R.string.gov_type_to_suggest), fontSize = 11.sp, color = GrandSoniqTextMuted)
        }
        if (selectedSong != null) {
            val previewArtistNames = remember(editedCredits, artists) {
                val performing = editedCredits.filter { it.role.isPerforming }.ifEmpty { editedCredits }
                performing.mapNotNull { c -> artists.firstOrNull { it.id == c.artistId }?.name }
                    .joinToString(", ")
                    .ifBlank { selectedSong.artistName }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                SongSubmissionPreviewCard(
                    title = selectedSong.title,
                    artistName = previewArtistNames,
                    genreName = selectedSong.genreID,
                    albumName = null,
                    coverUrl = selectedSong.coverUrl,
                    durationMs = selectedSong.duration,
                    audioDisplayName = "",
                    hasShortVideo = selectedSong.shortVideoUrl.isNotBlank()
                )
                IconButton(
                    onClick = {
                        selectedSongId = ""
                        songQuery = ""
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(28.dp)
                ) {
                    Icon(
                        imageVector = GrandSoniqIcons.Close,
                        contentDescription = stringResource(R.string.gov_banner_clear_target_btn),
                        tint = GrandSoniqTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            ParticipatingArtistsPicker(
                label = stringResource(R.string.gov_participating_artists_label),
                allArtists = artists,
                selectedArtistIds = editedCredits.map { it.artistId },
                allowReorderPrimary = true,
                onSelectedArtistIdsChange = {},
                selectedCredits = editedCredits,
                onSelectedCreditsChange = { editedCredits = it }
            )
            if (editedCredits.isEmpty()) {
                Text(stringResource(R.string.gov_song_artists_required), fontSize = 11.sp, color = GrandSoniqError)
            }
            PrimaryActionButton(
                text = stringResource(R.string.gov_song_artists_save_btn),
                enabled = editedCredits.isNotEmpty(),
                onClick = {
                    onSaveSongArtists(
                        selectedSong.id,
                        selectedSong.title,
                        editedCredits.map { it.artistId },
                        editedCredits
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongMultiPickerBlock(
    label: String,
    songs: List<Song>,
    selectedSongIds: List<String>,
    onSelectedSongIdsChange: (List<String>) -> Unit,
    allowReorder: Boolean = false,
    audioPreviewState: GovernanceAudioPreviewState? = null
) {
    var query by remember { mutableStateOf("") }
    val selectedSongs = remember(songs, selectedSongIds) {
        selectedSongIds.mapNotNull { id -> songs.firstOrNull { it.id == id } }
    }
    val suggestedSongs = remember(songs, query, selectedSongIds) {
        val normQuery = query.normalizeForMatching().trim()
        val rawQuery = query.trim().lowercase()
        if (normQuery.isEmpty()) emptyList()
        else songs.filter {
            it.id !in selectedSongIds && (
                it.title.lowercase().contains(rawQuery) ||
                    it.artistName.lowercase().contains(rawQuery) ||
                    it.title.normalizeForMatching().contains(normQuery) ||
                    it.artistName.normalizeForMatching().contains(normQuery)
                )
        }.take(15)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerLabelText(label)
        GovernanceField(
            value = query,
            onValueChange = { query = it },
            label = stringResource(R.string.gov_search_songs_hint),
            leadingIcon = GrandSoniqIcons.Search
        )
        if (selectedSongs.isNotEmpty()) {
            if (allowReorder) {
                Text(
                    text = stringResource(R.string.gov_album_track_order_hint),
                    fontSize = 11.sp,
                    color = GrandSoniqTextMuted
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    selectedSongs.forEachIndexed { idx, song ->
                        val songAudioUrl = song.audioUrls.bestFallbackUrl(song.audioUrl)
                        val previewKey = "picker_sel_${song.id}"
                        val isRowActive = audioPreviewState?.activeAudioKey == previewKey
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GrandSoniqBackground)
                                .border(1.dp, GrandSoniqAccent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = GrandSoniqAccent
                                )
                                GrandSoniqArtwork(
                                    url = song.coverUrl,
                                    modifier = Modifier.size(32.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    fallbackIcon = GrandSoniqIcons.MusicNote
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = song.title,
                                        color = GrandSoniqTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (song.artistName.isNotBlank()) {
                                        Text(
                                            text = song.artistName,
                                            color = GrandSoniqTextMuted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (audioPreviewState != null && songAudioUrl.isNotBlank()) {
                                    IconButton(
                                        onClick = { audioPreviewState.toggle(previewKey, songAudioUrl) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isRowActive && audioPreviewState.isAudioPlaying) {
                                                GrandSoniqIcons.Pause
                                            } else {
                                                GrandSoniqIcons.Play
                                            },
                                            contentDescription = stringResource(R.string.common_play),
                                            tint = GrandSoniqAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val next = selectedSongIds.toMutableList()
                                            val item = next.removeAt(idx)
                                            next.add(idx - 1, item)
                                            onSelectedSongIdsChange(next)
                                        }
                                    },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.ArrowDownward,
                                        contentDescription = stringResource(R.string.gov_move_up),
                                        tint = if (idx > 0) GrandSoniqAccent else GrandSoniqDivider,
                                        modifier = Modifier.size(16.dp).rotate(180f)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (idx < selectedSongIds.lastIndex) {
                                            val next = selectedSongIds.toMutableList()
                                            val item = next.removeAt(idx)
                                            next.add(idx + 1, item)
                                            onSelectedSongIdsChange(next)
                                        }
                                    },
                                    enabled = idx < selectedSongIds.lastIndex,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.ArrowDownward,
                                        contentDescription = stringResource(R.string.gov_move_down),
                                        tint = if (idx < selectedSongIds.lastIndex) GrandSoniqAccent else GrandSoniqDivider,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onSelectedSongIdsChange(selectedSongIds - song.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.Close,
                                        contentDescription = stringResource(R.string.gov_remove_from_list),
                                        tint = GrandSoniqTextMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            if (audioPreviewState != null && isRowActive) {
                                SubmissionAudioPreviewBar(
                                    audioUrl = songAudioUrl,
                                    durationMs = if (audioPreviewState.audioTotalMs > 0L) audioPreviewState.audioTotalMs else song.duration,
                                    positionMs = audioPreviewState.audioPosMs,
                                    isActive = true,
                                    isPlaying = audioPreviewState.isAudioPlaying,
                                    isPreparing = audioPreviewState.isAudioPreparing,
                                    hasError = audioPreviewState.audioPreviewFailedKey == previewKey,
                                    onTogglePlay = { audioPreviewState.toggle(previewKey, songAudioUrl) },
                                    onSeekTo = { audioPreviewState.seekTo(it) }
                                )
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    selectedSongs.forEach { song ->
                        val chipLabel = if (song.artistName.isNotBlank()) {
                            "✓ ${song.title} · ${song.artistName}"
                        } else {
                            "✓ ${song.title}"
                        }
                        GovernanceChip(
                            label = chipLabel,
                            selected = true,
                            onClick = {
                                onSelectedSongIdsChange(selectedSongIds - song.id)
                            }
                        )
                    }
                }
            }
        }
        if (query.isNotBlank()) {
            if (suggestedSongs.isEmpty()) {
                Text(stringResource(R.string.gov_banner_target_no_match), fontSize = 11.sp, color = GrandSoniqTextMuted)
            } else if (audioPreviewState != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestedSongs.forEach { song ->
                        val previewKey = "picker_sug_${song.id}"
                        val songAudioUrl = song.audioUrls.bestFallbackUrl(song.audioUrl)
                        val isRowActive = audioPreviewState.activeAudioKey == previewKey
                        val isRowPlaying = isRowActive && audioPreviewState.isAudioPlaying
                        Surface(
                            color = GrandSoniqBackground,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isRowActive) GrandSoniqAccent.copy(alpha = 0.55f) else GrandSoniqDivider
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    GrandSoniqArtwork(
                                        url = song.coverUrl,
                                        modifier = Modifier.size(30.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        fallbackIcon = GrandSoniqIcons.MusicNote
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = song.title,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = GrandSoniqTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (song.artistName.isNotBlank()) {
                                            Text(
                                                text = song.artistName,
                                                fontSize = 10.sp,
                                                color = GrandSoniqTextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { audioPreviewState.toggle(previewKey, songAudioUrl) },
                                        enabled = songAudioUrl.isNotBlank(),
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isRowPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                            contentDescription = stringResource(
                                                if (isRowPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio
                                            ),
                                            tint = if (songAudioUrl.isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            onSelectedSongIdsChange(selectedSongIds + song.id)
                                            query = ""
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "+",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = GrandSoniqAccent
                                        )
                                    }
                                }
                                if (isRowActive) {
                                    SubmissionAudioPreviewBar(
                                        audioUrl = songAudioUrl,
                                        durationMs = if (audioPreviewState.audioTotalMs > 0L) audioPreviewState.audioTotalMs else song.duration,
                                        positionMs = audioPreviewState.audioPosMs,
                                        isActive = true,
                                        isPlaying = audioPreviewState.isAudioPlaying,
                                        isPreparing = audioPreviewState.isAudioPreparing,
                                        hasError = audioPreviewState.audioPreviewFailedKey == previewKey,
                                        onTogglePlay = { audioPreviewState.toggle(previewKey, songAudioUrl) },
                                        onSeekTo = { audioPreviewState.seekTo(it) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    suggestedSongs.forEach { song ->
                        val chipLabel = if (song.artistName.isNotBlank()) {
                            "+ ${song.title} · ${song.artistName}"
                        } else {
                            "+ ${song.title}"
                        }
                        GovernanceChip(
                            label = chipLabel,
                            selected = false,
                            onClick = {
                                onSelectedSongIdsChange(selectedSongIds + song.id)
                                query = ""
                            }
                        )
                    }
                }
            }
        } else if (selectedSongs.isEmpty()) {
            Text(stringResource(R.string.gov_type_to_suggest), fontSize = 11.sp, color = GrandSoniqTextMuted)
        }
    }
}

@Composable
internal fun TierPoliciesEditorCard(
    tierConfig: TierQuotaConfig,
    onUpdateTierPolicies: (TierQuotaConfig) -> Unit
) {
    var previewSecInput by remember(tierConfig.freePreviewSeconds) {
        mutableStateOf(tierConfig.freePreviewSeconds.toString())
    }
    var freeAiInput by remember(tierConfig.freeDailyAiPlaylistLimit) {
        mutableStateOf(tierConfig.freeDailyAiPlaylistLimit.toString())
    }
    var premAiInput by remember(tierConfig.premiumDailyAiPlaylistLimit) {
        mutableStateOf(tierConfig.premiumDailyAiPlaylistLimit.toString())
    }
    var skipLimitInput by remember(tierConfig.freeDailySkipLimit) {
        mutableStateOf(tierConfig.freeDailySkipLimit.toString())
    }
    var freeMusicDna by remember(tierConfig.freeCanUseMusicDna) {
        mutableStateOf(tierConfig.freeCanUseMusicDna)
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_tiers_header)) {
        GovernanceField(
            value = previewSecInput,
            onValueChange = { previewSecInput = it.filter(Char::isDigit) },
            label = stringResource(R.string.gov_tiers_preview_sec)
        )
        GovernanceField(
            value = skipLimitInput,
            onValueChange = { skipLimitInput = it.filter(Char::isDigit) },
            label = stringResource(R.string.gov_tiers_skip_limit)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            GovernanceField(
                value = freeAiInput,
                onValueChange = { freeAiInput = it.filter(Char::isDigit) },
                label = stringResource(R.string.gov_tiers_free_ai),
                modifier = Modifier.weight(1f)
            )
            GovernanceField(
                value = premAiInput,
                onValueChange = { premAiInput = it.filter(Char::isDigit) },
                label = stringResource(R.string.gov_tiers_prem_ai),
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(
                    R.string.gov_tiers_free_dna_toggle),
                fontSize = 13.sp,
                color = GrandSoniqTextPrimary
            )
            Switch(
                checked = freeMusicDna,
                onCheckedChange = { freeMusicDna = it },
                colors = SwitchDefaults.colors(checkedThumbColor = GrandSoniqOnAccent, checkedTrackColor = GrandSoniqAccent)
            )
        }
        PrimaryActionButton(
            text = stringResource(R.string.gov_tiers_save_btn),
            onClick = {
                onUpdateTierPolicies(
                    tierConfig.copy(
                        freePreviewSeconds = previewSecInput.toIntOrNull() ?: tierConfig.freePreviewSeconds,
                        guestPreviewSeconds = previewSecInput.toIntOrNull() ?: tierConfig.guestPreviewSeconds,
                        freeDailySkipLimit = skipLimitInput.toIntOrNull() ?: tierConfig.freeDailySkipLimit,
                        freeDailyAiPlaylistLimit = freeAiInput.toIntOrNull() ?: tierConfig.freeDailyAiPlaylistLimit,
                        premiumDailyAiPlaylistLimit = premAiInput.toIntOrNull() ?: tierConfig.premiumDailyAiPlaylistLimit,
                        freeCanUseMusicDna = freeMusicDna
                    )
                )
            }
        )
    }
}

@Composable
internal fun AudioTierUploadSlots(
    normalUrl: String,
    normalName: String,
    highUrl: String,
    highName: String,
    losslessUrl: String,
    losslessName: String,
    isUploading: Boolean,
    uploadingTier: AudioQuality?,
    onPickTier: (AudioQuality) -> Unit,
    onClearTier: (AudioQuality) -> Unit,
    uploadingTiers: Set<AudioQuality> = if (isUploading) setOfNotNull(uploadingTier) else emptySet()
) {
    val tierEntries = listOf(
        Triple(AudioQuality.NORMAL, R.string.gov_tier_normal_short, normalUrl to normalName),
        Triple(AudioQuality.HIGH, R.string.gov_tier_high_short, highUrl to highName),
        Triple(AudioQuality.LOSSLESS, R.string.gov_tier_lossless_short, losslessUrl to losslessName)
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerLabelText(stringResource(R.string.gov_audio_tiers_label))
        tierEntries.forEach { (tier, labelRes, urlAndName) ->
            val (url, fileName) = urlAndName
            val isTierUploading = tier in uploadingTiers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqPanel)
                    .border(
                        width = 1.dp,
                        color = if (url.isNotBlank()) GrandSoniqAccent.copy(alpha = 0.6f) else GrandSoniqDivider,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(labelRes),
                        color = GrandSoniqTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    when {
                        isTierUploading -> {
                            LinearProgressIndicator(
                                color = GrandSoniqAccent,
                                trackColor = GrandSoniqElevated,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(R.string.gov_uploading_media),
                                color = GrandSoniqAccent,
                                fontSize = 11.sp
                            )
                        }
                        url.isNotBlank() -> {
                            Text(
                                text = fileName.ifBlank { "audio" },
                                color = GrandSoniqAccent,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        else -> {
                            Text(
                                text = stringResource(R.string.gov_tier_optional_hint),
                                color = GrandSoniqTextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                if (url.isNotBlank() && !isTierUploading) {
                    IconButton(
                        onClick = { onClearTier(tier) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = GrandSoniqIcons.Close,
                            contentDescription = null,
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onPickTier(tier) },
                    enabled = !isTierUploading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (url.isNotBlank()) R.string.gov_tier_replace_btn else R.string.gov_tier_pick_btn
                        ),
                        fontSize = 11.sp,
                        color = GrandSoniqAccent
                    )
                }
            }
        }
    }
}

@Composable
internal fun LyricsInputWithFileUpload(
    lyrics: String,
    onLyricsChange: (String) -> Unit,
    loadedFileName: String,
    isReading: Boolean,
    onPickLyricsFile: () -> Unit
) {
    // Giữ TextFieldValue cục bộ + giới hạn chiều cao cuộn nội bộ để không bị đơ/mất con trỏ khi dán LRC dài rồi nhấn Enter.
    var fieldValue by remember { mutableStateOf(TextFieldValue(lyrics)) }
    LaunchedEffect(lyrics) {
        if (lyrics != fieldValue.text) {
            fieldValue = TextFieldValue(
                text = lyrics,
                selection = androidx.compose.ui.text.TextRange(lyrics.length)
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            onClick = onPickLyricsFile,
            enabled = !isReading,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.gov_pick_lyrics_btn),
                fontSize = 12.sp,
                color = GrandSoniqAccent
            )
        }
        if (loadedFileName.isNotBlank()) {
            Text(
                text = "${stringResource(R.string.gov_lyrics_loaded_msg)}: $loadedFileName",
                color = GrandSoniqAccent,
                fontSize = 11.sp
            )
        }
        OutlinedTextField(
            value = fieldValue,
            onValueChange = { next ->
                val textChanged = next.text != fieldValue.text
                fieldValue = next
                if (textChanged) {
                    onLyricsChange(next.text)
                }
            },
            label = {
                Text(
                    text = stringResource(R.string.gov_lyrics_label),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = false,
            minLines = 5,
            maxLines = 10,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Default
            ),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = GrandSoniqTextPrimary,
                unfocusedTextColor = GrandSoniqTextPrimary,
                focusedBorderColor = GrandSoniqAccent,
                unfocusedBorderColor = GrandSoniqDivider,
                focusedLabelColor = GrandSoniqAccent,
                unfocusedLabelColor = GrandSoniqTextMuted,
                cursorColor = GrandSoniqAccent,
                focusedContainerColor = GrandSoniqBackground,
                unfocusedContainerColor = GrandSoniqBackground
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 128.dp, max = 240.dp)
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Audio Tiers & Lyrics Pickers")
@Composable
private fun AudioAndLyricsPickersPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(
            modifier = Modifier
                .background(GrandSoniqBackground)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AudioTierUploadSlots(
                normalUrl = "https://cdn.example/song_128.mp3",
                normalName = "chung_ta_cua_tuong_lai_128k.mp3",
                highUrl = "https://cdn.example/song_320.mp3",
                highName = "chung_ta_cua_tuong_lai_320k.mp3",
                losslessUrl = "",
                losslessName = "",
                isUploading = false,
                uploadingTier = null,
                onPickTier = {},
                onClearTier = {}
            )
            LyricsInputWithFileUpload(
                lyrics = "[00:12.40] Liệu mai sau phai nhòa...\n[00:18.10] Giữ lại khoảnh khắc này.",
                onLyricsChange = {},
                loadedFileName = "tuong_lai.lrc",
                isReading = false,
                onPickLyricsFile = {}
            )
            SubmissionAudioPreviewBar(
                audioUrl = "https://cdn.example/song_320.mp3",
                durationMs = 215_000L,
                positionMs = 64_000L,
                isActive = true,
                isPlaying = true,
                isPreparing = false,
                hasError = false,
                onTogglePlay = {}
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Artists, Songs & Tier Pickers")
@Composable
private fun ArtistAndSongPickersPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(
            modifier = Modifier
                .background(GrandSoniqBackground)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ParticipatingArtistsPicker(
                label = "Nghệ sĩ tham gia",
                allArtists = previewCatalogSample.artists,
                selectedArtistIds = listOf("a1", "a2"),
                onSelectedArtistIdsChange = {}
            )
            SongMultiPickerBlock(
                label = "Chọn bài hát (1)",
                songs = previewCatalogSample.songs,
                selectedSongIds = listOf("s1"),
                onSelectedSongIdsChange = {}
            )
            TierPoliciesEditorCard(
                tierConfig = TierQuotaConfig(
                    freePreviewSeconds = 30,
                    freeDailySkipLimit = 6,
                    freeDailyAiPlaylistLimit = 2,
                    premiumDailyAiPlaylistLimit = 30,
                    freeCanUseMusicDna = false
                ),
                onUpdateTierPolicies = {}
            )
        }
    }
}

internal data class BannerTargetOption(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String = ""
)

@Composable
internal fun BannerTargetSearchPicker(
    label: String,
    searchPlaceholder: String,
    emptyMessage: String,
    options: List<BannerTargetOption>,
    selectedId: String,
    onSelect: (BannerTargetOption) -> Unit,
    onClearSelection: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val selectedOption = remember(selectedId, options) {
        selectedId.takeIf { it.isNotBlank() }?.let { id -> options.firstOrNull { it.id == id } }
    }
    val suggestions = remember(query, options, selectedId) {
        val normQuery = query.normalizeForMatching().trim()
        if (normQuery.isEmpty()) {
            emptyList()
        } else {
            options.filter { opt ->
                opt.id != selectedId && (
                    opt.title.normalizeForMatching().contains(normQuery) ||
                        opt.subtitle.normalizeForMatching().contains(normQuery)
                    )
            }.take(6)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerLabelText(label)

        if (selectedId.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GrandSoniqAccent.copy(alpha = 0.12f))
                    .border(1.dp, GrandSoniqAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = selectedOption?.imageUrl.orEmpty(),
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(8.dp),
                    fallbackIcon = GrandSoniqIcons.Album
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = selectedOption?.title ?: stringResource(R.string.gov_banner_target_missing_short),
                        color = if (selectedOption != null) GrandSoniqTextPrimary else GrandSoniqError,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!selectedOption?.subtitle.isNullOrBlank()) {
                        Text(
                            text = selectedOption?.subtitle.orEmpty(),
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = {
                        query = ""
                        onClearSelection()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gov_banner_clear_target_btn),
                        fontSize = 11.sp,
                        color = GrandSoniqTextMuted
                    )
                }
            }
        }

        GovernanceField(
            value = query,
            onValueChange = { query = it },
            label = searchPlaceholder
        )

        if (query.isNotBlank()) {
            if (suggestions.isEmpty()) {
                Text(
                    text = emptyMessage,
                    color = GrandSoniqTextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GrandSoniqElevated)
                        .border(1.dp, GrandSoniqDivider, RoundedCornerShape(12.dp))
                ) {
                    suggestions.forEachIndexed { idx, option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelect(option)
                                    query = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GrandSoniqArtwork(
                                url = option.imageUrl,
                                modifier = Modifier.size(34.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.Album
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = option.title,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (option.subtitle.isNotBlank()) {
                                    Text(
                                        text = option.subtitle,
                                        color = GrandSoniqTextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.gov_banner_pick_action),
                                color = GrandSoniqAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (idx < suggestions.lastIndex) {
                            HorizontalDivider(color = GrandSoniqDivider.copy(alpha = 0.55f))
                        }
                    }
                }
            }
        }
    }
}

@android.annotation.SuppressLint("InflateParams")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun CanvasVideoPreviewDialog(
    videoUrl: String,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var player by remember(videoUrl) { mutableStateOf<ExoPlayer?>(null) }
    var hasFrame by remember(videoUrl) { mutableStateOf(false) }
    var hasError by remember(videoUrl) { mutableStateOf(false) }
    var videoSize by remember(videoUrl) { mutableStateOf(VideoSize.UNKNOWN) }

    DisposableEffect(context, videoUrl) {
        val exoPlayer = ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasFrame = true
                hasError = false
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
            }

            override fun onPlayerError(error: PlaybackException) {
                hasError = true
                hasFrame = false
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.setMediaItem(MediaItem.fromUri(videoUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        player = exoPlayer
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            player = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = GrandSoniqPanel,
            border = BorderStroke(1.dp, GrandSoniqDivider)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title.ifBlank { stringResource(R.string.gov_canvas_preview_title) },
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = GrandSoniqIcons.Close,
                            contentDescription = stringResource(R.string.common_close),
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(14.dp))
                        .clipToBounds()
                        .background(GrandSoniqBackground),
                    contentAlignment = Alignment.Center
                ) {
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
                            view.player = player
                            view.alpha = if (hasFrame) 1f else 0f
                            val layoutKey = "${videoSize.width}x${videoSize.height}:$hasFrame"
                            if (view.tag != layoutKey) {
                                view.tag = layoutKey
                                view.post {
                                    view.videoSurfaceView?.requestLayout()
                                    view.requestLayout()
                                }
                            }
                        },
                        onRelease = { it.player = null },
                        modifier = Modifier.fillMaxSize().clipToBounds()
                    )
                    if (hasError) {
                        Text(
                            text = stringResource(R.string.cloudinary_err_video_unreadable),
                            color = GrandSoniqError,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else if (!hasFrame) {
                        LinearProgressIndicator(
                            color = GrandSoniqAccent,
                            trackColor = GrandSoniqElevated,
                            modifier = Modifier.fillMaxWidth(0.55f)
                        )
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.common_close),
                        color = GrandSoniqTextPrimary,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

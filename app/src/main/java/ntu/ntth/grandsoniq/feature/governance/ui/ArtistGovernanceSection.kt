package ntu.ntth.grandsoniq.feature.governance.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.ArtistAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.AudioTierUploadInput
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.AvatarScope
import ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders
import ntu.ntth.grandsoniq.core.network.UploadedAudioMedia
import ntu.ntth.grandsoniq.core.network.UploadedVideoMedia
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.auth.ui.resolvePermissionDeniedMessage
import ntu.ntth.grandsoniq.feature.governance.data.ArtistChartEntry
import ntu.ntth.grandsoniq.feature.governance.data.ArtistSearchMatcher
import ntu.ntth.grandsoniq.feature.governance.data.GovernanceCatalogOptions
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private data class AudioTierFormState(
    val normalUrl: String = "",
    val normalName: String = "",
    val highUrl: String = "",
    val highName: String = "",
    val losslessUrl: String = "",
    val losslessName: String = "",
    val durationMs: Long = 0L
) {
    fun toInput() = AudioTierUploadInput(
        normalUrl = normalUrl,
        highUrl = highUrl,
        losslessUrl = losslessUrl
    )

    fun withMedia(tier: AudioQuality, media: UploadedAudioMedia): AudioTierFormState {
        val updatedDuration = if (media.durationMs > 0L) media.durationMs else durationMs
        return when (tier) {
            AudioQuality.NORMAL -> copy(normalUrl = media.url, normalName = media.displayName, durationMs = updatedDuration)
            AudioQuality.HIGH -> copy(highUrl = media.url, highName = media.displayName, durationMs = updatedDuration)
            AudioQuality.LOSSLESS -> copy(losslessUrl = media.url, losslessName = media.displayName, durationMs = updatedDuration)
        }
    }

    fun clearTier(tier: AudioQuality): AudioTierFormState = when (tier) {
        AudioQuality.NORMAL -> copy(normalUrl = "", normalName = "")
        AudioQuality.HIGH -> copy(highUrl = "", highName = "")
        AudioQuality.LOSSLESS -> copy(losslessUrl = "", losslessName = "")
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtistGovernanceSection(
    user: User?,
    summaries: List<ArtistAnalyticsSummary>,
    submissions: List<CatalogSubmission>,
    catalogOptions: GovernanceCatalogOptions,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
    onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia> = { Result.failure(UnsupportedOperationException()) },
    onReadLyrics: suspend (Uri) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
    onUpdateProfile: (artistId: String, name: String, bio: String, avatarUrl: String, coverUrl: String) -> Unit,
    onSubmitSong: (artistId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, albumId: String, durationMs: Long, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Unit,
    onUpdateSong: (songId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long?, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Unit,
    onSubmitAlbum: (artistId: String, title: String, coverUrl: String, songIds: List<String>) -> Unit,
    onUpdateAlbum: (albumId: String, title: String, coverUrl: String, songIds: List<String>) -> Unit = { _, _, _, _ -> },
    onSubmitAlbumSong: suspend (artistId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<String> = { _, _, _, _, _, _, _, _, _, _ -> Result.failure(UnsupportedOperationException()) },
    onDeleteSong: (songId: String, title: String) -> Unit = { _, _ -> },
    onEnsureCollaboratorArtist: suspend (name: String) -> Result<Artist> = { Result.failure(UnsupportedOperationException()) },
    chartEntriesByArtist: Map<String, List<ArtistChartEntry>> = emptyMap(),
    onPlaySong: (Song, List<Song>) -> Unit = { _, _ -> },
    initialSongMode: Boolean = true
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val baseCheck = PermissionChecker.check(user, AppPermission.VIEW_OWN_ARTIST_ANALYTICS)
    if (baseCheck is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, baseCheck))
        return
    }
    if (summaries.isEmpty()) {
        RoleGateNotice(stringResource(R.string.gov_no_linked_artist))
        return
    }

    var selectedArtistId by remember(summaries) { mutableStateOf(summaries.first().artistId) }
    val selectedArtist = summaries.firstOrNull { it.artistId == selectedArtistId } ?: summaries.first()

    var artistNameInput by remember(selectedArtist.artistId, selectedArtist.artistName) {
        mutableStateOf(selectedArtist.artistName)
    }
    var bioInput by remember(selectedArtist.artistId, selectedArtist.bio) {
        mutableStateOf(selectedArtist.bio)
    }
    var avatarUrlInput by remember(selectedArtist.artistId, selectedArtist.avatarUrl) {
        mutableStateOf(selectedArtist.avatarUrl)
    }
    var coverUrlInput by remember(selectedArtist.artistId, selectedArtist.coverUrl) {
        mutableStateOf(selectedArtist.coverUrl)
    }

    var songMode by rememberSaveable(selectedArtist.artistId) { mutableStateOf(initialSongMode) }
    var songTitle by remember { mutableStateOf("") }
    var songTitleError by remember { mutableStateOf<String?>(null) }
    var songLyrics by remember { mutableStateOf("") }
    var editingSongId by rememberSaveable(selectedArtist.artistId) { mutableStateOf<String?>(null) }
    var editingAlbumId by rememberSaveable(selectedArtist.artistId) { mutableStateOf<String?>(null) }
    var albumTitle by remember { mutableStateOf("") }
    var albumTitleError by remember { mutableStateOf<String?>(null) }
    val genreOptions = remember(catalogOptions.genres) {
        catalogOptions.genres.ifEmpty { DEFAULT_GENRES }
    }
    var selectedGenreId by remember(genreOptions) { mutableStateOf(genreOptions.first().first) }
    var selectedAlbumId by remember(selectedArtist.artistId) { mutableStateOf("") }
    var albumSongIds by remember(selectedArtist.artistId) { mutableStateOf<List<String>>(emptyList()) }
    var songArtistCredits by remember(selectedArtist.artistId) {
        mutableStateOf(
            listOf(SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1))
        )
    }
    var createdArtists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    val artistOptions = remember(catalogOptions.artists, createdArtists) {
        (catalogOptions.artists + createdArtists).distinctBy { it.id }
    }
    var pendingSongArtistQuery by remember { mutableStateOf("") }
    var songArtistResetNonce by remember { mutableIntStateOf(0) }
    var isResolvingArtists by remember { mutableStateOf(false) }
    val resolveOrCreateTypedArtist: suspend (String) -> Result<Artist> = { rawName ->
        val clean = rawName.trim()
        val exact = ArtistSearchMatcher.findExactMatch(clean, artistOptions)
        if (exact != null) {
            Result.success(exact)
        } else {
            onEnsureCollaboratorArtist(clean).onSuccess { created ->
                createdArtists = (createdArtists + created).distinctBy { it.id }
            }
        }
    }
    var shortVideoUrl by remember { mutableStateOf("") }
    var shortVideoName by remember { mutableStateOf("") }
    var shortVideoDurationMs by remember { mutableLongStateOf(0L) }
    var shortVideoError by remember { mutableStateOf<String?>(null) }
    var isUploadingVideo by remember { mutableStateOf(false) }
    var songAudioState by remember { mutableStateOf(AudioTierFormState()) }
    var activeAudioPickTierName by rememberSaveable { mutableStateOf(AudioQuality.HIGH.name) }
    val activeAudioPickTier = remember(activeAudioPickTierName) {
        AudioQuality.entries.firstOrNull { it.name == activeAudioPickTierName } ?: AudioQuality.HIGH
    }
    var itemCoverUrl by remember { mutableStateOf("") }
    var isUploadingMedia by remember { mutableStateOf(false) }
    var uploadingTiers by remember { mutableStateOf<Set<AudioQuality>>(emptySet()) }
    val isAnyAudioUploading = uploadingTiers.isNotEmpty()
    var isReadingLyrics by remember { mutableStateOf(false) }
    var lyricsLoadedFileName by remember { mutableStateOf("") }
    var pendingDeleteSong by remember { mutableStateOf<Pair<String, String>?>(null) }
    var draftHydratedForArtist by remember(selectedArtist.artistId) { mutableStateOf(false) }
    var showRestoredDraftBanner by remember(selectedArtist.artistId) { mutableStateOf(false) }

    LaunchedEffect(selectedArtist.artistId) {
        val saved = readArtistStudioDraft(context, selectedArtist.artistId)
        if (saved != null && saved.hasContent()) {
            songMode = saved.songMode
            songTitle = saved.songTitle
            songLyrics = saved.songLyrics
            lyricsLoadedFileName = saved.lyricsLoadedFileName
            editingSongId = saved.editingSongId.ifBlank { null }
            editingAlbumId = saved.editingAlbumId.ifBlank { null }
            albumTitle = saved.albumTitle
            if (saved.selectedGenreId.isNotBlank() && genreOptions.any { it.first == saved.selectedGenreId }) {
                selectedGenreId = saved.selectedGenreId
            }
            selectedAlbumId = saved.selectedAlbumId
            albumSongIds = saved.albumSongIds
            itemCoverUrl = saved.itemCoverUrl
            shortVideoUrl = saved.shortVideoUrl
            shortVideoName = saved.shortVideoName
            shortVideoDurationMs = saved.shortVideoDurationMs
            songAudioState = saved.audioState
            if (saved.artistCredits.isNotEmpty()) {
                songArtistCredits = saved.artistCredits
            }
            showRestoredDraftBanner = true
        }
        draftHydratedForArtist = true
    }

    LaunchedEffect(
        draftHydratedForArtist,
        selectedArtist.artistId,
        songMode,
        songTitle,
        songLyrics,
        lyricsLoadedFileName,
        editingSongId,
        editingAlbumId,
        albumTitle,
        selectedGenreId,
        selectedAlbumId,
        albumSongIds,
        itemCoverUrl,
        shortVideoUrl,
        shortVideoName,
        shortVideoDurationMs,
        songAudioState,
        songArtistCredits
    ) {
        if (!draftHydratedForArtist) return@LaunchedEffect
        delay(250L)
        val draft = ArtistStudioDraft(
            songMode = songMode,
            songTitle = songTitle,
            songLyrics = songLyrics,
            lyricsLoadedFileName = lyricsLoadedFileName,
            editingSongId = editingSongId.orEmpty(),
            editingAlbumId = editingAlbumId.orEmpty(),
            albumTitle = albumTitle,
            selectedGenreId = selectedGenreId,
            selectedAlbumId = selectedAlbumId,
            albumSongIds = albumSongIds,
            itemCoverUrl = itemCoverUrl,
            shortVideoUrl = shortVideoUrl,
            shortVideoName = shortVideoName,
            shortVideoDurationMs = shortVideoDurationMs,
            audioState = songAudioState,
            artistCredits = songArtistCredits
        )
        if (draft.hasContent()) {
            saveArtistStudioDraft(context, selectedArtist.artistId, draft)
        } else {
            showRestoredDraftBanner = false
            clearArtistStudioDraft(context, selectedArtist.artistId)
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploadingMedia = true
                try {
                    onUploadAvatar(uri, AvatarScope.ARTIST, selectedArtist.artistId).onSuccess { avatarUrlInput = it }
                } finally {
                    isUploadingMedia = false
                }
            }
        }
    }
    val profileCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploadingMedia = true
                try {
                    onUploadImage(uri, CloudinaryMediaFolders.ARTIST_COVERS).onSuccess { coverUrlInput = it }
                } finally {
                    isUploadingMedia = false
                }
            }
        }
    }
    val itemCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploadingMedia = true
                try {
                    onUploadImage(uri, CloudinaryMediaFolders.CATALOG_COVERS).onSuccess { itemCoverUrl = it }
                } finally {
                    isUploadingMedia = false
                }
            }
        }
    }
    val shortVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploadingVideo = true
                shortVideoError = null
                try {
                    onUploadShortVideo(uri)
                        .onSuccess { media ->
                            shortVideoUrl = media.url
                            shortVideoName = media.displayName
                            shortVideoDurationMs = media.durationMs
                            shortVideoError = null
                        }
                        .onFailure { err ->
                            shortVideoError = err.localizedMessage
                                ?: resources.getString(R.string.gov_canvas_upload_failed)
                        }
                } finally {
                    isUploadingVideo = false
                }
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val targetTier = AudioQuality.entries.firstOrNull { it.name == activeAudioPickTierName } ?: AudioQuality.HIGH
            scope.launch {
                uploadingTiers = uploadingTiers + targetTier
                try {
                    onUploadAudio(uri).onSuccess { media ->
                        songAudioState = songAudioState.withMedia(targetTier, media)
                    }
                } finally {
                    uploadingTiers = uploadingTiers - targetTier
                }
            }
        }
    }
    val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                isReadingLyrics = true
                try {
                    onReadLyrics(uri).onSuccess { loaded ->
                        songLyrics = loaded
                        lyricsLoadedFileName = queryPickedDisplayName(context, uri)
                    }
                } finally {
                    isReadingLyrics = false
                }
            }
        }
    }

    val artistAlbums = remember(catalogOptions.albums, selectedArtist.artistId) {
        catalogOptions.albums.filter { it.artistId == selectedArtist.artistId || it.artistId.isBlank() }
    }
    val selectedGenreName = genreOptions.firstOrNull { it.first == selectedGenreId }?.second ?: selectedGenreId
    val selectedAlbumName = artistAlbums.firstOrNull { it.id == selectedAlbumId }?.title

    val resetSongForm = {
        songTitle = ""
        songLyrics = ""
        lyricsLoadedFileName = ""
        songAudioState = AudioTierFormState()
        itemCoverUrl = ""
        shortVideoUrl = ""
        shortVideoName = ""
        shortVideoDurationMs = 0L
        shortVideoError = null
        songArtistCredits = listOf(
            SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1)
        )
        pendingSongArtistQuery = ""
        songArtistResetNonce++
        showRestoredDraftBanner = false
        clearArtistStudioDraft(context, selectedArtist.artistId)
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (summaries.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(summaries) { sum ->
                    GovernanceChip(
                        label = sum.artistName,
                        selected = sum.artistId == selectedArtist.artistId,
                        onClick = { selectedArtistId = sum.artistId }
                    )
                }
            }
        }

        // 1. Thẻ tổng quan Nghệ sĩ + KPI lượt nghe
        val resolvedArtistName = artistNameInput.ifBlank { selectedArtist.artistName }
        GovernanceSectionCard(title = resolvedArtistName) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                    name = resolvedArtistName,
                    avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        avatarUrlInput,
                        selectedArtist.avatarUrl
                    ),
                    size = 56.dp
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = resolvedArtistName,
                        color = GrandSoniqTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = bioInput.ifBlank { stringResource(R.string.gov_artist_bio) },
                        color = GrandSoniqTextMuted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GovernanceKpiTile(stringResource(R.string.gov_kpi_plays), selectedArtist.totalSongPlays.toString(), Modifier.weight(1f))
                GovernanceKpiTile(stringResource(R.string.gov_kpi_songs), selectedArtist.totalSongs.toString(), Modifier.weight(1f))
                GovernanceKpiTile(stringResource(R.string.gov_kpi_approved), selectedArtist.approvedSongs.toString(), Modifier.weight(1f))
                GovernanceKpiTile(stringResource(R.string.gov_kpi_pending), selectedArtist.pendingSongs.toString(), Modifier.weight(1f))
                GovernanceKpiTile(stringResource(R.string.gov_kpi_albums), selectedArtist.totalAlbums.toString(), Modifier.weight(1f))
            }
        }

        // 1b. Bảng xếp hạng bài hát của Nghệ sĩ
        val artistChartEntries = remember(chartEntriesByArtist, selectedArtist.artistId) {
            chartEntriesByArtist[selectedArtist.artistId].orEmpty()
        }
        val chartQueue = remember(artistChartEntries) {
            artistChartEntries.map { it.song }
        }
        val playCountFormatter = remember { NumberFormat.getIntegerInstance() }
        GovernanceSectionCard(title = stringResource(R.string.gov_pub_charts_title)) {
            if (artistChartEntries.isEmpty()) {
                Text(
                    text = stringResource(R.string.gov_pub_charts_empty),
                    fontSize = 12.sp,
                    color = GrandSoniqTextMuted
                )
            } else {
                artistChartEntries.forEach { entry ->
                    val song = entry.song
                    val deltaText: String
                    val deltaColor = when {
                        entry.previousRank == null -> GrandSoniqTextMuted
                        entry.rankDelta > 0 -> GrandSoniqAccent
                        entry.rankDelta < 0 -> GrandSoniqError
                        else -> GrandSoniqTextMuted
                    }
                    val deltaBg = deltaColor.copy(alpha = if (entry.previousRank != null && entry.rankDelta != 0) 0.16f else 0.10f)
                    deltaText = when {
                        entry.previousRank == null -> stringResource(R.string.gov_artist_chart_new)
                        entry.rankDelta > 0 -> stringResource(R.string.gov_artist_chart_up, entry.rankDelta)
                        entry.rankDelta < 0 -> stringResource(R.string.gov_artist_chart_down, -entry.rankDelta)
                        else -> stringResource(R.string.gov_artist_chart_same)
                    }
                    GovernanceItemCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlaySong(song, chartQueue) }
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "#${entry.rank}",
                                    color = if (entry.rank <= 3) GrandSoniqAccent else GrandSoniqTextMuted,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = deltaText,
                                    color = deltaColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .background(deltaBg, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                            GrandSoniqArtwork(
                                url = song.coverUrl,
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.MusicNote
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = song.title,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.gov_editor_plays_count, playCountFormatter.format(song.playCount)),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onPlaySong(song, chartQueue) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = GrandSoniqIcons.Play,
                                    contentDescription = stringResource(R.string.common_play),
                                    tint = GrandSoniqAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Hồ sơ Nghệ sĩ + Bản xem trước trực tiếp
        GovernanceSectionCard(title = stringResource(R.string.gov_artist_profile_section)) {
            ArtistProfilePreviewCard(
                name = resolvedArtistName,
                bio = bioInput,
                avatarUrl = avatarUrlInput.ifBlank { selectedArtist.avatarUrl },
                coverUrl = coverUrlInput.ifBlank { selectedArtist.coverUrl },
                isVerified = selectedArtist.isVerified
            )
            GovernanceField(
                value = artistNameInput,
                onValueChange = { artistNameInput = it },
                label = stringResource(R.string.gov_artist_name_label)
            )
            GovernanceField(
                value = bioInput,
                onValueChange = { bioInput = it },
                label = stringResource(R.string.gov_artist_bio),
                singleLine = false
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { runCatching { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    enabled = !isUploadingMedia,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.gov_pick_avatar_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                }
                OutlinedButton(
                    onClick = { runCatching { profileCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    enabled = !isUploadingMedia,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                }
            }
            UploadedImageDemoCard(
                imageUrl = avatarUrlInput,
                label = stringResource(R.string.gov_pick_avatar_btn),
                isCircle = true,
                onClear = { avatarUrlInput = "" }
            )
            UploadedImageDemoCard(
                imageUrl = coverUrlInput,
                label = stringResource(R.string.gov_pick_cover_btn),
                isWide = true,
                onClear = { coverUrlInput = "" }
            )
            if (isUploadingMedia) {
                Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
            }
            PrimaryActionButton(
                text = stringResource(R.string.gov_artist_profile_update_btn),
                enabled = !isUploadingMedia && artistNameInput.isNotBlank(),
                onClick = {
                    onUpdateProfile(
                        selectedArtist.artistId,
                        artistNameInput,
                        bioInput,
                        avatarUrlInput,
                        coverUrlInput
                    )
                }
            )
        }

        // 3. Đăng & chỉnh sửa bài hát / album
        GovernanceSectionCard(title = stringResource(R.string.gov_artist_submit_header)) {
            if (showRestoredDraftBanner) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrandSoniqAccent.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gov_draft_restored_hint),
                        color = GrandSoniqAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            editingSongId = null
                            editingAlbumId = null
                            songTitleError = null
                            albumTitleError = null
                            selectedAlbumId = ""
                            albumTitle = ""
                            albumSongIds = emptyList()
                            resetSongForm()
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.gov_draft_clear_btn),
                            color = GrandSoniqError,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GovernanceChip(
                    label = stringResource(R.string.gov_artist_song_tab),
                    selected = songMode,
                    onClick = {
                        songMode = true
                        editingAlbumId = null
                        albumTitleError = null
                    }
                )
                GovernanceChip(
                    label = stringResource(R.string.gov_artist_album_tab),
                    selected = !songMode,
                    onClick = {
                        songMode = false
                        editingSongId = null
                        songTitleError = null
                    }
                )
            }

            if (songMode) {
                val previewSongArtistLabel = remember(selectedArtist.artistName, songArtistCredits, artistOptions, pendingSongArtistQuery) {
                    val performing = songArtistCredits.filter { it.role.isPerforming }.ifEmpty { songArtistCredits }
                    val resolvedNames = performing.mapNotNull { c ->
                        if (c.artistId == selectedArtist.artistId) selectedArtist.artistName
                        else artistOptions.firstOrNull { it.id == c.artistId }?.name
                    }.toMutableList()
                    pendingSongArtistQuery.split(',', ';')
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .forEach { typed ->
                            if (resolvedNames.none { it.equals(typed, ignoreCase = true) }) {
                                resolvedNames += typed
                            }
                        }
                    resolvedNames.ifEmpty { listOf(selectedArtist.artistName) }.distinct().joinToString(", ")
                }
                val currentAudioTiers = songAudioState.toInput()
                val primaryAudioName = listOf(songAudioState.highName, songAudioState.normalName, songAudioState.losslessName)
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
                SongSubmissionPreviewCard(
                    title = songTitle,
                    artistName = previewSongArtistLabel,
                    genreName = selectedGenreName,
                    albumName = selectedAlbumName,
                    coverUrl = itemCoverUrl,
                    durationMs = songAudioState.durationMs,
                    audioDisplayName = primaryAudioName,
                    hasShortVideo = shortVideoUrl.isNotBlank()
                )
                GovernanceField(
                    value = songTitle,
                    onValueChange = { songTitle = it },
                    label = stringResource(R.string.gov_song_title_label)
                )
                ParticipatingArtistsPicker(
                    label = stringResource(R.string.gov_participating_artists_optional_label),
                    allArtists = artistOptions,
                    selectedArtistIds = songArtistCredits.map { it.artistId }.filter { it != selectedArtist.artistId },
                    lockedPrimaryArtist = Artist(
                        id = selectedArtist.artistId,
                        name = selectedArtist.artistName,
                        avatarUrl = selectedArtist.avatarUrl,
                        isVerified = selectedArtist.isVerified
                    ),
                    allowReorderPrimary = false,
                    onSelectedArtistIdsChange = {},
                    selectedCredits = songArtistCredits,
                    onSelectedCreditsChange = { songArtistCredits = it },
                    onPendingQueryChange = { pendingSongArtistQuery = it },
                    resetQueryNonce = songArtistResetNonce,
                    onCreateArtistFromQuery = { typedName ->
                        scope.launch {
                            resolveOrCreateTypedArtist(typedName).onSuccess { created ->
                                if (songArtistCredits.none { it.artistId == created.id }) {
                                    songArtistCredits = songArtistCredits + SongArtistCredit(
                                        artistId = created.id,
                                        role = SongArtistRole.FEATURED,
                                        position = songArtistCredits.size + 1
                                    )
                                }
                            }
                        }
                    }
                )
                Text(
                    text = stringResource(R.string.gov_auto_artist_note),
                    fontSize = 11.sp,
                    color = GrandSoniqTextMuted
                )
                PickerLabelText(stringResource(R.string.gov_genre_picker_label))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(genreOptions, key = { it.first }) { (gid, gname) ->
                        GovernanceChip(
                            label = gname,
                            selected = selectedGenreId == gid,
                            onClick = { selectedGenreId = gid }
                        )
                    }
                }
                if (editingSongId == null) {
                    PickerLabelText(stringResource(R.string.gov_album_picker_label))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            GovernanceChip(
                                label = stringResource(R.string.gov_album_single_option),
                                selected = selectedAlbumId.isBlank(),
                                onClick = { selectedAlbumId = "" }
                            )
                        }
                        items(artistAlbums, key = { it.id }) { album ->
                            GovernanceChip(
                                label = album.title,
                                selected = selectedAlbumId == album.id,
                                onClick = { selectedAlbumId = album.id }
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { runCatching { itemCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    enabled = !isUploadingMedia && !isUploadingVideo,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                }
                UploadedImageDemoCard(
                    imageUrl = itemCoverUrl,
                    label = stringResource(R.string.gov_pick_cover_btn),
                    onClear = { itemCoverUrl = "" }
                )
                ShortVideoCanvasPicker(
                    shortVideoUrl = shortVideoUrl,
                    durationMs = shortVideoDurationMs,
                    displayName = shortVideoName,
                    isUploading = isUploadingVideo,
                    errorMessage = shortVideoError,
                    onPickVideo = {
                        shortVideoError = null
                        runCatching {
                            shortVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }.onFailure { err ->
                            shortVideoError = err.localizedMessage ?: resources.getString(R.string.cloudinary_err_video_unreadable)
                        }
                    },
                    onClearVideo = {
                        shortVideoUrl = ""
                        shortVideoName = ""
                        shortVideoDurationMs = 0L
                        shortVideoError = null
                    }
                )
                AudioTierUploadSlots(
                    normalUrl = songAudioState.normalUrl,
                    normalName = songAudioState.normalName,
                    highUrl = songAudioState.highUrl,
                    highName = songAudioState.highName,
                    losslessUrl = songAudioState.losslessUrl,
                    losslessName = songAudioState.losslessName,
                    isUploading = isAnyAudioUploading,
                    uploadingTier = uploadingTiers.firstOrNull(),
                    uploadingTiers = uploadingTiers,
                    onPickTier = { tier ->
                        activeAudioPickTierName = tier.name
                        runCatching { audioPicker.launch(arrayOf("audio/*")) }
                    },
                    onClearTier = { tier -> songAudioState = songAudioState.clearTier(tier) }
                )
                LyricsInputWithFileUpload(
                    lyrics = songLyrics,
                    onLyricsChange = {
                        songLyrics = it
                        if (it.isBlank()) lyricsLoadedFileName = ""
                    },
                    loadedFileName = lyricsLoadedFileName,
                    isReading = isReadingLyrics,
                    onPickLyricsFile = { runCatching { lyricsPicker.launch(arrayOf("*/*")) } }
                )
                val canSubmitSong = !isUploadingMedia && !isAnyAudioUploading && !isUploadingVideo && !isResolvingArtists && (editingSongId != null || currentAudioTiers.hasAnyUrl)
                if (!songTitleError.isNullOrBlank()) {
                    Text(
                        text = songTitleError.orEmpty(),
                        color = GrandSoniqError,
                        fontSize = 12.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PrimaryActionButton(
                        text = stringResource(if (editingSongId != null) R.string.gov_artist_edit_song_btn else R.string.gov_submit_song_btn),
                        enabled = canSubmitSong,
                        onClick = {
                            if (songTitle.trim().isBlank()) {
                                songTitleError = resources.getString(R.string.gov_err_song_title_required)
                                return@PrimaryActionButton
                            }
                            songTitleError = null
                            val activeEditId = editingSongId
                            val titleToSubmit = songTitle
                            val genreToSubmit = selectedGenreId
                            val tiersToSubmit = currentAudioTiers
                            val coverToSubmit = itemCoverUrl
                            val lyricsToSubmit = songLyrics
                            val durationToSubmit = songAudioState.durationMs
                            val albumToSubmit = selectedAlbumId
                            val videoToSubmit = shortVideoUrl
                            val pendingRaw = pendingSongArtistQuery
                            val initialCredits = songArtistCredits
                            scope.launch {
                                isResolvingArtists = true
                                try {
                                    var resolvedCredits = initialCredits.ifEmpty {
                                        listOf(SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1))
                                    }
                                    val pendingNames = pendingRaw.split(',', ';')
                                        .map { it.trim() }
                                        .filter { it.isNotBlank() }
                                    for (name in pendingNames) {
                                        val res = resolveOrCreateTypedArtist(name)
                                        val created = res.getOrElse { return@launch }
                                        if (resolvedCredits.none { it.artistId == created.id }) {
                                            resolvedCredits = resolvedCredits + SongArtistCredit(
                                                artistId = created.id,
                                                role = SongArtistRole.FEATURED,
                                                position = resolvedCredits.size + 1
                                            )
                                        }
                                    }
                                    val extraIds = resolvedCredits.map { it.artistId }.filter { it != selectedArtist.artistId }
                                    if (activeEditId != null) {
                                        onUpdateSong(
                                            activeEditId,
                                            titleToSubmit,
                                            genreToSubmit,
                                            tiersToSubmit,
                                            coverToSubmit,
                                            lyricsToSubmit,
                                            durationToSubmit.takeIf { it > 0L },
                                            extraIds,
                                            videoToSubmit,
                                            resolvedCredits
                                        )
                                        editingSongId = null
                                    } else {
                                        onSubmitSong(
                                            selectedArtist.artistId,
                                            titleToSubmit,
                                            genreToSubmit,
                                            tiersToSubmit,
                                            coverToSubmit,
                                            lyricsToSubmit,
                                            albumToSubmit,
                                            durationToSubmit,
                                            extraIds,
                                            videoToSubmit,
                                            resolvedCredits
                                        )
                                    }
                                    selectedAlbumId = ""
                                    resetSongForm()
                                } finally {
                                    isResolvingArtists = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (editingSongId != null) {
                        OutlinedButton(
                            onClick = {
                                editingSongId = null
                                songTitleError = null
                                resetSongForm()
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
                        }
                    }
                }
            } else {
                AlbumSubmissionForm(
                    selectedArtist = selectedArtist,
                    submissions = submissions,
                    catalogOptions = catalogOptions,
                    genreOptions = genreOptions,
                    albumTitle = albumTitle,
                    onAlbumTitleChange = {
                        albumTitle = it
                        if (albumTitleError != null && it.isNotBlank()) albumTitleError = null
                    },
                    albumCoverUrl = itemCoverUrl,
                    albumSongIds = albumSongIds,
                    onAlbumSongIdsChange = { albumSongIds = it },
                    isEditing = editingAlbumId != null,
                    albumTitleError = albumTitleError,
                    onCancelEdit = {
                        editingAlbumId = null
                        albumTitle = ""
                        albumTitleError = null
                        itemCoverUrl = ""
                        albumSongIds = emptyList()
                        showRestoredDraftBanner = false
                        clearArtistStudioDraft(context, selectedArtist.artistId)
                    },
                    isUploadingMedia = isUploadingMedia || isAnyAudioUploading,
                    onPickAlbumCover = { runCatching { itemCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    onClearAlbumCover = { itemCoverUrl = "" },
                    onUploadImage = onUploadImage,
                    onUploadAudio = onUploadAudio,
                    onUploadShortVideo = onUploadShortVideo,
                    onReadLyrics = onReadLyrics,
                    onSubmitAlbumSong = onSubmitAlbumSong,
                    artistOptions = artistOptions,
                    onEnsureCollaboratorArtist = resolveOrCreateTypedArtist,
                    onSubmitAlbum = { resolvedCoverUrl ->
                        if (albumTitle.trim().isBlank()) {
                            albumTitleError = resources.getString(R.string.gov_err_album_title_required)
                            return@AlbumSubmissionForm
                        }
                        albumTitleError = null
                        val activeAlbumEditId = editingAlbumId
                        if (activeAlbumEditId != null) {
                            onUpdateAlbum(activeAlbumEditId, albumTitle.trim(), resolvedCoverUrl, albumSongIds)
                            editingAlbumId = null
                        } else {
                            onSubmitAlbum(selectedArtist.artistId, albumTitle.trim(), resolvedCoverUrl, albumSongIds)
                        }
                        albumTitle = ""
                        itemCoverUrl = ""
                        albumSongIds = emptyList()
                        showRestoredDraftBanner = false
                        clearArtistStudioDraft(context, selectedArtist.artistId)
                    }
                )
            }
        }

        // 3b. Playlist đồng bộ của nghệ sĩ
        val artistPlaylists = remember(catalogOptions.playlists, user?.uid) {
            val uid = user?.uid.orEmpty()
            catalogOptions.playlists.filter { pl -> uid.isBlank() || pl.ownerId == uid }
        }
        if (artistPlaylists.isNotEmpty()) {
            GovernanceSectionCard(title = stringResource(R.string.profile_playlists_title)) {
                artistPlaylists.forEach { playlist ->
                    GovernanceItemCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GrandSoniqArtwork(
                                url = playlist.coverUrl,
                                modifier = Modifier.size(42.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.QueueMusic
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = playlist.name,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.gov_editor_playlist_tracks_count, playlist.songIds.size),
                                    fontSize = 11.sp,
                                    color = GrandSoniqTextMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Danh sách tác phẩm do chính nghệ sĩ đăng tải (ẩn bài do nhà phát hành đăng)
        val ownSubmissions = remember(submissions, user?.uid) {
            val uid = user?.uid.orEmpty()
            if (uid.isBlank()) submissions
            else submissions.filter { it.submittedByUid == uid }
        }
        GovernanceSectionCard(title = stringResource(R.string.gov_submissions_header, ownSubmissions.size)) {
            if (ownSubmissions.isEmpty()) {
                Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            ownSubmissions.forEach { sub ->
                GovernanceItemCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GrandSoniqArtwork(
                            url = sub.coverUrl,
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = if (sub.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = sub.title,
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sub.artistName.isNotBlank()) {
                                Text(
                                    text = sub.artistName,
                                    color = GrandSoniqTextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(
                                    label = stringResource(sub.moderationStatus.displayNameRes),
                                    isPositive = sub.moderationStatus == ModerationStatus.APPROVED,
                                    isError = sub.moderationStatus == ModerationStatus.REJECTED || sub.moderationStatus == ModerationStatus.REMOVED
                                )
                                Text(
                                    text = "${sub.type.uppercase()} · ${sub.playCount}",
                                    fontSize = 11.sp,
                                    color = GrandSoniqTextMuted
                                )
                            }
                            if (sub.moderationStatus != ModerationStatus.APPROVED && sub.reviewNote.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.gov_review_note_format, sub.reviewNote),
                                    fontSize = 11.sp,
                                    color = GrandSoniqError
                                )
                            }
                        }
                        if (sub.type == "song") {
                            var menuExpanded by remember(sub.id) { mutableStateOf(false) }
                            val matchedSong = catalogOptions.songs.firstOrNull { it.id == sub.id }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.MoreVert,
                                        contentDescription = stringResource(R.string.common_more_options),
                                        tint = GrandSoniqTextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = GrandSoniqPanel
                                ) {
                                    if (sub.moderationStatus != ModerationStatus.REMOVED) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.gov_edit_item),
                                                    color = GrandSoniqTextPrimary,
                                                    fontSize = 13.sp
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                songMode = true
                                                editingSongId = sub.id
                                                songTitle = matchedSong?.title ?: sub.title
                                                songTitleError = null
                                                selectedGenreId = (matchedSong?.genreID ?: sub.genreId).takeIf { it.isNotBlank() } ?: genreOptions.first().first
                                                itemCoverUrl = matchedSong?.coverUrl?.ifBlank { sub.coverUrl } ?: sub.coverUrl
                                                shortVideoUrl = matchedSong?.shortVideoUrl?.ifBlank { sub.shortVideoUrl } ?: sub.shortVideoUrl
                                                shortVideoName = if (shortVideoUrl.isNotBlank()) "Canvas" else ""
                                                shortVideoDurationMs = 0L
                                                songLyrics = matchedSong?.lyrics?.ifBlank { sub.lyrics } ?: sub.lyrics
                                                lyricsLoadedFileName = ""
                                                val prefillNormal = (matchedSong?.audioUrls?.normal ?: sub.audioUrls.normal).ifBlank { "" }
                                                val prefillHigh = (matchedSong?.audioUrls?.high ?: sub.audioUrls.high).ifBlank {
                                                    if (prefillNormal.isBlank() && (matchedSong?.audioUrls?.lossless ?: sub.audioUrls.lossless).isBlank()) {
                                                        matchedSong?.audioUrl?.ifBlank { sub.audioUrl } ?: sub.audioUrl
                                                    } else ""
                                                }
                                                val prefillLossless = (matchedSong?.audioUrls?.lossless ?: sub.audioUrls.lossless).ifBlank { "" }
                                                songAudioState = AudioTierFormState(
                                                    normalUrl = prefillNormal,
                                                    normalName = if (prefillNormal.isNotBlank()) "128k" else "",
                                                    highUrl = prefillHigh,
                                                    highName = if (prefillHigh.isNotBlank()) "320k" else "",
                                                    losslessUrl = prefillLossless,
                                                    losslessName = if (prefillLossless.isNotBlank()) "Lossless" else "",
                                                    durationMs = (matchedSong?.duration ?: sub.durationMs).coerceAtLeast(0L)
                                                )
                                                val existingCredits = sub.artistCredits.ifEmpty { matchedSong?.resolvedArtistCredits().orEmpty() }
                                                songArtistCredits = buildList {
                                                    if (existingCredits.none { it.artistId == selectedArtist.artistId }) {
                                                        add(SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1))
                                                    }
                                                    addAll(existingCredits)
                                                }
                                                pendingSongArtistQuery = ""
                                                songArtistResetNonce++
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.gov_pub_delete_song_btn),
                                                color = GrandSoniqError,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            pendingDeleteSong = sub.id to sub.title
                                        }
                                    )
                                }
                            }
                        } else if (sub.type == "album" && sub.moderationStatus != ModerationStatus.REMOVED) {
                            var menuExpanded by remember(sub.id) { mutableStateOf(false) }
                            val matchedAlbum = catalogOptions.albums.firstOrNull { it.id == sub.id }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.MoreVert,
                                        contentDescription = stringResource(R.string.common_more_options),
                                        tint = GrandSoniqTextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = GrandSoniqPanel
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.gov_edit_item),
                                                color = GrandSoniqTextPrimary,
                                                fontSize = 13.sp
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            songMode = false
                                            editingSongId = null
                                            songTitleError = null
                                            editingAlbumId = sub.id
                                            albumTitle = matchedAlbum?.title ?: sub.title
                                            albumTitleError = null
                                            itemCoverUrl = matchedAlbum?.coverUrl?.ifBlank { sub.coverUrl } ?: sub.coverUrl
                                            albumSongIds = sub.songIds
                                                .ifEmpty { matchedAlbum?.songIds.orEmpty() }
                                                .ifEmpty { sub.albumTracks.map { it.id } }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteSong?.let { (deleteSongId, deleteSongTitle) ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSong = null },
            title = {
                Text(
                    text = stringResource(R.string.gov_pub_delete_song_confirm_title, deleteSongTitle),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(text = stringResource(R.string.gov_pub_delete_song_confirm_body, deleteSongTitle))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteSong = null
                        if (editingSongId == deleteSongId) {
                            editingSongId = null
                            songTitle = ""
                        }
                        onDeleteSong(deleteSongId, deleteSongTitle)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.gov_pub_delete_song_btn),
                        color = GrandSoniqError,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSong = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            containerColor = GrandSoniqPanel,
            titleContentColor = GrandSoniqTextPrimary,
            textContentColor = GrandSoniqTextMuted
        )
    }
}

@Composable
private fun AlbumSubmissionForm(
    selectedArtist: ArtistAnalyticsSummary,
    submissions: List<CatalogSubmission>,
    catalogOptions: GovernanceCatalogOptions,
    genreOptions: List<Pair<String, String>>,
    albumTitle: String,
    onAlbumTitleChange: (String) -> Unit,
    albumCoverUrl: String,
    albumSongIds: List<String>,
    onAlbumSongIdsChange: (List<String>) -> Unit,
    isEditing: Boolean = false,
    albumTitleError: String? = null,
    onCancelEdit: () -> Unit = {},
    isUploadingMedia: Boolean,
    onPickAlbumCover: () -> Unit,
    onClearAlbumCover: () -> Unit = {},
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
    onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia>,
    onReadLyrics: suspend (Uri) -> Result<String>,
    onSubmitAlbumSong: suspend (
        artistId: String,
        title: String,
        genreId: String,
        audioTiers: AudioTierUploadInput,
        coverUrl: String,
        lyrics: String,
        durationMs: Long,
        participatingArtistIds: List<String>,
        shortVideoUrl: String,
        artistCredits: List<SongArtistCredit>
    ) -> Result<String>,
    artistOptions: List<Artist> = catalogOptions.artists,
    onEnsureCollaboratorArtist: suspend (name: String) -> Result<Artist> = { Result.failure(UnsupportedOperationException()) },
    onSubmitAlbum: (resolvedCoverUrl: String) -> Unit
) {
    val audioPreviewState = rememberGovernanceAudioPreviewState()
    var createdAlbumSongs by remember(selectedArtist.artistId) { mutableStateOf<List<Song>>(emptyList()) }
    var showInlineTrackUploader by rememberSaveable(selectedArtist.artistId) { mutableStateOf(false) }

    val submittedArtistSongs = remember(submissions, selectedArtist.artistId) {
        submissions.filter { it.type == "song" }.map { sub ->
            Song(
                id = sub.id,
                title = sub.title,
                artistId = sub.artistId.ifBlank { selectedArtist.artistId },
                artistName = sub.artistName.ifBlank { selectedArtist.artistName },
                coverUrl = sub.coverUrl,
                audioUrl = sub.audioUrl,
                audioUrls = sub.audioUrls,
                duration = sub.durationMs,
                moderationStatus = sub.moderationStatus
            )
        }
    }
    val artistOwnSongs = remember(catalogOptions.songs, submittedArtistSongs, createdAlbumSongs, selectedArtist.artistId) {
        (createdAlbumSongs + submittedArtistSongs + catalogOptions.songs.filter {
            it.artistId == selectedArtist.artistId || selectedArtist.artistId in it.artistIds
        }).distinctBy { it.id }
    }
    val autoAlbumCover = remember(albumCoverUrl, albumSongIds, artistOwnSongs) {
        albumCoverUrl.ifBlank {
            albumSongIds.firstNotNullOfOrNull { sid ->
                artistOwnSongs.firstOrNull { it.id == sid }?.coverUrl?.takeIf(String::isNotBlank)
            }.orEmpty()
        }
    }

    AlbumSubmissionPreviewCard(
        title = albumTitle,
        artistName = selectedArtist.artistName,
        coverUrl = autoAlbumCover
    )
    GovernanceField(
        value = albumTitle,
        onValueChange = onAlbumTitleChange,
        label = stringResource(R.string.gov_album_title_label)
    )
    SongMultiPickerBlock(
        label = stringResource(R.string.gov_album_song_picker_label, albumSongIds.size),
        songs = artistOwnSongs,
        selectedSongIds = albumSongIds,
        onSelectedSongIdsChange = onAlbumSongIdsChange,
        allowReorder = true,
        audioPreviewState = audioPreviewState
    )
    OutlinedButton(
        onClick = { showInlineTrackUploader = !showInlineTrackUploader },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(
                if (showInlineTrackUploader) R.string.gov_album_upload_inline_close
                else R.string.gov_album_upload_inline_toggle
            ),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = GrandSoniqAccent
        )
    }

    if (showInlineTrackUploader) {
        InlineAlbumTrackUploader(
            selectedArtist = selectedArtist,
            catalogArtists = artistOptions,
            genreOptions = genreOptions,
            fallbackCoverUrl = albumCoverUrl,
            onUploadImage = onUploadImage,
            onUploadAudio = onUploadAudio,
            onUploadShortVideo = onUploadShortVideo,
            onReadLyrics = onReadLyrics,
            onSubmitAlbumSong = onSubmitAlbumSong,
            onEnsureCollaboratorArtist = onEnsureCollaboratorArtist,
            onTrackCreated = { newSong ->
                createdAlbumSongs = (createdAlbumSongs + newSong).distinctBy { it.id }
                if (newSong.id.isNotBlank() && newSong.id !in albumSongIds) {
                    onAlbumSongIdsChange(albumSongIds + newSong.id)
                }
                showInlineTrackUploader = false
            }
        )
    }

    OutlinedButton(
        onClick = onPickAlbumCover,
        enabled = !isUploadingMedia,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
    }
    UploadedImageDemoCard(
        imageUrl = albumCoverUrl,
        label = stringResource(R.string.gov_pick_cover_btn),
        onClear = onClearAlbumCover
    )
    if (isUploadingMedia) {
        Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
    }
    if (!albumTitleError.isNullOrBlank()) {
        Text(
            text = albumTitleError,
            color = GrandSoniqError,
            fontSize = 12.sp
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PrimaryActionButton(
            text = stringResource(if (isEditing) R.string.gov_pub_edit_album_btn else R.string.gov_submit_album_btn),
            enabled = !isUploadingMedia && (isEditing || albumTitle.isNotBlank()),
            onClick = { onSubmitAlbum(autoAlbumCover) },
            modifier = Modifier.weight(1f)
        )
        if (isEditing) {
            OutlinedButton(
                onClick = onCancelEdit,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
        }
    }
}

    @Composable
    private fun InlineAlbumTrackUploader(
        selectedArtist: ArtistAnalyticsSummary,
        catalogArtists: List<Artist>,
        genreOptions: List<Pair<String, String>>,
        fallbackCoverUrl: String,
        onUploadImage: suspend (Uri, String) -> Result<String>,
        onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
        onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
        onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia>,
        onReadLyrics: suspend (Uri) -> Result<String>,
        onSubmitAlbumSong: suspend (
            artistId: String,
            title: String,
            genreId: String,
            audioTiers: AudioTierUploadInput,
            coverUrl: String,
            lyrics: String,
            durationMs: Long,
            participatingArtistIds: List<String>,
            shortVideoUrl: String,
            artistCredits: List<SongArtistCredit>
        ) -> Result<String>,
        onEnsureCollaboratorArtist: suspend (name: String) -> Result<Artist> = { Result.failure(UnsupportedOperationException()) },
        onTrackCreated: (Song) -> Unit
    ) {
        val context = LocalContext.current
        val resources = LocalResources.current
        val scope = rememberCoroutineScope()
        var title by remember { mutableStateOf("") }
        var genreId by remember(genreOptions) { mutableStateOf(genreOptions.first().first) }
        var coverUrl by remember { mutableStateOf("") }
        var lyrics by remember { mutableStateOf("") }
        var lyricsFile by remember { mutableStateOf("") }
        var videoUrl by remember { mutableStateOf("") }
        var videoName by remember { mutableStateOf("") }
        var videoDurationMs by remember { mutableLongStateOf(0L) }
        var videoError by remember { mutableStateOf<String?>(null) }
        var audioState by remember { mutableStateOf(AudioTierFormState()) }
        var activeAudioTierName by rememberSaveable { mutableStateOf(AudioQuality.HIGH.name) }
        var credits by remember(selectedArtist.artistId) {
            mutableStateOf(listOf(SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1)))
        }
        var pendingArtistQuery by remember { mutableStateOf("") }
        var artistResetNonce by remember { mutableIntStateOf(0) }
        var isResolvingArtists by remember { mutableStateOf(false) }
        var uploadingMedia by remember { mutableStateOf(false) }
        var uploadingTiers by remember { mutableStateOf<Set<AudioQuality>>(emptySet()) }
        val anyAudioUploading = uploadingTiers.isNotEmpty()
        var uploadingVideo by remember { mutableStateOf(false) }
        var readingLyrics by remember { mutableStateOf(false) }

        val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch {
                    uploadingMedia = true
                    try {
                        onUploadImage(uri, CloudinaryMediaFolders.CATALOG_COVERS).onSuccess { coverUrl = it }
                    } finally {
                        uploadingMedia = false
                    }
                }
            }
        }
        val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch {
                    uploadingVideo = true
                    videoError = null
                    try {
                        onUploadShortVideo(uri)
                            .onSuccess { media ->
                                videoUrl = media.url
                                videoName = media.displayName
                                videoDurationMs = media.durationMs
                                videoError = null
                            }
                            .onFailure { err ->
                                videoError = err.localizedMessage
                                    ?: resources.getString(R.string.gov_canvas_upload_failed)
                            }
                    } finally {
                        uploadingVideo = false
                    }
                }
            }
        }
        val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val targetTier = AudioQuality.entries.firstOrNull { it.name == activeAudioTierName } ?: AudioQuality.HIGH
                scope.launch {
                    uploadingTiers = uploadingTiers + targetTier
                    try {
                        onUploadAudio(uri).onSuccess { media ->
                            audioState = audioState.withMedia(targetTier, media)
                        }
                    } finally {
                        uploadingTiers = uploadingTiers - targetTier
                    }
                }
            }
        }
        val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    readingLyrics = true
                    try {
                        onReadLyrics(uri).onSuccess { loaded ->
                            lyrics = loaded
                            lyricsFile = queryPickedDisplayName(context, uri)
                        }
                    } finally {
                        readingLyrics = false
                    }
                }
            }
        }

        val tiersInput = audioState.toInput()
        GovernanceItemCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GovernanceField(
                    value = title,
                    onValueChange = { title = it },
                    label = stringResource(R.string.gov_song_title_label)
                )
                ParticipatingArtistsPicker(
                    label = stringResource(R.string.gov_participating_artists_optional_label),
                    allArtists = catalogArtists,
                    selectedArtistIds = credits.map { it.artistId }.filter { it != selectedArtist.artistId },
                    lockedPrimaryArtist = Artist(
                        id = selectedArtist.artistId,
                        name = selectedArtist.artistName,
                        avatarUrl = selectedArtist.avatarUrl,
                        isVerified = selectedArtist.isVerified
                    ),
                    allowReorderPrimary = false,
                    onSelectedArtistIdsChange = {},
                    selectedCredits = credits,
                    onSelectedCreditsChange = { credits = it },
                    onPendingQueryChange = { pendingArtistQuery = it },
                    resetQueryNonce = artistResetNonce,
                    onCreateArtistFromQuery = { typedName ->
                        scope.launch {
                            onEnsureCollaboratorArtist(typedName).onSuccess { created ->
                                if (credits.none { it.artistId == created.id }) {
                                    credits = credits + SongArtistCredit(
                                        artistId = created.id,
                                        role = SongArtistRole.FEATURED,
                                        position = credits.size + 1
                                    )
                                }
                            }
                        }
                    }
                )
                PickerLabelText(stringResource(R.string.gov_genre_picker_label))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(genreOptions, key = { "art_inline_${it.first}" }) { (gid, gname) ->
                        GovernanceChip(
                            label = gname,
                            selected = genreId == gid,
                            onClick = { genreId = gid }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { runCatching { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    enabled = !uploadingMedia && !uploadingVideo,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                }
                UploadedImageDemoCard(
                    imageUrl = coverUrl,
                    label = stringResource(R.string.gov_pick_cover_btn),
                    onClear = { coverUrl = "" }
                )
                ShortVideoCanvasPicker(
                    shortVideoUrl = videoUrl,
                    durationMs = videoDurationMs,
                    displayName = videoName,
                    isUploading = uploadingVideo,
                    errorMessage = videoError,
                    onPickVideo = {
                        videoError = null
                        runCatching {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }.onFailure { err ->
                            videoError = err.localizedMessage ?: resources.getString(R.string.cloudinary_err_video_unreadable)
                        }
                    },
                    onClearVideo = {
                        videoUrl = ""
                        videoName = ""
                        videoDurationMs = 0L
                        videoError = null
                    }
                )
                AudioTierUploadSlots(
                    normalUrl = audioState.normalUrl,
                    normalName = audioState.normalName,
                    highUrl = audioState.highUrl,
                    highName = audioState.highName,
                    losslessUrl = audioState.losslessUrl,
                    losslessName = audioState.losslessName,
                    isUploading = anyAudioUploading,
                    uploadingTier = uploadingTiers.firstOrNull(),
                    uploadingTiers = uploadingTiers,
                    onPickTier = { tier ->
                        activeAudioTierName = tier.name
                        runCatching { audioPicker.launch(arrayOf("audio/*")) }
                    },
                    onClearTier = { tier -> audioState = audioState.clearTier(tier) }
                )
                LyricsInputWithFileUpload(
                    lyrics = lyrics,
                    onLyricsChange = {
                        lyrics = it
                        if (it.isBlank()) lyricsFile = ""
                    },
                    loadedFileName = lyricsFile,
                    isReading = readingLyrics,
                    onPickLyricsFile = { runCatching { lyricsPicker.launch(arrayOf("*/*")) } }
                )
                PrimaryActionButton(
                    text = stringResource(R.string.gov_album_upload_add_btn),
                    enabled = title.isNotBlank() && tiersInput.hasAnyUrl && !uploadingMedia && !anyAudioUploading && !uploadingVideo && !isResolvingArtists,
                    onClick = {
                        scope.launch {
                            isResolvingArtists = true
                            try {
                                var creditsToSend = credits.ifEmpty {
                                    listOf(SongArtistCredit(artistId = selectedArtist.artistId, role = SongArtistRole.MAIN, position = 1))
                                }
                                val pendingNames = pendingArtistQuery.split(',', ';')
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                for (name in pendingNames) {
                                    val created = onEnsureCollaboratorArtist(name).getOrElse { return@launch }
                                    if (creditsToSend.none { it.artistId == created.id }) {
                                        creditsToSend = creditsToSend + SongArtistCredit(
                                            artistId = created.id,
                                            role = SongArtistRole.FEATURED,
                                            position = creditsToSend.size + 1
                                        )
                                    }
                                }
                                val extraIds = creditsToSend.map { it.artistId }.filter { it != selectedArtist.artistId }
                                val resolvedTrackCover = coverUrl.trim()
                                    .ifBlank { fallbackCoverUrl.trim() }
                                    .ifBlank { selectedArtist.avatarUrl.ifBlank { selectedArtist.coverUrl } }
                                onSubmitAlbumSong(
                                    selectedArtist.artistId,
                                    title.trim(),
                                    genreId,
                                    tiersInput,
                                    resolvedTrackCover,
                                    lyrics,
                                    audioState.durationMs,
                                    extraIds,
                                    videoUrl,
                                    creditsToSend
                                ).onSuccess { newSongId ->
                                    pendingArtistQuery = ""
                                    artistResetNonce++
                                    val newSong = Song(
                                        id = newSongId,
                                        title = title.trim(),
                                        artistId = selectedArtist.artistId,
                                        artistName = selectedArtist.artistName,
                                        coverUrl = resolvedTrackCover,
                                        duration = audioState.durationMs,
                                        moderationStatus = ModerationStatus.PENDING
                                    )
                                    onTrackCreated(newSong)
                                }
                            } finally {
                                isResolvingArtists = false
                            }
                        }
                    }
                )
            }
        }
    }

private const val ARTIST_DRAFT_PREFS_NAME = "artist_studio_drafts"
private const val ARTIST_DRAFT_KEY_PREFIX = "draft_"

private data class ArtistStudioDraft(
    val songMode: Boolean = true,
    val songTitle: String = "",
    val songLyrics: String = "",
    val lyricsLoadedFileName: String = "",
    val editingSongId: String = "",
    val editingAlbumId: String = "",
    val albumTitle: String = "",
    val selectedGenreId: String = "",
    val selectedAlbumId: String = "",
    val albumSongIds: List<String> = emptyList(),
    val itemCoverUrl: String = "",
    val shortVideoUrl: String = "",
    val shortVideoName: String = "",
    val shortVideoDurationMs: Long = 0L,
    val audioState: AudioTierFormState = AudioTierFormState(),
    val artistCredits: List<SongArtistCredit> = emptyList()
) {
    fun hasContent(): Boolean =
        songTitle.isNotBlank() ||
            songLyrics.isNotBlank() ||
            editingAlbumId.isNotBlank() ||
            albumTitle.isNotBlank() ||
            albumSongIds.isNotEmpty() ||
            itemCoverUrl.isNotBlank() ||
            shortVideoUrl.isNotBlank() ||
            audioState.normalUrl.isNotBlank() ||
            audioState.highUrl.isNotBlank() ||
            audioState.losslessUrl.isNotBlank()
}

private fun readArtistStudioDraft(context: Context, artistId: String): ArtistStudioDraft? {
    val cleanId = artistId.trim()
    if (cleanId.isEmpty()) return null
    val raw = context.getSharedPreferences(ARTIST_DRAFT_PREFS_NAME, Context.MODE_PRIVATE)
        .getString("$ARTIST_DRAFT_KEY_PREFIX$cleanId", null)
        ?.takeIf { it.isNotBlank() }
        ?: return null
    return runCatching {
        val obj = JSONObject(raw)
        val songIdsArr = obj.optJSONArray("album_song_ids")
        val albumSongIds = buildList {
            if (songIdsArr != null) {
                for (i in 0 until songIdsArr.length()) {
                    val id = songIdsArr.optString(i).trim()
                    if (id.isNotEmpty()) add(id)
                }
            }
        }
        val creditsArr = obj.optJSONArray("artist_credits")
        val artistCredits = buildList {
            if (creditsArr != null) {
                for (i in 0 until creditsArr.length()) {
                    val c = creditsArr.optJSONObject(i) ?: continue
                    val aid = c.optString("artist_id").trim()
                    if (aid.isEmpty()) continue
                    val roleKey = c.optString("role")
                    val role = SongArtistRole.entries.firstOrNull { it.key == roleKey } ?: SongArtistRole.FEATURED
                    add(SongArtistCredit(artistId = aid, role = role, position = c.optInt("position", i + 1)))
                }
            }
        }
        ArtistStudioDraft(
            songMode = obj.optBoolean("song_mode", true),
            songTitle = obj.optString("song_title", ""),
            songLyrics = obj.optString("song_lyrics", ""),
            lyricsLoadedFileName = obj.optString("lyrics_loaded_file_name", ""),
            editingSongId = obj.optString("editing_song_id", ""),
            editingAlbumId = obj.optString("editing_album_id", ""),
            albumTitle = obj.optString("album_title", ""),
            selectedGenreId = obj.optString("selected_genre_id", ""),
            selectedAlbumId = obj.optString("selected_album_id", ""),
            albumSongIds = albumSongIds,
            itemCoverUrl = obj.optString("item_cover_url", ""),
            shortVideoUrl = obj.optString("short_video_url", ""),
            shortVideoName = obj.optString("short_video_name", ""),
            shortVideoDurationMs = obj.optLong("short_video_duration_ms", 0L),
            audioState = AudioTierFormState(
                normalUrl = obj.optString("normal_url", ""),
                normalName = obj.optString("normal_name", ""),
                highUrl = obj.optString("high_url", ""),
                highName = obj.optString("high_name", ""),
                losslessUrl = obj.optString("lossless_url", ""),
                losslessName = obj.optString("lossless_name", ""),
                durationMs = obj.optLong("duration_ms", 0L)
            ),
            artistCredits = artistCredits
        )
    }.getOrNull()
}

private fun saveArtistStudioDraft(context: Context, artistId: String, draft: ArtistStudioDraft) {
    val cleanId = artistId.trim()
    if (cleanId.isEmpty()) return
    runCatching {
        val obj = JSONObject().apply {
            put("song_mode", draft.songMode)
            put("song_title", draft.songTitle)
            put("song_lyrics", draft.songLyrics)
            put("lyrics_loaded_file_name", draft.lyricsLoadedFileName)
            put("editing_song_id", draft.editingSongId)
            put("editing_album_id", draft.editingAlbumId)
            put("album_title", draft.albumTitle)
            put("selected_genre_id", draft.selectedGenreId)
            put("selected_album_id", draft.selectedAlbumId)
            put("album_song_ids", JSONArray(draft.albumSongIds))
            put("item_cover_url", draft.itemCoverUrl)
            put("short_video_url", draft.shortVideoUrl)
            put("short_video_name", draft.shortVideoName)
            put("short_video_duration_ms", draft.shortVideoDurationMs)
            put("normal_url", draft.audioState.normalUrl)
            put("normal_name", draft.audioState.normalName)
            put("high_url", draft.audioState.highUrl)
            put("high_name", draft.audioState.highName)
            put("lossless_url", draft.audioState.losslessUrl)
            put("lossless_name", draft.audioState.losslessName)
            put("duration_ms", draft.audioState.durationMs)
            val creditsArr = JSONArray()
            draft.artistCredits.forEach { credit ->
                creditsArr.put(
                    JSONObject().apply {
                        put("artist_id", credit.artistId)
                        put("role", credit.role.key)
                        put("position", credit.position)
                    }
                )
            }
            put("artist_credits", creditsArr)
        }
        context.getSharedPreferences(ARTIST_DRAFT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$ARTIST_DRAFT_KEY_PREFIX$cleanId", obj.toString())
            .apply()
    }
}

private fun clearArtistStudioDraft(context: Context, artistId: String) {
    val cleanId = artistId.trim()
    if (cleanId.isEmpty()) return
    context.getSharedPreferences(ARTIST_DRAFT_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove("$ARTIST_DRAFT_KEY_PREFIX$cleanId")
        .apply()
}

private fun queryPickedDisplayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
            } else {
                null
            }
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()

    @Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Artist Governance")
    @Composable
    private fun ArtistGovernanceSectionPreview() {
        val previewUser = User(
            uid = "artist_001",
            email = "artist@grandsoniq.com",
            adminRoles = listOf(AdminRole.ARTIST),
            managedArtistIds = listOf("a1"),
            accountStatus = "active"
        )
        GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
            Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
                ArtistGovernanceSection(
                    user = previewUser,
                    summaries = listOf(
                        ArtistAnalyticsSummary(
                            artistId = "a1",
                            artistName = "Sơn Tùng M-TP",
                            bio = "Ca sĩ / Nhạc sĩ V-Pop",
                            isVerified = true,
                            totalSongs = 12,
                            approvedSongs = 10,
                            pendingSongs = 2,
                            totalAlbums = 3,
                            totalSongPlays = 1_250_000L
                        )
                    ),
                    submissions = listOf(
                        CatalogSubmission(
                            id = "s1",
                            type = "song",
                            title = "Chúng Ta Của Tương Lai",
                            artistName = "Sơn Tùng M-TP",
                            moderationStatus = ModerationStatus.PENDING,
                            playCount = 0L
                        )
                    ),
                    catalogOptions = previewCatalogSample,
                    onUploadImage = { _, _ -> Result.success("") },
                    onUploadAudio = { Result.success(UploadedAudioMedia("", 210_000L, "demo.mp3")) },
                    onUpdateProfile = { _, _, _, _, _ -> },
                    onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> },
                    onUpdateSong = { _, _, _, _, _, _, _, _, _, _ -> },
                    onSubmitAlbum = { _, _, _, _ -> },
                    chartEntriesByArtist = mapOf(
                        "a1" to listOf(
                            ArtistChartEntry(
                                song = Song(
                                    id = "s1",
                                    title = "Chúng Ta Của Tương Lai",
                                    artistId = "a1",
                                    artistName = "Sơn Tùng M-TP",
                                    playCount = 1_250_000L
                                ),
                                rank = 1,
                                previousRank = 3,
                                rankDelta = 2
                            ),
                            ArtistChartEntry(
                                song = Song(
                                    id = "s2",
                                    title = "Đừng Làm Trái Tim Anh Đau",
                                    artistId = "a1",
                                    artistName = "Sơn Tùng M-TP",
                                    playCount = 890_000L
                                ),
                                rank = 4,
                                previousRank = 2,
                                rankDelta = -2
                            )
                        )
                    )
                )
            }
        }
    }

    @Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Artist Governance - Album")
    @Composable
    private fun ArtistGovernanceAlbumPreview() {
        val previewUser = User(
            uid = "artist_001",
            email = "artist@grandsoniq.com",
            adminRoles = listOf(AdminRole.ARTIST),
            managedArtistIds = listOf("a1"),
            accountStatus = "active"
        )
        GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
            Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
                ArtistGovernanceSection(
                    user = previewUser,
                    summaries = listOf(
                        ArtistAnalyticsSummary(
                            artistId = "a1",
                            artistName = "Sơn Tùng M-TP",
                            bio = "Ca sĩ / Nhạc sĩ V-Pop",
                            isVerified = true,
                            totalSongs = 12,
                            approvedSongs = 10,
                            pendingSongs = 2,
                            totalAlbums = 3,
                            totalSongPlays = 1_250_000L
                        )
                    ),
                    submissions = listOf(
                        CatalogSubmission(
                            id = "s1",
                            type = "song",
                            title = "Chúng Ta Của Tương Lai",
                            artistName = "Sơn Tùng M-TP",
                            moderationStatus = ModerationStatus.PENDING,
                            playCount = 0L
                        )
                    ),
                    catalogOptions = previewCatalogSample,
                    onUploadImage = { _, _ -> Result.success("") },
                    onUploadAudio = { Result.success(UploadedAudioMedia("", 210_000L, "demo.mp3")) },
                    onUpdateProfile = { _, _, _, _, _ -> },
                    onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> },
                    onUpdateSong = { _, _, _, _, _, _, _, _, _, _ -> },
                    onSubmitAlbum = { _, _, _, _ -> },
                    initialSongMode = false
                )
            }
        }
    }

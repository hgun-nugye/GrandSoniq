package ntu.ntth.grandsoniq.feature.governance.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.feature.governance.ui.GovernanceDraftStore.optCreditsList
import ntu.ntth.grandsoniq.feature.governance.ui.GovernanceDraftStore.optStringList
import org.json.JSONArray
import org.json.JSONObject
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioTierUploadInput
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.PublisherAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.AvatarScope
import ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders
import ntu.ntth.grandsoniq.core.network.UploadedAudioMedia
import ntu.ntth.grandsoniq.core.network.UploadedVideoMedia
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.PublisherAvatar
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.auth.ui.resolvePermissionDeniedMessage
import ntu.ntth.grandsoniq.feature.governance.data.ArtistSearchMatcher
import ntu.ntth.grandsoniq.feature.governance.data.GovernanceCatalogOptions
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PUB_PAGE_SIZE = 10

internal enum class PublisherSubSection(@param:StringRes val labelRes: Int) {
    OVERVIEW(R.string.gov_pub_sub_overview),
    SUBMIT_SONG(R.string.gov_artist_song_tab),
    SUBMIT_ALBUM(R.string.gov_artist_album_tab),
    SUBMISSIONS(R.string.gov_pub_sub_submissions),
    ARTIST_REPORTS(R.string.gov_pub_sub_reports)
}

@Stable
private class PublisherGovernanceState(
    initialPubName: String,
    initialGenreId: String,
    initialSongMode: Boolean
) {
    var pubNameInput by mutableStateOf(initialPubName)
    var showRenameField by mutableStateOf(false)
    var overviewCatalogTab by mutableStateOf("all")
    var overviewSearchQuery by mutableStateOf("")
    var overviewPage by mutableIntStateOf(0)

    var createdArtists by mutableStateOf<List<Artist>>(emptyList())
    var createdAlbumSongs by mutableStateOf<List<Song>>(emptyList())
    var songMode by mutableStateOf(initialSongMode)

    // Tab Song state
    var editingSongId by mutableStateOf<String?>(null)
    var songTitle by mutableStateOf("")
    var songTitleError by mutableStateOf<String?>(null)
    var songLyrics by mutableStateOf("")
    var lyricsLoadedFileName by mutableStateOf("")
    var songArtistCredits by mutableStateOf<List<SongArtistCredit>>(emptyList())
    var songPendingArtistQuery by mutableStateOf("")
    var songArtistResetNonce by mutableIntStateOf(0)
    var isResolvingArtists by mutableStateOf(false)
    var selectedGenreId by mutableStateOf(initialGenreId)
    var normalAudioUrl by mutableStateOf("")
    var normalAudioName by mutableStateOf("")
    var highAudioUrl by mutableStateOf("")
    var highAudioName by mutableStateOf("")
    var losslessAudioUrl by mutableStateOf("")
    var losslessAudioName by mutableStateOf("")
    var activeAudioPickTier by mutableStateOf(AudioQuality.HIGH)
    var audioDurationMs by mutableLongStateOf(0L)
    var coverUrl by mutableStateOf("")
    var shortVideoUrl by mutableStateOf("")
    var shortVideoName by mutableStateOf("")
    var shortVideoDurationMs by mutableLongStateOf(0L)
    var shortVideoError by mutableStateOf<String?>(null)
    var isUploadingMedia by mutableStateOf(false)
    var uploadingTiers by mutableStateOf<Set<AudioQuality>>(emptySet())
    val isAnyAudioUploading: Boolean get() = uploadingTiers.isNotEmpty()
    var isUploadingVideo by mutableStateOf(false)
    var isReadingLyrics by mutableStateOf(false)
    var showMissingCoverConfirm by mutableStateOf(false)
    var draftHydrated by mutableStateOf(false)
    var showRestoredDraftBanner by mutableStateOf(false)

    // Tab Album state
    var editingAlbumId by mutableStateOf<String?>(null)
    var albumTitle by mutableStateOf("")
    var albumTitleError by mutableStateOf<String?>(null)
    var albumArtistId by mutableStateOf("")
    var albumPendingArtistQuery by mutableStateOf("")
    var albumArtistResetNonce by mutableIntStateOf(0)
    var albumCoverUrl by mutableStateOf("")
    var albumSongIds by mutableStateOf<List<String>>(emptyList())
    var recentlyEditedSongs by mutableStateOf<List<CatalogSubmission>>(emptyList())
    var recentlyEditedAlbums by mutableStateOf<List<CatalogSubmission>>(emptyList())
    var showInlineTrackUploader by mutableStateOf(false)
    var inlineTrackTitle by mutableStateOf("")
    var inlineTrackLyrics by mutableStateOf("")
    var inlineTrackLyricsFile by mutableStateOf("")
    var inlineTrackGenreId by mutableStateOf(initialGenreId)
    var inlineTrackCredits by mutableStateOf<List<SongArtistCredit>>(emptyList())
    var inlinePendingArtistQuery by mutableStateOf("")
    var inlineArtistResetNonce by mutableIntStateOf(0)
    var inlineTrackCoverUrl by mutableStateOf("")
    var inlineTrackVideoUrl by mutableStateOf("")
    var inlineTrackVideoName by mutableStateOf("")
    var inlineTrackVideoDurationMs by mutableLongStateOf(0L)
    var inlineTrackVideoError by mutableStateOf<String?>(null)
    var inlineNormalUrl by mutableStateOf("")
    var inlineNormalName by mutableStateOf("")
    var inlineHighUrl by mutableStateOf("")
    var inlineHighName by mutableStateOf("")
    var inlineLosslessUrl by mutableStateOf("")
    var inlineLosslessName by mutableStateOf("")
    var inlineActiveAudioTier by mutableStateOf(AudioQuality.HIGH)
    var inlineDurationMs by mutableLongStateOf(0L)
    var inlineUploadingMedia by mutableStateOf(false)
    var inlineUploadingTiers by mutableStateOf<Set<AudioQuality>>(emptySet())
    val isAnyInlineAudioUploading: Boolean get() = inlineUploadingTiers.isNotEmpty()
    var inlineUploadingVideo by mutableStateOf(false)
    var inlineReadingLyrics by mutableStateOf(false)

    // Submissions tab state
    var selectedSubmissionTab by mutableStateOf<ModerationStatus?>(null)
    var submissionsPage by mutableIntStateOf(0)
    var expandedOverviewId by mutableStateOf<String?>(null)
    var pendingDeleteSong by mutableStateOf<Pair<String, String>?>(null)
    var pendingResolveReport by mutableStateOf<FeedbackReport?>(null)
    var resolveReportReply by mutableStateOf("")

    fun resetSongForm() {
        editingSongId = null
        songTitle = ""
        songTitleError = null
        songLyrics = ""
        lyricsLoadedFileName = ""
        songArtistCredits = emptyList()
        songPendingArtistQuery = ""
        songArtistResetNonce++
        normalAudioUrl = ""
        normalAudioName = ""
        highAudioUrl = ""
        highAudioName = ""
        losslessAudioUrl = ""
        losslessAudioName = ""
        audioDurationMs = 0L
        coverUrl = ""
        shortVideoUrl = ""
        shortVideoName = ""
        shortVideoDurationMs = 0L
        shortVideoError = null
    }

    fun resetInlineTrackForm() {
        inlineTrackTitle = ""
        inlineTrackLyrics = ""
        inlineTrackLyricsFile = ""
        inlineTrackCredits = emptyList()
        inlinePendingArtistQuery = ""
        inlineArtistResetNonce++
        inlineTrackCoverUrl = ""
        inlineTrackVideoUrl = ""
        inlineTrackVideoName = ""
        inlineTrackVideoDurationMs = 0L
        inlineTrackVideoError = null
        inlineNormalUrl = ""
        inlineNormalName = ""
        inlineHighUrl = ""
        inlineHighName = ""
        inlineLosslessUrl = ""
        inlineLosslessName = ""
        inlineDurationMs = 0L
        showInlineTrackUploader = false
    }

    fun resetAlbumForm() {
        editingAlbumId = null
        albumTitle = ""
        albumTitleError = null
        albumArtistId = ""
        albumPendingArtistQuery = ""
        albumArtistResetNonce++
        albumCoverUrl = ""
        albumSongIds = emptyList()
        createdAlbumSongs = emptyList()
    }

    fun hasDraftContent(): Boolean =
        songTitle.isNotBlank() ||
            songLyrics.isNotBlank() ||
            normalAudioUrl.isNotBlank() ||
            highAudioUrl.isNotBlank() ||
            losslessAudioUrl.isNotBlank() ||
            coverUrl.isNotBlank() ||
            shortVideoUrl.isNotBlank() ||
            albumTitle.isNotBlank() ||
            albumCoverUrl.isNotBlank() ||
            albumSongIds.isNotEmpty() ||
            inlineTrackTitle.isNotBlank() ||
            inlineTrackLyrics.isNotBlank() ||
            inlineNormalUrl.isNotBlank() ||
            inlineHighUrl.isNotBlank() ||
            inlineLosslessUrl.isNotBlank() ||
            inlineTrackCoverUrl.isNotBlank() ||
            inlineTrackVideoUrl.isNotBlank()

    fun toDraftJson(): JSONObject = JSONObject().apply {
        put("song_mode", songMode)
        put("song_title", songTitle)
        put("song_lyrics", songLyrics)
        put("lyrics_loaded_file_name", lyricsLoadedFileName)
        put("selected_genre_id", selectedGenreId)
        put("song_artist_credits", GovernanceDraftStore.creditsToJsonArray(songArtistCredits))
        put("normal_url", normalAudioUrl)
        put("normal_name", normalAudioName)
        put("high_url", highAudioUrl)
        put("high_name", highAudioName)
        put("lossless_url", losslessAudioUrl)
        put("lossless_name", losslessAudioName)
        put("audio_duration_ms", audioDurationMs)
        put("cover_url", coverUrl)
        put("short_video_url", shortVideoUrl)
        put("short_video_name", shortVideoName)
        put("short_video_duration_ms", shortVideoDurationMs)
        put("album_title", albumTitle)
        put("album_artist_id", albumArtistId)
        put("album_cover_url", albumCoverUrl)
        put("album_song_ids", JSONArray(albumSongIds))
        put("show_inline_track_uploader", showInlineTrackUploader)
        put("inline_track_title", inlineTrackTitle)
        put("inline_track_lyrics", inlineTrackLyrics)
        put("inline_track_lyrics_file", inlineTrackLyricsFile)
        put("inline_track_genre_id", inlineTrackGenreId)
        put("inline_track_credits", GovernanceDraftStore.creditsToJsonArray(inlineTrackCredits))
        put("inline_track_cover_url", inlineTrackCoverUrl)
        put("inline_track_video_url", inlineTrackVideoUrl)
        put("inline_track_video_name", inlineTrackVideoName)
        put("inline_track_video_duration_ms", inlineTrackVideoDurationMs)
        put("inline_normal_url", inlineNormalUrl)
        put("inline_normal_name", inlineNormalName)
        put("inline_high_url", inlineHighUrl)
        put("inline_high_name", inlineHighName)
        put("inline_lossless_url", inlineLosslessUrl)
        put("inline_lossless_name", inlineLosslessName)
        put("inline_duration_ms", inlineDurationMs)
    }

    fun restoreFromDraftJson(obj: JSONObject, validGenreIds: Set<String>) {
        songMode = obj.optBoolean("song_mode", songMode)
        songTitle = obj.optString("song_title", "")
        songLyrics = obj.optString("song_lyrics", "")
        lyricsLoadedFileName = obj.optString("lyrics_loaded_file_name", "")
        val savedGenre = obj.optString("selected_genre_id", "")
        if (savedGenre in validGenreIds) selectedGenreId = savedGenre
        songArtistCredits = obj.optCreditsList("song_artist_credits")
        normalAudioUrl = obj.optString("normal_url", "")
        normalAudioName = obj.optString("normal_name", "")
        highAudioUrl = obj.optString("high_url", "")
        highAudioName = obj.optString("high_name", "")
        losslessAudioUrl = obj.optString("lossless_url", "")
        losslessAudioName = obj.optString("lossless_name", "")
        audioDurationMs = obj.optLong("audio_duration_ms", 0L)
        coverUrl = obj.optString("cover_url", "")
        shortVideoUrl = obj.optString("short_video_url", "")
        shortVideoName = obj.optString("short_video_name", "")
        shortVideoDurationMs = obj.optLong("short_video_duration_ms", 0L)
        albumTitle = obj.optString("album_title", "")
        albumArtistId = obj.optString("album_artist_id", "")
        albumCoverUrl = obj.optString("album_cover_url", "")
        albumSongIds = obj.optStringList("album_song_ids")
        showInlineTrackUploader = obj.optBoolean("show_inline_track_uploader", false)
        inlineTrackTitle = obj.optString("inline_track_title", "")
        inlineTrackLyrics = obj.optString("inline_track_lyrics", "")
        inlineTrackLyricsFile = obj.optString("inline_track_lyrics_file", "")
        val savedInlineGenre = obj.optString("inline_track_genre_id", "")
        if (savedInlineGenre in validGenreIds) inlineTrackGenreId = savedInlineGenre
        inlineTrackCredits = obj.optCreditsList("inline_track_credits")
        inlineTrackCoverUrl = obj.optString("inline_track_cover_url", "")
        inlineTrackVideoUrl = obj.optString("inline_track_video_url", "")
        inlineTrackVideoName = obj.optString("inline_track_video_name", "")
        inlineTrackVideoDurationMs = obj.optLong("inline_track_video_duration_ms", 0L)
        inlineNormalUrl = obj.optString("inline_normal_url", "")
        inlineNormalName = obj.optString("inline_normal_name", "")
        inlineHighUrl = obj.optString("inline_high_url", "")
        inlineHighName = obj.optString("inline_high_name", "")
        inlineLosslessUrl = obj.optString("inline_lossless_url", "")
        inlineLosslessName = obj.optString("inline_lossless_name", "")
        inlineDurationMs = obj.optLong("inline_duration_ms", 0L)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PublisherGovernanceSection(
    user: User?,
    summaries: List<PublisherAnalyticsSummary>,
    submissions: List<CatalogSubmission>,
    catalogOptions: GovernanceCatalogOptions,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
    onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia> = { Result.failure(UnsupportedOperationException()) },
    onReadLyrics: suspend (Uri) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
    onSubmitSong: suspend (publisherId: String, artistId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<String>,
    onUpdateSong: suspend (songId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long?, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<Unit> = { _, _, _, _, _, _, _, _, _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onSubmitAlbum: suspend (publisherId: String, artistId: String, title: String, coverUrl: String, songIds: List<String>) -> Result<String>,
    onUpdateAlbum: suspend (albumId: String, publisherId: String, artistId: String, title: String, coverUrl: String, songIds: List<String>) -> Result<Unit> = { _, _, _, _, _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onUpdatePublisherName: (publisherId: String, newName: String) -> Unit,
    onDeleteSong: suspend (songId: String, title: String) -> Result<Unit> = { _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    artistReports: List<FeedbackReport> = emptyList(),
    onResolveArtistReport: suspend (reportId: String, replyNote: String) -> Result<Unit> = { _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onSelectSubSection: ((PublisherSubSection) -> Unit)? = null,
    onEnsurePublisherArtist: suspend (publisherId: String, customArtistName: String, fallbackCoverUrl: String) -> Result<Artist> = { _, _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onOpenArtistProfile: (String) -> Unit = {},
    chartSongs: List<Song> = emptyList(),
    onPlaySong: (Song, List<Song>) -> Unit = { _, _ -> },
    onUpdatePublisherLogo: (publisherId: String, name: String, logoUrl: String) -> Unit = { _, _, _ -> },
    initialSongMode: Boolean = true,
    selectedSubSection: PublisherSubSection? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val baseCheck = PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS)
    if (baseCheck is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, baseCheck))
        return
    }
    if (summaries.isEmpty()) {
        RoleGateNotice(stringResource(R.string.gov_no_linked_pub))
        return
    }

    val selectedPub = summaries.first()
    val genreOptions = remember(catalogOptions.genres) {
        catalogOptions.genres.ifEmpty { DEFAULT_GENRES }
    }
    val state = remember(selectedPub.publisherId) {
        PublisherGovernanceState(
            initialPubName = selectedPub.publisherName,
            initialGenreId = genreOptions.first().first,
            initialSongMode = initialSongMode
        )
    }
    val draftKey = "pub_${selectedPub.publisherId}"
    LaunchedEffect(selectedPub.publisherId) {
        val saved = GovernanceDraftStore.readJson(context, GovernanceDraftStore.PREFS_PUBLISHER, draftKey)
        if (saved != null) {
            state.restoreFromDraftJson(saved, genreOptions.map { it.first }.toSet())
            if (state.hasDraftContent()) {
                state.showRestoredDraftBanner = true
            }
        }
        state.draftHydrated = true
    }
    LaunchedEffect(
        state.draftHydrated,
        draftKey,
        state.songMode,
        state.songTitle,
        state.songLyrics,
        state.lyricsLoadedFileName,
        state.selectedGenreId,
        state.songArtistCredits,
        state.normalAudioUrl,
        state.normalAudioName,
        state.highAudioUrl,
        state.highAudioName,
        state.losslessAudioUrl,
        state.losslessAudioName,
        state.audioDurationMs,
        state.coverUrl,
        state.shortVideoUrl,
        state.shortVideoName,
        state.shortVideoDurationMs,
        state.albumTitle,
        state.albumArtistId,
        state.albumCoverUrl,
        state.albumSongIds,
        state.showInlineTrackUploader,
        state.inlineTrackTitle,
        state.inlineTrackLyrics,
        state.inlineTrackLyricsFile,
        state.inlineTrackGenreId,
        state.inlineTrackCredits,
        state.inlineTrackCoverUrl,
        state.inlineTrackVideoUrl,
        state.inlineTrackVideoName,
        state.inlineTrackVideoDurationMs,
        state.inlineNormalUrl,
        state.inlineNormalName,
        state.inlineHighUrl,
        state.inlineHighName,
        state.inlineLosslessUrl,
        state.inlineLosslessName,
        state.inlineDurationMs
    ) {
        if (!state.draftHydrated) return@LaunchedEffect
        delay(250L)
        if (state.hasDraftContent()) {
            GovernanceDraftStore.writeJson(context, GovernanceDraftStore.PREFS_PUBLISHER, draftKey, state.toDraftJson())
        } else {
            state.showRestoredDraftBanner = false
            GovernanceDraftStore.clear(context, GovernanceDraftStore.PREFS_PUBLISHER, draftKey)
        }
    }
    val audioPreviewState = rememberGovernanceAudioPreviewState()
    val artistOptions = remember(catalogOptions.artists, state.createdArtists) {
        (catalogOptions.artists + state.createdArtists).distinctBy { it.id }
    }

    val resolveOrCreatePublisherArtist: suspend (String, String) -> Result<Artist> = { typedName, fallbackCover ->
        val clean = typedName.trim()
        val exact = if (clean.isNotBlank()) ArtistSearchMatcher.findExactMatch(clean, artistOptions) else null
        if (exact != null) {
            Result.success(exact)
        } else {
            onEnsurePublisherArtist(selectedPub.publisherId, clean, fallbackCover).onSuccess { created ->
                state.createdArtists = (state.createdArtists + created).distinctBy { it.id }
            }
        }
    }

    val handleCreateArtistFromQuery: (String, (Artist) -> Unit) -> Unit = { typedName, onCreated ->
        scope.launch {
            val activeCover = if (selectedSubSection == PublisherSubSection.SUBMIT_ALBUM) state.albumCoverUrl else state.coverUrl
            resolveOrCreatePublisherArtist(typedName, activeCover).onSuccess { created ->
                onCreated(created)
            }
        }
    }

    val showOverviewCard = selectedSubSection == null || selectedSubSection == PublisherSubSection.OVERVIEW
    val showSubmitCard = selectedSubSection == null ||
        selectedSubSection == PublisherSubSection.SUBMIT_SONG ||
        selectedSubSection == PublisherSubSection.SUBMIT_ALBUM
    val showSubmissionsCard = selectedSubSection == null || selectedSubSection == PublisherSubSection.SUBMISSIONS
    val showReportsCard = selectedSubSection == null || selectedSubSection == PublisherSubSection.ARTIST_REPORTS
    val startEditSong: (CatalogSubmission) -> Unit = { sub ->
        val matchedSong = catalogOptions.songs.firstOrNull { it.id == sub.id }
        state.songMode = true
        state.editingSongId = sub.id
        state.songTitle = matchedSong?.title ?: sub.title
        state.songTitleError = null
        state.selectedGenreId = (matchedSong?.genreID ?: sub.genreId).takeIf { it.isNotBlank() } ?: genreOptions.first().first
        state.coverUrl = matchedSong?.coverUrl?.ifBlank { sub.coverUrl } ?: sub.coverUrl
        state.shortVideoUrl = matchedSong?.shortVideoUrl?.ifBlank { sub.shortVideoUrl } ?: sub.shortVideoUrl
        state.shortVideoName = if (state.shortVideoUrl.isNotBlank()) "Canvas" else ""
        state.shortVideoDurationMs = 0L
        state.shortVideoError = null
        state.songLyrics = matchedSong?.lyrics?.ifBlank { sub.lyrics } ?: sub.lyrics
        state.lyricsLoadedFileName = ""
        val prefillNormal = (matchedSong?.audioUrls?.normal ?: sub.audioUrls.normal).ifBlank { "" }
        val prefillHigh = (matchedSong?.audioUrls?.high ?: sub.audioUrls.high).ifBlank {
            if (prefillNormal.isBlank() && (matchedSong?.audioUrls?.lossless ?: sub.audioUrls.lossless).isBlank()) {
                matchedSong?.audioUrl?.ifBlank { sub.audioUrl } ?: sub.audioUrl
            } else ""
        }
        val prefillLossless = (matchedSong?.audioUrls?.lossless ?: sub.audioUrls.lossless).ifBlank { "" }
        state.normalAudioUrl = prefillNormal
        state.normalAudioName = if (prefillNormal.isNotBlank()) "128k" else ""
        state.highAudioUrl = prefillHigh
        state.highAudioName = if (prefillHigh.isNotBlank()) "320k" else ""
        state.losslessAudioUrl = prefillLossless
        state.losslessAudioName = if (prefillLossless.isNotBlank()) "Lossless" else ""
        state.audioDurationMs = (matchedSong?.duration ?: sub.durationMs).coerceAtLeast(0L)
        state.songArtistCredits = sub.artistCredits.ifEmpty { matchedSong?.resolvedArtistCredits().orEmpty() }
        onSelectSubSection?.invoke(PublisherSubSection.SUBMIT_SONG)
    }
    val startEditAlbum: (CatalogSubmission) -> Unit = { sub ->
        val matchedAlbum = catalogOptions.albums.firstOrNull { it.id == sub.id }
        state.songMode = false
        state.editingAlbumId = sub.id
        state.albumTitle = matchedAlbum?.title ?: sub.title
        state.albumTitleError = null
        state.albumArtistId = (matchedAlbum?.artistId ?: sub.artistId).trim()
        state.albumCoverUrl = matchedAlbum?.coverUrl?.ifBlank { sub.coverUrl } ?: sub.coverUrl
        state.albumSongIds = sub.songIds.ifEmpty { matchedAlbum?.songIds.orEmpty() }
            .ifEmpty { sub.albumTracks.map { it.id } }
        onSelectSubSection?.invoke(PublisherSubSection.SUBMIT_ALBUM)
    }
    val openPlayerWithSong: (Song, List<Song>) -> Unit = { song, queue ->
        audioPreviewState.stop()
        onPlaySong(song, queue)
    }
    val recordEditedSong: (CatalogSubmission) -> Unit = { sub ->
        state.recentlyEditedSongs = (listOf(sub) + state.recentlyEditedSongs.filterNot { it.id == sub.id }).take(10)
    }
    val recordEditedAlbum: (CatalogSubmission) -> Unit = { sub ->
        state.recentlyEditedAlbums = (listOf(sub) + state.recentlyEditedAlbums.filterNot { it.id == sub.id }).take(10)
    }
    val activeSongMode = when (selectedSubSection) {
        PublisherSubSection.SUBMIT_SONG -> true
        PublisherSubSection.SUBMIT_ALBUM -> false
        else -> state.songMode
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (showOverviewCard) {
            PublisherOverviewTabContent(
                state = state,
                selectedPub = selectedPub,
                userUid = user?.uid.orEmpty(),
                publisherLogoUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                    user?.representedPublishers?.firstOrNull { it.id == selectedPub.publisherId }?.logoUrl,
                    user?.effectiveAvatarUrl
                ),
                submissions = submissions,
                catalogOptions = catalogOptions,
                onEditSong = startEditSong,
                onEditAlbum = startEditAlbum,
                onPlaySong = openPlayerWithSong,
                onRequestDeleteSong = { songId, title -> state.pendingDeleteSong = songId to title }
            )
        }

        if (showSubmitCard) {
            GovernanceSectionCard(title = stringResource(R.string.gov_pub_submit_header)) {
                if (state.showRestoredDraftBanner) {
                    GovernanceRestoredDraftBanner(
                        onClearDraft = {
                            state.resetSongForm()
                            state.resetInlineTrackForm()
                            state.resetAlbumForm()
                            state.showRestoredDraftBanner = false
                            GovernanceDraftStore.clear(context, GovernanceDraftStore.PREFS_PUBLISHER, draftKey)
                        }
                    )
                }
                if (selectedPub.status != PublisherStatus.ACTIVE) {
                    RoleGateNotice(stringResource(R.string.gov_pub_suspended_notice))
                }
                if (selectedSubSection == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GovernanceChip(
                            label = stringResource(R.string.gov_artist_song_tab),
                            selected = activeSongMode,
                            onClick = { state.songMode = true }
                        )
                        GovernanceChip(
                            label = stringResource(R.string.gov_artist_album_tab),
                            selected = !activeSongMode,
                            onClick = { state.songMode = false }
                        )
                    }
                }
                if (activeSongMode) {
                    PublisherSubmitSongTabContent(
                        state = state,
                        selectedPub = selectedPub,
                        artistOptions = artistOptions,
                        genreOptions = genreOptions,
                        onUploadImage = onUploadImage,
                        onUploadAudio = onUploadAudio,
                        onUploadShortVideo = onUploadShortVideo,
                        onReadLyrics = onReadLyrics,
                        onSubmitSong = onSubmitSong,
                        onUpdateSong = onUpdateSong,
                        onSongEdited = recordEditedSong,
                        onEditSong = startEditSong,
                        onCreateArtistFromQuery = handleCreateArtistFromQuery,
                        onResolveOrCreateArtist = resolveOrCreatePublisherArtist
                    )
                } else {
                    PublisherSubmitAlbumTabContent(
                        state = state,
                        selectedPub = selectedPub,
                        artistOptions = artistOptions,
                        genreOptions = genreOptions,
                        submissions = submissions,
                        catalogSongs = catalogOptions.songs,
                        audioPreviewState = audioPreviewState,
                        onUploadImage = onUploadImage,
                        onUploadAudio = onUploadAudio,
                        onUploadShortVideo = onUploadShortVideo,
                        onReadLyrics = onReadLyrics,
                        onSubmitSong = onSubmitSong,
                        onSubmitAlbum = onSubmitAlbum,
                        onUpdateAlbum = onUpdateAlbum,
                        onAlbumEdited = recordEditedAlbum,
                        onEditAlbum = startEditAlbum,
                        onCreateArtistFromQuery = handleCreateArtistFromQuery,
                        onResolveOrCreateArtist = resolveOrCreatePublisherArtist
                    )
                }
            }
        }

        if (showSubmissionsCard) {
            PublisherSubmissionsTabContent(
                state = state,
                selectedPub = selectedPub,
                submissions = submissions,
                genreOptions = genreOptions,
                audioPreviewState = audioPreviewState,
                onEditSong = startEditSong,
                onEditAlbum = startEditAlbum,
                onPlaySong = openPlayerWithSong,
                onRequestDeleteSong = { songId, title -> state.pendingDeleteSong = songId to title }
            )
        }

        if (showReportsCard) {
            PublisherArtistReportsTabContent(
                reports = artistReports,
                submissions = submissions,
                onEditReportedSong = { report ->
                    val targetSub = submissions.firstOrNull { it.type == "song" && it.id == report.relatedSongId }
                    if (targetSub != null) startEditSong(targetSub)
                },
                onRequestResolve = { report ->
                    state.pendingResolveReport = report
                    state.resolveReportReply = ""
                }
            )
        }
    }

    state.pendingDeleteSong?.let { (songId, songTitle) ->
        AlertDialog(
            onDismissRequest = { state.pendingDeleteSong = null },
            title = { Text(stringResource(R.string.gov_pub_delete_song_confirm_title, songTitle), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.gov_pub_delete_song_confirm_body, songTitle)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.pendingDeleteSong = null
                        scope.launch { onDeleteSong(songId, songTitle) }
                    }
                ) {
                    Text(stringResource(R.string.gov_pub_delete_song_btn), color = GrandSoniqError, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingDeleteSong = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
            containerColor = GrandSoniqPanel,
            titleContentColor = GrandSoniqTextPrimary,
            textContentColor = GrandSoniqTextMuted
        )
    }

    state.pendingResolveReport?.let { report ->
        AlertDialog(
            onDismissRequest = { state.pendingResolveReport = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_pub_report_resolve_title),
                    color = GrandSoniqTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                GovernanceField(
                    value = state.resolveReportReply,
                    onValueChange = { state.resolveReportReply = it },
                    label = stringResource(R.string.gov_pub_report_reply_hint),
                    singleLine = false
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val reply = state.resolveReportReply.trim()
                        state.pendingResolveReport = null
                        scope.launch { onResolveArtistReport(report.id, reply) }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.gov_pub_report_mark_resolved),
                        color = GrandSoniqAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingResolveReport = null }) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }
}

private data class PublisherCatalogOverviewRow(
    val key: String,
    val itemId: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val status: ModerationStatus,
    val metric: Long,
    val audioUrl: String = "",
    val durationMs: Long = 0L,
    val trackIds: List<String> = emptyList(),
    val tracks: List<Song> = emptyList()
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PublisherOverviewTabContent(
    state: PublisherGovernanceState,
    selectedPub: PublisherAnalyticsSummary,
    userUid: String,
    publisherLogoUrl: String = "",
    submissions: List<CatalogSubmission>,
    catalogOptions: GovernanceCatalogOptions,
    onEditSong: (CatalogSubmission) -> Unit,
    onEditAlbum: (CatalogSubmission) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onRequestDeleteSong: (songId: String, title: String) -> Unit
) {
    val songCoverLookup = remember(submissions, catalogOptions.songs) {
        buildMap {
            catalogOptions.songs.forEach { song ->
                if (song.coverUrl.isNotBlank()) put(song.id, song.coverUrl)
            }
            submissions.filter { it.type == "song" && it.coverUrl.isNotBlank() }.forEach { sub ->
                put(sub.id, sub.coverUrl)
            }
        }
    }
    val submissionByKey = remember(submissions) {
        submissions.associateBy { "${it.type}_${it.id}" }
    }
    val ownPlaylists = remember(catalogOptions.playlists, userUid) {
        if (userUid.isBlank()) emptyList() else catalogOptions.playlists.filter { it.ownerId == userUid }
    }
    val ownAlbums = remember(submissions) { submissions.filter { it.type == "album" } }
    val ownSongs = remember(submissions) { submissions.filter { it.type == "song" } }

    GovernanceSectionCard(title = selectedPub.publisherName) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            PublisherAvatar(
                name = selectedPub.publisherName,
                logoUrl = publisherLogoUrl,
                size = 40.dp
            )
            StatusBadge(
                label = stringResource(selectedPub.status.displayNameRes),
                isPositive = selectedPub.status == PublisherStatus.ACTIVE,
                isError = selectedPub.status != PublisherStatus.ACTIVE
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GovernanceKpiTile(stringResource(R.string.gov_kpi_plays), selectedPub.totalSongPlays.toString(), Modifier.weight(1f))
            GovernanceKpiTile(stringResource(R.string.gov_kpi_songs), selectedPub.totalSongs.toString(), Modifier.weight(1f))
            GovernanceKpiTile(stringResource(R.string.gov_kpi_approved), selectedPub.approvedSongs.toString(), Modifier.weight(1f))
            GovernanceKpiTile(stringResource(R.string.gov_kpi_pending), selectedPub.pendingSongs.toString(), Modifier.weight(1f))
            GovernanceKpiTile(stringResource(R.string.gov_kpi_albums), selectedPub.totalAlbums.toString(), Modifier.weight(1f))
        }
        if (selectedPub.status != PublisherStatus.ACTIVE) {
            RoleGateNotice(stringResource(R.string.gov_pub_suspended_notice))
        }
    }

    val overviewCount = ownAlbums.size + ownPlaylists.size + ownSongs.size
    val numberFormatter = remember { NumberFormat.getNumberInstance(Locale.US) }

    GovernanceSectionCard(title = stringResource(R.string.gov_pub_overview_catalog_title, overviewCount)) {
        GovernanceField(
            value = state.overviewSearchQuery,
            onValueChange = {
                state.overviewSearchQuery = it
                state.overviewPage = 0
            },
            label = stringResource(R.string.gov_pub_overview_search_hint)
        )
        val allTabLabel = stringResource(R.string.gov_pub_catalog_all, overviewCount)
        val albumTabLabel = stringResource(R.string.gov_pub_catalog_albums, ownAlbums.size)
        val playlistTabLabel = stringResource(R.string.gov_pub_catalog_playlists, ownPlaylists.size)
        val songTabLabel = stringResource(R.string.gov_pub_catalog_songs, ownSongs.size)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val tabs = listOf(
                "all" to allTabLabel,
                "album" to albumTabLabel,
                "playlist" to playlistTabLabel,
                "song" to songTabLabel
            )
            tabs.forEach { (key, label) ->
                GovernanceChip(
                    label = label,
                    selected = state.overviewCatalogTab == key,
                    onClick = {
                        state.overviewCatalogTab = key
                        state.overviewPage = 0
                    }
                )
            }
        }
        val ownSongIds = remember(ownSongs) { ownSongs.mapTo(mutableSetOf()) { it.id } }
        val songLookup = remember(submissions, catalogOptions.songs) {
            buildMap {
                catalogOptions.songs.forEach { song -> put(song.id, song) }
                submissions.filter { it.type == "song" }.forEach { sub ->
                    val existing = get(sub.id)
                    put(
                        sub.id,
                        Song(
                            id = sub.id,
                            title = sub.title.ifBlank { existing?.title.orEmpty() },
                            artistId = sub.artistId.ifBlank { existing?.artistId.orEmpty() },
                            artistName = sub.artistName.ifBlank { existing?.artistName.orEmpty() },
                            publisherId = sub.publisherId.ifBlank { existing?.publisherId.orEmpty() },
                            coverUrl = sub.coverUrl.ifBlank { existing?.coverUrl.orEmpty() },
                            audioUrl = sub.audioUrl.ifBlank { existing?.audioUrl.orEmpty() },
                            audioUrls = if (sub.audioUrls.bestFallbackUrl().isNotBlank()) sub.audioUrls else (existing?.audioUrls ?: AudioUrls()),
                            duration = if (sub.durationMs > 0L) sub.durationMs else (existing?.duration ?: 0L),
                            moderationStatus = sub.moderationStatus
                        )
                    )
                }
            }
        }
        val combinedRows = remember(state.overviewCatalogTab, ownAlbums, ownPlaylists, ownSongs, songCoverLookup, songLookup) {
            val songsByAlbumId = songLookup.values.filter { it.albumId.isNotBlank() }.groupBy { it.albumId }
            buildList {
                if (state.overviewCatalogTab == "all" || state.overviewCatalogTab == "album") {
                    ownAlbums.forEach { alb ->
                        val resolvedAlbumTracks = buildList {
                            val seen = mutableSetOf<String>()
                            alb.albumTracks.forEach { preview ->
                                val base = songLookup[preview.id]
                                val songObj = Song(
                                    id = preview.id,
                                    title = preview.title.ifBlank { base?.title.orEmpty() },
                                    artistName = preview.artistName.ifBlank { base?.artistName.orEmpty() },
                                    publisherId = base?.publisherId ?: alb.publisherId,
                                    albumId = alb.id,
                                    coverUrl = preview.coverUrl.ifBlank { base?.coverUrl.orEmpty() },
                                    audioUrl = preview.audioUrl.ifBlank { base?.audioUrl.orEmpty() },
                                    audioUrls = base?.audioUrls ?: AudioUrls(),
                                    duration = if (preview.durationMs > 0L) preview.durationMs else (base?.duration ?: 0L),
                                    moderationStatus = base?.moderationStatus ?: alb.moderationStatus
                                )
                                if (seen.add(songObj.id)) add(songObj)
                            }
                            alb.songIds.forEach { sid ->
                                songLookup[sid]?.let { s -> if (seen.add(s.id)) add(s) }
                            }
                            songsByAlbumId[alb.id].orEmpty().forEach { s ->
                                if (seen.add(s.id)) add(s)
                            }
                        }
                        val fallbackAlbumCover = alb.coverUrl.ifBlank {
                            resolvedAlbumTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
                                ?: alb.songIds.firstNotNullOfOrNull { songCoverLookup[it] }.orEmpty()
                        }
                        val trackCount = maxOf(alb.songIds.size, resolvedAlbumTracks.size)
                        add(
                            PublisherCatalogOverviewRow(
                                key = "alb_${alb.id}",
                                itemId = alb.id,
                                kind = "ALBUM",
                                title = alb.title,
                                subtitle = alb.artistName,
                                coverUrl = fallbackAlbumCover,
                                status = alb.moderationStatus,
                                metric = trackCount.toLong(),
                                trackIds = alb.songIds.ifEmpty { resolvedAlbumTracks.map { it.id } },
                                tracks = resolvedAlbumTracks
                            )
                        )
                    }
                }
                if (state.overviewCatalogTab == "all" || state.overviewCatalogTab == "playlist") {
                    ownPlaylists.forEach { pl ->
                        val resolvedPlTracks = pl.songIds.mapNotNull { songLookup[it] }
                        val fallbackPlaylistCover = pl.coverUrl.ifBlank {
                            resolvedPlTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
                                ?: pl.songIds.firstNotNullOfOrNull { songCoverLookup[it] }.orEmpty()
                        }
                        add(
                            PublisherCatalogOverviewRow(
                                key = "pl_${pl.id}",
                                itemId = pl.id,
                                kind = "PLAYLIST",
                                title = pl.name,
                                subtitle = "",
                                coverUrl = fallbackPlaylistCover,
                                status = ModerationStatus.APPROVED,
                                metric = pl.songIds.size.toLong(),
                                trackIds = pl.songIds,
                                tracks = resolvedPlTracks
                            )
                        )
                    }
                }
                if (state.overviewCatalogTab == "all" || state.overviewCatalogTab == "song") {
                    ownSongs.forEach { s ->
                        add(
                            PublisherCatalogOverviewRow(
                                key = "song_${s.id}",
                                itemId = s.id,
                                kind = "SONG",
                                title = s.title,
                                subtitle = s.artistName,
                                coverUrl = s.coverUrl,
                                status = s.moderationStatus,
                                metric = s.playCount,
                                audioUrl = s.audioUrls.bestFallbackUrl(s.audioUrl),
                                durationMs = s.durationMs
                            )
                        )
                    }
                }
            }
        }
        val filteredRows = remember(combinedRows, state.overviewSearchQuery) {
            val q = state.overviewSearchQuery.trim().lowercase()
            if (q.isEmpty()) combinedRows
            else combinedRows.filter {
                it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q)
            }
        }
        val totalOverviewPages = ((filteredRows.size + PUB_PAGE_SIZE - 1) / PUB_PAGE_SIZE).coerceAtLeast(1)
        val safeOverviewPage = state.overviewPage.coerceIn(0, totalOverviewPages - 1)
        val pagedOverviewRows = remember(filteredRows, safeOverviewPage) {
            filteredRows.drop(safeOverviewPage * PUB_PAGE_SIZE).take(PUB_PAGE_SIZE)
        }
        if (filteredRows.isEmpty()) {
            Text(stringResource(R.string.gov_pub_catalog_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
        }
        pagedOverviewRows.forEach { row ->
            val isSongRow = row.kind == "SONG"
            val isAlbumRow = row.kind == "ALBUM"
            val isContainerRow = isAlbumRow || row.kind == "PLAYLIST"
            val isExpanded = isContainerRow && state.expandedOverviewId == row.key
            var rowMenuExpanded by remember(row.key) { mutableStateOf(false) }

            GovernanceItemCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = isContainerRow || (isSongRow && row.audioUrl.isNotBlank())
                            ) {
                                if (isContainerRow) {
                                    state.expandedOverviewId = if (isExpanded) null else row.key
                                } else {
                                    songLookup[row.itemId]?.let { targetSong ->
                                        onPlaySong(targetSong, ownSongs.mapNotNull { songLookup[it.id] })
                                    }
                                }
                            }
                    ) {
                        GrandSoniqArtwork(
                            url = row.coverUrl,
                            modifier = Modifier.size(46.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = when (row.kind) {
                                "ALBUM" -> GrandSoniqIcons.Album
                                "PLAYLIST" -> GrandSoniqIcons.QueueMusic
                                else -> GrandSoniqIcons.MusicNote
                            }
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = row.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = GrandSoniqTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = buildList {
                                if (row.subtitle.isNotBlank()) add(row.subtitle)
                                when (row.kind) {
                                    "PLAYLIST" -> add(stringResource(R.string.gov_editor_playlist_tracks_count, row.metric.toInt()))
                                    "SONG" -> add(stringResource(R.string.gov_editor_plays_count, numberFormatter.format(row.metric)))
                                    else -> {
                                        add(stringResource(R.string.home_banner_badge_album))
                                        if (row.metric > 0L) {
                                            add(stringResource(R.string.gov_editor_album_tracks_count, row.metric.toInt()))
                                        }
                                    }
                                }
                            }.joinToString(" · ")
                            Text(meta, fontSize = 11.sp, color = GrandSoniqTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (row.kind != "PLAYLIST") {
                            StatusBadge(
                                label = stringResource(row.status.displayNameRes),
                                isPositive = row.status == ModerationStatus.APPROVED,
                                isError = row.status == ModerationStatus.REJECTED || row.status == ModerationStatus.REMOVED
                            )
                        }
                        if (isContainerRow) {
                            Icon(
                                imageVector = GrandSoniqIcons.ChevronDown,
                                contentDescription = null,
                                tint = GrandSoniqTextMuted,
                                modifier = Modifier
                                    .size(18.dp)
                                    .rotate(if (isExpanded) 180f else 0f)
                            )
                        }
                        if (isSongRow || isAlbumRow) {
                            Box {
                                IconButton(
                                    onClick = { rowMenuExpanded = true },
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
                                    expanded = rowMenuExpanded,
                                    onDismissRequest = { rowMenuExpanded = false },
                                    containerColor = GrandSoniqPanel
                                ) {
                                    if (isSongRow && row.audioUrl.isNotBlank()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_play), color = GrandSoniqTextPrimary, fontSize = 13.sp) },
                                            onClick = {
                                                rowMenuExpanded = false
                                                songLookup[row.itemId]?.let { targetSong ->
                                                    onPlaySong(targetSong, ownSongs.mapNotNull { songLookup[it.id] })
                                                }
                                            }
                                        )
                                    }
                                    if (row.status != ModerationStatus.REMOVED) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.gov_edit_item), color = GrandSoniqTextPrimary, fontSize = 13.sp) },
                                            onClick = {
                                                rowMenuExpanded = false
                                                val key = if (isAlbumRow) "album_${row.itemId}" else "song_${row.itemId}"
                                                submissionByKey[key]?.let { sub ->
                                                    if (isAlbumRow) onEditAlbum(sub) else onEditSong(sub)
                                                }
                                            }
                                        )
                                    }
                                    if (isSongRow) {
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
                                                rowMenuExpanded = false
                                                onRequestDeleteSong(row.itemId, row.title)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (isExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GrandSoniqBackground)
                                .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (row.tracks.isEmpty()) {
                                Text(
                                    text = stringResource(
                                        if (row.kind == "PLAYLIST") R.string.playlist_empty_songs else R.string.album_empty_songs
                                    ),
                                    fontSize = 11.sp,
                                    color = GrandSoniqTextMuted
                                )
                            } else {
                                row.tracks.forEachIndexed { idx, track ->
                                    val trackAudioUrl = track.audioUrls.bestFallbackUrl(track.audioUrl)
                                    val canEditOrDeleteTrack = track.publisherId == selectedPub.publisherId || track.id in ownSongIds
                                    var trackMenuExpanded by remember("tr_${row.key}_${track.id}") { mutableStateOf(false) }
                                    if (idx > 0) HorizontalDivider(color = GrandSoniqDivider)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = trackAudioUrl.isNotBlank()) {
                                                onPlaySong(track, row.tracks)
                                            }
                                    ) {
                                        GrandSoniqArtwork(
                                            url = track.coverUrl.ifBlank { row.coverUrl },
                                            modifier = Modifier.size(34.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            fallbackIcon = GrandSoniqIcons.MusicNote
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${idx + 1}. ${track.title}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = GrandSoniqTextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val trackMeta = buildList {
                                                if (track.artistName.isNotBlank()) add(track.artistName)
                                                if (track.duration > 0L) add(formatGovernanceDuration(track.duration))
                                            }.joinToString(" · ")
                                            if (trackMeta.isNotBlank()) {
                                                Text(
                                                    text = trackMeta,
                                                    fontSize = 10.sp,
                                                    color = GrandSoniqTextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (canEditOrDeleteTrack || trackAudioUrl.isNotBlank()) {
                                            Box {
                                                IconButton(
                                                    onClick = { trackMenuExpanded = true },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = GrandSoniqIcons.MoreVert,
                                                        contentDescription = stringResource(R.string.common_more_options),
                                                        tint = GrandSoniqTextMuted,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                DropdownMenu(
                                                    expanded = trackMenuExpanded,
                                                    onDismissRequest = { trackMenuExpanded = false },
                                                    containerColor = GrandSoniqPanel
                                                ) {
                                                    if (trackAudioUrl.isNotBlank()) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.common_play), color = GrandSoniqTextPrimary, fontSize = 13.sp) },
                                                            onClick = {
                                                                trackMenuExpanded = false
                                                                onPlaySong(track, row.tracks)
                                                            }
                                                        )
                                                    }
                                                    if (canEditOrDeleteTrack) {
                                                        submissionByKey["song_${track.id}"]?.let { trackSub ->
                                                            if (trackSub.moderationStatus != ModerationStatus.REMOVED) {
                                                                DropdownMenuItem(
                                                                    text = { Text(stringResource(R.string.gov_edit_item), color = GrandSoniqTextPrimary, fontSize = 13.sp) },
                                                                    onClick = {
                                                                        trackMenuExpanded = false
                                                                        onEditSong(trackSub)
                                                                    }
                                                                )
                                                            }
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
                                                                trackMenuExpanded = false
                                                                onRequestDeleteSong(track.id, track.title)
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
                    }
                }
            }
        }
        GovernancePaginationBar(
            currentPage = safeOverviewPage,
            totalPages = totalOverviewPages,
            totalItems = filteredRows.size,
            onPageChange = { state.overviewPage = it }
        )
    }
}

@Composable
private fun PublisherSubmitSongTabContent(
    state: PublisherGovernanceState,
    selectedPub: PublisherAnalyticsSummary,
    artistOptions: List<Artist>,
    genreOptions: List<Pair<String, String>>,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
    onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia>,
    onReadLyrics: suspend (Uri) -> Result<String>,
    onSubmitSong: suspend (publisherId: String, artistId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<String>,
    onUpdateSong: suspend (songId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long?, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<Unit>,
    onSongEdited: (CatalogSubmission) -> Unit = {},
    onEditSong: (CatalogSubmission) -> Unit = {},
    onCreateArtistFromQuery: (String, (Artist) -> Unit) -> Unit,
    onResolveOrCreateArtist: suspend (String, String) -> Result<Artist>
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var activeAudioPickTierName by rememberSaveable { mutableStateOf(state.activeAudioPickTier.name) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingMedia = true
                try {
                    onUploadImage(uri, CloudinaryMediaFolders.CATALOG_COVERS).onSuccess { state.coverUrl = it }
                } finally {
                    state.isUploadingMedia = false
                }
            }
        }
    }
    val shortVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingVideo = true
                state.shortVideoError = null
                try {
                    onUploadShortVideo(uri)
                        .onSuccess { media ->
                            state.shortVideoUrl = media.url
                            state.shortVideoName = media.displayName
                            state.shortVideoDurationMs = media.durationMs
                            state.shortVideoError = null
                        }
                        .onFailure { err ->
                            state.shortVideoError = err.localizedMessage
                                ?: resources.getString(R.string.gov_canvas_upload_failed)
                        }
                } finally {
                    state.isUploadingVideo = false
                }
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val targetTier = AudioQuality.entries.firstOrNull { it.name == activeAudioPickTierName } ?: AudioQuality.HIGH
            scope.launch {
                state.uploadingTiers = state.uploadingTiers + targetTier
                try {
                    onUploadAudio(uri).onSuccess { media ->
                        when (targetTier) {
                            AudioQuality.NORMAL -> {
                                state.normalAudioUrl = media.url
                                state.normalAudioName = media.displayName
                            }
                            AudioQuality.HIGH -> {
                                state.highAudioUrl = media.url
                                state.highAudioName = media.displayName
                            }
                            AudioQuality.LOSSLESS -> {
                                state.losslessAudioUrl = media.url
                                state.losslessAudioName = media.displayName
                            }
                        }
                        if (media.durationMs > 0L) {
                            state.audioDurationMs = media.durationMs
                        }
                    }
                } finally {
                    state.uploadingTiers = state.uploadingTiers - targetTier
                }
            }
        }
    }
    val lyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isReadingLyrics = true
                try {
                    onReadLyrics(uri).onSuccess { loaded ->
                        state.songLyrics = loaded
                        state.lyricsLoadedFileName = queryGovernancePickedDisplayName(context, uri)
                    }
                } finally {
                    state.isReadingLyrics = false
                }
            }
        }
    }

    val currentAudioTiers = AudioTierUploadInput(
        normalUrl = state.normalAudioUrl,
        highUrl = state.highAudioUrl,
        losslessUrl = state.losslessAudioUrl
    )
    val primaryAudioName = listOf(state.highAudioName, state.normalAudioName, state.losslessAudioName)
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
    val songArtistsDisplay = remember(state.songArtistCredits, artistOptions, state.songPendingArtistQuery, selectedPub.publisherName) {
        val performing = state.songArtistCredits.filter { it.role.isPerforming }.ifEmpty { state.songArtistCredits }
        val names = performing.mapNotNull { c -> artistOptions.firstOrNull { it.id == c.artistId }?.name }.toMutableList()
        state.songPendingArtistQuery.split(',', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { typed ->
                if (names.none { it.equals(typed, ignoreCase = true) }) {
                    names += typed
                }
            }
        names.ifEmpty { listOf(selectedPub.publisherName) }.joinToString(", ")
    }
    val selectedGenreName = genreOptions.firstOrNull { it.first == state.selectedGenreId }?.second ?: state.selectedGenreId

    SongSubmissionPreviewCard(
        title = state.songTitle,
        artistName = songArtistsDisplay,
        genreName = selectedGenreName,
        albumName = null,
        coverUrl = state.coverUrl,
        durationMs = state.audioDurationMs,
        audioDisplayName = primaryAudioName,
        hasShortVideo = state.shortVideoUrl.isNotBlank()
    )
    GovernanceField(
        value = state.songTitle,
        onValueChange = { state.songTitle = it },
        label = stringResource(R.string.gov_song_title_label)
    )
    ParticipatingArtistsPicker(
        label = stringResource(R.string.gov_participating_artists_label),
        allArtists = artistOptions,
        selectedArtistIds = state.songArtistCredits.map { it.artistId },
        allowReorderPrimary = true,
        onSelectedArtistIdsChange = {},
        selectedCredits = state.songArtistCredits,
        onSelectedCreditsChange = { state.songArtistCredits = it },
        onPendingQueryChange = { state.songPendingArtistQuery = it },
        resetQueryNonce = state.songArtistResetNonce,
        onCreateArtistFromQuery = { typedName ->
            onCreateArtistFromQuery(typedName) { created ->
                val role = if (state.songArtistCredits.none { it.role == SongArtistRole.MAIN }) {
                    SongArtistRole.MAIN
                } else {
                    SongArtistRole.FEATURED
                }
                if (state.songArtistCredits.none { it.artistId == created.id }) {
                    state.songArtistCredits = state.songArtistCredits + SongArtistCredit(
                        artistId = created.id,
                        role = role,
                        position = state.songArtistCredits.size + 1
                    )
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
                selected = state.selectedGenreId == gid,
                onClick = { state.selectedGenreId = gid }
            )
        }
    }
    OutlinedButton(
        onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        enabled = !state.isUploadingMedia && !state.isUploadingVideo,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
    }
    UploadedImageDemoCard(
        imageUrl = state.coverUrl,
        label = stringResource(R.string.gov_pick_cover_btn),
        onClear = { state.coverUrl = "" }
    )
    ShortVideoCanvasPicker(
        shortVideoUrl = state.shortVideoUrl,
        durationMs = state.shortVideoDurationMs,
        displayName = state.shortVideoName,
        isUploading = state.isUploadingVideo,
        errorMessage = state.shortVideoError,
        onPickVideo = {
            state.shortVideoError = null
            runCatching {
                shortVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }.onFailure { err ->
                state.shortVideoError = err.localizedMessage
                    ?: resources.getString(R.string.cloudinary_err_video_unreadable)
            }
        },
        onClearVideo = {
            state.shortVideoUrl = ""
            state.shortVideoName = ""
            state.shortVideoDurationMs = 0L
            state.shortVideoError = null
        }
    )
    AudioTierUploadSlots(
        normalUrl = state.normalAudioUrl,
        normalName = state.normalAudioName,
        highUrl = state.highAudioUrl,
        highName = state.highAudioName,
        losslessUrl = state.losslessAudioUrl,
        losslessName = state.losslessAudioName,
        isUploading = state.isAnyAudioUploading,
        uploadingTier = state.uploadingTiers.firstOrNull(),
        uploadingTiers = state.uploadingTiers,
        onPickTier = { tier ->
            activeAudioPickTierName = tier.name
            state.activeAudioPickTier = tier
            runCatching { audioPicker.launch(arrayOf("audio/*")) }
        },
        onClearTier = { tier ->
            when (tier) {
                AudioQuality.NORMAL -> { state.normalAudioUrl = ""; state.normalAudioName = "" }
                AudioQuality.HIGH -> { state.highAudioUrl = ""; state.highAudioName = "" }
                AudioQuality.LOSSLESS -> { state.losslessAudioUrl = ""; state.losslessAudioName = "" }
            }
        }
    )
    LyricsInputWithFileUpload(
        lyrics = state.songLyrics,
        onLyricsChange = {
            state.songLyrics = it
            if (it.isBlank()) state.lyricsLoadedFileName = ""
        },
        loadedFileName = state.lyricsLoadedFileName,
        isReading = state.isReadingLyrics,
        onPickLyricsFile = { lyricsPicker.launch(arrayOf("*/*")) }
    )
    val primaryArtist = remember(state.songArtistCredits, artistOptions) {
        val mainId = state.songArtistCredits.firstOrNull { it.role == SongArtistRole.MAIN }?.artistId
            ?: state.songArtistCredits.firstOrNull()?.artistId
        mainId?.let { aid -> artistOptions.firstOrNull { it.id == aid } }
    }
    val primaryArtistName = primaryArtist?.name?.takeIf { it.isNotBlank() } ?: selectedPub.publisherName
    val primaryArtistCoverFallback = remember(primaryArtist) {
        primaryArtist?.avatarUrl?.trim()?.ifBlank { primaryArtist.coverUrl.trim() }.orEmpty()
    }
    val performSongSubmit: (String) -> Unit = { resolvedCover ->
        scope.launch {
            state.isResolvingArtists = true
            try {
                var submitCredits = state.songArtistCredits
                val pendingNames = state.songPendingArtistQuery.split(',', ';')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                for (name in pendingNames) {
                    val created = onResolveOrCreateArtist(name, resolvedCover).getOrElse { return@launch }
                    val role = if (submitCredits.none { it.role == SongArtistRole.MAIN }) {
                        SongArtistRole.MAIN
                    } else {
                        SongArtistRole.FEATURED
                    }
                    if (submitCredits.none { it.artistId == created.id }) {
                        submitCredits = submitCredits + SongArtistCredit(
                            artistId = created.id,
                            role = role,
                            position = submitCredits.size + 1
                        )
                    }
                }
                if (submitCredits.isEmpty()) {
                    val defaultArtist = onResolveOrCreateArtist("", resolvedCover).getOrElse { return@launch }
                    submitCredits = listOf(
                        SongArtistCredit(artistId = defaultArtist.id, role = SongArtistRole.MAIN, position = 1)
                    )
                }
                state.songArtistCredits = submitCredits
                val submitArtistIds = submitCredits.map { it.artistId }
                val primaryId = submitCredits.firstOrNull { it.role == SongArtistRole.MAIN }?.artistId
                    ?: submitArtistIds.firstOrNull().orEmpty()
                val editId = state.editingSongId
                if (editId != null) {
                    onUpdateSong(
                        editId,
                        state.songTitle,
                        state.selectedGenreId,
                        currentAudioTiers,
                        resolvedCover,
                        state.songLyrics,
                        state.audioDurationMs.takeIf { it > 0L },
                        submitArtistIds,
                        state.shortVideoUrl,
                        submitCredits
                    ).onSuccess {
                        onSongEdited(
                            CatalogSubmission(
                                id = editId,
                                type = "song",
                                title = state.songTitle.trim(),
                                publisherId = selectedPub.publisherId,
                                artistId = primaryId,
                                artistName = primaryArtistName,
                                coverUrl = resolvedCover,
                                audioUrl = currentAudioTiers.primaryFallbackUrl(),
                                audioUrls = AudioUrls(
                                    normal = currentAudioTiers.normalUrl,
                                    high = currentAudioTiers.highUrl,
                                    lossless = currentAudioTiers.losslessUrl
                                ),
                                lyrics = state.songLyrics,
                                durationMs = state.audioDurationMs,
                                genreId = state.selectedGenreId,
                                artistCredits = submitCredits,
                                shortVideoUrl = state.shortVideoUrl
                            )
                        )
                        state.resetSongForm()
                    }
                } else {
                    onSubmitSong(
                        selectedPub.publisherId,
                        primaryId,
                        state.songTitle,
                        state.selectedGenreId,
                        currentAudioTiers,
                        resolvedCover,
                        state.songLyrics,
                        state.audioDurationMs,
                        submitArtistIds,
                        state.shortVideoUrl,
                        submitCredits
                    ).onSuccess { state.resetSongForm() }
                }
            } finally {
                state.isResolvingArtists = false
            }
        }
    }

    if (!state.songTitleError.isNullOrBlank()) {
        Text(
            text = state.songTitleError.orEmpty(),
            color = GrandSoniqError,
            fontSize = 12.sp
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PrimaryActionButton(
            text = stringResource(if (state.editingSongId != null) R.string.gov_pub_edit_song_btn else R.string.gov_submit_song_btn),
            enabled = selectedPub.status == PublisherStatus.ACTIVE &&
                (state.editingSongId != null || currentAudioTiers.hasAnyUrl) &&
                !state.isUploadingMedia &&
                !state.isAnyAudioUploading &&
                !state.isUploadingVideo &&
                !state.isResolvingArtists,
            onClick = {
                if (state.songTitle.trim().isBlank()) {
                    state.songTitleError = resources.getString(R.string.gov_err_song_title_required)
                    return@PrimaryActionButton
                }
                state.songTitleError = null
                if (state.coverUrl.isBlank() && state.editingSongId == null) {
                    state.showMissingCoverConfirm = true
                } else {
                    performSongSubmit(state.coverUrl)
                }
            },
            modifier = Modifier.weight(1f)
        )
        if (state.editingSongId != null) {
            OutlinedButton(
                onClick = { state.resetSongForm() },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
        }
    }

    if (state.recentlyEditedSongs.isNotEmpty()) {
        HorizontalDivider(color = GrandSoniqDivider.copy(alpha = 0.6f))
        PickerLabelText(stringResource(R.string.gov_pub_recent_edited_songs, state.recentlyEditedSongs.size))
        state.recentlyEditedSongs.forEach { edited ->
            GovernanceItemCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditSong(edited) }
                ) {
                    GrandSoniqArtwork(
                        url = edited.coverUrl,
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(8.dp),
                        fallbackIcon = GrandSoniqIcons.MusicNote
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = edited.title,
                            color = GrandSoniqTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (edited.artistName.isNotBlank()) {
                            Text(
                                text = edited.artistName,
                                color = GrandSoniqTextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.gov_edit_item),
                        color = GrandSoniqAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (state.showMissingCoverConfirm) {
        AlertDialog(
            onDismissRequest = { state.showMissingCoverConfirm = false },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_missing_cover_confirm_title),
                    color = GrandSoniqTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (primaryArtistCoverFallback.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GrandSoniqArtwork(
                                url = primaryArtistCoverFallback,
                                modifier = Modifier.size(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                fallbackIcon = GrandSoniqIcons.Person
                            )
                            Text(
                                text = stringResource(R.string.gov_missing_cover_confirm_body, primaryArtistName),
                                color = GrandSoniqTextMuted,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.gov_missing_cover_no_artist_body),
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    state.showMissingCoverConfirm = false
                    performSongSubmit(primaryArtistCoverFallback)
                }) {
                    Text(
                        text = stringResource(R.string.gov_confirm_ok),
                        color = GrandSoniqAccent,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { state.showMissingCoverConfirm = false }) {
                    Text(
                        text = stringResource(R.string.gov_confirm_cancel),
                        color = GrandSoniqTextMuted
                    )
                }
            }
        )
    }
}

@Composable
private fun PublisherSubmitAlbumTabContent(
    state: PublisherGovernanceState,
    selectedPub: PublisherAnalyticsSummary,
    artistOptions: List<Artist>,
    genreOptions: List<Pair<String, String>>,
    submissions: List<CatalogSubmission>,
    catalogSongs: List<Song>,
    audioPreviewState: GovernanceAudioPreviewState,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadAudio: suspend (Uri) -> Result<UploadedAudioMedia>,
    onUploadShortVideo: suspend (Uri) -> Result<UploadedVideoMedia>,
    onReadLyrics: suspend (Uri) -> Result<String>,
    onSubmitSong: suspend (publisherId: String, artistId: String, title: String, genreId: String, audioTiers: AudioTierUploadInput, coverUrl: String, lyrics: String, durationMs: Long, participatingArtistIds: List<String>, shortVideoUrl: String, artistCredits: List<SongArtistCredit>) -> Result<String>,
    onSubmitAlbum: suspend (publisherId: String, artistId: String, title: String, coverUrl: String, songIds: List<String>) -> Result<String>,
    onUpdateAlbum: suspend (albumId: String, publisherId: String, artistId: String, title: String, coverUrl: String, songIds: List<String>) -> Result<Unit> = { _, _, _, _, _, _ ->
        Result.failure(UnsupportedOperationException())
    },
    onAlbumEdited: (CatalogSubmission) -> Unit = {},
    onEditAlbum: (CatalogSubmission) -> Unit = {},
    onCreateArtistFromQuery: (String, (Artist) -> Unit) -> Unit,
    onResolveOrCreateArtist: suspend (String, String) -> Result<Artist>
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var inlineActiveAudioTierName by rememberSaveable { mutableStateOf(state.inlineActiveAudioTier.name) }
    val albumCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingMedia = true
                try {
                    onUploadImage(uri, CloudinaryMediaFolders.CATALOG_COVERS).onSuccess { state.albumCoverUrl = it }
                } finally {
                    state.isUploadingMedia = false
                }
            }
        }
    }
    val inlineTrackCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.inlineUploadingMedia = true
                try {
                    onUploadImage(uri, CloudinaryMediaFolders.CATALOG_COVERS).onSuccess { state.inlineTrackCoverUrl = it }
                } finally {
                    state.inlineUploadingMedia = false
                }
            }
        }
    }
    val inlineTrackVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.inlineUploadingVideo = true
                state.inlineTrackVideoError = null
                try {
                    onUploadShortVideo(uri)
                        .onSuccess { media ->
                            state.inlineTrackVideoUrl = media.url
                            state.inlineTrackVideoName = media.displayName
                            state.inlineTrackVideoDurationMs = media.durationMs
                            state.inlineTrackVideoError = null
                        }
                        .onFailure { err ->
                            state.inlineTrackVideoError = err.localizedMessage
                                ?: resources.getString(R.string.gov_canvas_upload_failed)
                        }
                } finally {
                    state.inlineUploadingVideo = false
                }
            }
        }
    }
    val inlineTrackAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val targetTier = AudioQuality.entries.firstOrNull { it.name == inlineActiveAudioTierName } ?: AudioQuality.HIGH
            scope.launch {
                state.inlineUploadingTiers = state.inlineUploadingTiers + targetTier
                try {
                    onUploadAudio(uri).onSuccess { media ->
                        when (targetTier) {
                            AudioQuality.NORMAL -> {
                                state.inlineNormalUrl = media.url
                                state.inlineNormalName = media.displayName
                            }
                            AudioQuality.HIGH -> {
                                state.inlineHighUrl = media.url
                                state.inlineHighName = media.displayName
                            }
                            AudioQuality.LOSSLESS -> {
                                state.inlineLosslessUrl = media.url
                                state.inlineLosslessName = media.displayName
                            }
                        }
                        if (media.durationMs > 0L) state.inlineDurationMs = media.durationMs
                    }
                } finally {
                    state.inlineUploadingTiers = state.inlineUploadingTiers - targetTier
                }
            }
        }
    }
    val inlineTrackLyricsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                state.inlineReadingLyrics = true
                try {
                    onReadLyrics(uri).onSuccess { loaded ->
                        state.inlineTrackLyrics = loaded
                        state.inlineTrackLyricsFile = queryGovernancePickedDisplayName(context, uri)
                    }
                } finally {
                    state.inlineReadingLyrics = false
                }
            }
        }
    }

    val submittedOwnSongs = remember(submissions, selectedPub.publisherId) {
        submissions
            .filter { it.type == "song" }
            .map { sub ->
                Song(
                    id = sub.id,
                    title = sub.title,
                    artistId = sub.artistId,
                    artistName = sub.artistName,
                    publisherId = sub.publisherId.ifBlank { selectedPub.publisherId },
                    coverUrl = sub.coverUrl,
                    audioUrl = sub.audioUrl,
                    audioUrls = sub.audioUrls,
                    duration = sub.durationMs,
                    moderationStatus = sub.moderationStatus
                )
            }
    }
    val publisherSongsForAlbum = remember(catalogSongs, submittedOwnSongs, state.createdAlbumSongs, selectedPub.publisherId) {
        val combined = (state.createdAlbumSongs + submittedOwnSongs + catalogSongs).distinctBy { it.id }
        val own = combined.filter { it.publisherId == selectedPub.publisherId }
        val others = combined.filter { it.publisherId != selectedPub.publisherId }
        own + others
    }
    val autoAlbumCover = remember(state.albumCoverUrl, state.albumSongIds, publisherSongsForAlbum) {
        state.albumCoverUrl.ifBlank {
            state.albumSongIds.firstNotNullOfOrNull { sid ->
                publisherSongsForAlbum.firstOrNull { it.id == sid }?.coverUrl?.takeIf(String::isNotBlank)
            }.orEmpty()
        }
    }
    val albumArtistName = remember(state.albumArtistId, artistOptions) {
        artistOptions.firstOrNull { it.id == state.albumArtistId }?.name.orEmpty()
    }

    AlbumSubmissionPreviewCard(
        title = state.albumTitle,
        artistName = albumArtistName,
        coverUrl = autoAlbumCover
    )
    GovernanceField(
        value = state.albumTitle,
        onValueChange = { state.albumTitle = it },
        label = stringResource(R.string.gov_album_title_label)
    )
    ArtistAutocompleteField(
        artists = artistOptions,
        label = stringResource(R.string.gov_artist_picker_label),
        selectedArtistId = state.albumArtistId,
        clearQueryOnPick = false,
        showSelectedPreview = false,
        showLeadingSearchIcon = false,
        onPendingQueryChange = { state.albumPendingArtistQuery = it },
        resetQueryNonce = state.albumArtistResetNonce,
        onSelectArtist = { art ->
            state.albumArtistId = art.id
            state.albumPendingArtistQuery = ""
            if (state.inlineTrackCredits.isEmpty()) {
                state.inlineTrackCredits = listOf(SongArtistCredit(artistId = art.id, role = SongArtistRole.MAIN, position = 1))
            }
        },
        onCreateArtistFromQuery = { typedName ->
            onCreateArtistFromQuery(typedName) { created ->
                state.albumArtistId = created.id
                state.albumPendingArtistQuery = ""
                if (state.inlineTrackCredits.isEmpty()) {
                    state.inlineTrackCredits = listOf(SongArtistCredit(artistId = created.id, role = SongArtistRole.MAIN, position = 1))
                }
            }
        }
    )
    OutlinedButton(
        onClick = { albumCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        enabled = !state.isUploadingMedia,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
    }
    UploadedImageDemoCard(
        imageUrl = state.albumCoverUrl,
        label = stringResource(R.string.gov_pick_cover_btn),
        onClear = { state.albumCoverUrl = "" }
    )
    SongMultiPickerBlock(
        label = stringResource(R.string.gov_album_song_picker_label, state.albumSongIds.size),
        songs = publisherSongsForAlbum,
        selectedSongIds = state.albumSongIds,
        onSelectedSongIdsChange = { state.albumSongIds = it },
        allowReorder = true,
        audioPreviewState = audioPreviewState
    )
    OutlinedButton(
        onClick = { state.showInlineTrackUploader = !state.showInlineTrackUploader },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(
                if (state.showInlineTrackUploader) R.string.gov_album_upload_inline_close
                else R.string.gov_album_upload_inline_toggle
            ),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = GrandSoniqAccent
        )
    }
    if (state.showInlineTrackUploader) {
        val inlineTiers = AudioTierUploadInput(
            normalUrl = state.inlineNormalUrl,
            highUrl = state.inlineHighUrl,
            losslessUrl = state.inlineLosslessUrl
        )
        GovernanceItemCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GovernanceField(
                    value = state.inlineTrackTitle,
                    onValueChange = { state.inlineTrackTitle = it },
                    label = stringResource(R.string.gov_song_title_label)
                )
                ParticipatingArtistsPicker(
                    label = stringResource(R.string.gov_participating_artists_label),
                    allArtists = artistOptions,
                    selectedArtistIds = state.inlineTrackCredits.map { it.artistId },
                    allowReorderPrimary = true,
                    onSelectedArtistIdsChange = {},
                    selectedCredits = state.inlineTrackCredits,
                    onSelectedCreditsChange = { state.inlineTrackCredits = it },
                    onPendingQueryChange = { state.inlinePendingArtistQuery = it },
                    resetQueryNonce = state.inlineArtistResetNonce,
                    onCreateArtistFromQuery = { typedName ->
                        onCreateArtistFromQuery(typedName) { created ->
                            val role = if (state.inlineTrackCredits.none { it.role == SongArtistRole.MAIN }) {
                                SongArtistRole.MAIN
                            } else {
                                SongArtistRole.FEATURED
                            }
                            if (state.inlineTrackCredits.none { it.artistId == created.id }) {
                                state.inlineTrackCredits = state.inlineTrackCredits + SongArtistCredit(
                                    artistId = created.id,
                                    role = role,
                                    position = state.inlineTrackCredits.size + 1
                                )
                            }
                        }
                    }
                )
                PickerLabelText(stringResource(R.string.gov_genre_picker_label))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(genreOptions, key = { "inline_${it.first}" }) { (gid, gname) ->
                        GovernanceChip(
                            label = gname,
                            selected = state.inlineTrackGenreId == gid,
                            onClick = { state.inlineTrackGenreId = gid }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { inlineTrackCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !state.inlineUploadingMedia && !state.inlineUploadingVideo,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                }
                UploadedImageDemoCard(
                    imageUrl = state.inlineTrackCoverUrl,
                    label = stringResource(R.string.gov_pick_cover_btn),
                    onClear = { state.inlineTrackCoverUrl = "" }
                )
                ShortVideoCanvasPicker(
                    shortVideoUrl = state.inlineTrackVideoUrl,
                    durationMs = state.inlineTrackVideoDurationMs,
                    displayName = state.inlineTrackVideoName,
                    isUploading = state.inlineUploadingVideo,
                    errorMessage = state.inlineTrackVideoError,
                    onPickVideo = {
                        state.inlineTrackVideoError = null
                        runCatching {
                            inlineTrackVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }.onFailure { err ->
                            state.inlineTrackVideoError = err.localizedMessage
                                ?: resources.getString(R.string.cloudinary_err_video_unreadable)
                        }
                    },
                    onClearVideo = {
                        state.inlineTrackVideoUrl = ""
                        state.inlineTrackVideoName = ""
                        state.inlineTrackVideoDurationMs = 0L
                        state.inlineTrackVideoError = null
                    }
                )
                AudioTierUploadSlots(
                    normalUrl = state.inlineNormalUrl,
                    normalName = state.inlineNormalName,
                    highUrl = state.inlineHighUrl,
                    highName = state.inlineHighName,
                    losslessUrl = state.inlineLosslessUrl,
                    losslessName = state.inlineLosslessName,
                    isUploading = state.isAnyInlineAudioUploading,
                    uploadingTier = state.inlineUploadingTiers.firstOrNull(),
                    uploadingTiers = state.inlineUploadingTiers,
                    onPickTier = { tier ->
                        inlineActiveAudioTierName = tier.name
                        state.inlineActiveAudioTier = tier
                        runCatching { inlineTrackAudioPicker.launch(arrayOf("audio/*")) }
                    },
                    onClearTier = { tier ->
                        when (tier) {
                            AudioQuality.NORMAL -> { state.inlineNormalUrl = ""; state.inlineNormalName = "" }
                            AudioQuality.HIGH -> { state.inlineHighUrl = ""; state.inlineHighName = "" }
                            AudioQuality.LOSSLESS -> { state.inlineLosslessUrl = ""; state.inlineLosslessName = "" }
                        }
                    }
                )
                LyricsInputWithFileUpload(
                    lyrics = state.inlineTrackLyrics,
                    onLyricsChange = {
                        state.inlineTrackLyrics = it
                        if (it.isBlank()) state.inlineTrackLyricsFile = ""
                    },
                    loadedFileName = state.inlineTrackLyricsFile,
                    isReading = state.inlineReadingLyrics,
                    onPickLyricsFile = { runCatching { inlineTrackLyricsPicker.launch(arrayOf("*/*")) } }
                )
                PrimaryActionButton(
                    text = stringResource(R.string.gov_album_upload_add_btn),
                    enabled = selectedPub.status == PublisherStatus.ACTIVE &&
                        state.inlineTrackTitle.isNotBlank() &&
                        inlineTiers.hasAnyUrl &&
                        !state.inlineUploadingMedia &&
                        !state.isAnyInlineAudioUploading &&
                        !state.inlineUploadingVideo &&
                        !state.isResolvingArtists,
                    onClick = {
                        scope.launch {
                            state.isResolvingArtists = true
                            try {
                                val resolvedCoverHint = state.inlineTrackCoverUrl.trim().ifBlank { state.albumCoverUrl.trim() }
                                var creditsToSend = state.inlineTrackCredits
                                val pendingNames = state.inlinePendingArtistQuery.split(',', ';')
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                for (name in pendingNames) {
                                    val created = onResolveOrCreateArtist(name, resolvedCoverHint).getOrElse { return@launch }
                                    val role = if (creditsToSend.none { it.role == SongArtistRole.MAIN }) {
                                        SongArtistRole.MAIN
                                    } else {
                                        SongArtistRole.FEATURED
                                    }
                                    if (creditsToSend.none { it.artistId == created.id }) {
                                        creditsToSend = creditsToSend + SongArtistCredit(
                                            artistId = created.id,
                                            role = role,
                                            position = creditsToSend.size + 1
                                        )
                                    }
                                }
                                if (creditsToSend.isEmpty()) {
                                    val fallbackArtistId = state.albumArtistId.trim()
                                    if (fallbackArtistId.isNotBlank()) {
                                        creditsToSend = listOf(SongArtistCredit(artistId = fallbackArtistId, role = SongArtistRole.MAIN, position = 1))
                                    } else {
                                        val createdAlbumArtist = onResolveOrCreateArtist(
                                            state.albumPendingArtistQuery.trim(),
                                            resolvedCoverHint
                                        ).getOrElse { return@launch }
                                        state.albumArtistId = createdAlbumArtist.id
                                        state.albumPendingArtistQuery = ""
                                        creditsToSend = listOf(SongArtistCredit(artistId = createdAlbumArtist.id, role = SongArtistRole.MAIN, position = 1))
                                    }
                                }
                                val artistIdsToSend = creditsToSend.map { it.artistId }
                                val primaryId = creditsToSend.firstOrNull { it.role == SongArtistRole.MAIN }?.artistId
                                    ?: artistIdsToSend.firstOrNull().orEmpty()
                                val primaryArt = artistOptions.firstOrNull { it.id == primaryId }
                                val resolvedTrackCover = state.inlineTrackCoverUrl.trim()
                                    .ifBlank { state.albumCoverUrl.trim() }
                                    .ifBlank {
                                        primaryArt?.avatarUrl?.trim()?.ifBlank { primaryArt.coverUrl.trim() }.orEmpty()
                                    }
                                val resolvedTrackArtistName = creditsToSend
                                    .filter { it.role.isPerforming }
                                    .ifEmpty { creditsToSend }
                                    .mapNotNull { c -> artistOptions.firstOrNull { it.id == c.artistId }?.name }
                                    .joinToString(", ")
                                    .ifBlank { albumArtistName }
                                onSubmitSong(
                                    selectedPub.publisherId,
                                    primaryId,
                                    state.inlineTrackTitle.trim(),
                                    state.inlineTrackGenreId,
                                    inlineTiers,
                                    resolvedTrackCover,
                                    state.inlineTrackLyrics,
                                    state.inlineDurationMs,
                                    artistIdsToSend,
                                    state.inlineTrackVideoUrl,
                                    creditsToSend
                                ).onSuccess { newSongId ->
                                    val newSong = Song(
                                        id = newSongId,
                                        title = state.inlineTrackTitle.trim(),
                                        artistId = primaryId,
                                        artistName = resolvedTrackArtistName,
                                        publisherId = selectedPub.publisherId,
                                        coverUrl = resolvedTrackCover,
                                        duration = state.inlineDurationMs,
                                        moderationStatus = ModerationStatus.PENDING
                                    )
                                    state.createdAlbumSongs = (state.createdAlbumSongs + newSong).distinctBy { it.id }
                                    if (newSongId.isNotBlank() && newSongId !in state.albumSongIds) {
                                        state.albumSongIds = state.albumSongIds + newSongId
                                    }
                                    state.resetInlineTrackForm()
                                }
                            } finally {
                                state.isResolvingArtists = false
                            }
                        }
                    }
                )
            }
        }
    }
    if (state.isUploadingMedia) {
        Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
    }
    if (!state.albumTitleError.isNullOrBlank()) {
        Text(
            text = state.albumTitleError.orEmpty(),
            color = GrandSoniqError,
            fontSize = 12.sp
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        PrimaryActionButton(
            text = stringResource(if (state.editingAlbumId != null) R.string.gov_pub_edit_album_btn else R.string.gov_submit_album_btn),
            enabled = selectedPub.status == PublisherStatus.ACTIVE && !state.isUploadingMedia && !state.isResolvingArtists,
            onClick = {
                if (state.albumTitle.trim().isBlank()) {
                    state.albumTitleError = resources.getString(R.string.gov_err_album_title_required)
                    return@PrimaryActionButton
                }
                state.albumTitleError = null
                val editAlbumId = state.editingAlbumId
                val resolvedCover = state.albumCoverUrl.ifBlank { autoAlbumCover }
                scope.launch {
                    state.isResolvingArtists = true
                    try {
                        val resolvedAlbumArtistId = if (state.albumArtistId.isNotBlank()) {
                            state.albumArtistId
                        } else {
                            val created = onResolveOrCreateArtist(
                                state.albumPendingArtistQuery.trim(),
                                resolvedCover
                            ).getOrElse { return@launch }
                            state.albumArtistId = created.id
                            state.albumPendingArtistQuery = ""
                            created.id
                        }
                        val resolvedAlbumArtistName = artistOptions.firstOrNull { it.id == resolvedAlbumArtistId }?.name
                            .orEmpty()
                            .ifBlank { albumArtistName }
                        if (editAlbumId != null) {
                            onUpdateAlbum(
                                editAlbumId,
                                selectedPub.publisherId,
                                resolvedAlbumArtistId,
                                state.albumTitle.trim(),
                                resolvedCover,
                                state.albumSongIds
                            ).onSuccess {
                                onAlbumEdited(
                                    CatalogSubmission(
                                        id = editAlbumId,
                                        type = "album",
                                        title = state.albumTitle.trim(),
                                        publisherId = selectedPub.publisherId,
                                        artistId = resolvedAlbumArtistId,
                                        artistName = resolvedAlbumArtistName,
                                        coverUrl = resolvedCover,
                                        songIds = state.albumSongIds
                                    )
                                )
                                state.resetAlbumForm()
                            }
                        } else {
                            onSubmitAlbum(
                                selectedPub.publisherId,
                                resolvedAlbumArtistId,
                                state.albumTitle.trim(),
                                resolvedCover,
                                state.albumSongIds
                            ).onSuccess { state.resetAlbumForm() }
                        }
                    } finally {
                        state.isResolvingArtists = false
                    }
                }
            },
            modifier = Modifier.weight(1f)
        )
        if (state.editingAlbumId != null) {
            OutlinedButton(
                onClick = { state.resetAlbumForm() },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
        }
    }

    if (state.recentlyEditedAlbums.isNotEmpty()) {
        HorizontalDivider(color = GrandSoniqDivider.copy(alpha = 0.6f))
        PickerLabelText(stringResource(R.string.gov_pub_recent_edited_albums, state.recentlyEditedAlbums.size))
        state.recentlyEditedAlbums.forEach { edited ->
            GovernanceItemCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditAlbum(edited) }
                ) {
                    GrandSoniqArtwork(
                        url = edited.coverUrl,
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(8.dp),
                        fallbackIcon = GrandSoniqIcons.Album
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = edited.title,
                            color = GrandSoniqTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.gov_editor_album_tracks_count, edited.songIds.size),
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        text = stringResource(R.string.gov_edit_item),
                        color = GrandSoniqAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun PublisherArtistReportsTabContent(
    reports: List<FeedbackReport>,
    submissions: List<CatalogSubmission>,
    onEditReportedSong: (FeedbackReport) -> Unit,
    onRequestResolve: (FeedbackReport) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    GovernanceSectionCard(title = stringResource(R.string.gov_pub_reports_header, reports.size)) {
        if (reports.isEmpty()) {
            Text(
                text = stringResource(R.string.gov_pub_reports_empty),
                fontSize = 12.sp,
                color = GrandSoniqTextMuted
            )
        } else {
            reports.forEach { report ->
                val matchedSong = submissions.firstOrNull { it.type == "song" && it.id == report.relatedSongId }
                var menuExpanded by remember(report.id) { mutableStateOf(false) }
                GovernanceItemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            GrandSoniqArtwork(
                                url = matchedSong?.coverUrl.orEmpty(),
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.MusicNote
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = report.title.ifBlank { matchedSong?.title.orEmpty() },
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StatusBadge(
                                        label = stringResource(report.status.displayNameRes),
                                        isPositive = report.status == ReportStatus.RESOLVED
                                    )
                                    if (report.createdAt > 0L) {
                                        Text(
                                            text = dateFormat.format(Date(report.createdAt)),
                                            color = GrandSoniqTextMuted,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(28.dp)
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
                                    if (matchedSong != null && matchedSong.moderationStatus != ModerationStatus.REMOVED) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.gov_pub_report_edit_song),
                                                    color = GrandSoniqTextPrimary,
                                                    fontSize = 13.sp
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onEditReportedSong(report)
                                            }
                                        )
                                    }
                                    if (report.status != ReportStatus.RESOLVED) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.gov_pub_report_mark_resolved),
                                                    color = GrandSoniqAccent,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onRequestResolve(report)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        if (report.content.isNotBlank()) {
                            Text(
                                text = report.content,
                                color = GrandSoniqTextPrimary.copy(alpha = 0.9f),
                                fontSize = 12.sp
                            )
                        }
                        if (report.adminReply.isNotBlank()) {
                            Text(
                                text = report.adminReply,
                                color = GrandSoniqAccent,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PublisherSubmissionsTabContent(
    state: PublisherGovernanceState,
    selectedPub: PublisherAnalyticsSummary,
    submissions: List<CatalogSubmission>,
    genreOptions: List<Pair<String, String>>,
    audioPreviewState: GovernanceAudioPreviewState,
    onEditSong: (CatalogSubmission) -> Unit,
    onEditAlbum: (CatalogSubmission) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onRequestDeleteSong: (songId: String, title: String) -> Unit
) {
    val pendingSubmissions = remember(submissions) {
        submissions.filter { it.moderationStatus == ModerationStatus.PENDING }
    }
    val approvedSubmissions = remember(submissions) {
        submissions.filter { it.moderationStatus == ModerationStatus.APPROVED }
    }
    val rejectedSubmissions = remember(submissions) {
        submissions.filter {
            it.moderationStatus == ModerationStatus.REJECTED || it.moderationStatus == ModerationStatus.REMOVED
        }
    }
    val visibleSubmissions = remember(
        submissions,
        pendingSubmissions,
        approvedSubmissions,
        rejectedSubmissions,
        state.selectedSubmissionTab
    ) {
        when (state.selectedSubmissionTab) {
            ModerationStatus.PENDING -> pendingSubmissions
            ModerationStatus.APPROVED -> approvedSubmissions
            ModerationStatus.REJECTED -> rejectedSubmissions
            else -> submissions
        }
    }
    val totalSubPages = ((visibleSubmissions.size + PUB_PAGE_SIZE - 1) / PUB_PAGE_SIZE).coerceAtLeast(1)
    val safeSubPage = state.submissionsPage.coerceIn(0, totalSubPages - 1)
    val pagedSubmissions = remember(visibleSubmissions, safeSubPage) {
        visibleSubmissions.drop(safeSubPage * PUB_PAGE_SIZE).take(PUB_PAGE_SIZE)
    }
    val genreMap = remember(genreOptions) { genreOptions.toMap() }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }

    GovernanceSectionCard(title = stringResource(R.string.gov_submissions_header, submissions.size)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GovernanceChip(
                label = stringResource(R.string.gov_submissions_all_filter, submissions.size),
                selected = state.selectedSubmissionTab == null,
                onClick = {
                    state.selectedSubmissionTab = null
                    state.submissionsPage = 0
                }
            )
            GovernanceChip(
                label = stringResource(R.string.gov_submissions_pending_header, pendingSubmissions.size),
                selected = state.selectedSubmissionTab == ModerationStatus.PENDING,
                onClick = {
                    state.selectedSubmissionTab = ModerationStatus.PENDING
                    state.submissionsPage = 0
                }
            )
            GovernanceChip(
                label = stringResource(R.string.gov_submissions_approved_header, approvedSubmissions.size),
                selected = state.selectedSubmissionTab == ModerationStatus.APPROVED,
                onClick = {
                    state.selectedSubmissionTab = ModerationStatus.APPROVED
                    state.submissionsPage = 0
                }
            )
            GovernanceChip(
                label = stringResource(R.string.gov_submissions_rejected_header, rejectedSubmissions.size),
                selected = state.selectedSubmissionTab == ModerationStatus.REJECTED,
                onClick = {
                    state.selectedSubmissionTab = ModerationStatus.REJECTED
                    state.submissionsPage = 0
                }
            )
        }
        if (visibleSubmissions.isEmpty()) {
            Text(
                text = if (state.selectedSubmissionTab == ModerationStatus.PENDING) {
                    stringResource(R.string.gov_submissions_pending_empty)
                } else {
                    stringResource(R.string.gov_queue_empty)
                },
                fontSize = 12.sp,
                color = GrandSoniqTextMuted
            )
        }
        pagedSubmissions.forEach { sub ->
            PublisherSubmissionDetailCard(
                sub = sub,
                publisherFallbackName = selectedPub.publisherName,
                genreLabel = genreMap[sub.genreId].orEmpty().ifBlank { sub.genreId },
                dateFormat = dateFormat,
                audioPreviewState = audioPreviewState,
                onEditSong = onEditSong,
                onEditAlbum = onEditAlbum,
                onPlaySong = onPlaySong,
                onRequestDeleteSong = onRequestDeleteSong
            )
        }
        GovernancePaginationBar(
            currentPage = safeSubPage,
            totalPages = totalSubPages,
            totalItems = visibleSubmissions.size,
            onPageChange = { state.submissionsPage = it }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PublisherSubmissionDetailCard(
    sub: CatalogSubmission,
    publisherFallbackName: String,
    genreLabel: String,
    dateFormat: SimpleDateFormat,
    audioPreviewState: GovernanceAudioPreviewState,
    onEditSong: (CatalogSubmission) -> Unit,
    onEditAlbum: (CatalogSubmission) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onRequestDeleteSong: (songId: String, title: String) -> Unit
) {
    val typeBadgeLabel = stringResource(
        if (sub.type == "album") R.string.home_banner_badge_album else R.string.search_badge_song
    )
    var menuExpanded by remember(sub.id) { mutableStateOf(false) }
    GovernanceItemCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GrandSoniqArtwork(
                    url = sub.coverUrl.ifBlank { sub.albumTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
                    modifier = Modifier.size(56.dp),
                    shape = RoundedCornerShape(10.dp),
                    fallbackIcon = if (sub.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = sub.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = GrandSoniqTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        StatusBadge(
                            label = stringResource(sub.moderationStatus.displayNameRes),
                            isPositive = sub.moderationStatus == ModerationStatus.APPROVED,
                            isError = sub.moderationStatus == ModerationStatus.REJECTED || sub.moderationStatus == ModerationStatus.REMOVED
                        )
                        if (sub.type == "song" || sub.type == "album") {
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier.size(28.dp)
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
                                                if (sub.type == "album") onEditAlbum(sub) else onEditSong(sub)
                                            }
                                        )
                                    }
                                    if (sub.type == "song") {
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
                                                onRequestDeleteSong(sub.id, sub.title)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val metaParts = buildList {
                        add(typeBadgeLabel)
                        if (sub.type == "song" && genreLabel.isNotBlank()) add(genreLabel)
                        if (sub.type == "song" && sub.durationMs > 0L) add(formatGovernanceDuration(sub.durationMs))
                        if (sub.type == "album") add(stringResource(R.string.gov_editor_album_tracks_count, sub.albumTracks.size.coerceAtLeast(sub.songIds.size)))
                        if (sub.playCount > 0L) add(stringResource(R.string.gov_editor_plays_count, sub.playCount))
                        if (sub.createdAt > 0L) add(dateFormat.format(Date(sub.createdAt)))
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        fontSize = 11.sp,
                        color = GrandSoniqTextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val cleanArtistLine = sub.artistName.takeIf { it.isNotBlank() && !it.equals(publisherFallbackName, ignoreCase = true) }.orEmpty()
                    if (cleanArtistLine.isNotBlank() && sub.artistCredits.isEmpty()) {
                        Text(
                            text = cleanArtistLine,
                            fontSize = 12.sp,
                            color = GrandSoniqTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (sub.artistCredits.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sub.artistCredits.forEach { credit ->
                        val artistName = sub.artistCreditNames[credit.artistId]?.takeIf { it.isNotBlank() } ?: credit.artistId
                        val roleLabel = stringResource(credit.role.labelRes())
                        StatusBadge(
                            label = "$artistName · $roleLabel",
                            isPositive = credit.role == SongArtistRole.MAIN
                        )
                    }
                }
            }

            if (sub.type == "song") {
                val availableTiers = remember(sub.id, sub.audioUrl, sub.audioUrls) {
                    buildList {
                        if (sub.audioUrls.normal.isNotBlank()) add(AudioQuality.NORMAL to sub.audioUrls.normal)
                        val high = sub.audioUrls.high.ifBlank { sub.audioUrl }
                        if (high.isNotBlank()) add(AudioQuality.HIGH to high)
                        if (sub.audioUrls.lossless.isNotBlank()) add(AudioQuality.LOSSLESS to sub.audioUrls.lossless)
                    }
                }
                var selectedTier by remember(sub.id, availableTiers) {
                    mutableStateOf(
                        availableTiers.firstOrNull { it.first == AudioQuality.HIGH }?.first
                            ?: availableTiers.firstOrNull()?.first
                            ?: AudioQuality.HIGH
                    )
                }
                val previewAudioUrl = availableTiers.firstOrNull { it.first == selectedTier }?.second ?: sub.audioUrl
                val songAudioKey = "pub_sub_${sub.id}_${selectedTier.name}"

                if (availableTiers.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableTiers, key = { it.first.name }) { (tier, _) ->
                            val tierLabel = when (tier) {
                                AudioQuality.NORMAL -> stringResource(R.string.gov_tier_normal_short)
                                AudioQuality.HIGH -> stringResource(R.string.gov_tier_high_short)
                                AudioQuality.LOSSLESS -> stringResource(R.string.gov_tier_lossless_short)
                            }
                            GovernanceChip(
                                label = tierLabel,
                                selected = selectedTier == tier,
                                onClick = {
                                    val wasPlayingThis = audioPreviewState.activeAudioKey?.startsWith("pub_sub_${sub.id}_") == true
                                    selectedTier = tier
                                    val tierUrl = availableTiers.firstOrNull { it.first == tier }?.second.orEmpty()
                                    if (wasPlayingThis && tierUrl.isNotBlank()) {
                                        audioPreviewState.toggle("pub_sub_${sub.id}_${tier.name}", tierUrl)
                                    }
                                }
                            )
                        }
                    }
                }

                SubmissionAudioPreviewBar(
                    audioUrl = previewAudioUrl,
                    durationMs = if (audioPreviewState.activeAudioKey == songAudioKey && audioPreviewState.audioTotalMs > 0L) {
                        audioPreviewState.audioTotalMs
                    } else {
                        sub.durationMs
                    },
                    positionMs = if (audioPreviewState.activeAudioKey == songAudioKey) audioPreviewState.audioPosMs else 0L,
                    isActive = audioPreviewState.activeAudioKey == songAudioKey,
                    isPlaying = audioPreviewState.activeAudioKey == songAudioKey && audioPreviewState.isAudioPlaying,
                    isPreparing = audioPreviewState.activeAudioKey == songAudioKey && audioPreviewState.isAudioPreparing,
                    hasError = audioPreviewState.audioPreviewFailedKey == songAudioKey,
                    onTogglePlay = {
                        if (previewAudioUrl.isNotBlank()) {
                            val songObj = Song(
                                id = sub.id,
                                title = sub.title,
                                artistId = sub.artistId,
                                artistName = sub.artistName,
                                publisherId = sub.publisherId,
                                coverUrl = sub.coverUrl,
                                audioUrl = previewAudioUrl,
                                audioUrls = sub.audioUrls,
                                lyrics = sub.lyrics,
                                duration = sub.durationMs,
                                genreID = sub.genreId,
                                moderationStatus = sub.moderationStatus,
                                shortVideoUrl = sub.shortVideoUrl
                            )
                            onPlaySong(songObj, listOf(songObj))
                        }
                    },
                    onSeekTo = { audioPreviewState.seekTo(it) }
                )

                if (sub.lyrics.isNotBlank()) {
                    var showLyrics by remember(sub.id) { mutableStateOf(false) }
                    TextButton(
                        onClick = { showLyrics = !showLyrics },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gov_editor_lyrics_toggle),
                            color = GrandSoniqAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (showLyrics) {
                        Text(
                            text = sub.lyrics,
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(GrandSoniqBackground)
                                .padding(8.dp)
                        )
                    }
                }
            } else if (sub.albumTracks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(GrandSoniqBackground)
                        .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val albumSongQueue = remember(sub.id, sub.albumTracks) {
                        sub.albumTracks.map { tr ->
                            Song(
                                id = tr.id,
                                title = tr.title,
                                artistName = tr.artistName,
                                publisherId = sub.publisherId,
                                albumId = sub.id,
                                coverUrl = tr.coverUrl.ifBlank { sub.coverUrl },
                                audioUrl = tr.audioUrl,
                                duration = tr.durationMs,
                                moderationStatus = sub.moderationStatus
                            )
                        }
                    }
                    sub.albumTracks.forEachIndexed { idx, track ->
                        val trackSong = albumSongQueue[idx]
                        if (idx > 0) HorizontalDivider(color = GrandSoniqDivider)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = track.audioUrl.isNotBlank()) {
                                    onPlaySong(trackSong, albumSongQueue)
                                }
                        ) {
                            GrandSoniqArtwork(
                                url = track.coverUrl.ifBlank { sub.coverUrl },
                                modifier = Modifier.size(34.dp),
                                shape = RoundedCornerShape(6.dp),
                                fallbackIcon = GrandSoniqIcons.MusicNote
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}. ${track.title}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GrandSoniqTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val trackMeta = buildList {
                                    if (track.artistName.isNotBlank()) add(track.artistName)
                                    if (track.durationMs > 0L) add(formatGovernanceDuration(track.durationMs))
                                }.joinToString(" · ")
                                if (trackMeta.isNotBlank()) {
                                    Text(
                                        text = trackMeta,
                                        fontSize = 10.sp,
                                        color = GrandSoniqTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (track.audioUrl.isNotBlank()) {
                                IconButton(
                                    onClick = { onPlaySong(trackSong, albumSongQueue) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.Play,
                                        contentDescription = stringResource(R.string.gov_editor_play_audio),
                                        tint = GrandSoniqAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (sub.type == "album") {
                Text(
                    text = stringResource(R.string.album_empty_songs),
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
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Publisher Governance")
@Composable
private fun PublisherGovernanceSectionPreview() {
    val previewUser = User(
        uid = "pub_001",
        email = "publisher@grandsoniq.com",
        adminRoles = listOf(AdminRole.PUBLISHER),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            PublisherGovernanceSection(
                user = previewUser,
                summaries = listOf(
                    PublisherAnalyticsSummary(
                        publisherId = "p1",
                        publisherName = "M-TP Entertainment",
                        status = PublisherStatus.ACTIVE,
                        totalSongs = 20,
                        approvedSongs = 18,
                        pendingSongs = 2,
                        totalAlbums = 4,
                        totalSongPlays = 5_400_000L
                    )
                ),
                submissions = listOf(
                    CatalogSubmission(
                        id = "s_pub_1",
                        type = "song",
                        title = "Chúng Ta Của Tương Lai",
                        artistName = "Sơn Tùng M-TP",
                        genreId = "vpop",
                        durationMs = 248_000L,
                        audioUrls = AudioUrls(high = "https://example.com/demo.mp3"),
                        lyrics = "Liệu mai sau phai nhòa dần...",
                        artistCredits = listOf(
                            SongArtistCredit(artistId = "a1", role = SongArtistRole.MAIN),
                            SongArtistCredit(artistId = "a2", role = SongArtistRole.PRODUCER)
                        ),
                        artistCreditNames = mapOf("a1" to "Sơn Tùng M-TP", "a2" to "Onionn"),
                        moderationStatus = ModerationStatus.PENDING
                    ),
                    CatalogSubmission(
                        id = "s_pub_2",
                        type = "song",
                        title = "Đừng Làm Trái Tim Anh Đau",
                        artistName = "Sơn Tùng M-TP",
                        moderationStatus = ModerationStatus.APPROVED
                    ),
                    CatalogSubmission(
                        id = "s_pub_3",
                        type = "song",
                        title = "Bản Demo Thiếu Metadata",
                        artistName = "Sơn Tùng M-TP",
                        moderationStatus = ModerationStatus.REJECTED,
                        reviewNote = "Vui lòng bổ sung ảnh bìa chuẩn."
                    )
                ),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onUploadAudio = { Result.success(UploadedAudioMedia("", 210_000L, "demo.mp3")) },
                onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> Result.success("preview_song") },
                onSubmitAlbum = { _, _, _, _, _ -> Result.success("preview_album") },
                onUpdatePublisherName = { _, _ -> }
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Publisher Governance - Album")
@Composable
private fun PublisherGovernanceAlbumPreview() {
    val previewUser = User(
        uid = "pub_001",
        email = "publisher@grandsoniq.com",
        adminRoles = listOf(AdminRole.PUBLISHER),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            PublisherGovernanceSection(
                user = previewUser,
                summaries = listOf(
                    PublisherAnalyticsSummary(
                        publisherId = "p1",
                        publisherName = "M-TP Entertainment",
                        status = PublisherStatus.ACTIVE
                    )
                ),
                submissions = emptyList(),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onUploadAudio = { Result.success(UploadedAudioMedia("", 210_000L, "demo.mp3")) },
                onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> Result.success("preview_song") },
                onSubmitAlbum = { _, _, _, _, _ -> Result.success("preview_album") },
                onUpdatePublisherName = { _, _ -> },
                initialSongMode = false
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Publisher Governance - Suspended")
@Composable
private fun PublisherGovernanceSuspendedPreview() {
    val previewUser = User(
        uid = "pub_002",
        email = "suspended@grandsoniq.com",
        adminRoles = listOf(AdminRole.PUBLISHER),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            PublisherGovernanceSection(
                user = previewUser,
                summaries = listOf(
                    PublisherAnalyticsSummary(
                        publisherId = "p2",
                        publisherName = "Indie Records",
                        status = PublisherStatus.SUSPENDED
                    )
                ),
                submissions = emptyList(),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onUploadAudio = { Result.success(UploadedAudioMedia("", 0L, "")) },
                onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> Result.success("") },
                onSubmitAlbum = { _, _, _, _, _ -> Result.success("") },
                onUpdatePublisherName = { _, _ -> }
            )
        }
    }
}

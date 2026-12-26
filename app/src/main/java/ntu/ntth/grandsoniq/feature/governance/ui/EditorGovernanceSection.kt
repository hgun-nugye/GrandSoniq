package ntu.ntth.grandsoniq.feature.governance.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.feature.governance.ui.GovernanceDraftStore.optStringList
import org.json.JSONArray
import org.json.JSONObject
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.common.normalizeForMatching
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.GenreItem
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.model.SubmissionTrackPreview
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.auth.ui.resolvePermissionDeniedMessage
import ntu.ntth.grandsoniq.feature.governance.data.BannerTargetStatus
import ntu.ntth.grandsoniq.feature.governance.data.EditorModerationDirectory
import ntu.ntth.grandsoniq.feature.governance.data.GovernanceCatalogOptions
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val EDITOR_PAGE_SIZE = 10

private data class EditorOverflowAction(
    val label: String,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun EditorItemOverflowMenu(
    actions: List<EditorOverflowAction>
) {
    if (actions.isEmpty()) return
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = GrandSoniqIcons.MoreVert,
                contentDescription = stringResource(R.string.gov_item_actions_desc),
                tint = GrandSoniqTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = action.label,
                            color = if (action.isDestructive) GrandSoniqError else GrandSoniqTextPrimary
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        action.onClick()
                    }
                )
            }
        }
    }
}

internal enum class EditorSubSection(@param:StringRes val labelRes: Int) {
    MODERATION(R.string.gov_editor_sub_queue),
    ARTISTS(R.string.gov_editor_sub_artists),
    CURATION(R.string.gov_editor_sub_curation),
    OPERATIONS(R.string.gov_editor_sub_operations)
}

@Stable
private class EditorGovernanceState(
    initialSubSection: EditorSubSection,
    initialInnerMode: String
) {
    var localSubSection by mutableStateOf(initialSubSection)
    var rejectNoteInput by mutableStateOf("")
    var pendingReviewDecision by mutableStateOf<Pair<CatalogSubmission, ModerationStatus>?>(null)
    var reviewDecisionNote by mutableStateOf("")
    var moderationTab by mutableStateOf(resolveInitialModerationTab(initialInnerMode))
    var queueTypeFilter by mutableStateOf("all")
    var queueSearchQuery by mutableStateOf("")
    var queuePage by mutableIntStateOf(0)
    var catalogSearchQuery by mutableStateOf("")
    var catalogStatusFilter by mutableStateOf("all")
    var catalogPage by mutableIntStateOf(0)
    var albumSearchQuery by mutableStateOf("")
    var albumStatusFilter by mutableStateOf("all")
    var albumsPage by mutableIntStateOf(0)
    var expandedCatalogAlbumId by mutableStateOf<String?>(null)
    var pendingRemoveSong by mutableStateOf<Song?>(null)
    var pendingRemoveAlbum by mutableStateOf<Album?>(null)
    var removeSongReason by mutableStateOf("")
    var inspectedSubmission by mutableStateOf<CatalogSubmission?>(null)

    var artistSectionTab by mutableStateOf(if (initialInnerMode == "song_artists") "song_artists" else "profiles")
    var preselectedSongIdForArtists by mutableStateOf<String?>(null)
    var artistSearchQuery by mutableStateOf("")
    var artistManageTab by mutableStateOf(false)
    var artistsPage by mutableIntStateOf(0)
    var pendingDeleteArtist by mutableStateOf<Artist?>(null)
    var editingArtistId by mutableStateOf<String?>(null)
    var artistName by mutableStateOf("")
    var artistBio by mutableStateOf("")
    var artistAvatar by mutableStateOf("")
    var artistCover by mutableStateOf("")
    var artistVerified by mutableStateOf(false)

    var curationTab by mutableStateOf(if (initialInnerMode == "banners") "banners" else "playlists")
    var editingPlaylistId by mutableStateOf<String?>(null)
    var editorialName by mutableStateOf("")
    var editorialDesc by mutableStateOf("")
    var editorialCoverUrl by mutableStateOf("")
    var selectedSongIds by mutableStateOf<List<String>>(emptyList())
    var playlistsPage by mutableIntStateOf(0)
    var pendingDeletePlaylist by mutableStateOf<Playlist?>(null)

    var editingBannerId by mutableStateOf<String?>(null)
    var bannerTitle by mutableStateOf("")
    var bannerSubtitle by mutableStateOf("")
    var bannerDetailContent by mutableStateOf("")
    var bannerImageUrl by mutableStateOf("")
    var bannerAttachmentUrl by mutableStateOf("")
    var bannerAttachmentName by mutableStateOf("")
    var bannerAttachmentMimeType by mutableStateOf("")
    var bannerTargetType by mutableStateOf(HomeBanner.TARGET_PLAYLIST)
    var bannerTargetId by mutableStateOf("")
    var bannerIsActive by mutableStateOf(true)
    var bannersPage by mutableIntStateOf(0)
    var pendingDeleteBanner by mutableStateOf<HomeBanner?>(null)

    var operationsTab by mutableStateOf(if (initialInnerMode == "tiers") "tiers" else "reports")
    var reportStatusFilter by mutableStateOf("all")
    var reportsPage by mutableIntStateOf(0)
    var isUploadingImage by mutableStateOf(false)
    var isUploadingAttachment by mutableStateOf(false)
    var draftHydrated by mutableStateOf(false)
    var showRestoredDraftBanner by mutableStateOf(false)

    var activeAudioKey by mutableStateOf<String?>(null)
    var isAudioPreparing by mutableStateOf(false)
    var isAudioPlaying by mutableStateOf(false)
    var audioPosMs by mutableLongStateOf(0L)
    var audioTotalMs by mutableLongStateOf(0L)
    var audioPreviewFailedKey by mutableStateOf<String?>(null)

    fun applyInitialInnerMode(mode: String) {
        moderationTab = resolveInitialModerationTab(mode)
        artistSectionTab = if (mode == "song_artists") "song_artists" else "profiles"
        curationTab = if (mode == "banners") "banners" else "playlists"
        operationsTab = if (mode == "tiers") "tiers" else "reports"
    }

    fun resetArtistForm() {
        editingArtistId = null
        artistName = ""
        artistBio = ""
        artistAvatar = ""
        artistCover = ""
        artistVerified = false
    }

    fun resetPlaylistForm() {
        editingPlaylistId = null
        editorialName = ""
        editorialDesc = ""
        editorialCoverUrl = ""
        selectedSongIds = emptyList()
    }

    fun resetBannerForm() {
        editingBannerId = null
        bannerTitle = ""
        bannerSubtitle = ""
        bannerDetailContent = ""
        bannerImageUrl = ""
        bannerAttachmentUrl = ""
        bannerAttachmentName = ""
        bannerAttachmentMimeType = ""
        bannerTargetType = HomeBanner.TARGET_PLAYLIST
        bannerTargetId = ""
        bannerIsActive = true
    }

    fun hasDraftContent(): Boolean =
        artistName.isNotBlank() ||
            artistBio.isNotBlank() ||
            artistAvatar.isNotBlank() ||
            artistCover.isNotBlank() ||
            editorialName.isNotBlank() ||
            editorialDesc.isNotBlank() ||
            editorialCoverUrl.isNotBlank() ||
            selectedSongIds.isNotEmpty() ||
            bannerTitle.isNotBlank() ||
            bannerSubtitle.isNotBlank() ||
            bannerDetailContent.isNotBlank() ||
            bannerImageUrl.isNotBlank() ||
            bannerAttachmentUrl.isNotBlank() ||
            bannerTargetId.isNotBlank()

    fun toDraftJson(): JSONObject = JSONObject().apply {
        put("editing_artist_id", editingArtistId.orEmpty())
        put("artist_name", artistName)
        put("artist_bio", artistBio)
        put("artist_avatar", artistAvatar)
        put("artist_cover", artistCover)
        put("artist_verified", artistVerified)
        put("editing_playlist_id", editingPlaylistId.orEmpty())
        put("editorial_name", editorialName)
        put("editorial_desc", editorialDesc)
        put("editorial_cover_url", editorialCoverUrl)
        put("selected_song_ids", JSONArray(selectedSongIds))
        put("editing_banner_id", editingBannerId.orEmpty())
        put("banner_title", bannerTitle)
        put("banner_subtitle", bannerSubtitle)
        put("banner_detail_content", bannerDetailContent)
        put("banner_image_url", bannerImageUrl)
        put("banner_attachment_url", bannerAttachmentUrl)
        put("banner_attachment_name", bannerAttachmentName)
        put("banner_attachment_mime_type", bannerAttachmentMimeType)
        put("banner_target_type", bannerTargetType)
        put("banner_target_id", bannerTargetId)
        put("banner_is_active", bannerIsActive)
    }

    fun restoreFromDraftJson(obj: JSONObject) {
        editingArtistId = obj.optString("editing_artist_id", "").ifBlank { null }
        artistName = obj.optString("artist_name", "")
        artistBio = obj.optString("artist_bio", "")
        artistAvatar = obj.optString("artist_avatar", "")
        artistCover = obj.optString("artist_cover", "")
        artistVerified = obj.optBoolean("artist_verified", false)
        editingPlaylistId = obj.optString("editing_playlist_id", "").ifBlank { null }
        editorialName = obj.optString("editorial_name", "")
        editorialDesc = obj.optString("editorial_desc", "")
        editorialCoverUrl = obj.optString("editorial_cover_url", "")
        selectedSongIds = obj.optStringList("selected_song_ids")
        editingBannerId = obj.optString("editing_banner_id", "").ifBlank { null }
        bannerTitle = obj.optString("banner_title", "")
        bannerSubtitle = obj.optString("banner_subtitle", "")
        bannerDetailContent = obj.optString("banner_detail_content", "")
        bannerImageUrl = obj.optString("banner_image_url", "")
        bannerAttachmentUrl = obj.optString("banner_attachment_url", "")
        bannerAttachmentName = obj.optString("banner_attachment_name", "")
        bannerAttachmentMimeType = obj.optString("banner_attachment_mime_type", "")
        bannerTargetType = obj.optString("banner_target_type", HomeBanner.TARGET_PLAYLIST)
        bannerTargetId = obj.optString("banner_target_id", "")
        bannerIsActive = obj.optBoolean("banner_is_active", true)
    }

    private fun resolveInitialModerationTab(mode: String): String = when (mode) {
        "catalog" -> "catalog"
        "albums" -> "catalog_albums"
        else -> "queue"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorGovernanceSection(
    user: User?,
    tierConfig: TierQuotaConfig,
    queue: List<CatalogSubmission>,
    artists: List<Artist>,
    editorialPlaylists: List<Playlist>,
    homeBanners: List<HomeBanner>,
    bannerTargetStatuses: Map<String, BannerTargetStatus> = emptyMap(),
    reports: List<FeedbackReport>,
    catalogOptions: GovernanceCatalogOptions,
    catalogSongs: List<Song> = catalogOptions.songs,
    catalogAlbums: List<Album> = catalogOptions.albums,
    moderationDirectory: EditorModerationDirectory = EditorModerationDirectory(),
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, ntu.ntth.grandsoniq.core.network.AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onUploadBannerAttachment: suspend (Uri) -> Result<ntu.ntth.grandsoniq.core.network.UploadedAttachmentMedia> = {
        Result.failure(UnsupportedOperationException())
    },
    onReview: (CatalogSubmission, ModerationStatus, String) -> Unit,
    onRemoveSong: (songId: String, title: String, reason: String) -> Unit = { _, _, _ -> },
    onRemoveAlbum: (albumId: String, title: String, reason: String) -> Unit = { _, _, _ -> },
    onSaveArtist: (id: String?, name: String, bio: String, avatarUrl: String, coverUrl: String, verified: Boolean) -> Unit,
    onDeleteArtist: (id: String, name: String) -> Unit,
    onUpdateSongArtists: (songId: String, songTitle: String, artistIds: List<String>, artistCredits: List<SongArtistCredit>) -> Unit,
    onSaveEditorialPlaylist: (id: String?, name: String, desc: String, coverUrl: String, songIds: List<String>) -> Unit,
    onDeleteEditorialPlaylist: (id: String) -> Unit,
    onSaveBanner: (id: String?, title: String, subtitle: String, detailContent: String, imageUrl: String, targetType: String, targetId: String, isActive: Boolean, attachmentUrl: String, attachmentName: String, attachmentMimeType: String) -> Unit,
    onDeleteBanner: (id: String) -> Unit,
    onUpdateTierPolicies: (TierQuotaConfig) -> Unit,
    onResolveReport: (FeedbackReport, String) -> Unit,
    genres: List<GenreItem> = emptyList(),
    chartSongs: List<Song> = emptyList(),
    initialSubSection: EditorSubSection = EditorSubSection.MODERATION,
    initialInnerMode: String = "",
    selectedSubSection: EditorSubSection? = null,
    onSelectSubSection: ((EditorSubSection) -> Unit)? = null,
    showSectionTabs: Boolean = true,
    onSectionChanged: (EditorSubSection) -> Unit = {},
    onPlaySong: ((Song, List<Song>) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canReview = PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS)
    if (canReview is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, canReview))
        return
    }

    val state = remember { EditorGovernanceState(initialSubSection, initialInnerMode) }
    val draftKey = "editor_${user?.uid.orEmpty()}"
    LaunchedEffect(draftKey) {
        val saved = GovernanceDraftStore.readJson(context, GovernanceDraftStore.PREFS_EDITOR, draftKey)
        if (saved != null) {
            state.restoreFromDraftJson(saved)
            if (state.hasDraftContent()) {
                state.showRestoredDraftBanner = true
            }
        }
        state.draftHydrated = true
    }
    LaunchedEffect(
        state.draftHydrated,
        draftKey,
        state.editingArtistId,
        state.artistName,
        state.artistBio,
        state.artistAvatar,
        state.artistCover,
        state.artistVerified,
        state.editingPlaylistId,
        state.editorialName,
        state.editorialDesc,
        state.editorialCoverUrl,
        state.selectedSongIds,
        state.editingBannerId,
        state.bannerTitle,
        state.bannerSubtitle,
        state.bannerDetailContent,
        state.bannerImageUrl,
        state.bannerTargetType,
        state.bannerTargetId,
        state.bannerIsActive
    ) {
        if (!state.draftHydrated) return@LaunchedEffect
        delay(250L)
        if (state.hasDraftContent()) {
            GovernanceDraftStore.writeJson(context, GovernanceDraftStore.PREFS_EDITOR, draftKey, state.toDraftJson())
        } else {
            state.showRestoredDraftBanner = false
            GovernanceDraftStore.clear(context, GovernanceDraftStore.PREFS_EDITOR, draftKey)
        }
    }
    LaunchedEffect(initialInnerMode) {
        state.applyInitialInnerMode(initialInnerMode)
    }
    val subSection = selectedSubSection ?: state.localSubSection
    val setSubSection: (EditorSubSection) -> Unit = { next ->
        if (onSelectSubSection != null) onSelectSubSection(next) else state.localSubSection = next
        onSectionChanged(next)
    }

    val artistAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingImage = true
                try {
                    onUploadAvatar(uri, ntu.ntth.grandsoniq.core.network.AvatarScope.ARTIST, state.editingArtistId.orEmpty()).onSuccess { state.artistAvatar = it }
                } finally {
                    state.isUploadingImage = false
                }
            }
        }
    }
    val artistCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingImage = true
                try {
                    onUploadImage(uri, ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders.ARTIST_COVERS).onSuccess { state.artistCover = it }
                } finally {
                    state.isUploadingImage = false
                }
            }
        }
    }
    val editorialCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingImage = true
                try {
                    onUploadImage(uri, ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders.PLAYLIST_COVERS).onSuccess { state.editorialCoverUrl = it }
                } finally {
                    state.isUploadingImage = false
                }
            }
        }
    }
    val bannerImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingImage = true
                try {
                    onUploadImage(uri, ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders.BANNERS).onSuccess { state.bannerImageUrl = it }
                } finally {
                    state.isUploadingImage = false
                }
            }
        }
    }
    val bannerAttachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                state.isUploadingAttachment = true
                try {
                    onUploadBannerAttachment(uri).onSuccess { uploaded ->
                        state.bannerAttachmentUrl = uploaded.url
                        state.bannerAttachmentName = uploaded.displayName
                        state.bannerAttachmentMimeType = uploaded.mimeType
                    }
                } finally {
                    state.isUploadingAttachment = false
                }
            }
        }
    }

    val approveDefaultNote = stringResource(R.string.gov_approve_default_note)
    val removeDefaultNote = stringResource(R.string.gov_remove_default_note)
    val resolveDefaultNote = stringResource(R.string.gov_resolve_default_note)

    val mediaPlayerHolder = remember { mutableStateOf<MediaPlayer?>(null) }

    val stopPreviewAudio: () -> Unit = {
        runCatching {
            mediaPlayerHolder.value?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayerHolder.value = null
        state.activeAudioKey = null
        state.isAudioPreparing = false
        state.isAudioPlaying = false
        state.audioPosMs = 0L
        state.audioTotalMs = 0L
    }

    DisposableEffect(subSection, state.moderationTab) {
        stopPreviewAudio()
        onDispose {
            stopPreviewAudio()
        }
    }
    val previewLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(previewLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                stopPreviewAudio()
            }
        }
        previewLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            previewLifecycleOwner.lifecycle.removeObserver(observer)
            stopPreviewAudio()
        }
    }

    val wrappedOnReview: (CatalogSubmission, ModerationStatus, String) -> Unit = { sub, status, note ->
        stopPreviewAudio()
        onReview(sub, status, note)
    }
    val wrappedOnRemoveSong: (String, String, String) -> Unit = { id, title, reason ->
        stopPreviewAudio()
        onRemoveSong(id, title, reason)
    }
    val wrappedOnRemoveAlbum: (String, String, String) -> Unit = { id, title, reason ->
        stopPreviewAudio()
        onRemoveAlbum(id, title, reason)
    }

    LaunchedEffect(state.activeAudioKey, state.isAudioPlaying) {
        while (state.activeAudioKey != null && state.isAudioPlaying) {
            runCatching {
                mediaPlayerHolder.value?.let { mp ->
                    if (mp.isPlaying) {
                        state.audioPosMs = mp.currentPosition.toLong().coerceAtLeast(0L)
                        if (mp.duration > 0) state.audioTotalMs = mp.duration.toLong()
                    }
                }
            }
            delay(300L)
        }
    }

    val togglePreviewAudio: (key: String, url: String) -> Unit = { key, url ->
        val cleanUrl = url.trim()
        if (state.activeAudioKey == key) {
            val mp = mediaPlayerHolder.value
            if (mp != null && !state.isAudioPreparing) {
                runCatching {
                    if (mp.isPlaying) {
                        mp.pause()
                        state.isAudioPlaying = false
                    } else {
                        mp.start()
                        state.isAudioPlaying = true
                    }
                }
            } else {
                stopPreviewAudio()
            }
        } else if (cleanUrl.isNotBlank()) {
            stopPreviewAudio()
            state.activeAudioKey = key
            state.isAudioPreparing = true
            state.audioPreviewFailedKey = null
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
                        state.isAudioPreparing = false
                        state.audioTotalMs = prepared.duration.toLong().coerceAtLeast(0L)
                        prepared.start()
                        state.isAudioPlaying = true
                    }
                    setOnCompletionListener { completed ->
                        state.isAudioPlaying = false
                        state.audioPosMs = 0L
                        runCatching { completed.seekTo(0) }
                    }
                    setOnErrorListener { _, _, _ ->
                        state.isAudioPreparing = false
                        state.isAudioPlaying = false
                        state.audioPreviewFailedKey = key
                        true
                    }
                    prepareAsync()
                }
                mediaPlayerHolder.value = mp
            }.onFailure {
                state.isAudioPreparing = false
                state.isAudioPlaying = false
                state.audioPreviewFailedKey = key
            }
        }
    }
    val seekPreviewAudio: (Long) -> Unit = { targetMs ->
        val mp = mediaPlayerHolder.value
        if (mp != null && state.activeAudioKey != null && !state.isAudioPreparing) {
            val total = state.audioTotalMs.coerceAtLeast(1L)
            val clamped = targetMs.coerceIn(0L, total)
            runCatching {
                mp.seekTo(clamped.toInt())
                state.audioPosMs = clamped
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (subSection == EditorSubSection.MODERATION && state.moderationTab == "queue") {
            GovernanceSectionCard(title = stringResource(R.string.gov_dashboard_editor_title)) {
                val openReportsCount = remember(reports) { reports.count { it.status == ReportStatus.OPEN || it.status == ReportStatus.IN_REVIEW } }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_pending), queue.size.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_songs), catalogSongs.size.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_albums), catalogAlbums.size.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_open_reports), openReportsCount.toString(), Modifier.weight(1f))
                }
                if (editorialPlaylists.isNotEmpty()) {
                    HorizontalDivider(color = GrandSoniqDivider.copy(alpha = 0.6f))
                    PickerLabelText(stringResource(R.string.gov_editor_recent_playlists_title))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        editorialPlaylists.take(5).forEach { pl ->
                            GovernanceChip(
                                label = "${pl.name} (${pl.songIds.size})",
                                selected = false,
                                onClick = {
                                    state.curationTab = "playlists"
                                    state.editingPlaylistId = pl.id
                                    state.editorialName = pl.name
                                    state.editorialDesc = pl.description
                                    state.editorialCoverUrl = pl.coverUrl
                                    state.selectedSongIds = pl.songIds
                                    setSubSection(EditorSubSection.CURATION)
                                }
                            )
                        }
                    }
                }
            }
        }
        if (showSectionTabs) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EditorSubSection.entries.forEach { item ->
                    GovernanceChip(
                        label = stringResource(item.labelRes),
                        selected = subSection == item,
                        onClick = { setSubSection(item) }
                    )
                }
            }
        }

        val platformLocale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
        val editorDateFormatter = remember(platformLocale) { SimpleDateFormat("dd/MM/yyyy HH:mm", platformLocale) }
        val numberFormatter = remember { NumberFormat.getNumberInstance(Locale.US) }

        when (subSection) {
            EditorSubSection.MODERATION -> EditorModerationTabContent(
                state = state,
                user = user,
                queue = queue,
                artists = artists,
                catalogSongs = catalogSongs,
                catalogAlbums = catalogAlbums,
                moderationDirectory = moderationDirectory,
                editorDateFormatter = editorDateFormatter,
                numberFormatter = numberFormatter,
                approveDefaultNote = approveDefaultNote,
                removeDefaultNote = removeDefaultNote,
                onReview = wrappedOnReview,
                onTogglePreviewAudio = togglePreviewAudio,
                onSeekPreviewAudio = seekPreviewAudio,
                onPlaySong = onPlaySong,
                onEditSongArtists = { songId ->
                    state.preselectedSongIdForArtists = songId
                    state.artistSectionTab = "song_artists"
                    setSubSection(EditorSubSection.ARTISTS)
                }
            )

            EditorSubSection.ARTISTS -> EditorArtistsTabContent(
                state = state,
                artists = artists,
                catalogOptions = catalogOptions,
                catalogSongs = catalogSongs,
                onPickAvatar = { artistAvatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onPickCover = { artistCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onSaveArtist = onSaveArtist,
                onUpdateSongArtists = onUpdateSongArtists
            )

            EditorSubSection.CURATION -> EditorCurationTabContent(
                state = state,
                editorialPlaylists = editorialPlaylists,
                homeBanners = homeBanners,
                bannerTargetStatuses = bannerTargetStatuses,
                catalogOptions = catalogOptions,
                editorDateFormatter = editorDateFormatter,
                onPickPlaylistCover = { editorialCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onPickBannerImage = { bannerImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onPickBannerAttachment = { runCatching { bannerAttachmentPicker.launch(arrayOf("*/*")) } },
                onSaveEditorialPlaylist = onSaveEditorialPlaylist,
                onSaveBanner = onSaveBanner
            )

            EditorSubSection.OPERATIONS -> EditorOperationsTabContent(
                state = state,
                reports = reports,
                genres = genres,
                chartSongs = chartSongs,
                editorDateFormatter = editorDateFormatter,
                resolveDefaultNote = resolveDefaultNote,
                onResolveReport = onResolveReport,
                onPlaySong = onPlaySong
            )
        }
    }

    EditorGovernanceConfirmDialogs(
        state = state,
        onDeleteArtist = onDeleteArtist,
        onDeleteEditorialPlaylist = onDeleteEditorialPlaylist,
        onDeleteBanner = onDeleteBanner,
        onRemoveSong = wrappedOnRemoveSong,
        onRemoveAlbum = wrappedOnRemoveAlbum,
        onReview = wrappedOnReview
    )

    state.inspectedSubmission?.let { detailItem ->
        EditorSubmissionDetailDialog(
            item = detailItem,
            state = state,
            moderationDirectory = moderationDirectory,
            editorDateFormatter = SimpleDateFormat("dd/MM/yyyy HH:mm", LocalConfiguration.current.locales[0] ?: Locale.ROOT),
            onTogglePreviewAudio = togglePreviewAudio,
            onSeekPreviewAudio = seekPreviewAudio,
            onDismiss = {
                stopPreviewAudio()
                state.inspectedSubmission = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorModerationTabContent(
    state: EditorGovernanceState,
    user: User?,
    queue: List<CatalogSubmission>,
    artists: List<Artist>,
    catalogSongs: List<Song>,
    catalogAlbums: List<Album>,
    moderationDirectory: EditorModerationDirectory = EditorModerationDirectory(),
    editorDateFormatter: SimpleDateFormat,
    numberFormatter: NumberFormat,
    approveDefaultNote: String,
    removeDefaultNote: String,
    onReview: (CatalogSubmission, ModerationStatus, String) -> Unit,
    onTogglePreviewAudio: (key: String, url: String) -> Unit,
    onSeekPreviewAudio: (Long) -> Unit,
    onEditSongArtists: (String) -> Unit,
    onPlaySong: ((Song, List<Song>) -> Unit)? = null
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_queue_count, queue.size),
            selected = state.moderationTab == "queue",
            onClick = { state.moderationTab = "queue" }
        )
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_catalog_count, catalogSongs.size),
            selected = state.moderationTab == "catalog",
            onClick = { state.moderationTab = "catalog" }
        )
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_albums_count, catalogAlbums.size),
            selected = state.moderationTab == "catalog_albums",
            onClick = { state.moderationTab = "catalog_albums" }
        )
    }

    if (state.moderationTab == "queue") {
        val filteredQueue = remember(queue, state.queueSearchQuery, state.queueTypeFilter) {
            val q = state.queueSearchQuery.trim().lowercase()
            queue.filter {
                val matchesType = when (state.queueTypeFilter) {
                    "song" -> it.type != "album"
                    "album" -> it.type == "album"
                    else -> true
                }
                val matchesQuery = q.isEmpty() ||
                    it.title.lowercase().contains(q) ||
                    it.artistName.lowercase().contains(q) ||
                    it.publisherName.lowercase().contains(q)
                matchesType && matchesQuery
            }
        }
        LaunchedEffect(state.queueSearchQuery, state.queueTypeFilter) { state.queuePage = 0 }
        val totalQueuePages = ((filteredQueue.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safeQueuePage = state.queuePage.coerceIn(0, totalQueuePages - 1)
        val pagedQueue = remember(filteredQueue, safeQueuePage) {
            filteredQueue.drop(safeQueuePage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_queue_header, filteredQueue.size)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "all" to R.string.gov_song_filter_all,
                    "song" to R.string.gov_artist_song_tab,
                    "album" to R.string.gov_artist_album_tab
                ).forEach { (key, labelRes) ->
                    GovernanceChip(
                        label = stringResource(labelRes),
                        selected = state.queueTypeFilter == key,
                        onClick = { state.queueTypeFilter = key }
                    )
                }
            }
            GovernanceField(
                value = state.queueSearchQuery,
                onValueChange = { state.queueSearchQuery = it },
                label = stringResource(R.string.gov_editor_search_queue_hint),
                leadingIcon = GrandSoniqIcons.Search,
                trailingIcon = if (state.queueSearchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { state.queueSearchQuery = "" }) {
                            Icon(GrandSoniqIcons.Close, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                } else null
            )
            if (filteredQueue.isEmpty()) {
                Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            pagedQueue.forEach { item ->
                EditorQueueSubmissionCard(
                    state = state,
                    item = item,
                    canModerateOwnOrAny = !(!user?.uid.isNullOrBlank() && item.submittedByUid == user?.uid) ||
                        PermissionChecker.hasAdminRole(user, AdminRole.ADMIN),
                    editorDateFormatter = editorDateFormatter,
                    approveDefaultNote = approveDefaultNote,
                    removeDefaultNote = removeDefaultNote,
                    onReview = onReview,
                    onTogglePreviewAudio = onTogglePreviewAudio,
                    onSeekPreviewAudio = onSeekPreviewAudio,
                    onEditSongArtists = onEditSongArtists
                )
            }
            GovernancePaginationBar(
                currentPage = safeQueuePage,
                totalPages = totalQueuePages,
                totalItems = filteredQueue.size,
                onPageChange = { state.queuePage = it }
            )
        }
    } else if (state.moderationTab == "catalog") {
        val filteredCatalogSongs = remember(catalogSongs, state.catalogSearchQuery, state.catalogStatusFilter) {
            val q = state.catalogSearchQuery.trim().lowercase()
            catalogSongs.filter { s ->
                val matchesQuery = q.isEmpty() ||
                    s.title.lowercase().contains(q) ||
                    s.artistName.lowercase().contains(q)
                val matchesStatus = when (state.catalogStatusFilter) {
                    "approved" -> s.moderationStatus == ModerationStatus.APPROVED
                    "pending" -> s.moderationStatus == ModerationStatus.PENDING
                    "removed" -> s.moderationStatus == ModerationStatus.REMOVED
                    else -> true
                }
                matchesQuery && matchesStatus
            }
        }
        LaunchedEffect(state.catalogSearchQuery, state.catalogStatusFilter) { state.catalogPage = 0 }
        val totalCatalogPages = ((filteredCatalogSongs.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safeCatalogPage = state.catalogPage.coerceIn(0, totalCatalogPages - 1)
        val pagedCatalogSongs = remember(filteredCatalogSongs, safeCatalogPage) {
            filteredCatalogSongs.drop(safeCatalogPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_editor_catalog_songs_header, filteredCatalogSongs.size)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val filters = listOf(
                    "all" to R.string.gov_song_filter_all,
                    "approved" to R.string.gov_song_filter_approved,
                    "pending" to R.string.gov_song_filter_pending,
                    "removed" to R.string.gov_song_filter_removed
                )
                filters.forEach { (key, labelRes) ->
                    GovernanceChip(
                        label = stringResource(labelRes),
                        selected = state.catalogStatusFilter == key,
                        onClick = { state.catalogStatusFilter = key }
                    )
                }
            }
            GovernanceField(
                value = state.catalogSearchQuery,
                onValueChange = { state.catalogSearchQuery = it },
                label = stringResource(R.string.gov_search_songs_hint),
                leadingIcon = GrandSoniqIcons.Search,
                trailingIcon = if (state.catalogSearchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { state.catalogSearchQuery = "" }) {
                            Icon(GrandSoniqIcons.Close, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                } else null
            )
            if (filteredCatalogSongs.isEmpty()) {
                Text(stringResource(R.string.gov_banner_target_no_match), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            pagedCatalogSongs.forEach { song ->
                val modStatus = song.moderationStatus
                val catSongKey = "cat_song_${song.id}"
                val catAudioUrl = song.audioUrls.bestFallbackUrl(song.audioUrl)
                val isCatActive = state.activeAudioKey == catSongKey
                val isCatPlaying = isCatActive && state.isAudioPlaying
                val songAsSubmission = remember(song, catAudioUrl, artists, moderationDirectory) {
                    val credits = song.resolvedArtistCredits()
                    val names = buildMap {
                        putAll(song.resolvedArtists().toMap())
                        artists.forEach { if (it.name.isNotBlank()) put(it.id, it.name) }
                        moderationDirectory.artistNamesById.forEach { (id, name) ->
                            if (name.isNotBlank()) put(id, name)
                        }
                    }
                    CatalogSubmission(
                        id = song.id,
                        type = "song",
                        title = song.title,
                        publisherId = song.publisherId,
                        publisherName = song.publisher?.name?.ifBlank { null }
                            ?: moderationDirectory.publisherNamesById[song.publisherId].orEmpty(),
                        artistId = song.artistId,
                        artistName = song.artistName,
                        coverUrl = song.coverUrl,
                        audioUrl = catAudioUrl,
                        audioUrls = song.audioUrls,
                        lyrics = song.lyrics,
                        durationMs = song.duration,
                        genreId = song.genreID,
                        genreName = song.genre.ifBlank { moderationDirectory.genreNamesById[song.genreID].orEmpty() },
                        submittedByUid = song.submittedByUid,
                        submittedByName = moderationDirectory.userNamesByUid[song.submittedByUid].orEmpty(),
                        moderationStatus = modStatus,
                        reviewedBy = song.reviewedBy,
                        reviewedByName = moderationDirectory.userNamesByUid[song.reviewedBy].orEmpty(),
                        reviewedAt = song.reviewedAt,
                        reviewNote = song.reviewNote,
                        playCount = song.playCount,
                        createdAt = song.createdAt,
                        artistCredits = credits,
                        artistCreditNames = names,
                        shortVideoUrl = song.shortVideoUrl
                    )
                }
                val songActions = buildList {
                    add(
                        EditorOverflowAction(
                            label = stringResource(R.string.gov_editor_view_detail_btn),
                            onClick = { state.inspectedSubmission = songAsSubmission }
                        )
                    )
                    if (catAudioUrl.isNotBlank()) {
                        add(
                            EditorOverflowAction(
                                label = stringResource(
                                    if (isCatPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio
                                ),
                                onClick = { onTogglePreviewAudio(catSongKey, catAudioUrl) }
                            )
                        )
                    }
                    add(
                        EditorOverflowAction(
                            label = stringResource(R.string.gov_edit_artists_btn),
                            onClick = { onEditSongArtists(song.id) }
                        )
                    )
                    if (modStatus != ModerationStatus.REMOVED) {
                        add(
                            EditorOverflowAction(
                                label = stringResource(R.string.gov_remove_song_btn),
                                isDestructive = true,
                                onClick = {
                                    state.pendingRemoveSong = song
                                    state.removeSongReason = ""
                                }
                            )
                        )
                    }
                }
                GovernanceItemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            GrandSoniqArtwork(
                                url = song.coverUrl,
                                modifier = Modifier.size(50.dp),
                                shape = RoundedCornerShape(10.dp),
                                fallbackIcon = GrandSoniqIcons.MusicNote
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = song.title,
                                        color = GrandSoniqTextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (song.shortVideoUrl.isNotBlank()) {
                                        StatusBadge(label = stringResource(R.string.gov_preview_canvas_tag), isPositive = true)
                                    }
                                }
                                val songMeta = buildList {
                                    if (song.artistName.isNotBlank()) add(song.artistName)
                                    if (song.genreID.isNotBlank()) add(song.genreID.uppercase())
                                    if (song.duration > 0L) add(formatGovernanceDuration(song.duration))
                                    add(stringResource(R.string.gov_editor_plays_count, numberFormatter.format(song.playCount)))
                                }.joinToString(" · ")
                                Text(
                                    text = songMeta,
                                    color = GrandSoniqTextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StatusBadge(
                                        label = stringResource(modStatus.displayNameRes),
                                        isPositive = modStatus == ModerationStatus.APPROVED,
                                        isError = modStatus == ModerationStatus.REMOVED || modStatus == ModerationStatus.REJECTED
                                    )
                                    if (song.reviewNote.isNotBlank() && modStatus != ModerationStatus.APPROVED) {
                                        Text(
                                            text = song.reviewNote,
                                            color = GrandSoniqError,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (catAudioUrl.isNotBlank()) {
                                IconButton(
                                    onClick = { onTogglePreviewAudio(catSongKey, catAudioUrl) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isCatPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                        contentDescription = stringResource(
                                            if (isCatPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio
                                        ),
                                        tint = GrandSoniqAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            EditorItemOverflowMenu(actions = songActions)
                        }
                        if (isCatActive) {
                            SubmissionAudioPreviewBar(
                                audioUrl = catAudioUrl,
                                durationMs = if (state.audioTotalMs > 0L) state.audioTotalMs else song.duration,
                                positionMs = state.audioPosMs,
                                isActive = true,
                                isPlaying = state.isAudioPlaying,
                                isPreparing = state.isAudioPreparing,
                                hasError = state.audioPreviewFailedKey == catSongKey,
                                onTogglePlay = { onTogglePreviewAudio(catSongKey, catAudioUrl) },
                                onSeekTo = onSeekPreviewAudio
                            )
                        }
                    }
                }
            }
            GovernancePaginationBar(
                currentPage = safeCatalogPage,
                totalPages = totalCatalogPages,
                totalItems = filteredCatalogSongs.size,
                onPageChange = { state.catalogPage = it }
            )
        }
    } else {
        val filteredCatalogAlbums = remember(catalogAlbums, state.albumSearchQuery, state.albumStatusFilter) {
            val q = state.albumSearchQuery.trim().lowercase()
            catalogAlbums.filter { alb ->
                val matchesQuery = q.isEmpty() ||
                    alb.title.lowercase().contains(q) ||
                    alb.artistName.lowercase().contains(q)
                val matchesStatus = when (state.albumStatusFilter) {
                    "approved" -> alb.moderationStatus == ModerationStatus.APPROVED
                    "pending" -> alb.moderationStatus == ModerationStatus.PENDING
                    "removed" -> alb.moderationStatus == ModerationStatus.REMOVED
                    else -> true
                }
                matchesQuery && matchesStatus
            }
        }
        LaunchedEffect(state.albumSearchQuery, state.albumStatusFilter) { state.albumsPage = 0 }
        val totalAlbumPages = ((filteredCatalogAlbums.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safeAlbumsPage = state.albumsPage.coerceIn(0, totalAlbumPages - 1)
        val pagedCatalogAlbums = remember(filteredCatalogAlbums, safeAlbumsPage) {
            filteredCatalogAlbums.drop(safeAlbumsPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_editor_mode_albums_count, filteredCatalogAlbums.size)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "all" to R.string.gov_song_filter_all,
                    "approved" to R.string.gov_song_filter_approved,
                    "pending" to R.string.gov_song_filter_pending,
                    "removed" to R.string.gov_song_filter_removed
                ).forEach { (key, labelRes) ->
                    GovernanceChip(
                        label = stringResource(labelRes),
                        selected = state.albumStatusFilter == key,
                        onClick = { state.albumStatusFilter = key }
                    )
                }
            }
            GovernanceField(
                value = state.albumSearchQuery,
                onValueChange = { state.albumSearchQuery = it },
                label = stringResource(R.string.gov_editor_search_albums_hint),
                leadingIcon = GrandSoniqIcons.Search,
                trailingIcon = if (state.albumSearchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { state.albumSearchQuery = "" }) {
                            Icon(GrandSoniqIcons.Close, contentDescription = null, tint = GrandSoniqTextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                } else null
            )
            if (filteredCatalogAlbums.isEmpty()) {
                Text(stringResource(R.string.gov_banner_target_no_match), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            pagedCatalogAlbums.forEach { album ->
                val modStatus = album.moderationStatus
                val isExpanded = state.expandedCatalogAlbumId == album.id
                val albumTracks = remember(album.id, album.tracks, album.songIds, catalogSongs) {
                    buildList {
                        val seen = mutableSetOf<String>()
                        album.tracks.forEach { t -> if (seen.add(t.id)) add(t) }
                        album.songIds.forEach { sid ->
                            catalogSongs.firstOrNull { it.id == sid }?.let { t ->
                                if (seen.add(t.id)) add(t)
                            }
                        }
                        catalogSongs
                            .filter { it.albumId == album.id && it.id !in seen }
                            .sortedWith(compareBy<Song> { it.createdAt }.thenBy { it.title.lowercase() })
                            .forEach { t -> if (seen.add(t.id)) add(t) }
                    }
                }
                val resolvedSongIds = remember(album.songIds, albumTracks) {
                    album.songIds.ifEmpty { albumTracks.map { it.id } }
                }
                val asSubmission = CatalogSubmission(
                    id = album.id,
                    type = "album",
                    title = album.title,
                    publisherId = album.publisherId,
                    publisherName = moderationDirectory.publisherNamesById[album.publisherId].orEmpty(),
                    artistId = album.artistId,
                    artistName = album.artistName.ifBlank { moderationDirectory.artistNamesById[album.artistId].orEmpty() },
                    coverUrl = album.coverUrl,
                    songIds = resolvedSongIds,
                    albumTracks = albumTracks.map { tr ->
                        SubmissionTrackPreview(
                            id = tr.id,
                            title = tr.title,
                            artistName = tr.artistName,
                            coverUrl = tr.coverUrl,
                            audioUrl = tr.audioUrls.bestFallbackUrl(tr.audioUrl),
                            durationMs = tr.duration,
                            lyrics = tr.lyrics,
                            shortVideoUrl = tr.shortVideoUrl,
                            audioUrls = tr.audioUrls
                        )
                    },
                    submittedByUid = album.submittedByUid,
                    submittedByName = moderationDirectory.userNamesByUid[album.submittedByUid].orEmpty(),
                    moderationStatus = modStatus,
                    reviewedBy = album.reviewedBy,
                    reviewedByName = moderationDirectory.userNamesByUid[album.reviewedBy].orEmpty(),
                    reviewedAt = album.reviewedAt,
                    reviewNote = album.reviewNote,
                    createdAt = album.createdAt
                )
                val albumActions = buildList {
                    add(
                        EditorOverflowAction(
                            label = stringResource(R.string.gov_editor_view_detail_btn),
                            onClick = { state.inspectedSubmission = asSubmission }
                        )
                    )
                    if (modStatus != ModerationStatus.APPROVED) {
                        add(
                            EditorOverflowAction(
                                label = stringResource(R.string.gov_approve_btn),
                                onClick = { onReview(asSubmission, ModerationStatus.APPROVED, approveDefaultNote) }
                            )
                        )
                    }
                    if (modStatus != ModerationStatus.REMOVED) {
                        add(
                            EditorOverflowAction(
                                label = stringResource(R.string.gov_remove_album_btn),
                                isDestructive = true,
                                onClick = {
                                    state.pendingRemoveAlbum = album
                                    state.removeSongReason = ""
                                }
                            )
                        )
                    }
                }
                GovernanceItemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    state.expandedCatalogAlbumId = if (isExpanded) null else album.id
                                }
                        ) {
                            GrandSoniqArtwork(
                                url = album.coverUrl,
                                modifier = Modifier.size(50.dp),
                                shape = RoundedCornerShape(10.dp),
                                fallbackIcon = GrandSoniqIcons.Album
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = album.title,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val trackCount = maxOf(resolvedSongIds.size, albumTracks.size)
                                val albMeta = buildList {
                                    if (album.artistName.isNotBlank()) add(album.artistName)
                                    if (trackCount > 0) {
                                        add(stringResource(R.string.gov_editor_album_tracks_count, trackCount))
                                    }
                                    if (album.createdAt > 0L) {
                                        add(editorDateFormatter.format(Date(album.createdAt)))
                                    }
                                }.joinToString(" · ")
                                if (albMeta.isNotBlank()) {
                                    Text(
                                        text = albMeta,
                                        color = GrandSoniqTextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StatusBadge(
                                        label = stringResource(modStatus.displayNameRes),
                                        isPositive = modStatus == ModerationStatus.APPROVED,
                                        isError = modStatus == ModerationStatus.REMOVED || modStatus == ModerationStatus.REJECTED
                                    )
                                    if (album.reviewNote.isNotBlank() && modStatus != ModerationStatus.APPROVED) {
                                        Text(
                                            text = album.reviewNote,
                                            color = GrandSoniqError,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Icon(
                                imageVector = GrandSoniqIcons.ChevronDown,
                                contentDescription = null,
                                tint = GrandSoniqTextMuted,
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(18.dp)
                                    .rotate(if (isExpanded) 180f else 0f)
                            )
                            EditorItemOverflowMenu(actions = albumActions)
                        }
                        if (isExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(GrandSoniqPanel)
                                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (albumTracks.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.album_empty_songs),
                                        fontSize = 11.sp,
                                        color = GrandSoniqTextMuted
                                    )
                                } else {
                                    albumTracks.forEachIndexed { idx, track ->
                                        val trackKey = "cat_alb_${album.id}_${track.id}"
                                        val trackAudioUrl = track.audioUrls.bestFallbackUrl(track.audioUrl)
                                        val isTrackActive = state.activeAudioKey == trackKey
                                        val isTrackPlaying = isTrackActive && state.isAudioPlaying
                                        if (idx > 0) HorizontalDivider(color = GrandSoniqDivider)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable(enabled = trackAudioUrl.isNotBlank() || onPlaySong != null) {
                                                        if (trackAudioUrl.isNotBlank()) {
                                                            onTogglePreviewAudio(trackKey, trackAudioUrl)
                                                        } else if (onPlaySong != null) {
                                                            onPlaySong(track, albumTracks)
                                                        }
                                                    }
                                            ) {
                                                GrandSoniqArtwork(
                                                    url = track.coverUrl.ifBlank { album.coverUrl },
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
                                                if (trackAudioUrl.isNotBlank()) {
                                                    IconButton(
                                                        onClick = { onTogglePreviewAudio(trackKey, trackAudioUrl) },
                                                        modifier = Modifier.size(30.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isTrackPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                                            contentDescription = stringResource(
                                                                if (isTrackPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio
                                                            ),
                                                            tint = GrandSoniqAccent,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                } else if (onPlaySong != null) {
                                                    IconButton(
                                                        onClick = { onPlaySong(track, albumTracks) },
                                                        modifier = Modifier.size(30.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = GrandSoniqIcons.Play,
                                                            contentDescription = stringResource(R.string.common_play),
                                                            tint = GrandSoniqAccent,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (isTrackActive) {
                                                SubmissionAudioPreviewBar(
                                                    audioUrl = trackAudioUrl,
                                                    durationMs = if (state.audioTotalMs > 0L) state.audioTotalMs else track.duration,
                                                    positionMs = state.audioPosMs,
                                                    isActive = true,
                                                    isPlaying = state.isAudioPlaying,
                                                    isPreparing = state.isAudioPreparing,
                                                    hasError = state.audioPreviewFailedKey == trackKey,
                                                    onTogglePlay = { onTogglePreviewAudio(trackKey, trackAudioUrl) },
                                                    onSeekTo = onSeekPreviewAudio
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
            GovernancePaginationBar(
                currentPage = safeAlbumsPage,
                totalPages = totalAlbumPages,
                totalItems = filteredCatalogAlbums.size,
                onPageChange = { state.albumsPage = it }
            )
        }
    }
}

@Composable
private fun EditorQueueSubmissionCard(
    state: EditorGovernanceState,
    item: CatalogSubmission,
    canModerateOwnOrAny: Boolean,
    editorDateFormatter: SimpleDateFormat,
    approveDefaultNote: String,
    removeDefaultNote: String,
    onReview: (CatalogSubmission, ModerationStatus, String) -> Unit,
    onTogglePreviewAudio: (key: String, url: String) -> Unit,
    onSeekPreviewAudio: (Long) -> Unit,
    onEditSongArtists: (String) -> Unit,
    onPlaySong: ((Song, List<Song>) -> Unit)? = null
) {
    GovernanceItemCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = item.coverUrl,
                    modifier = Modifier.size(62.dp),
                    shape = RoundedCornerShape(10.dp),
                    fallbackIcon = if (item.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = item.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = GrandSoniqTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        StatusBadge(
                            label = stringResource(item.moderationStatus.displayNameRes),
                            isPositive = item.moderationStatus == ModerationStatus.APPROVED,
                            isError = item.moderationStatus == ModerationStatus.REJECTED || item.moderationStatus == ModerationStatus.REMOVED
                        )
                        EditorItemOverflowMenu(
                            actions = buildList {
                                add(
                                    EditorOverflowAction(
                                        label = stringResource(R.string.gov_editor_view_detail_btn),
                                        onClick = { state.inspectedSubmission = item }
                                    )
                                )
                                if (item.type == "song" && canModerateOwnOrAny) {
                                    add(
                                        EditorOverflowAction(
                                            label = stringResource(R.string.gov_edit_artists_btn),
                                            onClick = { onEditSongArtists(item.id) }
                                        )
                                    )
                                }
                            }
                        )
                    }
                    val subtitleParts = buildList {
                        if (item.artistName.isNotBlank()) add(item.artistName)
                        if (item.publisherName.isNotBlank() && item.publisherName != item.artistName) {
                            add(item.publisherName)
                        }
                        if (item.genreId.isNotBlank()) add(item.genreId.uppercase())
                        if (item.type == "album") {
                            val trackCount = maxOf(item.albumTracks.size, item.songIds.size)
                            if (trackCount > 0) {
                                add(stringResource(R.string.gov_editor_album_tracks_count, trackCount))
                            }
                        } else if (item.durationMs > 0L) {
                            add(formatGovernanceDuration(item.durationMs))
                        }
                        if (item.createdAt > 0L) {
                            add(editorDateFormatter.format(Date(item.createdAt)))
                        }
                    }.joinToString(" · ")
                    if (subtitleParts.isNotBlank()) {
                        Text(
                            text = subtitleParts,
                            fontSize = 11.sp,
                            color = GrandSoniqTextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (item.coverUrl.isBlank()) {
                        Text(
                            text = stringResource(R.string.gov_editor_no_cover),
                            fontSize = 10.sp,
                            color = GrandSoniqError
                        )
                    }
                    if (item.shortVideoUrl.isNotBlank()) {
                        StatusBadge(label = stringResource(R.string.gov_preview_canvas_tag), isPositive = true)
                    }
                }
            }
            if (item.type == "song") {
                val availableTiers = remember(item.id, item.audioUrls, item.audioUrl) {
                    buildList {
                        if (item.audioUrls.normal.isNotBlank()) add(AudioQuality.NORMAL to item.audioUrls.normal)
                        if (item.audioUrls.high.isNotBlank()) add(AudioQuality.HIGH to item.audioUrls.high)
                        if (item.audioUrls.lossless.isNotBlank()) add(AudioQuality.LOSSLESS to item.audioUrls.lossless)
                        if (isEmpty() && item.audioUrl.isNotBlank()) add(AudioQuality.HIGH to item.audioUrl)
                    }
                }
                var selectedPreviewTier by remember(item.id, availableTiers) {
                    mutableStateOf(
                        availableTiers.firstOrNull { it.first == AudioQuality.HIGH }?.first
                            ?: availableTiers.firstOrNull()?.first
                            ?: AudioQuality.HIGH
                    )
                }
                val previewAudioUrl = availableTiers.firstOrNull { it.first == selectedPreviewTier }?.second
                    ?: item.audioUrl
                val songAudioKey = "sub_${item.type}_${item.id}_${selectedPreviewTier.name}"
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
                                selected = selectedPreviewTier == tier,
                                onClick = {
                                    val wasPlayingThisItem = state.activeAudioKey?.startsWith("sub_${item.type}_${item.id}_") == true
                                    selectedPreviewTier = tier
                                    val tierUrl = availableTiers.firstOrNull { it.first == tier }?.second.orEmpty()
                                    if (wasPlayingThisItem && tierUrl.isNotBlank()) {
                                        onTogglePreviewAudio("sub_${item.type}_${item.id}_${tier.name}", tierUrl)
                                    }
                                }
                            )
                        }
                    }
                }
                SubmissionAudioPreviewBar(
                    audioUrl = previewAudioUrl,
                    durationMs = if (state.activeAudioKey == songAudioKey && state.audioTotalMs > 0L) state.audioTotalMs else item.durationMs,
                    positionMs = if (state.activeAudioKey == songAudioKey) state.audioPosMs else 0L,
                    isActive = state.activeAudioKey == songAudioKey,
                    isPlaying = state.activeAudioKey == songAudioKey && state.isAudioPlaying,
                    isPreparing = state.activeAudioKey == songAudioKey && state.isAudioPreparing,
                    hasError = state.audioPreviewFailedKey == songAudioKey,
                    onTogglePlay = { onTogglePreviewAudio(songAudioKey, previewAudioUrl) },
                    onSeekTo = onSeekPreviewAudio
                )
                if (item.lyrics.isNotBlank()) {
                    var showLyricsPreview by remember(item.id) { mutableStateOf(false) }
                    TextButton(
                        onClick = { showLyricsPreview = !showLyricsPreview },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gov_editor_lyrics_toggle),
                            color = GrandSoniqAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (showLyricsPreview) {
                        Text(
                            text = item.lyrics,
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp,
                            maxLines = 10,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(GrandSoniqPanel)
                                .padding(8.dp)
                        )
                    }
                }
            } else if (item.albumTracks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(GrandSoniqPanel)
                        .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item.albumTracks.forEachIndexed { idx, track ->
                        val trackKey = "alb_${item.id}_${track.id}"
                        if (idx > 0) HorizontalDivider(color = GrandSoniqDivider)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                GrandSoniqArtwork(
                                    url = track.coverUrl.ifBlank { item.coverUrl },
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
                                    Text(
                                        text = buildList {
                                            if (track.artistName.isNotBlank()) add(track.artistName)
                                            if (track.durationMs > 0L) add(formatGovernanceDuration(track.durationMs))
                                        }.joinToString(" · "),
                                        fontSize = 10.sp,
                                        color = GrandSoniqTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onTogglePreviewAudio(trackKey, track.audioUrl) },
                                    enabled = track.audioUrl.isNotBlank(),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (state.activeAudioKey == trackKey && state.isAudioPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                        contentDescription = stringResource(
                                            if (state.activeAudioKey == trackKey && state.isAudioPlaying) R.string.gov_editor_pause_audio else R.string.gov_editor_play_audio
                                        ),
                                        tint = if (track.audioUrl.isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (state.activeAudioKey == trackKey) {
                                SubmissionAudioPreviewBar(
                                    audioUrl = track.audioUrl,
                                    durationMs = if (state.audioTotalMs > 0L) state.audioTotalMs else track.durationMs,
                                    positionMs = state.audioPosMs,
                                    isActive = true,
                                    isPlaying = state.isAudioPlaying,
                                    isPreparing = state.isAudioPreparing,
                                    hasError = state.audioPreviewFailedKey == trackKey,
                                    onTogglePlay = { onTogglePreviewAudio(trackKey, track.audioUrl) },
                                    onSeekTo = onSeekPreviewAudio
                                )
                            }
                        }
                    }
                }
            } else if (item.type == "album") {
                Text(
                    text = stringResource(R.string.album_empty_songs),
                    fontSize = 11.sp,
                    color = GrandSoniqTextMuted
                )
            }
            if (canModerateOwnOrAny) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { onReview(item, ModerationStatus.APPROVED, approveDefaultNote) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_approve_btn), color = GrandSoniqAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            state.reviewDecisionNote = ""
                            state.pendingReviewDecision = item to ModerationStatus.REJECTED
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_reject_btn), color = GrandSoniqError, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            state.reviewDecisionNote = ""
                            state.pendingReviewDecision = item to ModerationStatus.REMOVED
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_remove_violation_btn), color = GrandSoniqError, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Text(stringResource(R.string.gov_self_submitted), fontSize = 11.sp, color = GrandSoniqError)
            }
        }
    }
}

@Composable
private fun EditorArtistsTabContent(
    state: EditorGovernanceState,
    artists: List<Artist>,
    catalogOptions: GovernanceCatalogOptions,
    catalogSongs: List<Song>,
    onPickAvatar: () -> Unit,
    onPickCover: () -> Unit,
    onSaveArtist: (id: String?, name: String, bio: String, avatarUrl: String, coverUrl: String, verified: Boolean) -> Unit,
    onUpdateSongArtists: (songId: String, songTitle: String, artistIds: List<String>, artistCredits: List<SongArtistCredit>) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_artist_profiles_count, artists.size),
            selected = state.artistSectionTab == "profiles",
            onClick = { state.artistSectionTab = "profiles" }
        )
        GovernanceChip(
            label = stringResource(R.string.gov_editor_sub_song_artists),
            selected = state.artistSectionTab == "song_artists",
            onClick = { state.artistSectionTab = "song_artists" }
        )
    }

    if (state.artistSectionTab == "song_artists") {
        SongParticipatingArtistsEditorCard(
            songs = catalogSongs.ifEmpty { catalogOptions.songs },
            artists = catalogOptions.artists,
            preselectedSongId = state.preselectedSongIdForArtists,
            onSaveSongArtists = onUpdateSongArtists
        )
    } else {
        GovernanceSectionCard(title = stringResource(R.string.gov_artists_editor_header, artists.size)) {
            if (state.showRestoredDraftBanner) {
                GovernanceRestoredDraftBanner(
                    onClearDraft = {
                        state.resetArtistForm()
                        state.showRestoredDraftBanner = false
                    }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GovernanceChip(
                    label = stringResource(R.string.gov_artist_add_tab),
                    selected = !state.artistManageTab,
                    onClick = {
                        state.artistManageTab = false
                        state.resetArtistForm()
                    }
                )
                GovernanceChip(
                    label = stringResource(R.string.gov_artist_manage_tab),
                    selected = state.artistManageTab,
                    onClick = { state.artistManageTab = true }
                )
            }

            if (!state.artistManageTab) {
                ArtistProfilePreviewCard(
                    name = state.artistName,
                    bio = state.artistBio,
                    avatarUrl = state.artistAvatar,
                    coverUrl = state.artistCover,
                    isVerified = state.artistVerified
                )
                GovernanceField(
                    value = state.artistName,
                    onValueChange = { state.artistName = it },
                    label = stringResource(R.string.gov_artist_new_name)
                )
                GovernanceField(
                    value = state.artistBio,
                    onValueChange = { state.artistBio = it },
                    label = stringResource(R.string.gov_artist_bio),
                    singleLine = false
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onPickAvatar,
                        enabled = !state.isUploadingImage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_pick_avatar_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                    }
                    OutlinedButton(
                        onClick = onPickCover,
                        enabled = !state.isUploadingImage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                    }
                }
                if (state.isUploadingImage) {
                    Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
                }
                UploadedImageDemoCard(
                    imageUrl = state.artistAvatar,
                    label = stringResource(R.string.gov_pick_avatar_btn),
                    isCircle = true,
                    onClear = { state.artistAvatar = "" }
                )
                UploadedImageDemoCard(
                    imageUrl = state.artistCover,
                    label = stringResource(R.string.gov_pick_cover_btn),
                    isWide = true,
                    onClear = { state.artistCover = "" }
                )
                PrimaryActionButton(
                    text = stringResource(R.string.gov_artist_add_btn),
                    enabled = state.artistName.isNotBlank() && !state.isUploadingImage,
                    onClick = {
                        onSaveArtist(null, state.artistName, state.artistBio, state.artistAvatar, state.artistCover, state.artistVerified)
                        state.resetArtistForm()
                    }
                )
            } else {
                if (state.editingArtistId != null) {
                    ArtistProfilePreviewCard(
                        name = state.artistName,
                        bio = state.artistBio,
                        avatarUrl = state.artistAvatar,
                        coverUrl = state.artistCover,
                        isVerified = state.artistVerified
                    )
                    GovernanceField(
                        value = state.artistName,
                        onValueChange = { state.artistName = it },
                        label = stringResource(R.string.gov_artist_new_name)
                    )
                    GovernanceField(
                        value = state.artistBio,
                        onValueChange = { state.artistBio = it },
                        label = stringResource(R.string.gov_artist_bio),
                        singleLine = false
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onPickAvatar,
                            enabled = !state.isUploadingImage,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.gov_pick_avatar_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                        }
                        OutlinedButton(
                            onClick = onPickCover,
                            enabled = !state.isUploadingImage,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                        }
                    }
                    if (state.isUploadingImage) {
                        Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
                    }
                    UploadedImageDemoCard(
                        imageUrl = state.artistAvatar,
                        label = stringResource(R.string.gov_pick_avatar_btn),
                        isCircle = true,
                        onClear = { state.artistAvatar = "" }
                    )
                    UploadedImageDemoCard(
                        imageUrl = state.artistCover,
                        label = stringResource(R.string.gov_pick_cover_btn),
                        isWide = true,
                        onClear = { state.artistCover = "" }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryActionButton(
                            text = stringResource(R.string.gov_artist_add_btn),
                            enabled = state.artistName.isNotBlank() && !state.isUploadingImage,
                            onClick = {
                                onSaveArtist(state.editingArtistId, state.artistName, state.artistBio, state.artistAvatar, state.artistCover, state.artistVerified)
                                state.resetArtistForm()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { state.resetArtistForm() },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
                        }
                    }
                    HorizontalDivider(color = GrandSoniqDivider)
                }

                val filteredArtists = remember(artists, state.artistSearchQuery) {
                    val rawQuery = state.artistSearchQuery.trim().lowercase()
                    val normQuery = rawQuery.normalizeForMatching()
                    if (rawQuery.isEmpty()) {
                        artists
                    } else {
                        artists.filter { art ->
                            art.name.lowercase().contains(rawQuery) ||
                                art.bio.lowercase().contains(rawQuery) ||
                                (normQuery.isNotEmpty() && (
                                    art.name.normalizeForMatching().contains(normQuery) ||
                                        art.bio.normalizeForMatching().contains(normQuery)
                                    ))
                        }
                    }
                }
                LaunchedEffect(state.artistSearchQuery) { state.artistsPage = 0 }
                val totalArtistPages = ((filteredArtists.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
                val safeArtistsPage = state.artistsPage.coerceIn(0, totalArtistPages - 1)
                val pagedArtists = remember(filteredArtists, safeArtistsPage) {
                    filteredArtists.drop(safeArtistsPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
                }

                GovernanceField(
                    value = state.artistSearchQuery,
                    onValueChange = { state.artistSearchQuery = it },
                    label = stringResource(R.string.gov_artist_search_hint),
                    leadingIcon = GrandSoniqIcons.Search,
                    trailingIcon = if (state.artistSearchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { state.artistSearchQuery = "" }) {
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
                if (filteredArtists.isEmpty()) {
                    GovernanceItemCard {
                        Text(
                            text = stringResource(R.string.gov_search_no_results),
                            fontSize = 12.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                }
                pagedArtists.forEach { art ->
                    GovernanceItemCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                                name = art.name,
                                avatarUrl = art.avatarUrl,
                                size = 44.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = art.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = GrandSoniqTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (art.isVerified) {
                                        StatusBadge(label = stringResource(R.string.gov_editor_artist_verified_badge), isPositive = true)
                                    }
                                }
                                Text(
                                    art.bio.ifBlank { stringResource(R.string.gov_artist_bio) },
                                    fontSize = 11.sp,
                                    color = GrandSoniqTextMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            EditorItemOverflowMenu(
                                actions = listOf(
                                    EditorOverflowAction(
                                        label = stringResource(R.string.gov_edit_item),
                                        onClick = {
                                            state.editingArtistId = art.id
                                            state.artistName = art.name
                                            state.artistBio = art.bio
                                            state.artistAvatar = art.avatarUrl
                                            state.artistCover = art.coverUrl
                                            state.artistVerified = art.isVerified
                                        }
                                    ),
                                    EditorOverflowAction(
                                        label = stringResource(R.string.gov_delete_item_btn),
                                        isDestructive = true,
                                        onClick = { state.pendingDeleteArtist = art }
                                    )
                                )
                            )
                        }
                    }
                }
                GovernancePaginationBar(
                    currentPage = safeArtistsPage,
                    totalPages = totalArtistPages,
                    totalItems = filteredArtists.size,
                    onPageChange = { state.artistsPage = it }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorCurationTabContent(
    state: EditorGovernanceState,
    editorialPlaylists: List<Playlist>,
    homeBanners: List<HomeBanner>,
    bannerTargetStatuses: Map<String, BannerTargetStatus>,
    catalogOptions: GovernanceCatalogOptions,
    editorDateFormatter: SimpleDateFormat,
    onPickPlaylistCover: () -> Unit,
    onPickBannerImage: () -> Unit,
    onPickBannerAttachment: () -> Unit = {},
    onSaveEditorialPlaylist: (id: String?, name: String, desc: String, coverUrl: String, songIds: List<String>) -> Unit,
    onSaveBanner: (id: String?, title: String, subtitle: String, detailContent: String, imageUrl: String, targetType: String, targetId: String, isActive: Boolean, attachmentUrl: String, attachmentName: String, attachmentMimeType: String) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_playlists_count, editorialPlaylists.size),
            selected = state.curationTab == "playlists",
            onClick = { state.curationTab = "playlists" }
        )
        GovernanceChip(
            label = stringResource(R.string.gov_editor_mode_banners_count, homeBanners.size),
            selected = state.curationTab == "banners",
            onClick = { state.curationTab = "banners" }
        )
    }

    if (state.curationTab == "playlists") {
        val selectedSongs = remember(catalogOptions.songs, state.selectedSongIds) {
            state.selectedSongIds.mapNotNull { sid -> catalogOptions.songs.firstOrNull { it.id == sid } }
        }
        val autoPlaylistCover = remember(state.editorialCoverUrl, selectedSongs) {
            state.editorialCoverUrl.ifBlank {
                selectedSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
            }
        }
        val totalPlaylistPages = ((editorialPlaylists.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safePlaylistsPage = state.playlistsPage.coerceIn(0, totalPlaylistPages - 1)
        val pagedPlaylists = remember(editorialPlaylists, safePlaylistsPage) {
            editorialPlaylists.drop(safePlaylistsPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_editorial_header, editorialPlaylists.size)) {
            if (state.showRestoredDraftBanner) {
                GovernanceRestoredDraftBanner(
                    onClearDraft = {
                        state.resetPlaylistForm()
                        state.showRestoredDraftBanner = false
                    }
                )
            }
            EditorialPlaylistPreviewCard(
                name = state.editorialName,
                description = state.editorialDesc,
                coverUrl = autoPlaylistCover,
                selectedSongs = selectedSongs
            )
            GovernanceField(
                value = state.editorialName,
                onValueChange = { state.editorialName = it },
                label = stringResource(R.string.gov_editorial_name_label)
            )
            GovernanceField(
                value = state.editorialDesc,
                onValueChange = { state.editorialDesc = it },
                label = stringResource(R.string.gov_editorial_desc_label)
            )
            OutlinedButton(
                onClick = onPickPlaylistCover,
                enabled = !state.isUploadingImage,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
            }
            UploadedImageDemoCard(
                imageUrl = state.editorialCoverUrl,
                label = stringResource(R.string.gov_pick_cover_btn),
                onClear = { state.editorialCoverUrl = "" }
            )
            SongMultiPickerBlock(
                label = stringResource(R.string.gov_song_picker_label, state.selectedSongIds.size),
                songs = catalogOptions.songs,
                selectedSongIds = state.selectedSongIds,
                onSelectedSongIdsChange = { state.selectedSongIds = it },
                allowReorder = true
            )
            if (state.isUploadingImage) {
                Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(
                    text = stringResource(R.string.gov_editorial_save_btn),
                    enabled = state.editorialName.isNotBlank() && !state.isUploadingImage,
                    onClick = {
                        onSaveEditorialPlaylist(
                            state.editingPlaylistId,
                            state.editorialName,
                            state.editorialDesc,
                            state.editorialCoverUrl,
                            state.selectedSongIds
                        )
                        state.resetPlaylistForm()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (state.editingPlaylistId != null) {
                    OutlinedButton(
                        onClick = { state.resetPlaylistForm() },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
                    }
                }
            }
            pagedPlaylists.forEach { pl ->
                GovernanceItemCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GrandSoniqArtwork(
                            url = pl.coverUrl,
                            modifier = Modifier.size(46.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = GrandSoniqIcons.PlaylistPlay
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(pl.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GrandSoniqTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val plMeta = buildList {
                                add(stringResource(R.string.gov_editor_playlist_tracks_count, pl.songIds.size))
                                if (pl.description.isNotBlank()) add(pl.description)
                                if (pl.updatedAt > 0L) add(editorDateFormatter.format(Date(pl.updatedAt)))
                            }.joinToString(" · ")
                            Text(
                                text = plMeta,
                                fontSize = 11.sp,
                                color = GrandSoniqTextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        EditorItemOverflowMenu(
                            actions = listOf(
                                EditorOverflowAction(
                                    label = stringResource(R.string.gov_edit_item),
                                    onClick = {
                                        state.editingPlaylistId = pl.id
                                        state.editorialName = pl.name
                                        state.editorialDesc = pl.description
                                        state.editorialCoverUrl = pl.coverUrl
                                        state.selectedSongIds = pl.songIds
                                    }
                                ),
                                EditorOverflowAction(
                                    label = stringResource(R.string.gov_delete_item_btn),
                                    isDestructive = true,
                                    onClick = { state.pendingDeletePlaylist = pl }
                                )
                            )
                        )
                    }
                }
            }
            GovernancePaginationBar(
                currentPage = safePlaylistsPage,
                totalPages = totalPlaylistPages,
                totalItems = editorialPlaylists.size,
                onPageChange = { state.playlistsPage = it }
            )
        }
    } else {
        val isNewsBanner = state.bannerTargetType == HomeBanner.TARGET_NEWS
        val isPremiumBanner = state.bannerTargetType == HomeBanner.TARGET_PREMIUM
        val verifiedArtistLabel = stringResource(R.string.gov_banner_artist_verified)
        val artistLabel = stringResource(R.string.common_artist)
        val songLabel = stringResource(R.string.gov_artist_song_tab)
        val targetOptions: List<BannerTargetOption> = remember(state.bannerTargetType, catalogOptions, verifiedArtistLabel, artistLabel) {
            when (state.bannerTargetType) {
                HomeBanner.TARGET_ALBUM -> catalogOptions.albums
                    .filter { it.isPubliclyApproved }
                    .map { BannerTargetOption(id = it.id, title = it.title, subtitle = it.artistName, imageUrl = it.coverUrl) }
                HomeBanner.TARGET_ARTIST -> catalogOptions.artists
                    .map {
                        BannerTargetOption(
                            id = it.id,
                            title = it.name,
                            subtitle = if (it.isVerified) verifiedArtistLabel else artistLabel,
                            imageUrl = it.avatarUrl.ifBlank { it.coverUrl }
                        )
                    }
                HomeBanner.TARGET_SONG -> catalogOptions.songs
                    .filter { it.isPubliclyApproved }
                    .map { BannerTargetOption(id = it.id, title = it.title, subtitle = it.artistName, imageUrl = it.coverUrl) }
                HomeBanner.TARGET_PLAYLIST -> catalogOptions.playlists
                    .filter { it.isPublic }
                    .map { BannerTargetOption(id = it.id, title = it.name, subtitle = it.ownerName, imageUrl = it.coverUrl) }
                else -> emptyList()
            }
        }
        val selectedTargetOption = remember(targetOptions, state.bannerTargetId) {
            targetOptions.firstOrNull { it.id == state.bannerTargetId }
        }
        val selectedTargetName = selectedTargetOption?.title.orEmpty()
        val effectiveBannerImageUrl = if (isNewsBanner || isPremiumBanner) {
            state.bannerImageUrl
        } else {
            selectedTargetOption?.imageUrl?.ifBlank { state.bannerImageUrl } ?: state.bannerImageUrl
        }
        val bannerTypes = remember(state.bannerTargetType) {
            if (state.bannerTargetType == HomeBanner.TARGET_SONG) {
                HomeBanner.CREATE_TARGET_TYPES + HomeBanner.TARGET_SONG
            } else {
                HomeBanner.CREATE_TARGET_TYPES
            }
        }
        val canSaveBanner = state.bannerTitle.isNotBlank() &&
            !state.isUploadingImage &&
            when {
                isNewsBanner -> state.bannerDetailContent.isNotBlank()
                isPremiumBanner -> true
                else -> state.bannerTargetId.isNotBlank()
            }

        val totalBannerPages = ((homeBanners.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safeBannersPage = state.bannersPage.coerceIn(0, totalBannerPages - 1)
        val pagedBanners = remember(homeBanners, safeBannersPage) {
            homeBanners.drop(safeBannersPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_banners_header, homeBanners.size)) {
            if (state.showRestoredDraftBanner) {
                GovernanceRestoredDraftBanner(
                    onClearDraft = {
                        state.resetBannerForm()
                        state.showRestoredDraftBanner = false
                    }
                )
            }
            PickerLabelText(stringResource(R.string.gov_preview_section_label))
            HomeBannerPreviewCard(
                title = state.bannerTitle,
                subtitle = state.bannerSubtitle,
                imageUrl = effectiveBannerImageUrl,
                targetType = state.bannerTargetType,
                targetName = selectedTargetName,
                detailContent = state.bannerDetailContent
            )
            if (state.editingBannerId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatusBadge(label = stringResource(R.string.gov_banner_editing_badge), isPositive = true)
                    TextButton(onClick = { state.resetBannerForm() }) {
                        Text(stringResource(R.string.gov_banner_new_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                    }
                }
            }

            PickerLabelText(stringResource(R.string.gov_banner_target_type_label))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bannerTypes.forEach { type ->
                    val typeLabel = when (type) {
                        HomeBanner.TARGET_ALBUM -> stringResource(R.string.home_banner_badge_album)
                        HomeBanner.TARGET_ARTIST -> stringResource(R.string.home_banner_badge_artist)
                        HomeBanner.TARGET_NEWS -> stringResource(R.string.gov_banner_type_news)
                        HomeBanner.TARGET_PREMIUM -> stringResource(R.string.home_banner_badge_premium)
                        HomeBanner.TARGET_SONG -> songLabel
                        else -> stringResource(R.string.home_banner_badge_playlist)
                    }
                    GovernanceChip(
                        label = typeLabel,
                        selected = state.bannerTargetType == type,
                        onClick = {
                            if (state.bannerTargetType != type) {
                                state.bannerTargetType = type
                                state.bannerTargetId = ""
                                state.bannerImageUrl = ""
                            }
                        }
                    )
                }
            }

            if (isNewsBanner || isPremiumBanner) {
                GovernanceField(
                    value = state.bannerTitle,
                    onValueChange = { state.bannerTitle = it },
                    label = stringResource(R.string.gov_banner_news_title_label)
                )
                GovernanceField(
                    value = state.bannerSubtitle,
                    onValueChange = { state.bannerSubtitle = it },
                    label = stringResource(R.string.gov_banner_news_summary_label),
                    singleLine = false
                )
                if (isNewsBanner) {
                    GovernanceField(
                        value = state.bannerDetailContent,
                        onValueChange = { state.bannerDetailContent = it },
                        label = stringResource(R.string.gov_banner_news_detail_label),
                        singleLine = false
                    )
                }
            } else {
                val pickerSearchHint = when (state.bannerTargetType) {
                    HomeBanner.TARGET_ALBUM -> stringResource(R.string.gov_banner_search_album_hint)
                    HomeBanner.TARGET_ARTIST -> stringResource(R.string.gov_artist_search_hint)
                    HomeBanner.TARGET_SONG -> stringResource(R.string.gov_search_songs_hint)
                    else -> stringResource(R.string.gov_banner_search_playlist_hint)
                }
                BannerTargetSearchPicker(
                    label = stringResource(R.string.gov_banner_target_picker_label),
                    searchPlaceholder = pickerSearchHint,
                    emptyMessage = stringResource(R.string.gov_banner_target_no_match),
                    options = targetOptions,
                    selectedId = state.bannerTargetId,
                    onSelect = { option ->
                        state.bannerTargetId = option.id
                        state.bannerImageUrl = option.imageUrl
                        if (state.bannerTitle.isBlank()) {
                            state.bannerTitle = option.title
                        }
                    },
                    onClearSelection = {
                        state.bannerTargetId = ""
                        state.bannerImageUrl = ""
                    }
                )
                GovernanceField(
                    value = state.bannerTitle,
                    onValueChange = { state.bannerTitle = it },
                    label = stringResource(R.string.gov_banner_title_label)
                )
                GovernanceField(
                    value = state.bannerSubtitle,
                    onValueChange = { state.bannerSubtitle = it },
                    label = stringResource(R.string.gov_banner_subtitle_optional_label)
                )
            }

            if (isNewsBanner) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickBannerImage,
                        enabled = !state.isUploadingImage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(
                                if (state.bannerImageUrl.isBlank()) R.string.gov_pick_banner_image_btn
                                else R.string.gov_replace_banner_image_btn
                            ),
                            fontSize = 12.sp,
                            color = GrandSoniqAccent
                        )
                    }
                    if (state.bannerImageUrl.isNotBlank()) {
                        TextButton(
                            onClick = { state.bannerImageUrl = "" },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.gov_banner_clear_image_btn), fontSize = 11.sp, color = GrandSoniqTextMuted)
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.gov_banner_auto_art_hint),
                    fontSize = 11.sp,
                    color = GrandSoniqTextMuted
                )
                UploadedImageDemoCard(
                    imageUrl = state.bannerImageUrl,
                    label = stringResource(R.string.gov_pick_banner_image_btn),
                    isWide = true,
                    onClear = { state.bannerImageUrl = "" }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickBannerAttachment,
                        enabled = !state.isUploadingAttachment,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(
                                if (state.bannerAttachmentUrl.isBlank()) R.string.gov_banner_pick_attachment_btn
                                else R.string.gov_banner_replace_attachment_btn
                            ),
                            fontSize = 12.sp,
                            color = GrandSoniqAccent
                        )
                    }
                    if (state.bannerAttachmentUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                state.bannerAttachmentUrl = ""
                                state.bannerAttachmentName = ""
                                state.bannerAttachmentMimeType = ""
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.gov_banner_clear_attachment_btn), fontSize = 11.sp, color = GrandSoniqTextMuted)
                        }
                    }
                }
                if (state.bannerAttachmentUrl.isNotBlank()) {
                    Text(
                        text = stringResource(
                            R.string.gov_banner_attachment_ready,
                            state.bannerAttachmentName.ifBlank { state.bannerAttachmentUrl }
                        ),
                        fontSize = 11.sp,
                        color = GrandSoniqAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.isUploadingAttachment) {
                    Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
                }
            }

            if (state.isUploadingImage) {
                Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        R.string.gov_banner_active_toggle,
                        stringResource(if (state.bannerIsActive) R.string.common_on else R.string.common_off)
                    ),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp
                )
                Switch(
                    checked = state.bannerIsActive,
                    onCheckedChange = { state.bannerIsActive = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = GrandSoniqOnAccent, checkedTrackColor = GrandSoniqAccent)
                )
            }

            if (state.bannerTitle.isNotBlank() && !canSaveBanner && !state.isUploadingImage) {
                Text(
                    text = stringResource(
                        if (isNewsBanner) R.string.gov_err_banner_detail_required
                        else R.string.gov_err_banner_target_required
                    ),
                    fontSize = 11.sp,
                    color = GrandSoniqError
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(
                    text = stringResource(
                        if (state.editingBannerId != null) R.string.gov_banner_update_btn
                        else R.string.gov_banner_save_btn
                    ),
                    enabled = canSaveBanner,
                    onClick = {
                        onSaveBanner(
                            state.editingBannerId,
                            state.bannerTitle,
                            state.bannerSubtitle,
                            state.bannerDetailContent,
                            effectiveBannerImageUrl,
                            state.bannerTargetType,
                            state.bannerTargetId,
                            state.bannerIsActive,
                            state.bannerAttachmentUrl,
                            state.bannerAttachmentName,
                            state.bannerAttachmentMimeType
                        )
                        state.resetBannerForm()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (state.editingBannerId != null) {
                    OutlinedButton(
                        onClick = { state.resetBannerForm() },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.gov_artist_cancel_edit), fontSize = 12.sp, color = GrandSoniqTextMuted)
                    }
                }
            }

            if (homeBanners.isNotEmpty()) {
                HorizontalDivider(color = GrandSoniqDivider.copy(alpha = 0.6f))
            } else {
                Text(
                    text = stringResource(R.string.gov_banners_empty),
                    fontSize = 12.sp,
                    color = GrandSoniqTextMuted
                )
            }

            pagedBanners.forEach { banner ->
                val normType = banner.normalizedTargetType
                val statusFromServer = bannerTargetStatuses[banner.id]
                val localResolvedName = remember(banner, catalogOptions) {
                    when (normType) {
                        HomeBanner.TARGET_ALBUM -> catalogOptions.albums.firstOrNull { it.id == banner.targetId }?.title
                        HomeBanner.TARGET_ARTIST -> catalogOptions.artists.firstOrNull { it.id == banner.targetId }?.name
                        HomeBanner.TARGET_SONG -> catalogOptions.songs.firstOrNull { it.id == banner.targetId }?.title
                        HomeBanner.TARGET_PLAYLIST -> catalogOptions.playlists.firstOrNull { it.id == banner.targetId }?.name
                        else -> null
                    }.orEmpty()
                }
                val targetName = statusFromServer?.displayName?.ifBlank { localResolvedName } ?: localResolvedName
                val isTargetMissing = !banner.isNewsBanner && !banner.isPremiumBanner &&
                    (banner.targetId.isBlank() || statusFromServer?.isAvailable == false)
                val bannerTypeLabel = when (normType) {
                    HomeBanner.TARGET_NEWS -> stringResource(R.string.home_banner_badge_news)
                    HomeBanner.TARGET_ALBUM -> stringResource(R.string.home_banner_badge_album)
                    HomeBanner.TARGET_ARTIST -> stringResource(R.string.home_banner_badge_artist)
                    HomeBanner.TARGET_PREMIUM -> stringResource(R.string.home_banner_badge_premium)
                    HomeBanner.TARGET_SONG -> songLabel
                    else -> stringResource(R.string.home_banner_badge_playlist)
                }

                GovernanceItemCard {
                    val resolvedBannerImageUrl = if (banner.isNewsBanner || banner.isPremiumBanner) {
                        banner.imageUrl
                    } else {
                        statusFromServer?.imageUrl?.ifBlank { banner.imageUrl } ?: banner.imageUrl
                    }
                    val previewBanner = banner.copy(
                        imageUrl = resolvedBannerImageUrl,
                        subtitle = banner.subtitle.ifBlank { targetName }
                    )
                    val metaText = when {
                        banner.isNewsBanner || banner.isPremiumBanner -> bannerTypeLabel
                        isTargetMissing -> stringResource(R.string.gov_banner_item_broken_target, bannerTypeLabel)
                        targetName.isNotBlank() -> "$bannerTypeLabel · $targetName"
                        else -> bannerTypeLabel
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ntu.ntth.grandsoniq.core.ui.GrandSoniqHomeBannerCard(
                            banner = previewBanner,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = metaText,
                                fontSize = 11.sp,
                                color = if (isTargetMissing) GrandSoniqError else GrandSoniqTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(
                                label = stringResource(if (banner.isActive) R.string.common_on else R.string.common_off),
                                isPositive = banner.isActive
                            )
                            EditorItemOverflowMenu(
                                actions = listOf(
                                    EditorOverflowAction(
                                        label = stringResource(R.string.gov_edit_item),
                                        onClick = {
                                            state.editingBannerId = banner.id
                                            state.bannerTitle = banner.title
                                            state.bannerSubtitle = banner.subtitle
                                            state.bannerDetailContent = banner.detailContent
                                            state.bannerImageUrl = banner.imageUrl
                                            state.bannerAttachmentUrl = banner.attachmentUrl
                                            state.bannerAttachmentName = banner.attachmentName
                                            state.bannerAttachmentMimeType = banner.attachmentMimeType
                                            state.bannerTargetType = banner.normalizedTargetType
                                            state.bannerTargetId = banner.targetId
                                            state.bannerIsActive = banner.isActive
                                        }
                                    ),
                                    EditorOverflowAction(
                                        label = stringResource(R.string.gov_delete_item_btn),
                                        isDestructive = true,
                                        onClick = { state.pendingDeleteBanner = banner }
                                    )
                                )
                            )
                        }
                    }
                }
            }
            GovernancePaginationBar(
                currentPage = safeBannersPage,
                totalPages = totalBannerPages,
                totalItems = homeBanners.size,
                onPageChange = { state.bannersPage = it }
            )
        }
    }
}

@Composable
private fun EditorOperationsTabContent(
    state: EditorGovernanceState,
    reports: List<FeedbackReport>,
    genres: List<GenreItem>,
    chartSongs: List<Song>,
    editorDateFormatter: SimpleDateFormat,
    resolveDefaultNote: String,
    onResolveReport: (FeedbackReport, String) -> Unit,
    onPlaySong: ((Song, List<Song>) -> Unit)? = null
) {
    val opTabs = listOf(
        "reports" to stringResource(R.string.gov_editor_mode_reports_count, reports.size),
        "genres" to stringResource(R.string.gov_sub_genres),
        "charts" to stringResource(R.string.gov_sub_charts)
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(opTabs, key = { "ed_op_tab_${it.first}" }) { (key, label) ->
            GovernanceChip(
                label = label,
                selected = state.operationsTab == key,
                onClick = { state.operationsTab = key }
            )
        }
    }

    when (state.operationsTab) {
        "genres" -> GovernanceSectionCard(title = stringResource(R.string.gov_sub_genres)) {
            if (genres.isEmpty()) {
                Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            genres.forEach { genre ->
                GovernanceItemCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(genre.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqTextPrimary)
                            Text(genre.id, fontSize = 11.sp, color = GrandSoniqTextMuted)
                        }
                        StatusBadge(
                            label = stringResource(R.string.gov_genre_usage_count, genre.songCount),
                            isPositive = genre.songCount > 0
                        )
                    }
                }
            }
        }
        "charts" -> GovernanceSectionCard(title = stringResource(R.string.gov_sub_charts)) {
            if (chartSongs.isEmpty()) {
                Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            chartSongs.forEachIndexed { idx, song ->
                GovernanceItemCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = onPlaySong != null) { onPlaySong?.invoke(song, chartSongs) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("#${idx + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqAccent)
                        GrandSoniqArtwork(
                            url = song.coverUrl,
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(8.dp),
                            fallbackIcon = GrandSoniqIcons.MusicNote
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${song.artistName} · ${song.playCount}", fontSize = 11.sp, color = GrandSoniqTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        else -> {
        val filteredReports = remember(reports, state.reportStatusFilter) {
            when (state.reportStatusFilter) {
                "open" -> reports.filter {
                    it.status == ReportStatus.OPEN || it.status == ReportStatus.IN_REVIEW
                }
                "resolved" -> reports.filter {
                    it.status == ReportStatus.RESOLVED || it.status == ReportStatus.DISMISSED
                }
                else -> reports
            }
        }
        LaunchedEffect(state.reportStatusFilter) { state.reportsPage = 0 }
        val totalReportPages = ((filteredReports.size + EDITOR_PAGE_SIZE - 1) / EDITOR_PAGE_SIZE).coerceAtLeast(1)
        val safeReportsPage = state.reportsPage.coerceIn(0, totalReportPages - 1)
        val pagedReports = remember(filteredReports, safeReportsPage) {
            filteredReports.drop(safeReportsPage * EDITOR_PAGE_SIZE).take(EDITOR_PAGE_SIZE)
        }

        GovernanceSectionCard(title = stringResource(R.string.gov_reports_header, filteredReports.size)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val filters = listOf(
                    "all" to R.string.gov_song_filter_all,
                    "open" to R.string.gov_kpi_open_reports,
                    "resolved" to R.string.gov_resolve_btn
                )
                items(filters, key = { "rep_filter_${it.first}" }) { (key, labelRes) ->
                    GovernanceChip(
                        label = stringResource(labelRes),
                        selected = state.reportStatusFilter == key,
                        onClick = { state.reportStatusFilter = key }
                    )
                }
            }
            if (filteredReports.isEmpty()) {
                Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
            }
            pagedReports.forEach { rep ->
                GovernanceItemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${rep.category}: ${rep.title.ifBlank { rep.targetType }}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = GrandSoniqTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(
                                label = stringResource(rep.status.displayNameRes),
                                isPositive = rep.status == ReportStatus.RESOLVED,
                                isError = rep.status == ReportStatus.OPEN
                            )
                        }
                        if (rep.content.isNotBlank()) {
                            Text(rep.content, fontSize = 11.sp, color = GrandSoniqTextMuted)
                        }
                        val reportMeta = buildList {
                            if (rep.targetType.isNotBlank()) add(rep.targetType)
                            if (rep.createdAt > 0L) add(editorDateFormatter.format(Date(rep.createdAt)))
                        }.joinToString(" · ")
                        if (reportMeta.isNotBlank()) {
                            Text(reportMeta, fontSize = 10.sp, color = GrandSoniqTextMuted)
                        }
                        if (rep.resolutionNote.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.gov_editor_report_resolved_note, rep.resolutionNote),
                                fontSize = 11.sp,
                                color = GrandSoniqAccent
                            )
                        }
                        if (rep.status != ReportStatus.RESOLVED) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                OutlinedButton(
                                    onClick = { onResolveReport(rep, resolveDefaultNote) },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(stringResource(R.string.gov_resolve_btn), color = GrandSoniqAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
            GovernancePaginationBar(
                currentPage = safeReportsPage,
                totalPages = totalReportPages,
                totalItems = filteredReports.size,
                onPageChange = { state.reportsPage = it }
            )
        }
        }
    }
}

@Composable
private fun EditorGovernanceConfirmDialogs(
    state: EditorGovernanceState,
    onDeleteArtist: (id: String, name: String) -> Unit,
    onDeleteEditorialPlaylist: (id: String) -> Unit,
    onDeleteBanner: (id: String) -> Unit,
    onRemoveSong: (songId: String, title: String, reason: String) -> Unit,
    onRemoveAlbum: (albumId: String, title: String, reason: String) -> Unit,
    onReview: (CatalogSubmission, ModerationStatus, String) -> Unit = { _, _, _ -> }
) {
    state.pendingReviewDecision?.let { (targetSub, nextDecision) ->
        val cleanReason = state.reviewDecisionNote.trim()
        AlertDialog(
            onDismissRequest = { state.pendingReviewDecision = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_reject_modal_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(targetSub.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GrandSoniqTextPrimary)
                    GovernanceField(
                        value = state.reviewDecisionNote,
                        onValueChange = { state.reviewDecisionNote = it },
                        label = stringResource(R.string.gov_reject_modal_note_hint),
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cleanReason.isNotEmpty(),
                    onClick = {
                        onReview(targetSub, nextDecision, cleanReason)
                        state.pendingReviewDecision = null
                        state.reviewDecisionNote = ""
                    }
                ) {
                    Text(
                        text = stringResource(
                            if (nextDecision == ModerationStatus.REMOVED) R.string.gov_remove_violation_btn
                            else R.string.gov_reject_btn
                        ),
                        color = if (cleanReason.isNotEmpty()) GrandSoniqError else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingReviewDecision = null }) {
                    Text(stringResource(R.string.gov_confirm_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }
    state.pendingDeletePlaylist?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { state.pendingDeletePlaylist = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_editorial_delete_confirm_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.gov_editorial_delete_confirm_body, toDelete.name),
                    color = GrandSoniqTextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.pendingDeletePlaylist = null
                        if (state.editingPlaylistId == toDelete.id) {
                            state.resetPlaylistForm()
                        }
                        onDeleteEditorialPlaylist(toDelete.id)
                    }
                ) {
                    Text(stringResource(R.string.gov_delete_item_btn), color = GrandSoniqError, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingDeletePlaylist = null }) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }

    state.pendingDeleteBanner?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { state.pendingDeleteBanner = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_banner_delete_confirm_title),
                    color = GrandSoniqTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.gov_banner_delete_confirm_body, toDelete.title),
                    color = GrandSoniqTextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.pendingDeleteBanner = null
                        if (state.editingBannerId == toDelete.id) {
                            state.resetBannerForm()
                        }
                        onDeleteBanner(toDelete.id)
                    }
                ) {
                    Text(stringResource(R.string.gov_delete_item_btn), color = GrandSoniqError, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingDeleteBanner = null }) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }

    state.pendingDeleteArtist?.let { targetArtist ->
        AlertDialog(
            onDismissRequest = { state.pendingDeleteArtist = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(stringResource(R.string.gov_artist_delete_confirm_title), color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(stringResource(R.string.gov_artist_delete_confirm_body, targetArtist.name), color = GrandSoniqTextMuted, fontSize = 13.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteArtist(targetArtist.id, targetArtist.name)
                    if (state.editingArtistId == targetArtist.id) {
                        state.resetArtistForm()
                    }
                    state.pendingDeleteArtist = null
                }) {
                    Text(stringResource(R.string.gov_remove_violation_btn), color = GrandSoniqError, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingDeleteArtist = null }) {
                    Text(stringResource(R.string.gov_artist_cancel_edit), color = GrandSoniqTextMuted)
                }
            }
        )
    }

    val songToRemove = state.pendingRemoveSong
    if (songToRemove != null) {
        val cleanReason = state.removeSongReason.trim()
        AlertDialog(
            onDismissRequest = { state.pendingRemoveSong = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_remove_song_dialog_title, songToRemove.title),
                    color = GrandSoniqTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.gov_remove_song_dialog_desc),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                    GovernanceField(
                        value = state.removeSongReason,
                        onValueChange = { state.removeSongReason = it },
                        label = stringResource(R.string.gov_remove_song_reason_label),
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cleanReason.isNotEmpty(),
                    onClick = {
                        onRemoveSong(songToRemove.id, songToRemove.title, cleanReason)
                        state.pendingRemoveSong = null
                        state.removeSongReason = ""
                    }
                ) {
                    Text(
                        text = stringResource(R.string.gov_remove_violation_btn),
                        color = if (cleanReason.isNotEmpty()) GrandSoniqError else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingRemoveSong = null }) {
                    Text(stringResource(R.string.gov_confirm_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }

    val albumToRemove = state.pendingRemoveAlbum
    if (albumToRemove != null) {
        val cleanReason = state.removeSongReason.trim()
        AlertDialog(
            onDismissRequest = { state.pendingRemoveAlbum = null },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.gov_remove_album_dialog_title, albumToRemove.title),
                    color = GrandSoniqTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.gov_remove_album_dialog_desc),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                    GovernanceField(
                        value = state.removeSongReason,
                        onValueChange = { state.removeSongReason = it },
                        label = stringResource(R.string.gov_remove_song_reason_label),
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cleanReason.isNotEmpty(),
                    onClick = {
                        onRemoveAlbum(albumToRemove.id, albumToRemove.title, cleanReason)
                        state.pendingRemoveAlbum = null
                        state.removeSongReason = ""
                    }
                ) {
                    Text(
                        text = stringResource(R.string.gov_remove_violation_btn),
                        color = if (cleanReason.isNotEmpty()) GrandSoniqError else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingRemoveAlbum = null }) {
                    Text(stringResource(R.string.gov_confirm_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Editor Governance")
@Composable
private fun EditorGovernanceSectionPreview() {
    val previewUser = User(
        uid = "editor_001",
        email = "editor@grandsoniq.com",
        adminRoles = listOf(AdminRole.EDITOR),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            EditorGovernanceSection(
                user = previewUser,
                tierConfig = TierQuotaConfig(freeDailySkipLimit = 6),
                queue = listOf(
                    CatalogSubmission(
                        id = "s_q1",
                        type = "song",
                        title = "Bản Nháp Mới",
                        artistName = "Sơn Tùng M-TP",
                        publisherName = "M-TP Entertainment",
                        genreId = "vpop",
                        durationMs = 218_000L,
                        audioUrl = "https://cdn.example/song_320.mp3",
                        audioUrls = AudioUrls(
                            normal = "https://cdn.example/song_128.mp3",
                            high = "https://cdn.example/song_320.mp3",
                            lossless = "https://cdn.example/song_flac.flac"
                        ),
                        lyrics = "[00:10.00] Giai điệu mới vang lên...",
                        moderationStatus = ModerationStatus.PENDING
                    ),
                    CatalogSubmission(
                        id = "a_q1",
                        type = "album",
                        title = "Sky Tour Live",
                        artistName = "Sơn Tùng M-TP",
                        albumTracks = listOf(
                            SubmissionTrackPreview(
                                id = "t1",
                                title = "Chạy Ngay Đi",
                                artistName = "Sơn Tùng M-TP",
                                audioUrl = "https://cdn.example/t1.mp3",
                                durationMs = 248_000L
                            )
                        ),
                        moderationStatus = ModerationStatus.PENDING
                    )
                ),
                artists = previewCatalogSample.artists,
                editorialPlaylists = previewCatalogSample.playlists,
                homeBanners = emptyList(),
                reports = emptyList(),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onReview = { _, _, _ -> },
                onSaveArtist = { _, _, _, _, _, _ -> },
                onDeleteArtist = { _, _ -> },
                onUpdateSongArtists = { _, _, _, _ -> },
                onSaveEditorialPlaylist = { _, _, _, _, _ -> },
                onDeleteEditorialPlaylist = {},
                onSaveBanner = { _, _, _, _, _, _, _, _, _, _, _ -> },
                onDeleteBanner = {},
                onUpdateTierPolicies = {},
                onResolveReport = { _, _ -> }
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Editor Governance - Artists")
@Composable
private fun EditorGovernanceArtistsPreview() {
    EditorSubSectionPreviewShell(EditorSubSection.ARTISTS)
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Editor Governance - Playlists")
@Composable
private fun EditorGovernancePlaylistsPreview() {
    EditorSubSectionPreviewShell(EditorSubSection.CURATION, initialInnerMode = "playlists")
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Editor Governance - Banners")
@Composable
private fun EditorGovernanceBannersPreview() {
    EditorSubSectionPreviewShell(EditorSubSection.CURATION, initialInnerMode = "banners")
}

@Composable
private fun EditorSubSectionPreviewShell(
    initialSubSection: EditorSubSection,
    initialInnerMode: String = ""
) {
    val previewUser = User(
        uid = "editor_001",
        email = "editor@grandsoniq.com",
        adminRoles = listOf(AdminRole.EDITOR),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            EditorGovernanceSection(
                user = previewUser,
                tierConfig = TierQuotaConfig(freeDailySkipLimit = 6),
                queue = emptyList(),
                artists = previewCatalogSample.artists,
                editorialPlaylists = previewCatalogSample.playlists,
                homeBanners = listOf(
                    HomeBanner(
                        id = "b1",
                        title = "V-Pop Cuối Tuần",
                        subtitle = "Tổng hợp những ca khúc thịnh hành",
                        targetType = HomeBanner.TARGET_PLAYLIST,
                        targetId = "pl1",
                        isActive = true
                    ),
                    HomeBanner(
                        id = "b2",
                        title = "Lịch Phát Hành Tháng Mới",
                        subtitle = "Cập nhật loạt sản phẩm âm nhạc độc quyền sắp ra mắt",
                        detailContent = "Trong tháng này, GrandSoniq hợp tác cùng nhiều nghệ sĩ trẻ phát hành các bản thu Lossless độc quyền hàng tuần.",
                        targetType = HomeBanner.TARGET_NEWS,
                        isActive = true
                    )
                ),
                reports = emptyList(),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onReview = { _, _, _ -> },
                onSaveArtist = { _, _, _, _, _, _ -> },
                onDeleteArtist = { _, _ -> },
                onUpdateSongArtists = { _, _, _, _ -> },
                onSaveEditorialPlaylist = { _, _, _, _, _ -> },
                onDeleteEditorialPlaylist = {},
                onSaveBanner = { _, _, _, _, _, _, _, _, _, _, _ -> },
                onDeleteBanner = {},
                onUpdateTierPolicies = {},
                onResolveReport = { _, _ -> },
                initialSubSection = initialSubSection,
                initialInnerMode = initialInnerMode
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun formatNameAndId(name: String, id: String): String {
    val cleanName = name.trim()
    val cleanId = id.trim()
    return when {
        cleanName.isNotBlank() && cleanId.isNotBlank() && cleanName != cleanId ->
            "$cleanName (${stringResource(R.string.gov_editor_detail_id_format, cleanId)})"
        cleanName.isNotBlank() -> cleanName
        cleanId.isNotBlank() -> stringResource(R.string.gov_editor_detail_id_format, cleanId)
        else -> ""
    }
}

@Composable
private fun EditorSubmissionDetailDialog(
    item: CatalogSubmission,
    state: EditorGovernanceState,
    moderationDirectory: EditorModerationDirectory = EditorModerationDirectory(),
    editorDateFormatter: SimpleDateFormat,
    onTogglePreviewAudio: (key: String, url: String) -> Unit,
    onSeekPreviewAudio: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var previewCanvasUrl by remember(item.id) { mutableStateOf<String?>(null) }
    var previewCanvasTitle by remember(item.id) { mutableStateOf("") }
    val scrollState = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = GrandSoniqPanel,
            border = BorderStroke(1.dp, GrandSoniqDivider)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.gov_editor_detail_title),
                        color = GrandSoniqTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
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

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        GrandSoniqArtwork(
                            url = item.coverUrl.ifBlank { item.albumTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
                            modifier = Modifier.size(84.dp),
                            shape = RoundedCornerShape(12.dp),
                            fallbackIcon = if (item.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = item.title,
                                color = GrandSoniqTextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (item.id.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.gov_editor_detail_id_format, item.id),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            StatusBadge(
                                label = stringResource(item.moderationStatus.displayNameRes),
                                isPositive = item.moderationStatus == ModerationStatus.APPROVED,
                                isError = item.moderationStatus == ModerationStatus.REJECTED || item.moderationStatus == ModerationStatus.REMOVED
                            )
                            val metaParts = buildList {
                                add(stringResource(if (item.type == "album") R.string.home_banner_badge_album else R.string.search_badge_song))
                                if (item.genreId.isNotBlank()) add(item.genreId.uppercase())
                                if (item.type == "song" && item.durationMs > 0L) add(formatGovernanceDuration(item.durationMs))
                                if (item.type == "song" && item.playCount > 0L) add(stringResource(R.string.gov_editor_plays_count, item.playCount))
                                if (item.createdAt > 0L) add(editorDateFormatter.format(Date(item.createdAt)))
                            }.joinToString(" · ")
                            Text(metaParts, color = GrandSoniqTextMuted, fontSize = 11.sp)
                        }
                    }

                    HorizontalDivider(color = GrandSoniqDivider)

                    val resolvedPublisherName = item.publisherName.ifBlank {
                        moderationDirectory.publisherNamesById[item.publisherId].orEmpty()
                    }
                    val resolvedSubmitterName = item.submittedByName.ifBlank {
                        moderationDirectory.userNamesByUid[item.submittedByUid].orEmpty()
                    }
                    val resolvedReviewerName = item.reviewedByName.ifBlank {
                        moderationDirectory.userNamesByUid[item.reviewedBy].orEmpty()
                    }
                    val resolvedGenreName = item.genreName.ifBlank {
                        moderationDirectory.genreNamesById[item.genreId].orEmpty()
                    }

                    // 1. Đơn vị phát hành (ID + tên)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PickerLabelText(stringResource(R.string.gov_editor_detail_publisher))
                        if (item.publisherId.isNotBlank() || resolvedPublisherName.isNotBlank()) {
                            Text(
                                text = formatNameAndId(resolvedPublisherName, item.publisherId),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.gov_editor_detail_independent_publisher),
                                color = GrandSoniqTextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // 2. Nghệ sĩ tham gia kèm vai trò & ID
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PickerLabelText(stringResource(R.string.gov_editor_detail_artists))
                        if (item.artistCredits.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                item.artistCredits.forEach { credit ->
                                    val artistDisplayName = item.artistCreditNames[credit.artistId]
                                        ?.takeIf { it.isNotBlank() && it != credit.artistId }
                                        ?: moderationDirectory.artistNamesById[credit.artistId]
                                            ?.takeIf { it.isNotBlank() }
                                        .orEmpty()
                                    val label = formatNameAndId(artistDisplayName, credit.artistId)
                                    val roleLabel = stringResource(credit.role.labelRes())
                                    StatusBadge(
                                        label = "$label · $roleLabel",
                                        isPositive = credit.role == SongArtistRole.MAIN
                                    )
                                }
                            }
                        } else {
                            val fallbackArtistName = item.artistName.ifBlank {
                                moderationDirectory.artistNamesById[item.artistId].orEmpty()
                            }
                            Text(
                                text = formatNameAndId(
                                    name = fallbackArtistName.ifBlank { stringResource(R.string.common_artist) },
                                    id = item.artistId
                                ),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // 3. Người đăng (ID + tên)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PickerLabelText(stringResource(R.string.gov_editor_detail_submitter))
                        if (item.submittedByUid.isNotBlank() || resolvedSubmitterName.isNotBlank()) {
                            Text(
                                text = formatNameAndId(resolvedSubmitterName, item.submittedByUid),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.gov_editor_detail_unknown),
                                color = GrandSoniqTextMuted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // 4. Thể loại (đối với bài hát)
                    if (item.type == "song" && (item.genreId.isNotBlank() || resolvedGenreName.isNotBlank())) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_genre))
                            Text(
                                text = formatNameAndId(resolvedGenreName, item.genreId),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // 5. Ngày gửi duyệt
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PickerLabelText(stringResource(R.string.gov_editor_detail_submitted_at))
                        Text(
                            text = if (item.createdAt > 0L) {
                                editorDateFormatter.format(Date(item.createdAt))
                            } else {
                                stringResource(R.string.gov_editor_detail_unknown)
                            },
                            color = if (item.createdAt > 0L) GrandSoniqTextPrimary else GrandSoniqTextMuted,
                            fontSize = 13.sp
                        )
                    }

                    // 6. Ngày duyệt & Người duyệt (nếu có)
                    val reviewedAtMs = item.reviewedAt
                    if (reviewedAtMs != null && reviewedAtMs > 0L) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_reviewed_at))
                            Text(
                                text = editorDateFormatter.format(Date(reviewedAtMs)),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }
                    if (item.reviewedBy.isNotBlank() || resolvedReviewerName.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_reviewed_by))
                            Text(
                                text = formatNameAndId(resolvedReviewerName, item.reviewedBy),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (item.reviewNote.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.gov_review_note_format, item.reviewNote),
                            color = if (item.moderationStatus == ModerationStatus.APPROVED) GrandSoniqTextMuted else GrandSoniqError,
                            fontSize = 12.sp
                        )
                    }

                    if (item.type == "song") {
                        // Video Canvas
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_canvas))
                            if (item.shortVideoUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        previewCanvasUrl = item.shortVideoUrl
                                        previewCanvasTitle = item.title
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = stringResource(R.string.gov_canvas_preview_btn),
                                        color = GrandSoniqAccent,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.gov_editor_detail_no_canvas),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        // Nghe thử âm thanh 3 chất lượng
                        val availableTiers = remember(item.id, item.audioUrls, item.audioUrl) {
                            buildList {
                                if (item.audioUrls.normal.isNotBlank()) add(AudioQuality.NORMAL to item.audioUrls.normal)
                                if (item.audioUrls.high.isNotBlank()) add(AudioQuality.HIGH to item.audioUrls.high)
                                if (item.audioUrls.lossless.isNotBlank()) add(AudioQuality.LOSSLESS to item.audioUrls.lossless)
                                if (isEmpty() && item.audioUrl.isNotBlank()) add(AudioQuality.HIGH to item.audioUrl)
                            }
                        }
                        var selectedTier by remember(item.id, availableTiers) {
                            mutableStateOf(
                                availableTiers.firstOrNull { it.first == AudioQuality.HIGH }?.first
                                    ?: availableTiers.firstOrNull()?.first
                                    ?: AudioQuality.HIGH
                            )
                        }
                        val previewAudioUrl = availableTiers.firstOrNull { it.first == selectedTier }?.second
                            ?: item.audioUrl
                        val detailAudioKey = "detail_song_${item.id}_${selectedTier.name}"

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_audio))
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
                                                val wasPlaying = state.activeAudioKey?.startsWith("detail_song_${item.id}_") == true
                                                selectedTier = tier
                                                val tierUrl = availableTiers.firstOrNull { it.first == tier }?.second.orEmpty()
                                                if (wasPlaying && tierUrl.isNotBlank()) {
                                                    onTogglePreviewAudio("detail_song_${item.id}_${tier.name}", tierUrl)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            SubmissionAudioPreviewBar(
                                audioUrl = previewAudioUrl,
                                durationMs = if (state.activeAudioKey == detailAudioKey && state.audioTotalMs > 0L) state.audioTotalMs else item.durationMs,
                                positionMs = if (state.activeAudioKey == detailAudioKey) state.audioPosMs else 0L,
                                isActive = state.activeAudioKey == detailAudioKey,
                                isPlaying = state.activeAudioKey == detailAudioKey && state.isAudioPlaying,
                                isPreparing = state.activeAudioKey == detailAudioKey && state.isAudioPreparing,
                                hasError = state.audioPreviewFailedKey == detailAudioKey,
                                onTogglePlay = { onTogglePreviewAudio(detailAudioKey, previewAudioUrl) },
                                onSeekTo = onSeekPreviewAudio
                            )
                        }

                        // Lời bài hát đầy đủ
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PickerLabelText(stringResource(R.string.gov_editor_detail_lyrics))
                            if (item.lyrics.isNotBlank()) {
                                Text(
                                    text = item.lyrics,
                                    color = GrandSoniqTextPrimary.copy(alpha = 0.9f),
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GrandSoniqBackground)
                                        .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.gov_editor_detail_no_lyrics),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        // Album tracklist chi tiết
                        PickerLabelText(stringResource(R.string.gov_editor_detail_tracks, item.albumTracks.size))
                        if (item.albumTracks.isEmpty()) {
                            Text(stringResource(R.string.album_empty_songs), color = GrandSoniqTextMuted, fontSize = 12.sp)
                        } else {
                            item.albumTracks.forEachIndexed { idx, track ->
                                val trAudioUrl = track.audioUrls.bestFallbackUrl(track.audioUrl)
                                val trKey = "detail_alb_${item.id}_${track.id}"
                                var showTrLyrics by remember(track.id) { mutableStateOf(false) }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GrandSoniqBackground)
                                        .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        GrandSoniqArtwork(
                                            url = track.coverUrl.ifBlank { item.coverUrl },
                                            modifier = Modifier.size(38.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            fallbackIcon = GrandSoniqIcons.MusicNote
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${idx + 1}. ${track.title}",
                                                color = GrandSoniqTextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val trMeta = buildList {
                                                if (track.id.isNotBlank()) add("ID: ${track.id}")
                                                if (track.artistName.isNotBlank()) add(track.artistName)
                                                if (track.durationMs > 0L) add(formatGovernanceDuration(track.durationMs))
                                            }.joinToString(" · ")
                                            if (trMeta.isNotBlank()) {
                                                Text(trMeta, color = GrandSoniqTextMuted, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    if (trAudioUrl.isNotBlank()) {
                                        SubmissionAudioPreviewBar(
                                            audioUrl = trAudioUrl,
                                            durationMs = if (state.activeAudioKey == trKey && state.audioTotalMs > 0L) state.audioTotalMs else track.durationMs,
                                            positionMs = if (state.activeAudioKey == trKey) state.audioPosMs else 0L,
                                            isActive = state.activeAudioKey == trKey,
                                            isPlaying = state.activeAudioKey == trKey && state.isAudioPlaying,
                                            isPreparing = state.activeAudioKey == trKey && state.isAudioPreparing,
                                            hasError = state.audioPreviewFailedKey == trKey,
                                            onTogglePlay = { onTogglePreviewAudio(trKey, trAudioUrl) },
                                            onSeekTo = onSeekPreviewAudio
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (track.shortVideoUrl.isNotBlank()) {
                                            TextButton(
                                                onClick = {
                                                    previewCanvasUrl = track.shortVideoUrl
                                                    previewCanvasTitle = track.title
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.gov_canvas_preview_btn),
                                                    color = GrandSoniqAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        if (track.lyrics.isNotBlank()) {
                                            TextButton(
                                                onClick = { showTrLyrics = !showTrLyrics },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.gov_editor_lyrics_toggle),
                                                    color = GrandSoniqAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                    if (showTrLyrics && track.lyrics.isNotBlank()) {
                                        Text(
                                            text = track.lyrics,
                                            color = GrandSoniqTextPrimary.copy(alpha = 0.9f),
                                            fontSize = 11.sp,
                                            lineHeight = 17.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.common_close), color = GrandSoniqTextPrimary, fontSize = 13.sp)
                }
            }
        }
    }

    previewCanvasUrl?.let { url ->
        CanvasVideoPreviewDialog(
            videoUrl = url,
            title = previewCanvasTitle.ifBlank { stringResource(R.string.gov_canvas_preview_title) },
            onDismiss = { previewCanvasUrl = null }
        )
    }
}

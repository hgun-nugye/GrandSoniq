package ntu.ntth.grandsoniq.feature.auth.viewmodel

import android.graphics.Rect
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.common.PlaylistSyncCoordinator
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.core.model.ProfilePrivacySection
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import ntu.ntth.grandsoniq.core.network.AvatarScope
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.CloudinaryImageUploader
import ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.governance.data.AdminGovernanceService
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import javax.inject.Inject

enum class ProfileRecentTab {
    ARTISTS,
    SONGS
}

enum class ProfileSheet { EDIT, PRIVACY }

data class ProfileUiState(
    val isLoading: Boolean = true,
    val user: User? = null,
    val myPlaylists: List<Playlist> = emptyList(),
    val publishedAlbums: List<Album> = emptyList(),
    val publishedSongs: List<Song> = emptyList(),
    val pendingSubmissions: List<CatalogSubmission> = emptyList(),
    val relatedPlaylists: List<Playlist> = emptyList(),
    val linkedArtists: List<Artist> = emptyList(),
    val recentBanners: List<HomeBanner> = emptyList(),
    val isTwoFactorEnabled: Boolean = false,
    val recentSongs: List<Song> = emptyList(),
    val recentArtists: List<Artist> = emptyList(),
    val selectedRecentTab: ProfileRecentTab = ProfileRecentTab.ARTISTS,
    val showAllRecent: Boolean = false,
    val isSavingProfile: Boolean = false,
    val profileSaveError: String? = null,
    val showCreatePlaylistDialog: Boolean = false,
    val isSaving: Boolean = false,
    val feedbackMessage: String? = null,
    val privacy: ProfilePrivacy? = null,
    val privacyConfirmed: Boolean = false,
    val isOnline: Boolean = true,
    val privacyFeedback: Boolean = false,
    val followerCount: Int = 0,
    val followingArtistCount: Int = 0,
    val followingUserCount: Int = 0
) {
    val visibility get() = ProfileVisibility.from(privacy, isOwner = true)
}

sealed interface ProfileUiEvent {
    data class OpenCreatedPlaylist(val playlistId: String) : ProfileUiEvent
    data object SignedOut : ProfileUiEvent
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val appLocaleManager: AppLocaleManager,
    private val savedStateHandle: SavedStateHandle,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val cloudinaryImageUploader: CloudinaryImageUploader,
    private val playlistSyncCoordinator: PlaylistSyncCoordinator,
    private val governanceService: AdminGovernanceService,
    private val catalogHydrator: CatalogHydrator
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    val profileSheet = savedStateHandle.getStateFlow<ProfileSheet?>("profile_sheet", null)

    fun setProfileSheet(sheet: ProfileSheet?) {
        if (_uiState.value.isSavingProfile) return
        _uiState.update { it.copy(profileSaveError = null) }
        savedStateHandle["profile_sheet"] = sheet
    }

    private var privacyUid: String? = null
    private var privacyJob: Job? = null
    private var overviewJob: Job? = null
    private var lastOverviewLoadedMs: Long = 0L
    private var lastOverviewUid: String? = null
    private var lastOverviewMutationVersion: Long = -1L
    private var latestPrivacy: ProfilePrivacy? = null
    private var privacyRevision = 0
    private val pending = mutableMapOf<ProfilePrivacySection, Boolean>()
    private val writes = mutableMapOf<ProfilePrivacySection, Job>()

    fun setProfileSectionPublic(section: ProfilePrivacySection, isPublic: Boolean) {
        val uid = privacyUid ?: return
        if (!_uiState.value.privacyConfirmed || !networkMonitor.currentStatus().isOnline) return

        pending[section] = isPublic
        publishPrivacy()
        if (writes[section]?.isActive == true) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                while (true) {
                    val value = pending[section] ?: break
                    try {
                        settingsRepository.setPrivacy(uid, section, value)
                        latestPrivacy = (latestPrivacy ?: ProfilePrivacy()).with(section, value)
                        privacyRevision++
                        if (pending[section] == value) pending.remove(section)
                        publishPrivacy()
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (pending[section] == value) pending.remove(section)
                        _uiState.update { it.copy(privacyFeedback = true) }
                        publishPrivacy()
                        // Discard the read if a newer listener update or another successful write won the race.
                        val revision = privacyRevision
                        try {
                            val remote = settingsRepository.loadPrivacy(uid)
                            if (privacyRevision == revision) {
                                latestPrivacy = remote
                                privacyRevision++
                                publishPrivacy()
                            }
                        } catch (_: Exception) {
                            currentCoroutineContext().ensureActive()
                        }
                    }
                }
            } finally {
                if (writes[section] === currentCoroutineContext()[Job]) writes.remove(section)
            }
        }
        writes[section] = job
        job.start()
    }

    fun clearPrivacyFeedback() {
        _uiState.update { it.copy(privacyFeedback = false) }
    }

    private fun publishPrivacy() {
        val previous = _uiState.value.visibility
        val privacy = latestPrivacy?.let { base ->
            pending.entries.fold(base) { current, (field, value) -> current.with(field, value) }
        }
        val visibility = ProfileVisibility.from(privacy, isOwner = true)
        _uiState.update { state ->
            val keepGovernancePlaylists = PermissionChecker.summarize(state.user).isStrictGovernanceWorkspace
            val tab = when {
                !visibility.recentArtists && visibility.recentSongs -> ProfileRecentTab.SONGS
                !visibility.recentSongs && visibility.recentArtists -> ProfileRecentTab.ARTISTS
                else -> state.selectedRecentTab
            }
            state.copy(
                privacy = privacy,
                myPlaylists = if (keepGovernancePlaylists || visibility.playlists) state.myPlaylists else emptyList(),
                recentArtists = state.recentArtists.takeIf { visibility.recentArtists }.orEmpty(),
                recentSongs = state.recentSongs.takeIf { visibility.recentSongs }.orEmpty(),
                selectedRecentTab = tab,
                showAllRecent = state.showAllRecent && tab == state.selectedRecentTab
            )
        }
        if (previous.copy(followLists = visibility.followLists) != visibility) refresh()
    }

    private fun observePrivacy(uid: String?) {
        if (privacyUid == uid) return
        privacyJob?.cancel()
        overviewJob?.cancel()
        writes.values.toList().forEach { it.cancel() }
        writes.clear()
        pending.clear()
        privacyUid = uid
        latestPrivacy = null
        privacyRevision++
        _uiState.update {
            it.copy(
                isLoading = uid != null && lastOverviewUid != uid,
                privacy = null,
                privacyConfirmed = false,
                privacyFeedback = false,
                myPlaylists = emptyList(),
                recentArtists = emptyList(),
                recentSongs = emptyList(),
                linkedArtists = if (uid != null && lastOverviewUid == uid) it.linkedArtists else emptyList()
            )
        }
        if (uid == null) {
            lastOverviewUid = null
            lastOverviewLoadedMs = 0L
            return
        }
        privacyJob = viewModelScope.launch {
            try {
                settingsRepository.observeOwnPrivacy(uid).collect { snapshot ->
                    if (snapshot.confirmed || !_uiState.value.privacyConfirmed) {
                        if (snapshot.privacy != null) {
                            latestPrivacy = snapshot.privacy
                            privacyRevision++
                        }
                        if (snapshot.confirmed) _uiState.update { it.copy(privacyConfirmed = true) }
                        publishPrivacy()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(privacyConfirmed = false) }
            }
        }
    }

    private val _events = MutableSharedFlow<ProfileUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ProfileUiEvent> = _events.asSharedFlow()

    init {
        observeUser()
        viewModelScope.launch {
            networkMonitor.status.collect { status -> _uiState.update { it.copy(isOnline = status.isOnline) } }
        }
        viewModelScope.launch {
            playlistSyncCoordinator.mutationVersion.collect { version ->
                if (version > lastOverviewMutationVersion && privacyUid != null) {
                    refresh()
                }
            }
        }
    }

    private fun observeUser() {
        viewModelScope.launch {
            authRepository.observeCurrentUser().collect { current ->
                var profileChanged = false
                _uiState.update { state ->
                    val prev = state.user
                    if (current != null && prev != null && current.uid == prev.uid) {
                        profileChanged = current.displayName != prev.displayName ||
                            current.avatarUrl != prev.avatarUrl ||
                            current.managedArtistIds != prev.managedArtistIds ||
                            current.representedPublishers != prev.representedPublishers
                    }
                    val merged = if (current != null && prev?.uid == current.uid) {
                        val linkedArtist = state.linkedArtists.firstOrNull()
                        val mergedPubs = (current.representedPublishers + prev.representedPublishers)
                            .groupBy { it.id }
                            .map { (_, group) ->
                                val head = group.first()
                                head.copy(
                                    logoUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                                        head.logoUrl,
                                        *group.drop(1).map { it.logoUrl }.toTypedArray(),
                                        current.avatarUrl
                                    )
                                )
                            }
                        val primaryMergedPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(
                            mergedPubs,
                            current.displayName.ifBlank { prev.displayName }
                        )
                        val syncedName = linkedArtist?.name?.takeIf { it.isNotBlank() }
                            ?: primaryMergedPub?.name?.takeIf {
                                AdminRole.PUBLISHER in current.adminRoles && it.isNotBlank()
                            }
                            ?: current.displayName.ifBlank { prev.displayName }
                        val syncedAvatar = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                            primaryMergedPub?.logoUrl,
                            linkedArtist?.avatarUrl,
                            current.effectiveAvatarUrl,
                            prev.effectiveAvatarUrl
                        )
                        current.copy(
                            avatarUrl = syncedAvatar,
                            displayName = syncedName,
                            representedPublishers = mergedPubs
                        )
                    } else {
                        current
                    }
                    state.copy(user = merged)
                }
                observePrivacy(current?.uid)
                if (profileChanged) refresh()
            }
        }
    }

    fun refreshIfStale() {
        val uid = privacyUid ?: return
        val now = System.currentTimeMillis()
        if (lastOverviewUid == uid &&
            lastOverviewMutationVersion == playlistSyncCoordinator.mutationVersion.value &&
            lastOverviewLoadedMs > 0L &&
            (now - lastOverviewLoadedMs) < OVERVIEW_REFRESH_TTL_MS &&
            !_uiState.value.isLoading
        ) {
            return
        }
        refresh()
    }

    fun refresh() {
        val uid = privacyUid ?: return
        val visibility = _uiState.value.visibility
        val versionAtStart = playlistSyncCoordinator.mutationVersion.value
        overviewJob?.cancel()
        overviewJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = lastOverviewUid != uid) }
            runCatching { libraryRepository.loadProfileOverview(visibility) }
                .onSuccess { data ->
                    if (privacyUid != uid || data.user.uid != uid) return@launch
                    currentCoroutineContext().ensureActive()
                    lastOverviewUid = uid
                    lastOverviewLoadedMs = System.currentTimeMillis()
                    lastOverviewMutationVersion = versionAtStart
                    _uiState.update { state ->
                        val resolvedTab = when {
                            !visibility.recentArtists && visibility.recentSongs -> ProfileRecentTab.SONGS
                            !visibility.recentSongs && visibility.recentArtists -> ProfileRecentTab.ARTISTS
                            data.recentArtists.isEmpty() && data.recentSongs.isNotEmpty() -> ProfileRecentTab.SONGS
                            else -> state.selectedRecentTab
                        }
                        state.copy(
                            isLoading = false,
                            user = state.user?.let { existing ->
                                data.user.copy(
                                    avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                                        data.user.effectiveAvatarUrl,
                                        existing.effectiveAvatarUrl
                                    ),
                                    displayName = data.user.displayName.ifBlank { existing.displayName },
                                    adminRoles = data.user.adminRoles.ifEmpty { existing.adminRoles },
                                    managedArtistIds = (existing.managedArtistIds + data.user.managedArtistIds).distinct(),
                                    representedPublishers = data.user.representedPublishers.ifEmpty { existing.representedPublishers }
                                )
                            } ?: data.user,
                            myPlaylists = data.myPlaylists.distinctBy { it.id },
                            publishedAlbums = data.publishedAlbums.distinctBy { it.id },
                            publishedSongs = data.publishedSongs.distinctBy { it.id },
                            pendingSubmissions = data.pendingSubmissions.distinctBy { "${it.type}_${it.id}" },
                            relatedPlaylists = data.relatedPlaylists.distinctBy { it.id },
                            linkedArtists = data.linkedArtists.distinctBy { it.id },
                            recentBanners = data.recentBanners.distinctBy { it.id },
                            isTwoFactorEnabled = data.user.twoFactorEnabled || runCatching {
                                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                                    ?.multiFactor?.enrolledFactors?.isNotEmpty() == true
                            }.getOrDefault(false),
                            recentSongs = data.recentSongs,
                            recentArtists = data.recentArtists,
                            selectedRecentTab = resolvedTab,
                            followerCount = data.followerCount,
                            followingUserCount = data.followingUserCount,
                            followingArtistCount = data.followingArtistCount
                        )
                    }
                }
                .onFailure {
                    currentCoroutineContext().ensureActive()
                    _uiState.update { it.copy(isLoading = false) }
                }
        }
    }

    fun selectRecentTab(tab: ProfileRecentTab) {
        _uiState.update { it.copy(selectedRecentTab = tab, showAllRecent = false) }
    }

    fun toggleShowAllRecent() {
        _uiState.update { it.copy(showAllRecent = !it.showAllRecent) }
    }

    fun playRecentSong(song: Song) {
        val queue = _uiState.value.recentSongs.ifEmpty { listOf(song) }
        playbackController.playSong(
            song,
            queue,
            sourceTitle = appLocaleManager.getString(R.string.profile_recent_source)
        )
    }

    fun setCreatePlaylistDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showCreatePlaylistDialog = visible) }
    }

    internal suspend fun loadAvatarCropPreview(photo: Uri) = cloudinaryImageUploader.loadCropPreview(photo)

    fun saveProfile(displayName: String, photo: Uri?, crop: Rect?) {
        val state = _uiState.value
        val user = state.user ?: return
        val name = displayName.trim()
        if (state.isSavingProfile || profileSheet.value != ProfileSheet.EDIT ||
            name.codePointCount(0, name.length) !in 2..100 || authRepository.currentUserUid != user.uid
        ) return
        val changedName = name.takeUnless { it == user.displayName.trim() }
        if (changedName == null && photo == null || photo != null && crop == null) return

        _uiState.update { it.copy(isSavingProfile = true, profileSaveError = null) }
        viewModelScope.launch {
            try {
                check(networkMonitor.currentStatus().isOnline) {
                    appLocaleManager.getString(R.string.cloudinary_err_offline)
                }
                val avatarUrl = if (photo != null) {
                    val upload = cloudinaryImageUploader.uploadAvatar(
                        imageUri = photo,
                        scope = AvatarScope.forUser(user),
                        ownerId = user.uid,
                        crop = crop
                    )
                    if (upload.isFailure) {
                        _uiState.update {
                            it.copy(
                                profileSaveError = upload.exceptionOrNull()?.localizedMessage
                                    ?: appLocaleManager.getString(R.string.cloudinary_err_generic)
                            )
                        }
                        return@launch
                    }
                    upload.getOrThrow()
                } else null
                if (!networkMonitor.currentStatus().isOnline) {
                    _uiState.update {
                        it.copy(profileSaveError = appLocaleManager.getString(R.string.cloudinary_err_offline))
                    }
                    return@launch
                }
                authRepository.updateProfile(user.uid, changedName, avatarUrl)
                val targetPrimaryPub = user.primaryPublisher ?: user.representedPublishers.firstOrNull()
                if (targetPrimaryPub != null) {
                    runCatching {
                        governanceService.updatePublisherProfile(
                            publisherId = targetPrimaryPub.id,
                            name = changedName ?: targetPrimaryPub.name.ifBlank { name },
                            logoUrl = avatarUrl
                        )
                    }
                    catalogHydrator.invalidate(publisherId = targetPrimaryPub.id)
                }
                _uiState.update { current ->
                    val u = current.user ?: return@update current
                    val updatedName = changedName ?: u.displayName
                    val updatedAvatar = avatarUrl ?: u.avatarUrl
                    val primaryId = targetPrimaryPub?.id
                    val updatedPubs = u.representedPublishers.map { pub ->
                        if (primaryId != null && pub.id == primaryId) {
                            pub.copy(
                                name = changedName ?: pub.name,
                                logoUrl = avatarUrl ?: pub.logoUrl
                            )
                        } else {
                            pub
                        }
                    }
                    current.copy(
                        user = u.copy(
                            displayName = updatedName,
                            avatarUrl = updatedAvatar,
                            representedPublishers = updatedPubs
                        )
                    )
                }
                playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                refresh()
                savedStateHandle["profile_sheet"] = null
                _uiState.update {
                    it.copy(feedbackMessage = appLocaleManager.getString(R.string.profile_updated_msg))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val message = if (networkMonitor.currentStatus().isOnline) {
                    R.string.profile_update_failed_msg
                } else {
                    R.string.cloudinary_err_offline
                }
                _uiState.update { it.copy(profileSaveError = appLocaleManager.getString(message)) }
            } finally {
                _uiState.update { it.copy(isSavingProfile = false) }
            }
        }
    }

    fun createPlaylist(name: String) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            runCatching {
                libraryRepository.createPlaylist(name = cleanName)
            }.onSuccess { created ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        myPlaylists = if (created.isPublic && it.visibility.playlists) listOf(created) + it.myPlaylists else it.myPlaylists,
                        showCreatePlaylistDialog = false
                    )
                }
                _events.emit(ProfileUiEvent.OpenCreatedPlaylist(created.id))
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        feedbackMessage = err.localizedMessage ?: appLocaleManager.getString(R.string.profile_create_playlist_failed_msg)
                    )
                }
            }
        }
    }

    fun signOut() {
        playbackController.stopPlayback()
        authRepository.signOut()
        viewModelScope.launch {
            _events.emit(ProfileUiEvent.SignedOut)
        }
    }

    suspend fun uploadArtistAvatar(uri: Uri, artistId: String): Result<String> =
        governanceService.uploadAvatarMedia(uri, AvatarScope.ARTIST, artistId)

    suspend fun uploadArtistCover(uri: Uri): Result<String> =
        governanceService.uploadImageMedia(uri, CloudinaryMediaFolders.ARTIST_COVERS)

    fun saveArtistProfile(
        artistId: String,
        name: String,
        bio: String,
        avatarUrl: String,
        coverUrl: String,
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (_uiState.value.isSavingProfile) return
        _uiState.update { it.copy(isSavingProfile = true, profileSaveError = null) }
        viewModelScope.launch {
            governanceService.updateOwnArtistProfile(
                artistId = artistId,
                bio = bio,
                avatarUrl = avatarUrl,
                coverUrl = coverUrl,
                name = name
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        feedbackMessage = appLocaleManager.getString(R.string.gov_artist_profile_updated)
                    )
                }
                refresh()
                onComplete(true)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        profileSaveError = err.localizedMessage ?: appLocaleManager.getString(R.string.gov_update_failed)
                    )
                }
                onComplete(false)
            }
        }
    }

    fun reportPublisherSongRevision(song: Song, reason: String) {
        val cleanReason = reason.trim()
        if (cleanReason.isBlank() || song.publisherId.isBlank()) return
        viewModelScope.launch {
            governanceService.submitArtistPublisherRevisionReport(
                songId = song.id,
                publisherId = song.publisherId,
                songTitle = song.title,
                reason = cleanReason
            ).onSuccess {
                _uiState.update {
                    it.copy(feedbackMessage = appLocaleManager.getString(R.string.profile_report_publisher_sent))
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        feedbackMessage = err.localizedMessage
                            ?: appLocaleManager.getString(R.string.profile_report_publisher_failed)
                    )
                }
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    private companion object {
        const val OVERVIEW_REFRESH_TTL_MS = 60_000L
    }
}

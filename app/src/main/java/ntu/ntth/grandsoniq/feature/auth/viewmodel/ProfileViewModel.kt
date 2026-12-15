package ntu.ntth.grandsoniq.feature.auth.viewmodel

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
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.core.model.ProfilePrivacySection
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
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
    val recentSongs: List<Song> = emptyList(),
    val recentArtists: List<Artist> = emptyList(),
    val selectedRecentTab: ProfileRecentTab = ProfileRecentTab.ARTISTS,
    val showAllRecent: Boolean = false,
    val showEditDialog: Boolean = false,
    val showCreatePlaylistDialog: Boolean = false,
    val isSaving: Boolean = false,
    val feedbackMessage: String? = null,
    val privacy: ProfilePrivacy? = null,
    val privacyConfirmed: Boolean = false,
    val isOnline: Boolean = true,
    val privacyFeedback: Boolean = false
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
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    val profileSheet = savedStateHandle.getStateFlow<ProfileSheet?>("profile_sheet", null)

    fun setProfileSheet(sheet: ProfileSheet?) {
        savedStateHandle["profile_sheet"] = sheet
    }

    private var privacyUid: String? = null
    private var privacyJob: Job? = null
    private var overviewJob: Job? = null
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
            val tab = when {
                !visibility.recentArtists && visibility.recentSongs -> ProfileRecentTab.SONGS
                !visibility.recentSongs && visibility.recentArtists -> ProfileRecentTab.ARTISTS
                else -> state.selectedRecentTab
            }
            state.copy(
                privacy = privacy,
                myPlaylists = state.myPlaylists.takeIf { visibility.playlists }.orEmpty(),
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
            it.copy(privacy = null, privacyConfirmed = false, privacyFeedback = false, myPlaylists = emptyList(),
                recentArtists = emptyList(), recentSongs = emptyList())
        }
        if (uid == null) return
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
    }

    private fun observeUser() {
        viewModelScope.launch {
            authRepository.observeCurrentUser().collect { current ->
                _uiState.update { state ->
                    val merged = if (current != null && state.user?.uid == current.uid) {
                        current.copy(
                            avatarUrl = current.avatarUrl.ifBlank { state.user.avatarUrl },
                            displayName = current.displayName.ifBlank { state.user.displayName }
                        )
                    } else {
                        current
                    }
                    state.copy(user = merged)
                }
                observePrivacy(current?.uid)
            }
        }
    }

    fun refresh() {
        val uid = privacyUid ?: return
        val visibility = _uiState.value.visibility
        overviewJob?.cancel()
        overviewJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching { libraryRepository.loadProfileOverview(visibility) }
                .onSuccess { data ->
                    if (privacyUid != uid || data.user.uid != uid) return@launch
                    currentCoroutineContext().ensureActive()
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
                                    avatarUrl = data.user.avatarUrl.ifBlank { existing.avatarUrl },
                                    displayName = data.user.displayName.ifBlank { existing.displayName }
                                )
                            } ?: data.user,
                            myPlaylists = data.myPlaylists.distinctBy { it.id },
                            recentSongs = data.recentSongs,
                            recentArtists = data.recentArtists,
                            selectedRecentTab = resolvedTab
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
        viewModelScope.launch { libraryRepository.recordSongPlayed(song.id) }
    }

    fun setEditDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showEditDialog = visible) }
    }

    fun setCreatePlaylistDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showCreatePlaylistDialog = visible) }
    }

    fun updateDisplayName(newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) {
            _uiState.update { it.copy(feedbackMessage = appLocaleManager.getString(R.string.auth_missing_display_name)) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            authRepository.updateDisplayName(clean)
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            user = updated,
                            showEditDialog = false,
                            feedbackMessage = appLocaleManager.getString(R.string.profile_updated_msg)
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            feedbackMessage = err.localizedMessage ?: appLocaleManager.getString(R.string.profile_update_failed_msg)
                        )
                    }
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
        authRepository.signOut()
        _uiState.update { it.copy(showEditDialog = false) }
        viewModelScope.launch {
            _events.emit(ProfileUiEvent.SignedOut)
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }
}

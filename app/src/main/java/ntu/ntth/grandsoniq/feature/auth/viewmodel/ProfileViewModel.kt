package ntu.ntth.grandsoniq.feature.auth.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
    val feedbackMessage: String? = null
)

sealed interface ProfileUiEvent {
    data class OpenCreatedPlaylist(val playlistId: String) : ProfileUiEvent
    data object SignedOut : ProfileUiEvent
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ProfileUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ProfileUiEvent> = _events.asSharedFlow()

    init {
        observeUser()
        refresh()
    }

    private fun observeUser() {
        viewModelScope.launch {
            authRepository.observeCurrentUser().collect { current ->
                val previousUid = _uiState.value.user?.uid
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
                if (current != null && current.uid != previousUid) {
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching { libraryRepository.loadProfileOverview() }
                .onSuccess { data ->
                    _uiState.update { state ->
                        val resolvedTab = when {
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
                        myPlaylists = (listOf(created) + it.myPlaylists).distinctBy { pl -> pl.id },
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

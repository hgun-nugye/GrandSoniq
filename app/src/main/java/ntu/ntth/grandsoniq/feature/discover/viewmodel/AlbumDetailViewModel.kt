package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.library.data.OfflineMusicRepository
import ntu.ntth.grandsoniq.feature.offline.data.BatchDownloadOutcome
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import javax.inject.Inject

@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val offlineRepository: OfflineRepository,
    private val offlineMusic: OfflineMusicRepository,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private val albumId: String = savedStateHandle.get<String>("albumId").orEmpty()

    private val _uiState = MutableStateFlow(AlbumDetailUiState())
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            offlineMusic.refresh()
            combine(
                offlineRepository.observeDownloadedSongIds().catch { emit(emptySet()) },
                offlineMusic.downloadedSongIds
            ) { roomIds, legacyIds -> roomIds + legacyIds }
                .collect { ids ->
                    _uiState.update { it.copy(downloadedSongIds = ids) }
                }
        }
        if (albumId.isNotBlank()) {
            load(albumId)
        }
    }

    fun load(id: String = albumId) {
        if (id.isBlank()) return
        viewModelScope.launch {
            _uiState.update { current ->
                current.copy(
                    isLoading = current.album.id.isBlank() && current.songs.isEmpty(),
                    errorMessage = null
                )
            }
            runCatching { repository.loadAlbumDetail(id) }
                .onSuccess { data ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            album = data.album,
                            artist = data.artist,
                            songs = data.songs,
                            isSaved = data.isSaved,
                            favoriteSongIds = data.favoriteSongIds
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { current ->
                        current.copy(
                            isLoading = false,
                            errorMessage = if (current.album.id.isBlank() && current.songs.isEmpty()) {
                                err.localizedMessage ?: appLocaleManager.getString(R.string.album_load_failed)
                            } else {
                                null
                            }
                        )
                    }
                }
        }
    }

    fun playAll(shuffle: Boolean = false) {
        val songs = _uiState.value.songs
        if (songs.isEmpty()) return
        playbackController.playList(songs, shuffle = shuffle)
        viewModelScope.launch { repository.recordSongPlayed(songs.first().id) }
    }

    fun playSong(song: Song) {
        val songs = _uiState.value.songs
        playbackController.playSong(song, songs)
        viewModelScope.launch { repository.recordSongPlayed(song.id) }
    }

    fun toggleShuffle() {
        val songs = _uiState.value.songs
        playbackController.toggleShuffle()
        if (playbackController.snapshot.value.currentSong == null && songs.isNotEmpty()) {
            playAll(shuffle = true)
        }
    }

    fun toggleSaveAlbum() {
        val current = _uiState.value
        if (current.album.id.isBlank()) return
        viewModelScope.launch {
            runCatching { repository.toggleSaveAlbum(current.album.id, current.isSaved) }
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isSaved = saved,
                            feedbackMessage = if (saved) {
                                appLocaleManager.getString(R.string.album_saved_msg)
                            } else {
                                appLocaleManager.getString(R.string.album_unsaved_msg)
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.album_save_err)
                        )
                    }
                }
        }
    }

    fun toggleDownloadAlbum(onPremiumRequired: () -> Unit) =
        toggleDownloads(_uiState.value.songs, onPremiumRequired)

    fun toggleDownloadSong(song: Song, onPremiumRequired: () -> Unit) =
        toggleDownloads(listOf(song), onPremiumRequired)

    private fun toggleDownloads(songs: List<Song>, onPremiumRequired: () -> Unit) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val unique = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
            val legacyToRemove = unique.filter {
                it.id in offlineMusic.downloadedSongIds.value &&
                    offlineRepository.getLocalAudioPathIfDownloaded(it.id) == null
            }
            if (legacyToRemove.size == unique.size && unique.isNotEmpty()) {
                offlineMusic.toggle(legacyToRemove)
                _uiState.update {
                    it.copy(feedbackMessage = appLocaleManager.getString(R.string.download_removed_msg))
                }
                return@launch
            }
            when (val outcome = offlineRepository.toggleDownloads(unique)) {
                is BatchDownloadOutcome.PremiumRequired -> onPremiumRequired()
                BatchDownloadOutcome.Removed -> {
                    if (legacyToRemove.isNotEmpty()) offlineMusic.toggle(legacyToRemove)
                    _uiState.update {
                        it.copy(feedbackMessage = outcome.feedbackMessage(appLocaleManager))
                    }
                }
                else -> _uiState.update {
                    it.copy(feedbackMessage = outcome.feedbackMessage(appLocaleManager))
                }
            }
        }
    }

    fun toggleFavoriteSong(song: Song) {
        val isFav = song.id in _uiState.value.favoriteSongIds
        viewModelScope.launch {
            runCatching { repository.toggleFavoriteSong(song.id, isFav) }
                .onSuccess { nowFav ->
                    _uiState.update { state ->
                        val next = if (nowFav) state.favoriteSongIds + song.id else state.favoriteSongIds - song.id
                        state.copy(
                            favoriteSongIds = next,
                            feedbackMessage = if (nowFav) {
                                appLocaleManager.getString(R.string.song_favorite_added)
                            } else {
                                appLocaleManager.getString(R.string.song_favorite_removed)
                            }
                        )
                    }
                }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    fun enqueueSong(song: Song): QueueAddResult = playbackController.enqueueSong(song)

    fun undoEnqueueSong(songId: String) = playbackController.removeLastFromQueueIfMatches(songId)
}

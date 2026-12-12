package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.network.NetworkErrorMapper
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.discover.data.DiscoverRepository
import ntu.ntth.grandsoniq.feature.discover.data.MusicDnaRepository
import ntu.ntth.grandsoniq.feature.discover.domain.HomePersonalizationSignals
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import javax.inject.Inject

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val repository: DiscoverRepository,
    private val networkMonitor: NetworkMonitor,
    private val offlineRepository: OfflineRepository,
    private val authRepository: AuthRepository,
    private val musicDnaRepository: MusicDnaRepository
) : ViewModel() {
    var state by mutableStateOf(HomeUiState())
        private set

    private var loadJob: Job? = null

    init {
        observeDownloads()
        observePersonalization()
        observeNetworkChanges()
        reload()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observePersonalization() {
        viewModelScope.launch {
            val remoteSignalsFlow = authRepository.observeCurrentUser()
                .map { it?.uid.orEmpty() }
                .distinctUntilChanged()
                .mapLatest { uid ->
                    if (uid.isBlank()) {
                        ntu.ntth.grandsoniq.feature.discover.data.UserPersonalizationSnapshot()
                    } else {
                        repository.loadUserPersonalizationSignals(uid)
                    }
                }
                .catch { emit(ntu.ntth.grandsoniq.feature.discover.data.UserPersonalizationSnapshot()) }

            combine(
                authRepository.observeCurrentUser().catch { emit(null) },
                remoteSignalsFlow,
                musicDnaRepository.observeWeeklyMusicDna().catch { emit(musicDnaRepository.loadWeeklyMusicDna()) }
            ) { user, remoteSignals, dna ->
                val weeklyArtistPlays = dna.topArtists
                    .filter { it.artistId.isNotBlank() && it.playCount > 0 }
                    .associate { it.artistId to it.playCount }
                val weeklyGenrePlays = dna.topGenres
                    .filter { it.genre.isNotBlank() && it.playCount > 0 }
                    .associate { it.genre to it.playCount }
                val weeklySongPlays = dna.topSongs
                    .filter { it.song.id.isNotBlank() && it.playCount > 0 }
                    .associate { it.song.id to it.playCount }

                val preferredArtists = (remoteSignals.followingArtistIds + user?.preferredArtistIds.orEmpty())
                    .filter { it.isNotBlank() }
                    .toSet()
                val favSongs = (remoteSignals.favoriteSongIds + user?.favoriteSongIds.orEmpty())
                    .filter { it.isNotBlank() }
                    .toSet()
                val recentSongs = (remoteSignals.recentSongIds + user?.recentSongIds.orEmpty())
                    .filter { it.isNotBlank() }
                    .distinct()
                val savedAlbums = (remoteSignals.savedAlbumIds + user?.savedAlbumIds.orEmpty())
                    .filter { it.isNotBlank() }
                    .toSet()

                HomePersonalizationSignals(
                    preferredArtistIds = preferredArtists,
                    favoriteSongIds = favSongs,
                    recentSongIds = recentSongs,
                    savedAlbumIds = savedAlbums,
                    weeklyArtistPlayCounts = weeklyArtistPlays,
                    weeklyGenrePlayCounts = weeklyGenrePlays,
                    weeklySongPlayCounts = weeklySongPlays
                ) to dna
            }.collect { (signals, dna) ->
                state = state.copy(
                    personalizationSignals = signals,
                    musicDnaSummary = dna
                )
            }
        }
    }

    private fun observeDownloads() {
        viewModelScope.launch {
            offlineRepository.observeDownloadedSongIds()
                .catch { emit(emptySet()) }
                .collect { ids ->
                    state = state.copy(downloadedSongIds = ids)
                }
        }
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            var wasOffline = !networkMonitor.currentStatus().isOnline
            networkMonitor.status
                .map { it.isOnline }
                .distinctUntilChanged()
                .collect { online ->
                    state = state.copy(isOfflineMode = !online)
                    if (wasOffline && online && (state.isOfflineEmpty || state.isShowingCachedData || state.errorMessage != null)) {
                        reload(silent = state.hasAnyContent)
                    }
                    wasOffline = !online
                }
        }
    }

    fun reload(silent: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val cached = repository.loadCachedHome()
            if (cached != null && !cached.isEmpty && !state.hasAnyContent) {
                val onlineNow = networkMonitor.currentStatus().isOnline
                state = state.copy(
                    isLoading = false,
                    songs = cached.songs,
                    albums = cached.albums,
                    artists = cached.artists,
                    playlists = cached.playlists,
                    errorCodes = emptyList(),
                    errorMessage = null,
                    isOfflineEmpty = false,
                    isShowingCachedData = !onlineNow
                )
            } else if (!silent && !state.hasAnyContent) {
                state = state.copy(
                    isLoading = true,
                    errorCodes = emptyList(),
                    errorMessage = null,
                    isOfflineEmpty = false
                )
            }

            val onlineNow = networkMonitor.currentStatus().isOnline
            if (!onlineNow) {
                val hasContent = state.hasAnyContent
                state = state.copy(
                    isLoading = false,
                    isOfflineMode = true,
                    isOfflineEmpty = !hasContent,
                    isShowingCachedData = hasContent,
                    errorMessage = if (hasContent) null else NetworkErrorMapper.OFFLINE_ERROR_MESSAGE
                )
                return@launch
            }

            repository.refreshHome()
                .onSuccess { fresh ->
                    state = state.copy(
                        isLoading = false,
                        songs = fresh.songs,
                        albums = fresh.albums,
                        artists = fresh.artists,
                        playlists = fresh.playlists,
                        errorCodes = emptyList(),
                        errorMessage = null,
                        isOfflineEmpty = false,
                        isShowingCachedData = false
                    )
                }
                .onFailure { error ->
                    val hasContent = state.hasAnyContent
                    val offlineError = NetworkErrorMapper.isNetworkUnavailable(error) ||
                        !networkMonitor.currentStatus().isOnline
                    state = state.copy(
                        isLoading = false,
                        errorCodes = emptyList(),
                        isOfflineEmpty = !hasContent && offlineError,
                        isShowingCachedData = hasContent,
                        errorMessage = if (hasContent) {
                            null
                        } else {
                            NetworkErrorMapper.toFriendlyMessage(error, networkMonitor.currentStatus().isOnline)
                        }
                    )
                }
        }
    }
}

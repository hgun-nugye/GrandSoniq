package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkErrorMapper
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.discover.data.DiscoverRepository
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import javax.inject.Inject

internal data class DiscoverGenre(
    val id: String,
    val name: String,
    val coverUrl: String = ""
)

internal data class DiscoverList<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = true,
    val hasError: Boolean = false,
    val errorMessage: String? = null,
    val isOfflineError: Boolean = false
)

@HiltViewModel
internal class DiscoverViewModel @Inject constructor(
    private val repository: DiscoverRepository,
    private val networkMonitor: NetworkMonitor,
    private val offlineRepository: OfflineRepository,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {
    private var genreLoad: Job? = null

    var chart by mutableStateOf(DiscoverList<Song>())
        private set
    var releases by mutableStateOf(DiscoverList<Song>())
        private set
    var genres by mutableStateOf(DiscoverList<DiscoverGenre>())
        private set
    var genreSongs by mutableStateOf(DiscoverList<Song>())
        private set
    var genreSongsId by mutableStateOf<String?>(null)
        private set
    var isOfflineMode by mutableStateOf(false)
        private set
    var downloadedSongIds by mutableStateOf<Set<String>>(emptySet())
        private set

    val isOfflineOverviewEmpty: Boolean
        get() = !chart.isLoading && !releases.isLoading && !genres.isLoading &&
            chart.items.isEmpty() && releases.items.isEmpty() && genres.items.isEmpty() &&
            (isOfflineMode || chart.isOfflineError || releases.isOfflineError || genres.isOfflineError) &&
            (chart.hasError || releases.hasError || genres.hasError)

    init {
        observeDownloads()
        observeNetworkChanges()
        retryAll()
    }

    private fun observeDownloads() {
        viewModelScope.launch {
            offlineRepository.observeDownloadedSongIds()
                .catch { emit(emptySet()) }
                .collect { ids -> downloadedSongIds = ids }
        }
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            var wasOffline = !networkMonitor.currentStatus().isOnline
            networkMonitor.status
                .map { it.isOnline }
                .distinctUntilChanged()
                .collect { online ->
                    isOfflineMode = !online
                    if (wasOffline && online) {
                        val needsRefresh = chart.hasError || releases.hasError || genres.hasError ||
                            chart.items.isEmpty() || releases.items.isEmpty() || genres.items.isEmpty()
                        if (needsRefresh || wasOffline) {
                            retryAll()
                            genreSongsId?.let { activeGenreId ->
                                if (genreSongs.hasError || genreSongs.items.isEmpty()) {
                                    loadGenre(activeGenreId)
                                }
                            }
                        }
                    }
                    wasOffline = !online
                }
        }
    }

    fun retryAll() {
        loadChart()
        loadReleases()
        loadGenres()
    }

    fun loadChart() {
        viewModelScope.launch {
            loadSectionWithCache(
                readCache = { repository.readCachedChart() },
                refresh = { repository.refreshChart() },
                currentState = { chart },
                updateState = { chart = it }
            )
        }
    }

    fun loadReleases() {
        viewModelScope.launch {
            loadSectionWithCache(
                readCache = { repository.readCachedReleases() },
                refresh = { repository.refreshReleases() },
                currentState = { releases },
                updateState = { releases = it }
            )
        }
    }

    fun loadGenres() {
        viewModelScope.launch {
            loadSectionWithCache(
                readCache = {
                    repository.readCachedGenreShowcase().map { (id, name, coverUrl) ->
                        DiscoverGenre(id = id, name = name, coverUrl = coverUrl)
                    }
                },
                refresh = {
                    repository.refreshGenreShowcase().map { list ->
                        list.map { (id, name, coverUrl) ->
                            DiscoverGenre(id = id, name = name, coverUrl = coverUrl)
                        }
                    }
                },
                currentState = { genres },
                updateState = { genres = it }
            )
        }
    }

    fun loadGenre(genreId: String) {
        genreLoad?.cancel()
        genreSongsId = genreId
        val genreName = genres.items.firstOrNull { it.id == genreId }?.name.orEmpty()
        genreLoad = viewModelScope.launch {
            loadSectionWithCache(
                readCache = { repository.readCachedGenreSongs(genreId) },
                refresh = { repository.loadTopGenreSongs(genreId = genreId, genreName = genreName) },
                currentState = { genreSongs },
                updateState = { genreSongs = it }
            )
        }
    }

    private suspend fun <T : Any> loadSectionWithCache(
        readCache: suspend () -> List<T>,
        refresh: suspend () -> Result<List<T>>,
        currentState: () -> DiscoverList<T>,
        updateState: (DiscoverList<T>) -> Unit
    ) {
        val cached = readCache()
        val onlineNow = networkMonitor.currentStatus().isOnline
        if (cached.isNotEmpty()) {
            updateState(DiscoverList(items = cached, isLoading = false, hasError = false))
        } else {
            val currentItems = currentState().items
            updateState(
                DiscoverList(
                    items = currentItems,
                    isLoading = onlineNow && currentItems.isEmpty(),
                    hasError = false
                )
            )
        }

        if (!onlineNow) {
            val existing = currentState().items.ifEmpty { cached }
            updateState(
                if (existing.isNotEmpty()) {
                    DiscoverList(items = existing, isLoading = false, hasError = false)
                } else {
                    DiscoverList(
                        items = emptyList(),
                        isLoading = false,
                        hasError = true,
                        errorMessage = appLocaleManager.getString(R.string.error_network_offline),
                        isOfflineError = true
                    )
                }
            )
            return
        }

        refresh()
            .onSuccess { fresh ->
                updateState(DiscoverList(items = fresh, isLoading = false, hasError = false))
            }
            .onFailure { error ->
                val fallbackItems = currentState().items.ifEmpty { cached }
                if (fallbackItems.isNotEmpty()) {
                    updateState(DiscoverList(items = fallbackItems, isLoading = false, hasError = false))
                } else {
                    val onlineAfter = networkMonitor.currentStatus().isOnline
                    val isOfflineErr = !onlineAfter || NetworkErrorMapper.isNetworkUnavailable(error)
                    updateState(
                        DiscoverList(
                            items = emptyList(),
                            isLoading = false,
                            hasError = true,
                            errorMessage = NetworkErrorMapper.toFriendlyMessage(error, onlineAfter, appLocaleManager),
                            isOfflineError = isOfflineErr
                        )
                    )
                }
            }
    }
}

package ntu.ntth.grandsoniq.feature.offline.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.DownloadedSong
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.core.network.NetworkStatus
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import ntu.ntth.grandsoniq.feature.offline.data.StorageManager
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import java.io.File
import javax.inject.Inject

/**
 * ViewModel điều phối tải nhạc offline, cài đặt tải qua Wi-Fi và quản lý dung lượng.
 */
@HiltViewModel
class OfflineViewModel @Inject constructor(
    private val offlineRepository: OfflineRepository,
    private val settingsRepository: SettingsRepository,
    private val storageManager: StorageManager,
    private val networkMonitor: NetworkMonitor,
    private val playbackController: PlaybackController,
    private val billingRepository: BillingRepository,
    private val libraryRepository: LibraryRepository,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private val showQualityDialog = MutableStateFlow(false)
    private val showClearAllDialog = MutableStateFlow(false)

    private val _events = MutableSharedFlow<OfflineUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<OfflineUiEvent> = _events.asSharedFlow()

    private val storageAndSettingsFlow = combine(
        offlineRepository.observeTotalSizeBytes(),
        settingsRepository.wifiOnlyDownload,
        settingsRepository.downloadAudioQuality,
        networkMonitor.status
    ) { usedBytes, wifiOnly, quality, netStatus ->
        StoragePrefsBundle(usedBytes, wifiOnly, quality, netStatus)
    }

    private val dialogAndPlaybackFlow = combine(
        showQualityDialog,
        showClearAllDialog,
        playbackController.snapshot
    ) { qualityDialog, clearDialog, snapshot ->
        Triple(qualityDialog, clearDialog, snapshot.currentSong?.id)
    }

    val uiState: StateFlow<OfflineUiState> = combine(
        offlineRepository.observeDownloadedSongs(),
        offlineRepository.downloadingSongIds,
        storageAndSettingsFlow,
        dialogAndPlaybackFlow,
        billingRepository.offlinePlaybackAccess
    ) { songs, downloadingIds, storagePrefs, dialogAndPlaying, offlineAccess ->
        OfflineUiState(
            downloadedSongs = songs,
            downloadingSongIds = downloadingIds,
            usedBytes = storagePrefs.usedBytes,
            freeDeviceBytes = storageManager.availableDeviceBytes(),
            totalDeviceBytes = storageManager.totalDeviceBytes(),
            wifiOnlyDownload = storagePrefs.wifiOnly,
            audioQuality = storagePrefs.quality,
            isOnline = storagePrefs.networkStatus.isOnline,
            isWifiConnected = storagePrefs.networkStatus.isWifi,
            currentPlayingSongId = dialogAndPlaying.third,
            showQualityDialog = dialogAndPlaying.first,
            showClearAllDialog = dialogAndPlaying.second,
            offlinePlaybackAccess = offlineAccess
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OfflineUiState(
            freeDeviceBytes = storageManager.availableDeviceBytes(),
            totalDeviceBytes = storageManager.totalDeviceBytes()
        )
    )

    init {
        viewModelScope.launch {
            networkMonitor.status.map { it.isOnline }.distinctUntilChanged().collect {
                billingRepository.refreshOfflinePlaybackAccess()
            }
        }
    }

    fun toggleWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnlyDownload(enabled)
        }
    }

    fun selectAudioQuality(quality: AudioQuality) {
        viewModelScope.launch {
            settingsRepository.setDownloadAudioQuality(quality)
            showQualityDialog.value = false
        }
    }

    fun setQualityDialogVisible(visible: Boolean) {
        showQualityDialog.value = visible
    }

    fun setClearAllDialogVisible(visible: Boolean) {
        showClearAllDialog.value = visible
    }

    fun playDownloadedSong(target: DownloadedSong) {
        val currentList = uiState.value.downloadedSongs
        viewModelScope.launch {
            val streamSongs = if (networkMonitor.currentStatus().isOnline) {
                runCatching { libraryRepository.loadSongsByIds(currentList.map { it.songId }) }
                    .getOrDefault(emptyList())
                    .associateBy { it.id }
            } else emptyMap()
            val queue = currentList.map { downloaded ->
                val local = downloaded.toOfflinePlayableSong()
                streamSongs[downloaded.songId]?.let { remote ->
                    local.copy(
                        artistId = remote.artistId,
                        artistIds = remote.artistIds,
                        artistName = remote.artistName.ifBlank { local.artistName },
                        artistNames = remote.artistNames,
                        albumId = remote.albumId,
                        duration = remote.duration,
                        isPremium = remote.isPremium,
                        moderationStatus = remote.moderationStatus,
                        audioUrl = remote.audioUrl,
                        audioUrls = remote.audioUrls,
                        coverUrl = remote.coverUrl.ifBlank { local.coverUrl }
                    )
                } ?: local
            }
            val targetSong = queue.firstOrNull { it.id == target.songId } ?: target.toOfflinePlayableSong()
            playbackController.playSong(
                song = targetSong,
                queue = queue.ifEmpty { listOf(targetSong) },
                sourceTitle = appLocaleManager.getString(R.string.offline_source_title)
            )
        }
    }

    fun deleteDownloadedSong(item: DownloadedSong) {
        viewModelScope.launch {
            offlineRepository.deleteDownloadedSong(item.songId)
            _events.tryEmit(
                OfflineUiEvent.ShowMessage(
                    appLocaleManager.getString(R.string.offline_deleted_song_msg, item.title)
                )
            )
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            offlineRepository.clearAllDownloads()
            showClearAllDialog.value = false
            _events.tryEmit(
                OfflineUiEvent.ShowMessage(appLocaleManager.getString(R.string.offline_cleared_all_msg))
            )
        }
    }

    private data class StoragePrefsBundle(
        val usedBytes: Long,
        val wifiOnly: Boolean,
        val quality: AudioQuality,
        val networkStatus: NetworkStatus
    )
}

internal fun DownloadedSong.toOfflinePlayableSong(): Song {
    val audioUri = toOfflinePlayableUri(localAudioPath)
    val coverUri = toOfflinePlayableUri(localCoverPath)
    return Song(
        id = songId,
        title = title,
        artistName = artistName,
        audioUrl = audioUri,
        audioUrls = AudioUrls(normal = audioUri, high = audioUri, lossless = audioUri),
        coverUrl = coverUri
    )
}

internal fun toOfflinePlayableUri(rawPath: String): String {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.contains("://")) trimmed else File(trimmed).toURI().toString()
}

package ntu.ntth.grandsoniq.feature.player.viewmodel

import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.EqualizerState
import ntu.ntth.grandsoniq.core.audio.ReplayGainState
import ntu.ntth.grandsoniq.core.audio.SleepTimerState
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackAccess
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.player.service.RepeatMode

/**
 * UI State tổng hợp cho Flow 4 (PlayerScreen, MiniPlayerBar, KaraokeLyricsView, Bottom Sheets).
 */
data class PlayerUiState(
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val autoplayEnabled: Boolean = true,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val progress: Float = 0f,
    val sourceTitle: String = "",
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val effectiveQuality: AudioQuality = AudioQuality.HIGH,
    val dataSaverEnabled: Boolean = false,
    val isFavorite: Boolean = false,
    val favoriteSongIds: Set<String> = emptySet(),
    val downloadedSongIds: Set<String> = emptySet(),
    val downloadingSongIds: Set<String> = emptySet(),
    val isOnline: Boolean = true,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val lyrics: List<LyricLine> = emptyList(),
    val hasSyncedLyrics: Boolean = false,
    val activeLyricIndex: Int = -1,
    val userPlaylists: List<Playlist> = emptyList(),
    val isLoadingPlaylists: Boolean = false,
    val songArtists: List<Artist> = emptyList(),
    val songPublisher: Publisher? = null,
    val songArtistsSongId: String = "",
    val isLoadingSongArtists: Boolean = false,
    val followingArtistIds: Set<String> = emptySet(),
    val equalizerState: EqualizerState = EqualizerState(),
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val replayGainState: ReplayGainState = ReplayGainState(),
    val outputDeviceLabel: String = "",
    val isExternalOutputDevice: Boolean = false,
    val isBluetoothOutputDevice: Boolean = false,
    val errorMessage: String? = null,
    val offlinePlaybackNotice: OfflinePlaybackNotice? = null,
    val offlinePlaybackAccess: OfflinePlaybackAccess? = null,
    val isPrivateListening: Boolean = false
)

/**
 * Trạng thái chi tiết Nghệ sĩ & Đơn vị phát hành khi mở sheet cho một bài hát bất kỳ.
 */
data class InspectedSongCreditsState(
    val song: Song? = null,
    val artists: List<Artist> = emptyList(),
    val publisher: Publisher? = null,
    val isLoading: Boolean = false
)

/**
 * Sự kiện một lần từ [PlayerViewModel] (hiển thị Snackbar hoặc mở Intent chia sẻ hệ thống).
 */
sealed interface PlayerUiEvent {
    data class ShowMessage(val message: String) : PlayerUiEvent
    data class ShareSong(val shareText: String) : PlayerUiEvent
}

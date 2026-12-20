package ntu.ntth.grandsoniq.feature.social.data

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Cộng dồn thời gian NGHE THẬT của bài đang phát và gọi [record] đúng một lần khi đủ [thresholdMs]
 * (mặc định 30 giây). Tua hay tạm dừng không được tính, nên không thể "đủ 30 giây" chỉ bằng cách tua.
 *
 * Trước đây [MusicDnaRepository.recordValidPlayIfEligible] không được gọi ở đâu, nên Music DNA,
 * Blend và "Top nghệ sĩ" luôn trống. Hãy tạo một instance ở lớp giữ trình phát (service/PlayerViewModel):
 *
 * ```
 * val tracker = ValidPlayTracker(
 *     scope = viewModelScope,
 *     record = { id, artist, genre, ms -> dnaRepository.recordValidPlayIfEligible(id, artist, genre, ms) }
 * )
 * // trong Player.Listener: onIsPlayingChanged / onMediaItemTransition / và 1 vòng lặp mỗi giây khi đang phát
 * tracker.onPlaybackState(song.id, song.artist, song.genre, player.isPlaying)
 * // khi bài kết thúc hoặc người dùng phát lại từ đầu:
 * tracker.onTrackEnded()
 * ```
 * Chế độ Nghe riêng tư vẫn do [MusicDnaRepository] kiểm tra, nên không cần xử lý ở đây.
 */
internal class ValidPlayTracker(
    private val scope: CoroutineScope,
    private val record: suspend (songId: String, artist: String, genre: String, playedMs: Long) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val thresholdMs: Long = 30_000L
) {
    private var songId: String? = null
    private var artist = ""
    private var genre = ""
    private var playedMs = 0L
    private var lastTickAt = NOT_PLAYING
    private var recorded = false

    @Synchronized
    fun onPlaybackState(songId: String, artist: String, genre: String, isPlaying: Boolean) {
        val now = clock()
        if (songId != this.songId) {
            this.songId = songId
            this.artist = artist
            this.genre = genre
            playedMs = 0L
            recorded = false
            lastTickAt = if (isPlaying) now else NOT_PLAYING
            return
        }
        if (lastTickAt != NOT_PLAYING) playedMs += (now - lastTickAt).coerceAtLeast(0L)
        lastTickAt = if (isPlaying) now else NOT_PLAYING

        if (!recorded && playedMs >= thresholdMs) {
            recorded = true
            val artistNow = this.artist
            val genreNow = this.genre
            val playedNow = playedMs
            scope.launch { record(songId, artistNow, genreNow, playedNow) }
        }
    }

    /** Bài đã hết: lần phát lại cùng bài sau đó được tính là một lượt nghe mới. */
    @Synchronized
    fun onTrackEnded() {
        songId = null
        playedMs = 0L
        lastTickAt = NOT_PLAYING
        recorded = false
    }

    private companion object {
        const val NOT_PLAYING = -1L
    }
}

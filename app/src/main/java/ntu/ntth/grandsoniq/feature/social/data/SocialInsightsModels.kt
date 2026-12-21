package ntu.ntth.grandsoniq.feature.social.data

import androidx.compose.runtime.Immutable

@Immutable
internal data class WeeklyMusicDna(
    val weekKey: String,
    val totalValidPlays: Int = 0,
    val totalListeningMinutes: Int = 0,
    val topArtists: List<String> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val peakHourLabel: String = "21:00 - 23:00",
    val friendCompatibilityPercent: Int = 0,
    /** Số lượt nghe của từng nghệ sĩ trong [topArtists] (cùng thứ tự). */
    val topArtistPlays: List<Int> = emptyList(),
    /** Tỷ lệ % của từng thể loại trong [topGenres] (cùng thứ tự). */
    val topGenrePercents: List<Int> = emptyList(),
    /** Tên bạn được dùng để tính độ hợp gu; trống nếu chưa xác định. */
    val compatFriendName: String = ""
)

@Immutable
internal data class WordTimestamp(
    val word: String,
    val startMs: Long,
    val endMs: Long
)

@Immutable
internal data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<WordTimestamp> = emptyList()
) {
    val hasWordSync: Boolean get() = words.isNotEmpty()
}

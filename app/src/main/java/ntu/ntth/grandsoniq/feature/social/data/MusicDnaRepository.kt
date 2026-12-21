package ntu.ntth.grandsoniq.feature.social.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import javax.inject.Inject
import javax.inject.Singleton
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Người bạn hợp gu nhất với mình trong tuần và độ hợp gu (40–99%). */
internal data class FriendMatch(val name: String, val percent: Int)

@Singleton
internal class MusicDnaRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore
) {
    private val currentUid: String? get() = auth.currentUser?.uid

    /** Khóa tuần theo ISO-8601 (tuần bắt đầu thứ Hai) để không phụ thuộc ngôn ngữ của thiết bị. */
    private fun currentWeekKey(): String {
        val cal = Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        val week = cal.get(Calendar.WEEK_OF_YEAR)
        val month = cal.get(Calendar.MONTH)
        val year = cal.get(Calendar.YEAR).let { y ->
            when {
                month == Calendar.DECEMBER && week == 1 -> y + 1
                month == Calendar.JANUARY && week >= 52 -> y - 1
                else -> y
            }
        }
        return String.format(Locale.US, "%d-W%02d", year, week)
    }

    /**
     * Chỉ ghi nhận lượt nghe khi:
     * 1. Thời gian phát thực tế >= 30.000ms (30 giây)
     * 2. Không bật chế độ Nghe riêng tư (isPrivateListening == false)
     */
    suspend fun recordValidPlayIfEligible(
        songId: String,
        artistName: String,
        genre: String,
        actualPlayedMs: Long
    ): Result<Boolean> = runCatching {
        val myUid = currentUid ?: return@runCatching false
        if (actualPlayedMs < 30_000L) return@runCatching false

        val userRef = db.collection("users").document(myUid)
        val userSnap = userRef.get().await()
        if (userSnap.getBoolean("isPrivateListening") == true) {
            return@runCatching false
        }

        val weekKey = currentWeekKey()
        val hour = SimpleDateFormat("HH", Locale.US).format(Date())
        val weeklyRef = userRef.collection("weeklyDna").document(weekKey)

        db.runBatch { batch ->
            batch.set(
                userRef,
                mapOf(
                    "listened_track_count" to FieldValue.increment(1),
                    "total_views" to FieldValue.increment(1),
                    "top_artists" to FieldValue.arrayUnion(artistName),
                    "recent_song_ids" to FieldValue.arrayUnion(songId),
                    "played_at" to mapOf(songId to System.currentTimeMillis())
                ),
                SetOptions.merge()
            )
            batch.set(
                weeklyRef,
                mapOf(
                    "weekKey" to weekKey,
                    "totalValidPlays" to FieldValue.increment(1),
                    "totalListeningMs" to FieldValue.increment(actualPlayedMs),
                    "artistCounts" to mapOf(artistName to FieldValue.increment(1)),
                    "genreCounts" to mapOf(genre to FieldValue.increment(1)),
                    "hourCounts" to mapOf(hour to FieldValue.increment(1))
                ),
                SetOptions.merge()
            )
        }.await()

        true
    }

    suspend fun getWeeklyMusicDna(friendTopArtists: Set<String> = emptySet()): Result<WeeklyMusicDna> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val weekKey = currentWeekKey()
        val snap = db.collection("users").document(myUid)
            .collection("weeklyDna").document(weekKey).get().await()

        if (!snap.exists()) {
            return@runCatching WeeklyMusicDna(weekKey = weekKey)
        }

        val plays = (snap.getLong("totalValidPlays") ?: 0L).toInt()
        val totalMin = ((snap.getLong("totalListeningMs") ?: 0L) / 60_000L).toInt()

        val artistMap = (snap.get("artistCounts") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toLong() ?: 0L) } }
            ?.sortedByDescending { it.second }.orEmpty()

        val genreMap = (snap.get("genreCounts") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toLong() ?: 0L) } }
            ?.sortedByDescending { it.second }.orEmpty()

        val peakHour = (snap.get("hourCounts") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toLong() ?: 0L) } }
            ?.maxByOrNull { it.second }?.first?.toIntOrNull() ?: 21

        val topArtists = artistMap.take(3).map { it.first }
        val topGenres = genreMap.take(3).map { it.first }
        val topArtistPlays = artistMap.take(3).map { it.second.toInt() }
        val genreTotal = genreMap.sumOf { it.second }.coerceAtLeast(1L)
        val topGenrePercents = genreMap.take(3).map { ((it.second * 100.0) / genreTotal).toInt() }

        // 0 = chưa có bạn để so sánh (UI hiển thị "—"), không còn số 82% giả.
        val matchPercent = if (friendTopArtists.isEmpty() || topArtists.isEmpty()) 0
        else {
            val mine = topArtists.toSet()
            ((mine.intersect(friendTopArtists).size * 60.0 / (mine + friendTopArtists).size) + 40)
                .toInt().coerceIn(40, 99)
        }

        WeeklyMusicDna(
            weekKey = weekKey,
            totalValidPlays = plays,
            totalListeningMinutes = totalMin,
            topArtists = topArtists,
            topGenres = topGenres,
            peakHourLabel = String.format(Locale.US, "%02d:00 - %02d:00", peakHour, (peakHour + 2) % 24),
            friendCompatibilityPercent = matchPercent,
            topArtistPlays = topArtistPlays,
            topGenrePercents = topGenrePercents
        )
    }

    /**
     * Tìm người bạn hợp gu nhất với [myTopArtists] (công thức giống Blend để hai nơi cho cùng kết quả).
     * Chỉ so tối đa 15 bạn để không tốn lượt đọc Firestore.
     */
    suspend fun bestFriendMatch(
        myTopArtists: List<String>,
        friendIds: Collection<String>
    ): Result<FriendMatch?> = runCatching {
        val mine = myTopArtists.toSet()
        if (mine.isEmpty() || friendIds.isEmpty()) return@runCatching null
        coroutineScope {
            friendIds.take(15).map { id ->
                async {
                    val doc = db.collection("users").document(id).get().await()
                    val name = listOf("display_name", "name", "displayName", "username")
                        .firstNotNullOfOrNull { key -> doc.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }
                    if (!doc.exists() || name == null) return@async null
                    val theirs = (doc.get("topArtists") as? List<*>)?.filterIsInstance<String>().orEmpty().toSet()
                    val union = (mine + theirs).size.coerceAtLeast(1)
                    FriendMatch(
                        name,
                        ((mine.intersect(theirs).size * 60.0 / union) + 40).toInt().coerceIn(40, 99)
                    )
                }
            }.awaitAll().filterNotNull().maxByOrNull { it.percent }
        }
    }
}

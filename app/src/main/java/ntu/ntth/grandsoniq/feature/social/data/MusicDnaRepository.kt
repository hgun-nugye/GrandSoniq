package ntu.ntth.grandsoniq.feature.social.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal class MusicDnaRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private val currentUid: String? get() = auth.currentUser?.uid

    private fun currentWeekKey(): String {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val week = cal.get(Calendar.WEEK_OF_YEAR)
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
                    "listenedTrackCount" to FieldValue.increment(1),
                    "totalViews" to FieldValue.increment(1),
                    "topArtists" to FieldValue.arrayUnion(artistName),
                    "recentSongIds" to FieldValue.arrayUnion(songId)
                ),
                SetOptions.merge()
            )
            batch.set(
                weeklyRef,
                mapOf(
                    "weekKey" to weekKey,
                    "totalValidPlays" to FieldValue.increment(1),
                    "totalListeningMs" to FieldValue.increment(actualPlayedMs),
                    "artistCounts.$artistName" to FieldValue.increment(1),
                    "genreCounts.$genre" to FieldValue.increment(1),
                    "hourCounts.$hour" to FieldValue.increment(1)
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

        val matchPercent = if (friendTopArtists.isEmpty() || topArtists.isEmpty()) 82
        else {
            val common = topArtists.toSet().intersect(friendTopArtists).size
            ((common.toDouble() / topArtists.size) * 50 + 48).toInt().coerceIn(48, 99)
        }

        WeeklyMusicDna(
            weekKey = weekKey,
            totalValidPlays = plays,
            totalListeningMinutes = totalMin,
            topArtists = topArtists,
            topGenres = topGenres,
            peakHourLabel = String.format(Locale.US, "%02d:00 - %02d:00", peakHour, (peakHour + 2) % 24),
            friendCompatibilityPercent = matchPercent
        )
    }
}

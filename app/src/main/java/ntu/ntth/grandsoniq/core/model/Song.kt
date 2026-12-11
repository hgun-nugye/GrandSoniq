package ntu.ntth.grandsoniq.core.model

/**
 * Bài hát (Firestore collection: `songs`).
 * Lưu ý: Dùng `toSongSafe()` trong `core.network.FirestoreMappers` khi đọc từ Firestore để chuyển
 * `Timestamp` sang `Long` an toàn, tránh crash khi gọi `toObject()`.
 */
data class Song(
    val id: String = "",
    val title: String = "",
    val titleLowercase: String = "",
    val artistId: String = "",
    val artistIds: List<String> = emptyList(),
    val artistName: String = "",
    val artistNames: List<String> = emptyList(),
    val albumId: String = "",
    val playlistIds: List<String> = emptyList(),
    val genre: String = "",
    val genreID: String = "",
    val mood: String = "",
    val audioUrl: String = "",
    val audioUrls: AudioUrls = AudioUrls(),
    val coverUrl: String = "",
    val mvUrl: String = "",
    val shortVideoUrl: String = "",
    val duration: Long = 0L,
    val playCount: Long = 0L,
    val lyrics: String = "",
    val replayGainDb: Float? = null,
    val isPremium: Boolean = false,
    val createdAt: Long = 0L,
    val trackNumber: Int? = null,
    val publisherId: String = "",
    val publisher: Publisher? = null,
    val moderationStatus: String = "approved"
) {
    fun resolvedArtistIds(): List<String> =
        artistIds.filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { listOfNotNull(artistId.takeIf { it.isNotBlank() }) }

    fun resolvedArtistNames(): List<String> =
        artistNames.filter { it.isNotBlank() }
            .distinct()
            .ifEmpty {
                artistName.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }

    /** Ghép từng `(artistId, artistName)` để điều hướng tới từng hồ sơ nghệ sĩ của bài hát. */
    fun resolvedArtists(): List<Pair<String, String>> {
        val ids = resolvedArtistIds()
        if (ids.isEmpty()) return emptyList()
        val names = resolvedArtistNames()
        return ids.mapIndexed { index, id ->
            val name = names.getOrNull(index)
                ?: names.firstOrNull().orEmpty().ifBlank { "Nghệ sĩ" }
            id to name
        }
    }
}

/**
 * Đường dẫn stream âm thanh theo từng mức chất lượng (`songs.audioUrls`).
 */
data class AudioUrls(
    val normal: String = "",
    val high: String = "",
    val lossless: String = ""
)

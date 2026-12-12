package ntu.ntth.grandsoniq.feature.discover.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.database.dao.ListeningEventDao
import ntu.ntth.grandsoniq.core.database.entity.ListeningEventEntity
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.discover.domain.HomePersonalizationSignals
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class DnaRankedArtist(
    val artistId: String,
    val artistName: String,
    val avatarUrl: String,
    val playCount: Int,
    val listenedMs: Long
) {
    val listenedMinutes: Long get() = listenedMs / 60_000L
}

data class DnaRankedSong(
    val song: Song,
    val playCount: Int,
    val listenedMs: Long,
    val isFavorite: Boolean
) {
    val listenedMinutes: Long get() = listenedMs / 60_000L
}

data class DnaRankedGenre(
    val genre: String,
    val playCount: Int,
    val listenedMs: Long,
    val percentage: Int
)

enum class DnaPeakHourBucket {
    NONE,
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT
}

sealed interface DnaListenerPersona {
    data object Insufficient : DnaListenerPersona
    data object NightOwl : DnaListenerPersona
    data object Explorer : DnaListenerPersona
    data class GenreFan(val genre: String) : DnaListenerPersona
    data object Emotional : DnaListenerPersona
}

data class WeeklyMusicDna(
    val userDisplayName: String = "",
    val weekRangeLabel: String = "",
    val totalListenedMs: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueSongsCount: Int = 0,
    val uniqueArtistsCount: Int = 0,
    val favoriteSongsCount: Int = 0,
    val selectedFavoriteArtistsCount: Int = 0,
    val peakHourBucket: String = "",
    val peakHourBucketType: DnaPeakHourBucket = DnaPeakHourBucket.NONE,
    val listenerPersona: String = "",
    val listenerPersonaType: DnaListenerPersona = DnaListenerPersona.Emotional,
    val topArtists: List<DnaRankedArtist> = emptyList(),
    val topSongs: List<DnaRankedSong> = emptyList(),
    val topGenres: List<DnaRankedGenre> = emptyList()
) {
    val totalMinutes: Long get() = totalListenedMs / 60_000L
    val totalSeconds: Long get() = totalListenedMs / 1_000L
    val topArtist: DnaRankedArtist? get() = topArtists.firstOrNull()
    val topSong: DnaRankedSong? get() = topSongs.firstOrNull()
    val topGenre: DnaRankedGenre? get() = topGenres.firstOrNull()
    val hasData: Boolean
        get() = totalPlays > 0 || totalListenedMs > 0L || topSongs.isNotEmpty() || topArtists.isNotEmpty()
}

@Singleton
class MusicDnaRepository @Inject constructor(
    private val listeningEventDao: ListeningEventDao,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val authRepository: AuthRepository
) {

    private fun activeUserKey(): String = auth.currentUser?.uid ?: GUEST_KEY

    suspend fun recordTrackStart(song: Song): Long = withContext(Dispatchers.IO) {
        val cleanId = song.id.trim()
        if (cleanId.isBlank()) return@withContext -1L
        val entity = ListeningEventEntity(
            userId = activeUserKey(),
            songId = cleanId,
            songTitle = song.title.trim(),
            artistId = song.resolvedArtistIds().firstOrNull().orEmpty(),
            artistIdsCsv = song.resolvedArtistIds().joinToString(","),
            artistName = song.artistName.trim().ifBlank { song.resolvedArtistNames().joinToString(", ") },
            albumId = song.albumId.trim(),
            genre = song.genre.trim(),
            coverUrl = song.coverUrl.trim(),
            durationMs = song.duration.coerceAtLeast(0L),
            listenedMs = 0L,
            playedAt = System.currentTimeMillis()
        )
        runCatching { listeningEventDao.insert(entity) }.getOrDefault(-1L)
    }

    suspend fun addListeningDuration(sessionRowId: Long, deltaMs: Long) {
        if (sessionRowId <= 0L || deltaMs <= 0L) return
        withContext(Dispatchers.IO) {
            runCatching {
                listeningEventDao.addListeningMs(sessionRowId, deltaMs.coerceAtMost(MAX_TICK_DELTA_MS))
            }
        }
    }

    internal suspend fun loadPersonalizationSignals(nowMs: Long = System.currentTimeMillis()): HomePersonalizationSignals =
        withContext(Dispatchers.IO) {
            val uid = auth.currentUser?.uid
            val user = uid?.let { fetchUserProfile(it) }
            val userKey = uid ?: GUEST_KEY
            val sinceMs = nowMs - WEEK_WINDOW_MS
            val events = runCatching { listeningEventDao.getSince(userKey, sinceMs) }.getOrDefault(emptyList())

            val weeklyArtistPlays = mutableMapOf<String, Int>()
            val weeklyGenrePlays = mutableMapOf<String, Int>()
            val weeklySongPlays = mutableMapOf<String, Int>()
            events.forEach { ev ->
                if (ev.songId.isNotBlank()) {
                    weeklySongPlays[ev.songId] = (weeklySongPlays[ev.songId] ?: 0) + 1
                }
                parseArtistIds(ev).forEach { artistId ->
                    weeklyArtistPlays[artistId] = (weeklyArtistPlays[artistId] ?: 0) + 1
                }
                val cleanGenre = ev.genre.trim()
                if (cleanGenre.isNotBlank()) {
                    weeklyGenrePlays[cleanGenre] = (weeklyGenrePlays[cleanGenre] ?: 0) + 1
                }
            }

            HomePersonalizationSignals(
                preferredArtistIds = user?.preferredArtistIds?.toSet().orEmpty(),
                favoriteSongIds = user?.favoriteSongIds?.toSet().orEmpty(),
                recentSongIds = user?.recentSongIds.orEmpty(),
                savedAlbumIds = user?.savedAlbumIds?.toSet().orEmpty(),
                weeklyArtistPlayCounts = weeklyArtistPlays,
                weeklyGenrePlayCounts = weeklyGenrePlays,
                weeklySongPlayCounts = weeklySongPlays
            )
        }

    fun observeWeeklyMusicDna(nowMs: Long = System.currentTimeMillis()): Flow<WeeklyMusicDna> {
        val sinceMs = nowMs - WEEK_WINDOW_MS
        @Suppress("OPT_IN_USAGE")
        return authRepository.observeCurrentUser()
            .catch { emit(null) }
            .flatMapLatest { user ->
                val userKey = user?.uid ?: auth.currentUser?.uid ?: GUEST_KEY
                listeningEventDao.observeSince(userKey, sinceMs).map { events ->
                    buildWeeklyDna(
                        user = user,
                        events = events,
                        nowMs = System.currentTimeMillis()
                    )
                }
            }
    }

    suspend fun loadWeeklyMusicDna(nowMs: Long = System.currentTimeMillis()): WeeklyMusicDna =
        withContext(Dispatchers.IO) {
            val uid = auth.currentUser?.uid
            val user = uid?.let { fetchUserProfile(it) }
            val userKey = uid ?: GUEST_KEY
            val events = runCatching {
                listeningEventDao.getSince(userKey, nowMs - WEEK_WINDOW_MS)
            }.getOrDefault(emptyList())
            buildWeeklyDna(user = user, events = events, nowMs = nowMs)
        }

    private suspend fun buildWeeklyDna(
        user: User?,
        events: List<ListeningEventEntity>,
        nowMs: Long
    ): WeeklyMusicDna = withContext(Dispatchers.IO) {
        val artistIdsNeeded = (events.flatMap { parseArtistIds(it) } + user?.preferredArtistIds.orEmpty())
            .filter { it.isNotBlank() }
            .distinct()
        val artistsById = fetchArtistsByIds(artistIdsNeeded)

        val referencedSongIds = (events.map { it.songId } + user?.favoriteSongIds.orEmpty() + user?.recentSongIds.orEmpty())
            .filter { it.isNotBlank() && !it.startsWith("local_") }
            .distinct()
            .take(30)
        val songsById = fetchSongsByIds(referencedSongIds)

        aggregateWeeklyMusicDna(
            user = user,
            events = events,
            songsById = songsById,
            artistsById = artistsById,
            nowMs = nowMs
        )
    }

    private suspend fun fetchUserProfile(uid: String): User? = runCatching {
        firestore.collection("users").document(uid).get().await().toUserSafe()
    }.getOrNull()

    private suspend fun fetchSongsByIds(ids: List<String>): Map<String, Song> {
        if (ids.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Song>()
        ids.chunked(10).forEach { chunk ->
            runCatching {
                firestore.collection("songs")
                    .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                    .forEach { song -> result[song.id] = song }
            }
        }
        return result
    }

    private suspend fun fetchArtistsByIds(ids: List<String>): Map<String, Artist> {
        if (ids.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Artist>()
        ids.chunked(10).forEach { chunk ->
            runCatching {
                firestore.collection("artists")
                    .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toArtistSafe() }
                    .forEach { artist -> result[artist.id] = artist }
            }
        }
        return result
    }

    companion object {
        internal const val GUEST_KEY = "guest"
        internal const val WEEK_WINDOW_MS = 7L * 24L * 60L * 60L * 1_000L
        private const val MAX_TICK_DELTA_MS = 15_000L

        internal fun parseArtistIds(event: ListeningEventEntity): List<String> {
            val fromCsv = event.artistIdsCsv
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            return if (fromCsv.isNotEmpty()) {
                fromCsv.distinct()
            } else {
                listOfNotNull(event.artistId.takeIf { it.isNotBlank() })
            }
        }

        internal fun aggregateWeeklyMusicDna(
            user: User?,
            events: List<ListeningEventEntity>,
            songsById: Map<String, Song>,
            artistsById: Map<String, Artist>,
            nowMs: Long = System.currentTimeMillis()
        ): WeeklyMusicDna {
            val favoriteSet = user?.favoriteSongIds?.toSet().orEmpty()
            val weekRangeLabel = formatWeekRange(nowMs - WEEK_WINDOW_MS, nowMs)

            val totalListenedMs = events.sumOf { it.listenedMs.coerceAtLeast(0L) }
            val totalPlays = events.size

            // Aggregate songs (preferring weekly listening events, enriching from real favorite/recent songs if needed)
            data class SongAgg(var song: Song, var plays: Int, var listenedMs: Long)
            val songAggMap = linkedMapOf<String, SongAgg>()

            events.forEach { ev ->
                val catalogSong = songsById[ev.songId]
                val resolvedSong = catalogSong ?: Song(
                    id = ev.songId,
                    title = ev.songTitle,
                    artistId = ev.artistId,
                    artistIds = parseArtistIds(ev),
                    artistName = ev.artistName,
                    albumId = ev.albumId,
                    genre = ev.genre,
                    coverUrl = ev.coverUrl,
                    duration = ev.durationMs
                )
                val cur = songAggMap[ev.songId]
                if (cur == null) {
                    songAggMap[ev.songId] = SongAgg(resolvedSong, 1, ev.listenedMs.coerceAtLeast(0L))
                } else {
                    cur.plays += 1
                    cur.listenedMs += ev.listenedMs.coerceAtLeast(0L)
                }
            }

            if (songAggMap.isEmpty()) {
                (user?.recentSongIds.orEmpty() + user?.favoriteSongIds.orEmpty())
                    .distinct()
                    .mapNotNull { songsById[it] }
                    .take(5)
                    .forEach { song ->
                        songAggMap[song.id] = SongAgg(song, plays = 0, listenedMs = 0L)
                    }
            }

            val topSongs = songAggMap.values
                .sortedWith(
                    compareByDescending<SongAgg> { it.listenedMs }
                        .thenByDescending { it.plays }
                        .thenByDescending { it.song.id in favoriteSet }
                )
                .take(5)
                .map { agg ->
                    DnaRankedSong(
                        song = agg.song,
                        playCount = agg.plays,
                        listenedMs = agg.listenedMs,
                        isFavorite = agg.song.id in favoriteSet
                    )
                }

            // Aggregate artists from real events (+ preferred artists if events empty)
            data class ArtistAgg(
                val id: String,
                val name: String,
                val avatarUrl: String,
                var plays: Int,
                var listenedMs: Long
            )
            val artistAggMap = linkedMapOf<String, ArtistAgg>()

            events.forEach { ev ->
                val catalogSong = songsById[ev.songId]
                val ids = catalogSong?.resolvedArtistIds()?.ifEmpty { parseArtistIds(ev) } ?: parseArtistIds(ev)
                val names = catalogSong?.resolvedArtistNames()
                    ?.ifEmpty { ev.artistName.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
                    ?: ev.artistName.split(',').map { it.trim() }.filter { it.isNotEmpty() }

                val count = maxOf(ids.size, names.size)
                for (i in 0 until count) {
                    val artistId = ids.getOrNull(i).orEmpty()
                    val artistObj = artistsById[artistId]
                    val displayName = artistObj?.name?.takeIf { it.isNotBlank() }
                        ?: names.getOrNull(i).orEmpty()
                    val key = artistId.ifBlank { displayName.lowercase() }
                    if (key.isBlank()) continue
                    val avatar = artistObj?.avatarUrl?.ifBlank { artistObj.coverUrl }.orEmpty()
                    val cur = artistAggMap[key]
                    if (cur == null) {
                        artistAggMap[key] = ArtistAgg(
                            id = artistId,
                            name = displayName.ifBlank { "Nghệ sĩ" },
                            avatarUrl = avatar,
                            plays = 1,
                            listenedMs = ev.listenedMs.coerceAtLeast(0L)
                        )
                    } else {
                        cur.plays += 1
                        cur.listenedMs += ev.listenedMs.coerceAtLeast(0L)
                    }
                }
            }

            if (artistAggMap.isEmpty() && user != null) {
                user.preferredArtistIds.forEach { artistId ->
                    val artistObj = artistsById[artistId] ?: return@forEach
                    artistAggMap[artistId] = ArtistAgg(
                        id = artistObj.id,
                        name = artistObj.name,
                        avatarUrl = artistObj.avatarUrl.ifBlank { artistObj.coverUrl },
                        plays = 0,
                        listenedMs = 0L
                    )
                }
            }

            val topArtists = artistAggMap.values
                .sortedWith(
                    compareByDescending<ArtistAgg> { it.listenedMs }
                        .thenByDescending { it.plays }
                        .thenByDescending { it.id in user?.preferredArtistIds.orEmpty() }
                )
                .take(5)
                .map { agg ->
                    DnaRankedArtist(
                        artistId = agg.id,
                        artistName = agg.name,
                        avatarUrl = agg.avatarUrl,
                        playCount = agg.plays,
                        listenedMs = agg.listenedMs
                    )
                }

            // Aggregate genres from real weekly listening events (+ fallback to favorite/recent songs)
            data class GenreAgg(val name: String, var plays: Int, var listenedMs: Long)
            val genreAggMap = linkedMapOf<String, GenreAgg>()
            events.forEach { ev ->
                val rawGenre = songsById[ev.songId]?.genre?.trim()?.ifBlank { ev.genre.trim() } ?: ev.genre.trim()
                if (rawGenre.isBlank()) return@forEach
                val key = rawGenre.lowercase()
                val cur = genreAggMap[key]
                if (cur == null) {
                    genreAggMap[key] = GenreAgg(rawGenre, 1, ev.listenedMs.coerceAtLeast(0L))
                } else {
                    cur.plays += 1
                    cur.listenedMs += ev.listenedMs.coerceAtLeast(0L)
                }
            }

            val totalGenreWeight = genreAggMap.values.sumOf {
                if (totalListenedMs > 0L) it.listenedMs.coerceAtLeast(1L) else it.plays.toLong()
            }.coerceAtLeast(1L)

            val topGenres = genreAggMap.values
                .sortedWith(compareByDescending<GenreAgg> { it.listenedMs }.thenByDescending { it.plays })
                .take(4)
                .map { g ->
                    val weight = if (totalListenedMs > 0L) g.listenedMs.coerceAtLeast(1L) else g.plays.toLong()
                    DnaRankedGenre(
                        genre = g.name,
                        playCount = g.plays,
                        listenedMs = g.listenedMs,
                        percentage = ((weight * 100L) / totalGenreWeight).toInt().coerceIn(1, 100)
                    )
                }

            val peakHourBucketType = resolvePeakHourBucketType(events)
            val topGenreName = topGenres.firstOrNull()?.genre.orEmpty()
            val listenerPersonaType = resolvePersonaType(
                totalPlays = totalPlays,
                uniqueArtists = artistAggMap.size,
                topGenre = topGenreName,
                peakHourBucket = peakHourBucketType
            )

            return WeeklyMusicDna(
                userDisplayName = user?.displayName.orEmpty(),
                weekRangeLabel = weekRangeLabel,
                totalListenedMs = totalListenedMs,
                totalPlays = totalPlays,
                uniqueSongsCount = songAggMap.size,
                uniqueArtistsCount = artistAggMap.size,
                favoriteSongsCount = favoriteSet.size,
                selectedFavoriteArtistsCount = user?.preferredArtistIds?.size ?: 0,
                peakHourBucket = "",
                peakHourBucketType = peakHourBucketType,
                listenerPersona = "",
                listenerPersonaType = listenerPersonaType,
                topArtists = topArtists,
                topSongs = topSongs,
                topGenres = topGenres
            )
        }

        private fun formatWeekRange(startMs: Long, endMs: Long): String {
            val fmt = SimpleDateFormat("dd/MM", Locale.getDefault())
            return "${fmt.format(Date(startMs))} – ${fmt.format(Date(endMs))}"
        }

        private fun resolvePeakHourBucketType(events: List<ListeningEventEntity>): DnaPeakHourBucket {
            if (events.isEmpty()) return DnaPeakHourBucket.NONE
            val buckets = mutableMapOf<DnaPeakHourBucket, Int>()
            val cal = Calendar.getInstance()
            events.forEach { ev ->
                cal.timeInMillis = ev.playedAt
                val bucket = when (cal.get(Calendar.HOUR_OF_DAY)) {
                    in 5..11 -> DnaPeakHourBucket.MORNING
                    in 12..17 -> DnaPeakHourBucket.AFTERNOON
                    in 18..22 -> DnaPeakHourBucket.EVENING
                    else -> DnaPeakHourBucket.NIGHT
                }
                buckets[bucket] = (buckets[bucket] ?: 0) + 1
            }
            return buckets.maxByOrNull { it.value }?.key ?: DnaPeakHourBucket.NONE
        }

        private fun resolvePersonaType(
            totalPlays: Int,
            uniqueArtists: Int,
            topGenre: String,
            peakHourBucket: DnaPeakHourBucket
        ): DnaListenerPersona = when {
            totalPlays == 0 -> DnaListenerPersona.Insufficient
            peakHourBucket == DnaPeakHourBucket.NIGHT -> DnaListenerPersona.NightOwl
            uniqueArtists >= 5 -> DnaListenerPersona.Explorer
            topGenre.isNotBlank() -> DnaListenerPersona.GenreFan(topGenre)
            else -> DnaListenerPersona.Emotional
        }
    }
}

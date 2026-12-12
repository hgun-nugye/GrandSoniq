package ntu.ntth.grandsoniq.feature.discover.data

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.database.dao.RecognitionHistoryDao
import ntu.ntth.grandsoniq.core.database.mapper.toDomain
import ntu.ntth.grandsoniq.core.database.mapper.toEntity
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.RecognitionRecord
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ModerationStatus
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepository
import ntu.ntth.grandsoniq.integration.widget.RecognizeAppWidget
import ntu.ntth.grandsoniq.integration.widget.WidgetPlaybackCache
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kết quả thao tác nhận diện bài hát từ micro hoặc lời bài hát.
 */
sealed interface RecognitionOutcome {
    data class Matched(
        val record: RecognitionRecord,
        val song: Song?
    ) : RecognitionOutcome

    data class LowAudio(val message: String) : RecognitionOutcome
    data class NoMatch(val message: String) : RecognitionOutcome
    data class Error(val message: String) : RecognitionOutcome
}

/**
 * Repository điều phối nhận diện bài hát, lưu lịch sử Room, đồng bộ widget và thêm vào playlist.
 */
@Singleton
class RecognitionRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val firestore: FirebaseFirestore,
    private val catalogCacheStore: CatalogCacheStore,
    private val historyDao: RecognitionHistoryDao,
    private val playerRepository: PlayerRepository,
    private val widgetPlaybackCache: WidgetPlaybackCache,
    private val recognizer: AudioSongRecognizer,
    private val networkMonitor: NetworkMonitor,
    private val catalogHydrator: CatalogHydrator
) {
    val liveAmplitude: StateFlow<Float> = recognizer.amplitude

    fun observeHistory(limit: Int = 50): Flow<List<RecognitionRecord>> =
        historyDao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    fun cancelCapture() = recognizer.cancel()

    fun stopListeningEarly() = recognizer.requestStopEarly()

    suspend fun recognizeFromMicrophone(durationMs: Long = 5_000L): RecognitionOutcome {
        val clipResult = recognizer.captureMicrophoneClip(durationMs)
        val clip = clipResult.getOrElse { error ->
            return RecognitionOutcome.Error(error.message ?: "Không thể thu âm từ micro")
        }
        if (!clip.isAudible) {
            return RecognitionOutcome.LowAudio(
                "Chưa nghe thấy âm thanh đủ rõ. Hãy đưa micro lại gần loa hoặc nhập một đoạn lời bài hát để nhận diện."
            )
        }

        val catalog = loadCatalogPool()
        val auddMatch = recognizer.recognizeWithAuddIfConfigured(clip)
        if (auddMatch != null) {
            val catalogSong = RecognitionMatcher.matchAuddToCatalog(auddMatch, catalog)
            val record = persistMatch(
                RecognitionRecord(
                    songId = catalogSong?.id.orEmpty(),
                    title = catalogSong?.title ?: auddMatch.title,
                    artistName = catalogSong?.artistName ?: auddMatch.artist,
                    coverUrl = catalogSong?.coverUrl?.ifBlank { auddMatch.coverUrl } ?: auddMatch.coverUrl,
                    audioUrl = catalogSong?.audioUrl?.ifBlank { auddMatch.previewUrl } ?: auddMatch.previewUrl,
                    matchSource = if (catalogSong != null) "audd_catalog" else "audd",
                    confidence = 0.96f
                )
            )
            return RecognitionOutcome.Matched(
                record = record,
                song = catalogSong ?: buildFallbackPlayableSong(record)
            )
        }

        val fallbackSong = RecognitionMatcher.selectDeterministicFallback(catalog, clip.spectralHash)
            ?: return RecognitionOutcome.NoMatch(
                "Chưa tìm thấy bài hát khớp trong kho nhạc hiện có. Bạn có thể nhập vài từ lời bài hát bên dưới."
            )

        val record = persistMatch(
            RecognitionRecord(
                songId = fallbackSong.id,
                title = fallbackSong.title,
                artistName = fallbackSong.artistName,
                coverUrl = fallbackSong.coverUrl,
                audioUrl = fallbackSong.audioUrl,
                matchSource = "local_catalog",
                confidence = 0.72f
            )
        )
        return RecognitionOutcome.Matched(record = record, song = fallbackSong)
    }

    suspend fun recognizeByQuery(query: String): RecognitionOutcome {
        val clean = query.trim()
        if (clean.length < 2) {
            return RecognitionOutcome.Error("Hãy nhập ít nhất 2 ký tự tên bài hát hoặc lời bài hát")
        }
        val catalog = loadCatalogPool()
        val matched = RecognitionMatcher.matchByQueryOrLyrics(clean, catalog, limit = 1).firstOrNull()
            ?: return RecognitionOutcome.NoMatch("Không tìm thấy bài hát phù hợp với \"$clean\"")

        val record = persistMatch(
            RecognitionRecord(
                songId = matched.id,
                title = matched.title,
                artistName = matched.artistName,
                coverUrl = matched.coverUrl,
                audioUrl = matched.audioUrl,
                matchSource = "lyrics_match",
                confidence = 0.9f
            )
        )
        return RecognitionOutcome.Matched(record = record, song = matched)
    }

    suspend fun resolveSong(record: RecognitionRecord): Song? {
        if (record.songId.isNotBlank()) {
            val cachedMatch = loadCatalogPool().firstOrNull { it.id == record.songId }
            if (cachedMatch != null) return cachedMatch
            val remote = playerRepository.getSongById(record.songId).getOrNull()
            if (remote != null) return remote
        }
        return buildFallbackPlayableSong(record)
    }

    suspend fun loadEditablePlaylists(): Result<List<Playlist>> =
        playerRepository.loadEditablePlaylists()

    suspend fun addRecordToPlaylist(record: RecognitionRecord, playlistId: String): Result<Boolean> {
        val resolved = resolveSong(record)
        val songId = resolved?.id?.takeIf { it.isNotBlank() && !it.startsWith("recognized_") }
            ?: return Result.failure(
                IllegalStateException("Bài hát này chưa có trong kho trực tuyến GrandSoniq để thêm vào playlist.")
            )
        return playerRepository.addSongToPlaylist(playlistId = playlistId, songId = songId)
    }

    suspend fun deleteHistoryItem(id: Long) = withContext(Dispatchers.IO) {
        historyDao.deleteById(id)
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        historyDao.clearAll()
    }

    private suspend fun persistMatch(record: RecognitionRecord): RecognitionRecord =
        withContext(Dispatchers.IO) {
            val insertedId = historyDao.insert(record.toEntity())
            val saved = record.copy(id = insertedId)
            widgetPlaybackCache.saveLastRecognition(
                title = saved.title,
                artistName = saved.artistName,
                coverUrl = saved.coverUrl,
                songId = saved.songId,
                recognizedAt = saved.recognizedAt
            )
            RecognizeAppWidget.updateAllWidgets(context)
            saved
        }

    private suspend fun loadCatalogPool(): List<Song> = withContext(Dispatchers.IO) {
        val homeSongs = runCatching {
            catalogCacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS)
        }.getOrDefault(emptyList())
        val chartSongs = runCatching {
            catalogCacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART)
        }.getOrDefault(emptyList())
        val releaseSongs = runCatching {
            catalogCacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES)
        }.getOrDefault(emptyList())

        val remoteSongs = if (networkMonitor.currentStatus().isOnline) {
            runCatching {
                val raw = firestore.collection(Collections.SONGS)
                    .whereEqualTo(SongFields.MODERATION_STATUS, ModerationStatus.APPROVED)
                    .limit(80)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        (remoteSongs + homeSongs + chartSongs + releaseSongs)
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.id }
    }

    private fun buildFallbackPlayableSong(record: RecognitionRecord): Song? {
        if (record.audioUrl.isBlank()) return null
        return Song(
            id = record.songId.ifBlank { "recognized_${record.title.hashCode()}" },
            title = record.title,
            artistName = record.artistName,
            coverUrl = record.coverUrl,
            audioUrl = record.audioUrl
        )
    }
}

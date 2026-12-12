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
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.database.dao.RecognitionHistoryDao
import ntu.ntth.grandsoniq.core.database.mapper.toDomain
import ntu.ntth.grandsoniq.core.database.mapper.toEntity
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.RecognitionRecord
import ntu.ntth.grandsoniq.core.model.Song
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
    private val appLocaleManager: AppLocaleManager
) {
    val liveAmplitude: StateFlow<Float> = recognizer.amplitude

    fun observeHistory(limit: Int = 50): Flow<List<RecognitionRecord>> =
        historyDao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    fun cancelCapture() = recognizer.cancel()

    fun stopListeningEarly() = recognizer.requestStopEarly()

    suspend fun recognizeFromMicrophone(durationMs: Long = 5_000L): RecognitionOutcome {
        val clipResult = recognizer.captureMicrophoneClip(durationMs)
        val clip = clipResult.getOrElse { error ->
            return RecognitionOutcome.Error(
                error.message ?: appLocaleManager.getString(R.string.rec_mic_record_err)
            )
        }
        if (!clip.isAudible) {
            return RecognitionOutcome.LowAudio(appLocaleManager.getString(R.string.rec_low_audio))
        }

        val catalog = loadCatalogPool()
        val auddMatch = recognizer.recognizeWithAuddIfConfigured(clip)
        if (auddMatch != null) {
            val catalogSong = RecognitionMatcher.matchAuddToCatalog(auddMatch, catalog)
            val fallbackArtist = appLocaleManager.getString(R.string.common_artist)
            val record = persistMatch(
                RecognitionRecord(
                    songId = catalogSong?.id.orEmpty(),
                    title = catalogSong?.title ?: auddMatch.title,
                    artistName = catalogSong?.artistName ?: auddMatch.artist.ifBlank { fallbackArtist },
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
                appLocaleManager.getString(R.string.rec_no_match_mic)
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
            return RecognitionOutcome.Error(appLocaleManager.getString(R.string.rec_query_too_short))
        }
        val catalog = loadCatalogPool()
        val matched = RecognitionMatcher.matchByQueryOrLyrics(clean, catalog, limit = 1).firstOrNull()
            ?: return RecognitionOutcome.NoMatch(
                appLocaleManager.getString(R.string.rec_no_match_query, clean)
            )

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
                IllegalStateException(appLocaleManager.getString(R.string.rec_not_in_catalog))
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
                firestore.collection("songs")
                    .limit(80)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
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

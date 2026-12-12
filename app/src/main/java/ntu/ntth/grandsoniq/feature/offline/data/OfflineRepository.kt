package ntu.ntth.grandsoniq.feature.offline.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.auth.PermissionDeniedException
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.database.dao.DownloadedSongDao
import ntu.ntth.grandsoniq.core.database.entity.DownloadedSongEntity
import ntu.ntth.grandsoniq.core.database.mapper.toDomain
import ntu.ntth.grandsoniq.core.model.DownloadedSong
import ntu.ntth.grandsoniq.core.model.Song
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BatchDownloadOutcome {
    data object Removed : BatchDownloadOutcome
    data class PremiumRequired(val message: String) : BatchDownloadOutcome
    data class Denied(val message: String) : BatchDownloadOutcome
    data class Completed(
        val downloadedCount: Int,
        val failedCount: Int,
        val lastError: String? = null
    ) : BatchDownloadOutcome

    fun feedbackMessage(localeManager: AppLocaleManager): String? = when (this) {
        Removed -> localeManager.getString(R.string.download_removed_msg)
        is PremiumRequired -> null
        is Denied -> message
        is Completed -> when {
            downloadedCount > 0 && failedCount == 0 ->
                if (downloadedCount == 1) localeManager.getString(R.string.download_saved_one_msg)
                else localeManager.getString(R.string.download_saved_many_msg, downloadedCount)
            downloadedCount > 0 && failedCount > 0 ->
                localeManager.getString(R.string.download_partial_msg, downloadedCount, failedCount)
            downloadedCount == 0 && failedCount == 0 ->
                lastError ?: localeManager.getString(R.string.download_no_valid_songs)
            else -> lastError ?: localeManager.getString(R.string.download_failed_msg)
        }
    }

    fun feedbackMessage(): String? = when (this) {
        Removed -> "Đã xóa bản tải xuống"
        is PremiumRequired -> null
        is Denied -> message
        is Completed -> when {
            downloadedCount > 0 && failedCount == 0 ->
                if (downloadedCount == 1) "Đã lưu nghe ngoại tuyến"
                else "Đã tải $downloadedCount bài hát để nghe ngoại tuyến"
            downloadedCount > 0 && failedCount > 0 ->
                "Đã tải $downloadedCount bài hát ($failedCount bài lỗi)"
            else -> lastError ?: "Không thể tải nhạc"
        }
    }
}

/**
 * Repository quản lý danh sách nhạc offline (`downloaded_songs`) và trạng thái tải.
 */
interface OfflineRepository {
    val downloadingSongIds: StateFlow<Set<String>>
    fun observeDownloadedSongs(): Flow<List<DownloadedSong>>
    fun observeDownloadedSongIds(): Flow<Set<String>>
    fun observeTotalSizeBytes(): Flow<Long>
    suspend fun downloadSong(song: Song): Result<DownloadedSong>
    suspend fun deleteDownloadedSong(songId: String)
    suspend fun clearAllDownloads()
    suspend fun getLocalAudioPathIfDownloaded(songId: String): String?

    suspend fun toggleDownloads(songs: List<Song>): BatchDownloadOutcome {
        val uniqueSongs = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (uniqueSongs.isEmpty()) return BatchDownloadOutcome.Completed(0, 0, null)

        val missing = uniqueSongs.filter { getLocalAudioPathIfDownloaded(it.id) == null }
        if (missing.isEmpty()) {
            uniqueSongs.forEach { deleteDownloadedSong(it.id) }
            return BatchDownloadOutcome.Removed
        }

        var downloadedCount = 0
        var failedCount = 0
        var lastError: String? = null
        for (song in missing) {
            val res = downloadSong(song)
            if (res.isSuccess) {
                downloadedCount++
            } else {
                val err = res.exceptionOrNull()
                if (err is PermissionDeniedException) {
                    val reason = err.denial.reason
                    if (reason == PermissionDenialReason.PREMIUM_REQUIRED ||
                        reason == PermissionDenialReason.PREMIUM_EXPIRED
                    ) {
                        return BatchDownloadOutcome.PremiumRequired(err.denial.message)
                    }
                    return BatchDownloadOutcome.Denied(err.denial.message)
                }
                failedCount++
                lastError = err?.localizedMessage ?: err?.message
            }
        }
        return BatchDownloadOutcome.Completed(downloadedCount, failedCount, lastError)
    }
}

@Singleton
class OfflineRepositoryImpl internal constructor(
    private val downloadedSongDao: DownloadedSongDao,
    private val storageManager: StorageManager,
    override val downloadingSongIds: StateFlow<Set<String>>,
    private val downloadAction: suspend (Song) -> Result<DownloadedSongEntity>
) : OfflineRepository {

    @Inject
    constructor(
        downloadedSongDao: DownloadedSongDao,
        downloadManager: DownloadManager,
        storageManager: StorageManager
    ) : this(
        downloadedSongDao = downloadedSongDao,
        storageManager = storageManager,
        downloadingSongIds = downloadManager.downloadingIds,
        downloadAction = downloadManager::downloadSong
    )

    override fun observeDownloadedSongs(): Flow<List<DownloadedSong>> =
        downloadedSongDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeDownloadedSongIds(): Flow<Set<String>> =
        downloadedSongDao.observeDownloadedSongIds().map { it.toSet() }

    override fun observeTotalSizeBytes(): Flow<Long> =
        downloadedSongDao.observeTotalSizeBytes()

    override suspend fun downloadSong(song: Song): Result<DownloadedSong> =
        downloadAction(song).map { it.toDomain() }

    override suspend fun deleteDownloadedSong(songId: String) {
        withContext(Dispatchers.IO) {
            val existing = downloadedSongDao.getById(songId)
            if (existing != null) {
                storageManager.deleteSongFiles(existing.localAudioPath, existing.localCoverPath)
            }
            downloadedSongDao.deleteById(songId)
        }
    }

    override suspend fun clearAllDownloads() {
        withContext(Dispatchers.IO) {
            storageManager.clearAllOfflineFiles()
            downloadedSongDao.deleteAll()
        }
    }

    override suspend fun getLocalAudioPathIfDownloaded(songId: String): String? =
        withContext(Dispatchers.IO) {
            val existing = downloadedSongDao.getById(songId) ?: return@withContext null
            val file = File(existing.localAudioPath)
            if (file.exists() && file.length() > 0L) existing.localAudioPath else null
        }
}

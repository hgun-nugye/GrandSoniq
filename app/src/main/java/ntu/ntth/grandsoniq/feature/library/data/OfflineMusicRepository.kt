package ntu.ntth.grandsoniq.feature.library.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.resolveAudioUrl
import ntu.ntth.grandsoniq.core.database.UserPreferences
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadResult { Saved, Removed, PremiumRequired, WifiRequired, Failed }

internal fun DownloadResult.feedbackMessage(localeManager: AppLocaleManager): String? = when (this) {
    DownloadResult.Saved -> localeManager.getString(R.string.download_saved_one_msg)
    DownloadResult.Removed -> localeManager.getString(R.string.download_removed_msg)
    DownloadResult.WifiRequired -> localeManager.getString(R.string.download_wifi_required)
    DownloadResult.Failed -> localeManager.getString(R.string.download_failed_msg)
    DownloadResult.PremiumRequired -> null
}

internal fun DownloadResult.feedbackMessage(): String? = when (this) {
    DownloadResult.Saved -> "Đã lưu nghe ngoại tuyến"
    DownloadResult.Removed -> "Đã xóa bản tải xuống"
    DownloadResult.WifiRequired -> "Cần kết nối Wi-Fi để tải nhạc"
    DownloadResult.Failed -> "Không thể tải nhạc"
    DownloadResult.PremiumRequired -> null
}

@Singleton
class OfflineMusicRepository internal constructor(
    private val directory: File,
    private val hasPremium: () -> Boolean,
    private val canUseNetwork: suspend () -> Boolean
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        billing: BillingRepository,
        preferences: UserPreferences
    ) : this(
        File(context.noBackupFilesDir, "offline_music"),
        { billing.isPremium },
        {
            if (!preferences.wifiOnlyDownload.first()) {
                true
            } else {
                val connectivity = context.getSystemService(ConnectivityManager::class.java)
                connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }
    )

    private val mutex = Mutex()
    private val _downloadedSongIds = MutableStateFlow(emptySet<String>())
    val downloadedSongIds = _downloadedSongIds.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock { refreshIds() }
    }

    fun localPlaybackUrl(songId: String): String? {
        if (songId.isBlank()) return null
        return songFile(songId).takeIf { it.isFile && it.length() > 0L }?.toURI()?.toString()
    }

    suspend fun toggle(songs: List<Song>): DownloadResult = withContext(Dispatchers.IO) {
        val uniqueSongs = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (uniqueSongs.isEmpty()) return@withContext DownloadResult.Failed
        mutex.withLock {
            val missing = uniqueSongs.filterNot { songFile(it.id).length() > 0L }
            try {
                when {
                    missing.isEmpty() -> {
                        uniqueSongs.forEach { song ->
                            val file = songFile(song.id)
                            if (!file.delete() && file.exists()) throw IOException("Could not remove download")
                        }
                        DownloadResult.Removed
                    }
                    !hasPremium() -> DownloadResult.PremiumRequired
                    !canUseNetwork() -> DownloadResult.WifiRequired
                    else -> {
                        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create directory")
                        missing.forEach { download(it) }
                        DownloadResult.Saved
                    }
                }
            } catch (_: IOException) {
                DownloadResult.Failed
            } finally {
                refreshIds()
            }
        }
    }

    private suspend fun download(song: Song) {
        val url = try {
            URI(song.resolveAudioUrl())
        } catch (error: java.net.URISyntaxException) {
            throw IOException("Invalid audio URL", error)
        }
        if (url.scheme != "https" || url.host.isNullOrBlank()) throw IOException("Missing HTTPS audio URL")
        val connection = url.toURL().openConnection() as HttpURLConnection
        val target = songFile(song.id)
        val temporary = File(directory, target.name + ".part")
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Download failed")
            val expectedLength = connection.contentLengthLong
            if (expectedLength > MAX_SONG_BYTES) throw IOException("Audio file is too large")

            var total = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_SONG_BYTES) throw IOException("Audio file is too large")
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (total == 0L || (expectedLength >= 0 && total != expectedLength)) throw IOException("Incomplete audio file")
            if (!temporary.renameTo(target)) throw IOException("Could not save audio file")
        } finally {
            temporary.delete()
            connection.disconnect()
        }
    }

    private fun refreshIds() {
        _downloadedSongIds.value = directory.listFiles().orEmpty()
            .filter { it.isFile && it.length() > 0 && it.name.endsWith(EXTENSION) }
            .mapTo(mutableSetOf()) { URLDecoder.decode(it.name.removeSuffix(EXTENSION), "UTF-8") }
    }

    private fun songFile(songId: String) = File(directory, URLEncoder.encode(songId, "UTF-8") + EXTENSION)

    private companion object {
        const val EXTENSION = ".audio"
        const val MAX_SONG_BYTES = 100L * 1024 * 1024
    }
}

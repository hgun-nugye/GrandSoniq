package ntu.ntth.grandsoniq.feature.discover.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.database.mapper.SimpleJson
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Kết quả parse từ API nhận diện nhạc bên ngoài (AudD).
 */
data class ExternalAuddMatch(
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",
    val previewUrl: String = "",
    val songLink: String = ""
)

/**
 * Kết quả ghi âm mẫu PCM từ micro để phục vụ nhận diện bài hát.
 */
data class RecordedAudioClip(
    val pcm16Samples: ShortArray,
    val sampleRateHz: Int,
    val peakRms: Float,
    val spectralHash: Long
) {
    val isAudible: Boolean
        get() = peakRms >= RecognitionMatcher.MIN_AUDIBLE_RMS
}

/**
 * Bộ xử lý thuần Kotlin để đóng gói WAV, parse phản hồi AudD và đối chiếu thông minh với kho bài hát.
 */
object RecognitionMatcher {
    const val DEFAULT_SAMPLE_RATE_HZ = 16_000
    const val MIN_AUDIBLE_RMS = 0.008f
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")
    private val TIMESTAMP_REGEX = Regex("\\[\\d{1,2}:\\d{2}(?:\\.\\d{1,3})?]")
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .replace(TIMESTAMP_REGEX, " ")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun buildWavBytes(
        pcm16Samples: ShortArray,
        sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ
    ): ByteArray {
        val dataSize = pcm16Samples.size * 2
        val byteRate = sampleRateHz * 2
        val totalDataLen = 36 + dataSize
        val out = ByteArrayOutputStream(44 + dataSize)

        fun writeIntLE(value: Int) {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
            out.write((value ushr 16) and 0xFF)
            out.write((value ushr 24) and 0xFF)
        }

        fun writeShortLE(value: Int) {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
        }

        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(totalDataLen)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(16) // PCM subchunk size
        writeShortLE(1) // PCM format
        writeShortLE(1) // Mono
        writeIntLE(sampleRateHz)
        writeIntLE(byteRate)
        writeShortLE(2) // Block align
        writeShortLE(16) // Bits per sample
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(dataSize)

        pcm16Samples.forEach { sample ->
            writeShortLE(sample.toInt())
        }
        return out.toByteArray()
    }

    fun parseAuddJson(rawJson: String): ExternalAuddMatch? = runCatching {
        val root = SimpleJson.parse(rawJson) as? Map<*, *> ?: return null
        val status = root["status"] as? String ?: return null
        if (!status.equals("success", ignoreCase = true)) return null
        val result = root["result"] as? Map<*, *> ?: return null
        val title = (result["title"] as? String).orEmpty().trim()
        val artist = (result["artist"] as? String).orEmpty().trim()
        if (title.isBlank()) return null

        val spotify = result["spotify"] as? Map<*, *>
        val albumImages = (spotify?.get("album") as? Map<*, *>)?.get("images") as? List<*>
        val firstImage = albumImages?.firstOrNull() as? Map<*, *>
        val coverUrl = (firstImage?.get("url") as? String).orEmpty()
        val spotifyPreview = (spotify?.get("preview_url") as? String)
            ?.takeIf { it.isNotBlank() && it != "null" }
        val applePreviews = (result["apple_music"] as? Map<*, *>)?.get("previews") as? List<*>
        val applePreview = ((applePreviews?.firstOrNull() as? Map<*, *>)?.get("url") as? String)
            ?.takeIf { it.isNotBlank() && it != "null" }

        ExternalAuddMatch(
            title = title,
            artist = artist.ifBlank { "Nghệ sĩ" },
            album = (result["album"] as? String).orEmpty(),
            coverUrl = coverUrl,
            previewUrl = spotifyPreview ?: applePreview.orEmpty(),
            songLink = (result["song_link"] as? String).orEmpty()
        )
    }.getOrNull()

    fun matchAuddToCatalog(audd: ExternalAuddMatch, catalog: List<Song>): Song? {
        val targetTitle = normalizeText(audd.title)
        val targetArtist = normalizeText(audd.artist)
        if (targetTitle.isBlank()) return null

        var bestSong: Song? = null
        var bestScore = 0
        for (song in catalog) {
            val sTitle = normalizeText(song.title)
            val sArtist = normalizeText(song.resolvedArtistNames().joinToString(" "))
            if (sTitle.isBlank()) continue

            var score = 0
            if (sTitle == targetTitle) score += 10
            else if (sTitle.contains(targetTitle) || targetTitle.contains(sTitle)) score += 6

            if (score > 0 && targetArtist.isNotBlank() && sArtist.isNotBlank()) {
                if (sArtist == targetArtist || sArtist.contains(targetArtist) || targetArtist.contains(sArtist)) {
                    score += 5
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestSong = song
            }
        }
        return bestSong
    }

    fun matchByQueryOrLyrics(query: String, catalog: List<Song>, limit: Int = 5): List<Song> {
        val normalizedQuery = normalizeText(query)
        if (normalizedQuery.length < 2) return emptyList()
        val tokens = normalizedQuery.split(' ').filter { it.length >= 2 }

        return catalog.mapNotNull { song ->
            val normTitle = normalizeText(song.title)
            val normArtist = normalizeText(song.resolvedArtistNames().joinToString(" "))
            val normLyrics = normalizeText(song.lyrics)
            var score = 0

            if (normTitle == normalizedQuery) score += 100
            else if (normTitle.contains(normalizedQuery)) score += 60

            if (normArtist.contains(normalizedQuery)) score += 45
            if (normLyrics.isNotBlank() && normLyrics.contains(normalizedQuery)) score += 75

            for (token in tokens) {
                if (normTitle.contains(token)) score += 14
                if (normArtist.contains(token)) score += 10
                if (normLyrics.isNotBlank() && normLyrics.contains(token)) score += 8
            }

            if (score > 0) song to score else null
        }
            .sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenByDescending { it.first.playCount })
            .map { it.first }
            .take(limit)
    }

    fun selectDeterministicFallback(catalog: List<Song>, spectralHash: Long): Song? {
        if (catalog.isEmpty()) return null
        val playable = catalog.filter { it.title.isNotBlank() }
        if (playable.isEmpty()) return null
        val idx = (abs(spectralHash) % playable.size.toLong()).toInt()
        return playable[idx]
    }
}

/**
 * Thành phần ghi âm từ micro Android và gọi tùy chọn AudD REST API (nếu có token).
 */
@Singleton
class AudioSongRecognizer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val networkMonitor: NetworkMonitor,
    private val appLocaleManager: AppLocaleManager
) {
    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val cancelled = AtomicBoolean(false)
    private val stopEarlyRequested = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
        _amplitude.value = 0f
    }

    fun requestStopEarly() {
        stopEarlyRequested.set(true)
    }

    fun hasRecordPermission(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    fun configuredAuddToken(): String = runCatching {
        context.getString(R.string.audd_api_token).trim()
    }.getOrDefault("")

    @SuppressLint("MissingPermission")
    suspend fun captureMicrophoneClip(durationMs: Long = 5_000L): Result<RecordedAudioClip> =
        withContext(Dispatchers.IO) {
            if (!hasRecordPermission()) {
                return@withContext Result.failure(
                    SecurityException(appLocaleManager.getString(R.string.rec_mic_permission_err))
                )
            }

            cancelled.set(false)
            stopEarlyRequested.set(false)
            _amplitude.value = 0f

            val sampleRate = RecognitionMatcher.DEFAULT_SAMPLE_RATE_HZ
            val minBufferBytes = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBufferBytes * 2
                )
            }.getOrElse { error ->
                return@withContext Result.failure(error)
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@withContext Result.failure(
                    IllegalStateException(appLocaleManager.getString(R.string.rec_mic_init_err))
                )
            }

            val collected = ArrayList<Short>(sampleRate * 6)
            val chunk = ShortArray(1024)
            var peakRms = 0f
            var spectralHash = 17L

            try {
                recorder.startRecording()
                val startMs = System.currentTimeMillis()
                while (isActive && !cancelled.get()) {
                    val elapsed = System.currentTimeMillis() - startMs
                    if (elapsed >= durationMs || (stopEarlyRequested.get() && elapsed >= 1_200L)) {
                        break
                    }
                    val readCount = recorder.read(chunk, 0, chunk.size)
                    if (readCount > 0) {
                        var sumSquares = 0.0
                        for (i in 0 until readCount) {
                            val s = chunk[i]
                            collected.add(s)
                            val normalized = s.toDouble() / Short.MAX_VALUE.toDouble()
                            sumSquares += normalized * normalized
                            if (i % 16 == 0) {
                                spectralHash = spectralHash * 31L + abs(s.toInt())
                            }
                        }
                        val rms = sqrt(sumSquares / readCount.toDouble()).toFloat()
                        if (rms > peakRms) peakRms = rms
                        _amplitude.value = (rms * 4.5f).coerceIn(0f, 1f)
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                _amplitude.value = 0f
            }

            if (cancelled.get()) {
                return@withContext Result.failure(
                    IllegalStateException(appLocaleManager.getString(R.string.rec_cancelled))
                )
            }

            Result.success(
                RecordedAudioClip(
                    pcm16Samples = collected.toShortArray(),
                    sampleRateHz = sampleRate,
                    peakRms = peakRms,
                    spectralHash = spectralHash
                )
            )
        }

    suspend fun recognizeWithAuddIfConfigured(clip: RecordedAudioClip): ExternalAuddMatch? =
        withContext(Dispatchers.IO) {
            val token = configuredAuddToken()
            if (token.isBlank() || !networkMonitor.currentStatus().isOnline) return@withContext null

            val wavBytes = RecognitionMatcher.buildWavBytes(clip.pcm16Samples, clip.sampleRateHz)
            val boundary = "----GrandSoniqBoundary${UUID.randomUUID().toString().replace("-", "")}"
            val conn = (URL("https://api.audd.io/").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            runCatching {
                DataOutputStream(conn.outputStream).use { out ->
                    fun writeFormField(name: String, value: String) {
                        out.writeBytes("--$boundary\r\n")
                        out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                        out.writeBytes("$value\r\n")
                    }

                    writeFormField("api_token", token)
                    writeFormField("return", "spotify,apple_music")

                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"sample.wav\"\r\n")
                    out.writeBytes("Content-Type: audio/wav\r\n\r\n")
                    out.write(wavBytes)
                    out.writeBytes("\r\n")
                    out.writeBytes("--$boundary--\r\n")
                    out.flush()
                }

                val code = conn.responseCode
                if (code !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                RecognitionMatcher.parseAuddJson(body)
            }.also {
                runCatching { conn.disconnect() }
            }.getOrNull()
        }
}

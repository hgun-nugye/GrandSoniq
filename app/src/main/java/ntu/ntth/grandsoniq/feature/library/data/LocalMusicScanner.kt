package ntu.ntth.grandsoniq.feature.library.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.LocalAudioPermissionHelper
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.LocalDeviceSong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalMusicScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLocaleManager: AppLocaleManager
) {
    fun hasPermission(): Boolean = LocalAudioPermissionHelper.hasReadAudioPermission(context)

    suspend fun scanDeviceSongs(): List<LocalDeviceSong> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()

        val songs = mutableListOf<LocalDeviceSong>()
        val seenIds = mutableSetOf<Long>()
        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE
        )

        // Bao gồm cả tệp nhạc copy vào Download/Music (nhiều máy/emulator không tự gán IS_MUSIC = 1),
        // đồng thời loại bỏ nhạc chuông, báo thức và âm thông báo hệ thống.
        val selection =
            "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%') " +
                "AND ${MediaStore.Audio.Media.IS_RINGTONE} == 0 " +
                "AND ${MediaStore.Audio.Media.IS_ALARM} == 0 " +
                "AND ${MediaStore.Audio.Media.IS_NOTIFICATION} == 0 " +
                "AND ${MediaStore.Audio.Media.SIZE} > 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        runCatching {
            context.contentResolver.query(
                collectionUri,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                if (idCol < 0 || titleCol < 0) return@use

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (!seenIds.add(id)) continue

                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (sizeBytes <= 0L) continue

                    val duration = if (durationCol >= 0) cursor.getLong(durationCol).coerceAtLeast(0L) else 0L
                    // Bỏ qua các clip âm thanh ngắn < 3 giây (tiếng hiệu ứng/tin nhắn), giữ tệp chưa có duration (0L)
                    if (duration in 1L until MIN_LOCAL_MUSIC_DURATION_MS) continue

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val rawTitle = cursor.getString(titleCol).orEmpty().trim()
                    val displayName = if (displayNameCol >= 0) {
                        cursor.getString(displayNameCol).orEmpty().trim().substringBeforeLast('.')
                    } else ""
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty().trim() else ""

                    songs += LocalDeviceSong(
                        localId = id.toString(),
                        title = rawTitle.ifBlank { displayName }.ifBlank {
                            appLocaleManager.getString(R.string.library_local_unknown_song)
                        },
                        artistName = rawArtist.takeUnless {
                            it.isBlank() || it.equals("<unknown>", ignoreCase = true)
                        } ?: appLocaleManager.getString(R.string.library_local_unknown_artist),
                        filePath = contentUri.toString(),
                        durationMs = duration
                    )
                }
            }
        }
        songs.sortedBy { it.title.lowercase() }
    }

    private companion object {
        const val MIN_LOCAL_MUSIC_DURATION_MS = 3_000L
    }
}

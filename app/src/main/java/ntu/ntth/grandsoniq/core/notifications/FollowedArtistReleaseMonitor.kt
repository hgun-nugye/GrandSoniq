package ntu.ntth.grandsoniq.core.notifications

import android.content.Context
import androidx.core.content.edit
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.database.UserPreferences
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cơ chế theo dõi phát hành mới trực tiếp trong app (tương thích Firebase Spark 0đ):
 * lắng nghe Firestore realtime cho `songs` và `albums`, đối chiếu với danh sách nghệ sĩ
 * người dùng đang theo dõi (`preferredArtistIds`), đồng bộ qua [GrandSoniqNotificationManager]
 * và giữ watermark + ID đã báo theo từng `uid` để không lặp thông báo.
 */
@Singleton
class FollowedArtistReleaseMonitor @Inject constructor(
    @param:ApplicationContext context: Context,
    private val firestore: FirebaseFirestore,
    private val authRepository: AuthRepository,
    private val userPreferences: UserPreferences,
    private val notificationManager: GrandSoniqNotificationManager,
    private val appLocaleManager: AppLocaleManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val stateLock = Any()

    private data class MonitorSession(
        val uid: String = "",
        val artistIds: Set<String> = emptySet(),
        val enabled: Boolean = true
    )

    private data class ReleaseCandidate(
        val dedupId: String,
        val artistIds: List<String>,
        val timestampMs: Long,
        val payloadData: Map<String, String>
    )

    fun startObserving() {
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            combine(
                authRepository.observeCurrentUser(),
                userPreferences.notificationPreferences
            ) { user, notifPrefs ->
                MonitorSession(
                    uid = user?.uid.orEmpty().trim(),
                    artistIds = user?.preferredArtistIds?.toSet().orEmpty(),
                    enabled = notifPrefs.newReleasesEnabled
                )
            }
                .distinctUntilChanged()
                .collectLatest { session ->
                    if (!session.enabled || session.uid.isBlank() || session.artistIds.isEmpty()) {
                        return@collectLatest
                    }
                    observeReleases(session)
                }
        }
    }

    private suspend fun observeReleases(session: MonitorSession) {
        callbackFlow {
            val songListener = firestore.collection(COLLECTION_SONGS)
                .orderBy(FIELD_SONG_CREATED_AT, Query.Direction.DESCENDING)
                .limit(SONGS_QUERY_LIMIT)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot == null || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
                    val candidates = snapshot.documents.mapNotNull(::toSongCandidate)
                    trySend(
                        BatchUpdate(
                            baselineKey = songBaselineKey(session.uid),
                            seenKey = songSeenKey(session.uid),
                            candidates = candidates
                        )
                    )
                }

            val albumListener: ListenerRegistration = firestore.collection(COLLECTION_ALBUMS)
                .orderBy(FIELD_ALBUM_RELEASE_DATE, Query.Direction.DESCENDING)
                .limit(ALBUMS_QUERY_LIMIT)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot == null || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
                    val candidates = snapshot.documents.mapNotNull(::toAlbumCandidate)
                    trySend(
                        BatchUpdate(
                            baselineKey = albumBaselineKey(session.uid),
                            seenKey = albumSeenKey(session.uid),
                            candidates = candidates
                        )
                    )
                }

            awaitClose {
                songListener.remove()
                albumListener.remove()
            }
        }.collect { batch ->
            val toNotify = evaluateNewReleases(
                baselineKey = batch.baselineKey,
                seenKey = batch.seenKey,
                candidates = batch.candidates,
                followedArtistIds = session.artistIds
            )
            for (item in toNotify) {
                notificationManager.handleIncomingMessage(
                    data = item.payloadData,
                    fallbackTitle = item.payloadData[PushNotificationParser.EXTRA_TITLE],
                    fallbackBody = item.payloadData[PushNotificationParser.EXTRA_BODY]
                )
            }
        }
    }

    private data class BatchUpdate(
        val baselineKey: String,
        val seenKey: String,
        val candidates: List<ReleaseCandidate>
    )

    private fun evaluateNewReleases(
        baselineKey: String,
        seenKey: String,
        candidates: List<ReleaseCandidate>,
        followedArtistIds: Set<String>
    ): List<ReleaseCandidate> {
        if (candidates.isEmpty()) {
            synchronized(stateLock) {
                if (!prefs.contains(baselineKey)) {
                    prefs.edit { putLong(baselineKey, System.currentTimeMillis()) }
                }
            }
            return emptyList()
        }

        val maxBatchTs = candidates.maxOfOrNull { it.timestampMs }?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val allDedupIds = candidates.map { it.dedupId }

        synchronized(stateLock) {
            val existingSeen = readSeenIds(seenKey)
            if (!prefs.contains(baselineKey)) {
                prefs.edit {
                    putLong(baselineKey, maxBatchTs)
                    putString(seenKey, (existingSeen + allDedupIds).takeLast(MAX_SEEN_IDS).joinToString(","))
                }
                return emptyList()
            }

            val baselineMs = prefs.getLong(baselineKey, 0L)
            val existingSet = existingSeen.toSet()
            val matched = candidates
                .asSequence()
                .filter { candidate ->
                    candidate.dedupId !in existingSet &&
                        candidate.timestampMs > baselineMs &&
                        candidate.artistIds.any { it in followedArtistIds }
                }
                .sortedBy { it.timestampMs }
                .toList()
                .takeLast(MAX_CATCHUP_NOTIFICATIONS)

            val updatedBaseline = maxOf(baselineMs, maxBatchTs)
            val updatedSeen = (existingSeen + allDedupIds)
                .distinct()
                .takeLast(MAX_SEEN_IDS)

            prefs.edit {
                putLong(baselineKey, updatedBaseline)
                putString(seenKey, updatedSeen.joinToString(","))
            }
            return matched
        }
    }

    private fun readSeenIds(seenKey: String): List<String> =
        prefs.getString(seenKey, null)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    private fun toSongCandidate(doc: DocumentSnapshot): ReleaseCandidate? {
        val song = doc.toSongSafe() ?: return null
        val songId = song.id.ifBlank { doc.id }
        val artistIds = song.resolvedArtistIds()
        if (songId.isBlank() || artistIds.isEmpty()) return null

        val title = song.title.ifBlank { appLocaleManager.getString(R.string.notif_new_song_fallback_title) }
        val artistLabel = song.resolvedArtistNames().joinToString(", ")
            .ifBlank { song.artistName.ifBlank { appLocaleManager.getString(R.string.notif_followed_artist_fallback) } }
        val dedupId = "new_song_$songId"

        return ReleaseCandidate(
            dedupId = dedupId,
            artistIds = artistIds,
            timestampMs = song.createdAt,
            payloadData = mapOf(
                PushNotificationParser.EXTRA_NOTIF_ID to dedupId,
                PushNotificationParser.EXTRA_NOTIF_TYPE to PushNotificationCategory.NEW_SONG.wireKey,
                PushNotificationParser.EXTRA_TITLE to appLocaleManager.getString(R.string.notif_new_song_title, artistLabel),
                PushNotificationParser.EXTRA_BODY to appLocaleManager.getString(R.string.notif_new_song_body, title),
                PushNotificationParser.EXTRA_SONG_ID to songId,
                PushNotificationParser.EXTRA_ARTIST_ID to artistIds.first()
            )
        )
    }

    private fun toAlbumCandidate(doc: DocumentSnapshot): ReleaseCandidate? {
        val album = doc.toAlbumSafe() ?: return null
        val albumId = album.id.ifBlank { doc.id }
        val artistId = album.artistId.trim()
        if (albumId.isBlank() || artistId.isBlank()) return null

        val title = album.title.ifBlank { appLocaleManager.getString(R.string.notif_new_album_fallback_title) }
        val artistLabel = album.artistName.ifBlank { appLocaleManager.getString(R.string.notif_followed_artist_fallback) }
        val dedupId = "new_album_$albumId"

        return ReleaseCandidate(
            dedupId = dedupId,
            artistIds = listOf(artistId),
            timestampMs = album.releaseDate,
            payloadData = mapOf(
                PushNotificationParser.EXTRA_NOTIF_ID to dedupId,
                PushNotificationParser.EXTRA_NOTIF_TYPE to PushNotificationCategory.NEW_ALBUM.wireKey,
                PushNotificationParser.EXTRA_TITLE to appLocaleManager.getString(R.string.notif_new_album_title, artistLabel),
                PushNotificationParser.EXTRA_BODY to appLocaleManager.getString(R.string.notif_new_album_body, title),
                PushNotificationParser.EXTRA_ALBUM_ID to albumId,
                PushNotificationParser.EXTRA_ARTIST_ID to artistId
            )
        )
    }

    private fun songBaselineKey(uid: String) = "baseline_songs_ms_$uid"
    private fun albumBaselineKey(uid: String) = "baseline_albums_ms_$uid"
    private fun songSeenKey(uid: String) = "seen_songs_$uid"
    private fun albumSeenKey(uid: String) = "seen_albums_$uid"

    private companion object {
        const val PREFS_NAME = "grandsoniq_release_monitor"
        const val COLLECTION_SONGS = "songs"
        const val COLLECTION_ALBUMS = "albums"
        const val FIELD_SONG_CREATED_AT = "createdAt"
        const val FIELD_ALBUM_RELEASE_DATE = "releaseDate"
        const val SONGS_QUERY_LIMIT = 25L
        const val ALBUMS_QUERY_LIMIT = 15L
        const val MAX_SEEN_IDS = 150
        const val MAX_CATCHUP_NOTIFICATIONS = 3
    }
}

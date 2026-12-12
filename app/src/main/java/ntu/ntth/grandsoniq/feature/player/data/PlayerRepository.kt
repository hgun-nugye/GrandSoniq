package ntu.ntth.grandsoniq.feature.player.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contract dữ liệu cho Luồng 4 (chi tiết bài hát, yêu thích, lịch sử nghe, thêm vào playlist, Autoplay).
 */
interface PlayerRepository {
    suspend fun getSongById(songId: String): Result<Song>
    fun observeFavoriteSongIds(): Flow<Set<String>>
    suspend fun toggleFavoriteSong(songId: String): Result<Boolean>
    fun observeFollowingArtistIds(): Flow<Set<String>>
    suspend fun getArtistsForSong(song: Song): Result<List<Artist>>
    suspend fun toggleFollowArtist(artistId: String): Result<Boolean>
    suspend fun incrementPlayCount(songId: String)
    suspend fun recordRecentSong(songId: String)
    suspend fun loadEditablePlaylists(): Result<List<Playlist>>
    suspend fun addSongToPlaylist(playlistId: String, songId: String): Result<Boolean>
    suspend fun createPlaylistFromQueue(
        name: String,
        description: String,
        isPublic: Boolean,
        songIds: List<String>,
        fallbackCoverUrl: String = ""
    ): Result<Playlist>
    suspend fun findSimilarSongs(seedSong: Song, excludeIds: Set<String>, limit: Int = 8): List<Song>
}

@Singleton
class PlayerRepositoryImpl @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val accessControlManager: AccessControlManager,
    private val catalogCacheStore: CatalogCacheStore,
    private val appLocaleManager: AppLocaleManager
) : PlayerRepository {

    private val artistCache = ConcurrentHashMap<String, Artist>()
    private val unresolvedArtistIds = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private val activeUid: String?
        get() = auth.currentUser?.uid

    override suspend fun getSongById(songId: String): Result<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = firestore.collection(COLLECTION_SONGS)
                .document(songId)
                .get()
                .await()
            doc.toSongSafe() ?: error(appLocaleManager.getString(R.string.player_err_song_not_found))
        }
    }

    override fun observeFavoriteSongIds(): Flow<Set<String>> = callbackFlow {
        val uid = activeUid
        if (uid.isNullOrBlank()) {
            trySend(emptySet())
            awaitClose { }
            return@callbackFlow
        }
        val registration = firestore.collection(COLLECTION_USERS)
            .document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val favoriteIds = snapshot?.toUserSafe()?.favoriteSongIds?.toSet() ?: emptySet()
                trySend(favoriteIds)
            }
        awaitClose { registration.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun toggleFavoriteSong(songId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val userRef = firestore.collection(COLLECTION_USERS).document(uid)
                val snapshot = userRef.get().await()
                val currentFavorites = snapshot.toUserSafe()?.favoriteSongIds ?: emptyList()
                val shouldFavorite = songId !in currentFavorites
                val fieldUpdate = if (shouldFavorite) {
                    FieldValue.arrayUnion(songId)
                } else {
                    FieldValue.arrayRemove(songId)
                }
                userRef.set(
                    mapOf(
                        "uid" to uid,
                        "favoriteSongIds" to fieldUpdate
                    ),
                    SetOptions.merge()
                ).await()
                shouldFavorite
            }
        }

    override fun observeFollowingArtistIds(): Flow<Set<String>> = callbackFlow {
        val uid = activeUid
        if (uid.isNullOrBlank()) {
            trySend(emptySet())
            awaitClose { }
            return@callbackFlow
        }
        val registration = firestore.collection(COLLECTION_USERS)
            .document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val followingIds = snapshot?.toUserSafe()?.followingArtistIds?.toSet() ?: emptySet()
                trySend(followingIds)
            }
        awaitClose { registration.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun getArtistsForSong(song: Song): Result<List<Artist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetIds = song.resolvedArtistIds()
                val missingIds = targetIds
                    .filter { it.isNotBlank() && !artistCache.containsKey(it) && it !in unresolvedArtistIds }
                    .distinct()
                if (missingIds.isNotEmpty()) {
                    val fetchedResult = runCatching {
                        coroutineScope {
                            missingIds.chunked(FIRESTORE_WHERE_IN_LIMIT).map { chunk ->
                                async {
                                    firestore.collection(COLLECTION_ARTISTS)
                                        .whereIn(FieldPath.documentId(), chunk)
                                        .get()
                                        .await()
                                        .documents
                                        .mapNotNull { it.toArtistSafe() }
                                }
                            }.awaitAll().flatten()
                        }
                    }
                    fetchedResult.onSuccess { fetched ->
                        val fetchedIds = HashSet<String>(fetched.size)
                        fetched.forEach { artist ->
                            if (artist.id.isNotBlank()) {
                                artistCache[artist.id] = artist
                                fetchedIds += artist.id
                                unresolvedArtistIds.remove(artist.id)
                            }
                        }
                        missingIds.filterNot { it in fetchedIds }.forEach { missingId ->
                            unresolvedArtistIds += missingId
                        }
                    }
                }
                mergeResolvedArtists(song, artistCache)
            }
        }

    override suspend fun toggleFollowArtist(artistId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(artistId.isNotBlank()) { appLocaleManager.getString(R.string.player_err_artist_missing) }
                accessControlManager.requireFresh(AppPermission.SOCIAL_INTERACT)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val userRef = firestore.collection(COLLECTION_USERS).document(uid)
                val artistRef = firestore.collection(COLLECTION_ARTISTS).document(artistId)
                val currentFollowing = userRef.get().await().toUserSafe()?.followingArtistIds ?: emptyList()
                val currentlyFollowing = artistId in currentFollowing
                val batch = firestore.batch()
                if (currentlyFollowing) {
                    batch.set(
                        userRef,
                        mapOf("uid" to uid, "followingArtistIds" to FieldValue.arrayRemove(artistId)),
                        SetOptions.merge()
                    )
                    batch.update(artistRef, "followerCount", FieldValue.increment(-1L))
                } else {
                    batch.set(
                        userRef,
                        mapOf("uid" to uid, "followingArtistIds" to FieldValue.arrayUnion(artistId)),
                        SetOptions.merge()
                    )
                    batch.update(artistRef, "followerCount", FieldValue.increment(1L))
                }
                batch.commit().await()
                artistCache[artistId]?.let { cached ->
                    val delta = if (currentlyFollowing) -1L else 1L
                    artistCache[artistId] = cached.copy(
                        followerCount = (cached.followerCount + delta).coerceAtLeast(0L)
                    )
                }
                !currentlyFollowing
            }
        }

    override suspend fun incrementPlayCount(songId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                firestore.collection(COLLECTION_SONGS)
                    .document(songId)
                    .update("playCount", FieldValue.increment(1L))
                    .await()
            }
        }
    }

    override suspend fun recordRecentSong(songId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = activeUid ?: return@withContext
                val summary = accessControlManager.currentAccessSummary()
                if (summary.accountStatus == AccountStatus.LOCKED) return@withContext
                val userRef = firestore.collection(COLLECTION_USERS).document(uid)
                val snapshot = userRef.get().await()
                val existing = snapshot.toUserSafe()?.recentSongIds ?: emptyList()
                val updated = (listOf(songId) + existing.filterNot { it == songId })
                    .take(MAX_RECENT_SONGS)
                userRef.set(
                    mapOf(
                        "uid" to uid,
                        "recentSongIds" to updated
                    ),
                    SetOptions.merge()
                ).await()
            }
        }
    }

    override suspend fun loadEditablePlaylists(): Result<List<Playlist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = activeUid ?: return@runCatching emptyList()
                val ownedQuery = firestore.collection(COLLECTION_PLAYLISTS)
                    .whereEqualTo("ownerId", uid)
                    .get()
                    .await()
                val collabQuery = firestore.collection(COLLECTION_PLAYLISTS)
                    .whereArrayContains("collaboratorIds", uid)
                    .get()
                    .await()

                val merged = linkedMapOf<String, Playlist>()
                (ownedQuery.documents + collabQuery.documents).forEach { doc ->
                    doc.toPlaylistSafe()?.let { playlist ->
                        if (playlist.id.isNotBlank() &&
                            PlaylistPermissionChecker.canPerform(playlist, uid, PlaylistAction.EDIT_SONGS)
                        ) {
                            merged[playlist.id] = playlist
                        }
                    }
                }
                merged.values.sortedBy { it.name.lowercase() }
            }
        }

    override suspend fun addSongToPlaylist(playlistId: String, songId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
                val playlistRef = firestore.collection(COLLECTION_PLAYLISTS).document(playlistId)
                val now = Timestamp.now()

                val added = firestore.runTransaction { tx ->
                    val playlist = tx.get(playlistRef).toPlaylistSafe()
                        ?: error(appLocaleManager.getString(R.string.playlist_err_not_found))
                    if (!canPlatformModerate) {
                        PlaylistPermissionChecker.requireCanPerform(playlist, uid, PlaylistAction.EDIT_SONGS)
                    }
                    if (songId in playlist.songIds) {
                        return@runTransaction false
                    }
                    tx.update(
                        playlistRef,
                        mapOf(
                            "songIds" to (playlist.songIds + songId),
                            "version" to (playlist.version + 1L),
                            "updatedAt" to now,
                            "lastEditedBy" to uid
                        )
                    )
                    true
                }.await()

                if (added && songId.isNotBlank() && !songId.startsWith("local_")) {
                    runCatching {
                        val songRef = firestore.collection(COLLECTION_SONGS).document(songId)
                        if (songRef.get().await().exists()) {
                            songRef.update("playlistIds", FieldValue.arrayUnion(playlistId)).await()
                        }
                    }
                }
                added
            }
        }

    override suspend fun createPlaylistFromQueue(
        name: String,
        description: String,
        isPublic: Boolean,
        songIds: List<String>,
        fallbackCoverUrl: String
    ): Result<Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
            val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_login_save_queue))
            val cleanName = name.trim()
            require(cleanName.isNotBlank()) { appLocaleManager.getString(R.string.player_err_empty_playlist_name) }

            val remoteSongIds = songIds
                .filter { it.isNotBlank() && !it.startsWith("local_") }
                .distinct()
            if (remoteSongIds.isEmpty()) {
                error(appLocaleManager.getString(R.string.player_err_queue_local_only))
            }

            val ownerName = user?.displayName?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: appLocaleManager.getString(R.string.library_you_name)
            val docRef = firestore.collection(COLLECTION_PLAYLISTS).document()
            val now = Timestamp.now()

            val payload = hashMapOf(
                "id" to docRef.id,
                "name" to cleanName,
                "description" to description.trim(),
                "ownerId" to uid,
                "ownerName" to ownerName,
                "coverUrl" to fallbackCoverUrl.trim(),
                "category" to "user",
                "songIds" to remoteSongIds,
                "isPublic" to isPublic,
                "isCollaborative" to false,
                "collaboratorIds" to emptyList<String>(),
                "memberRoles" to emptyMap<String, String>(),
                "version" to 1L,
                "updatedAt" to now,
                "lastEditedBy" to uid,
                "createdAt" to now
            )
            docRef.set(payload).await()

            remoteSongIds.take(MAX_PLAYLIST_SONG_BACKLINKS).forEach { songId ->
                runCatching {
                    val songRef = firestore.collection(COLLECTION_SONGS).document(songId)
                    if (songRef.get().await().exists()) {
                        songRef.update("playlistIds", FieldValue.arrayUnion(docRef.id)).await()
                    }
                }
            }

            Playlist(
                id = docRef.id,
                name = cleanName,
                description = description.trim(),
                ownerId = uid,
                ownerName = ownerName,
                coverUrl = fallbackCoverUrl.trim(),
                category = "user",
                songIds = remoteSongIds,
                isPublic = isPublic,
                isCollaborative = false,
                collaboratorIds = emptyList(),
                memberRoles = emptyMap(),
                version = 1L,
                updatedAt = now.toDate().time,
                lastEditedBy = uid,
                createdAt = now.toDate().time
            )
        }
    }

    override suspend fun findSimilarSongs(
        seedSong: Song,
        excludeIds: Set<String>,
        limit: Int
    ): List<Song> = withContext(Dispatchers.IO) {
        val remotePool = runCatching {
            firestore.collection(COLLECTION_SONGS)
                .limit(AUTOPLAY_CANDIDATE_POOL_LIMIT)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
        }.getOrDefault(emptyList())

        val cachedPool = runCatching {
            catalogCacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS)
        }.getOrDefault(emptyList())

        val mergedPool = (remotePool + cachedPool)
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }

        scoreSimilarSongs(
            seedSong = seedSong,
            pool = mergedPool,
            excludeIds = excludeIds,
            limit = limit
        )
    }

    companion object {
        private const val COLLECTION_SONGS = "songs"
        private const val COLLECTION_USERS = "users"
        private const val COLLECTION_PLAYLISTS = "playlists"
        private const val COLLECTION_ARTISTS = "artists"
        private const val DEMO_UID = "user_demo_01"
        private const val MAX_RECENT_SONGS = 20
        private const val AUTOPLAY_CANDIDATE_POOL_LIMIT = 80L
        private const val MAX_PLAYLIST_SONG_BACKLINKS = 25
        private const val FIRESTORE_WHERE_IN_LIMIT = 10

        /**
         * Hợp nhất danh sách nghệ sĩ theo `artistIds`/`artistNames` của bài hát với dữ liệu từ Firestore,
         * giữ nguyên thứ tự tham gia và fallback an toàn khi thiếu tài liệu hoặc ảnh đại diện.
         */
        internal fun mergeResolvedArtists(
            song: Song,
            cachedById: Map<String, Artist>
        ): List<Artist> {
            val resolvedPairs = song.resolvedArtists()
                .ifEmpty { song.resolvedArtistNames().map { "" to it } }
            if (resolvedPairs.isEmpty()) return emptyList()
            return resolvedPairs.map { (artistId, fallbackName) ->
                val resolvedFallbackName = fallbackName.ifBlank { "Nghệ sĩ" }
                val cached = artistId.takeIf { it.isNotBlank() }?.let { cachedById[it] }
                if (cached != null) {
                    cached.copy(name = cached.name.ifBlank { resolvedFallbackName })
                } else {
                    Artist(
                        id = artistId,
                        name = resolvedFallbackName
                    )
                }
            }
        }

        /**
         * Xếp hạng bài hát tương tự phục vụ Autoplay (ưu tiên cùng thể loại, nghệ sĩ và tâm trạng).
         */
        internal fun scoreSimilarSongs(
            seedSong: Song,
            pool: List<Song>,
            excludeIds: Set<String>,
            limit: Int = 8
        ): List<Song> {
            val seedGenres = setOf(seedSong.genre.trim().lowercase(), seedSong.genreID.trim().lowercase())
                .filter { it.isNotBlank() }
                .toSet()
            val seedMood = seedSong.mood.trim().lowercase()
            val seedArtists = seedSong.resolvedArtistIds().toSet()

            return pool
                .asSequence()
                .filter { candidate ->
                    candidate.id.isNotBlank() &&
                        candidate.id != seedSong.id &&
                        candidate.id !in excludeIds
                }
                .map { candidate ->
                    var score = 0
                    val candidateGenres = setOf(
                        candidate.genre.trim().lowercase(),
                        candidate.genreID.trim().lowercase()
                    ).filter { it.isNotBlank() }
                    if (seedGenres.isNotEmpty() && candidateGenres.any { it in seedGenres }) {
                        score += 5
                    }
                    if (seedArtists.isNotEmpty() && candidate.resolvedArtistIds().any { it in seedArtists }) {
                        score += 4
                    }
                    if (seedMood.isNotBlank() && candidate.mood.trim().lowercase() == seedMood) {
                        score += 3
                    }
                    if (candidate.playCount > 0L) {
                        score += 1
                    }
                    candidate to score
                }
                .sortedWith(
                    compareByDescending<Pair<Song, Int>> { it.second }
                        .thenByDescending { it.first.playCount }
                )
                .map { it.first }
                .take(limit.coerceAtLeast(1))
                .toList()
        }
    }
}

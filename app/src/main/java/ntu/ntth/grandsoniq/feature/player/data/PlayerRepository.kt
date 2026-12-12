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
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ModerationStatus
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistMemberFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contract dữ liệu cho Luồng 4 (chi tiết bài hát, yêu thích, lịch sử nghe, thêm vào playlist, Autoplay)
 * chuẩn hóa hoàn toàn theo CSDL 31 bảng 3NF.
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
    private val catalogHydrator: CatalogHydrator
) : PlayerRepository {

    private val artistCache = ConcurrentHashMap<String, Artist>()

    private val activeUid: String?
        get() = auth.currentUser?.uid

    override suspend fun getSongById(songId: String): Result<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = firestore.collection(Collections.SONGS)
                .document(songId)
                .get()
                .await()
            val rawSong = doc.toSongSafe() ?: error("Không tìm thấy bài hát trên Firestore")
            catalogHydrator.hydrateSongs(listOf(rawSong), includeUnapproved = true)
                .firstOrNull()
                ?: rawSong
        }
    }

    override fun observeFavoriteSongIds(): Flow<Set<String>> = callbackFlow {
        val uid = activeUid
        if (uid.isNullOrBlank()) {
            trySend(emptySet())
            awaitClose { }
            return@callbackFlow
        }
        val registration = firestore.collection(Collections.USER_FAVORITE_SONGS)
            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val favoriteIds = snapshot?.documents
                    ?.mapNotNull { (it.data?.get(LibraryRelationFields.SONG_ID) as? String)?.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.toSet()
                    ?: emptySet()
                trySend(favoriteIds)
            }
        awaitClose { registration.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun toggleFavoriteSong(songId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(songId.isNotBlank() && !songId.startsWith("local_")) {
                    "Bài hát cục bộ chưa hỗ trợ lưu yêu thích trực tuyến"
                }
                accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error("Chưa đăng nhập")
                val docId = FirestoreSchema.compositeId(uid, songId)
                val favRef = firestore.collection(Collections.USER_FAVORITE_SONGS).document(docId)
                val existing = favRef.get().await()
                val shouldFavorite = !existing.exists()
                if (shouldFavorite) {
                    favRef.set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.SONG_ID to songId,
                            LibraryRelationFields.CREATED_AT to Timestamp.now()
                        )
                    ).await()
                } else {
                    favRef.delete().await()
                }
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
        val registration = firestore.collection(Collections.USER_FOLLOWING_ARTISTS)
            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val followingIds = snapshot?.documents
                    ?.mapNotNull { (it.data?.get(LibraryRelationFields.ARTIST_ID) as? String)?.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.toSet()
                    ?: emptySet()
                trySend(followingIds)
            }
        awaitClose { registration.remove() }
    }.flowOn(Dispatchers.IO)

    override suspend fun getArtistsForSong(song: Song): Result<List<Artist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetIds = song.resolvedArtistIds()
                val missingIds = targetIds.filter { it.isNotBlank() && !artistCache.containsKey(it) }
                if (missingIds.isNotEmpty()) {
                    catalogHydrator.fetchArtistsByIds(missingIds).forEach { (id, artist) ->
                        if (id.isNotBlank()) artistCache[id] = artist
                    }
                }
                mergeResolvedArtists(song, artistCache)
            }
        }

    override suspend fun toggleFollowArtist(artistId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(artistId.isNotBlank()) { "Không tìm thấy thông tin nghệ sĩ" }
                accessControlManager.requireFresh(AppPermission.SOCIAL_INTERACT)
                val uid = activeUid ?: error("Chưa đăng nhập")
                val docId = FirestoreSchema.compositeId(uid, artistId)
                val followRef = firestore.collection(Collections.USER_FOLLOWING_ARTISTS).document(docId)
                val existing = followRef.get().await()
                val currentlyFollowing = existing.exists()
                if (currentlyFollowing) {
                    followRef.delete().await()
                } else {
                    followRef.set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.ARTIST_ID to artistId,
                            LibraryRelationFields.CREATED_AT to Timestamp.now()
                        )
                    ).await()
                }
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
        if (songId.isBlank() || songId.startsWith("local_")) return
        withContext(Dispatchers.IO) {
            runCatching {
                firestore.collection(Collections.SONGS)
                    .document(songId)
                    .update(SongFields.PLAY_COUNT, FieldValue.increment(1L))
                    .await()
            }
        }
    }

    override suspend fun recordRecentSong(songId: String) {
        if (songId.isBlank() || songId.startsWith("local_")) return
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = activeUid ?: return@withContext
                val summary = accessControlManager.currentAccessSummary()
                if (summary.accountStatus == AccountStatus.LOCKED) return@withContext
                val docId = FirestoreSchema.compositeId(uid, songId)
                firestore.collection(Collections.USER_RECENT_PLAYS)
                    .document(docId)
                    .set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.SONG_ID to songId,
                            LibraryRelationFields.PLAYED_AT to Timestamp.now(),
                            LibraryRelationFields.PLAY_COUNT_BY_USER to FieldValue.increment(1L)
                        ),
                        SetOptions.merge()
                    )
                    .await()
            }
        }
    }

    override suspend fun loadEditablePlaylists(): Result<List<Playlist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = activeUid ?: return@runCatching emptyList()
                val (ownedDocs, memberRows) = coroutineScope {
                    val ownedDeferred = async {
                        firestore.collection(Collections.PLAYLISTS)
                            .whereEqualTo(PlaylistFields.OWNER_ID, uid)
                            .get()
                            .await()
                            .documents
                    }
                    val membersDeferred = async {
                        runCatching {
                            firestore.collection(Collections.PLAYLIST_MEMBERS)
                                .whereEqualTo(PlaylistMemberFields.USER_ID, uid)
                                .get()
                                .await()
                                .documents
                        }.getOrDefault(emptyList())
                    }
                    ownedDeferred.await() to membersDeferred.await()
                }

                val editableMemberPlaylistIds = memberRows
                    .mapNotNull { doc ->
                        val pid = (doc.data?.get(PlaylistMemberFields.PLAYLIST_ID) as? String)?.trim().orEmpty()
                        val role = (doc.data?.get(PlaylistMemberFields.MEMBER_ROLE) as? String)?.trim().orEmpty()
                        if (pid.isNotBlank() && (role.equals(PlaylistRole.OWNER.firestoreValue, true) || role.equals(PlaylistRole.EDITOR.firestoreValue, true))) {
                            pid
                        } else {
                            null
                        }
                    }
                    .distinct()

                val memberPlaylists = if (editableMemberPlaylistIds.isNotEmpty()) {
                    coroutineScope {
                        editableMemberPlaylistIds.chunked(FirestoreSchema.WHERE_IN_LIMIT).map { chunk ->
                            async {
                                firestore.collection(Collections.PLAYLISTS)
                                    .whereIn(FieldPath.documentId(), chunk)
                                    .get()
                                    .await()
                                    .documents
                                    .mapNotNull { it.toPlaylistSafe() }
                            }
                        }.awaitAll().flatten()
                    }
                } else {
                    emptyList()
                }

                val ownedPlaylists = ownedDocs.mapNotNull { it.toPlaylistSafe() }
                val merged = (ownedPlaylists + memberPlaylists)
                    .filter { it.id.isNotBlank() }
                    .distinctBy { it.id }

                catalogHydrator.hydratePlaylistsWithSongIds(merged)
                    .sortedBy { it.name.lowercase() }
            }
        }

    override suspend fun addSongToPlaylist(playlistId: String, songId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(songId.isNotBlank() && !songId.startsWith("local_")) {
                    "Bài hát cục bộ chưa hỗ trợ thêm vào playlist trực tuyến"
                }
                val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error("Chưa đăng nhập")
                val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed

                val playlistRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
                val playlistSnap = playlistRef.get().await()
                val playlist = playlistSnap.toPlaylistSafe() ?: error("Không tìm thấy playlist")

                val memberRoleDoc = runCatching {
                    firestore.collection(Collections.PLAYLIST_MEMBERS)
                        .document(FirestoreSchema.compositeId(playlistId, uid))
                        .get()
                        .await()
                }.getOrNull()
                val memberRole = (memberRoleDoc?.data?.get(PlaylistMemberFields.MEMBER_ROLE) as? String)?.trim().orEmpty()
                val playlistWithRole = if (memberRole.isNotBlank()) {
                    playlist.copy(memberRoles = playlist.memberRoles + (uid to memberRole))
                } else {
                    playlist
                }
                if (!canPlatformModerate) {
                    PlaylistPermissionChecker.requireCanPerform(playlistWithRole, uid, PlaylistAction.EDIT_SONGS)
                }

                val entryId = FirestoreSchema.compositeId(playlistId, songId)
                val entryRef = firestore.collection(Collections.PLAYLIST_SONGS).document(entryId)
                if (entryRef.get().await().exists() || songId in playlist.songIds) {
                    return@runCatching false
                }

                val existingPositions = firestore.collection(Collections.PLAYLIST_SONGS)
                    .whereEqualTo(PlaylistSongFields.PLAYLIST_ID, playlistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { (it.data?.get(PlaylistSongFields.POSITION) as? Number)?.toInt() }
                val nextPosition = (existingPositions.maxOrNull() ?: playlist.songIds.size) + 1
                val now = Timestamp.now()

                val batch = firestore.batch()
                batch.set(
                    entryRef,
                    mapOf(
                        PlaylistSongFields.PLAYLIST_ID to playlistId,
                        PlaylistSongFields.SONG_ID to songId,
                        PlaylistSongFields.POSITION to nextPosition,
                        PlaylistSongFields.ADDED_BY to uid,
                        PlaylistSongFields.ADDED_AT to now
                    )
                )
                batch.update(
                    playlistRef,
                    mapOf(
                        PlaylistFields.LAST_EDITED_BY to uid,
                        PlaylistFields.UPDATED_AT to now
                    )
                )
                batch.commit().await()
                true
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
            val uid = activeUid ?: error("Bạn cần đăng nhập để lưu hàng đợi thành playlist")
            val cleanName = name.trim()
            require(cleanName.isNotBlank()) { "Vui lòng nhập tên playlist" }

            val remoteSongIds = songIds
                .filter { it.isNotBlank() && !it.startsWith("local_") }
                .distinct()
            if (remoteSongIds.isEmpty()) {
                error("Hàng đợi hiện chỉ có bài hát trên máy, chưa thể lưu thành playlist trực tuyến")
            }

            val ownerName = user?.displayName?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: "Bạn"
            val docRef = firestore.collection(Collections.PLAYLISTS).document()
            val now = Timestamp.now()

            val batch = firestore.batch()
            val payload = hashMapOf(
                PlaylistFields.ID to docRef.id,
                PlaylistFields.NAME to cleanName,
                PlaylistFields.DESCRIPTION to description.trim().ifBlank { null },
                PlaylistFields.OWNER_ID to uid,
                PlaylistFields.COVER_URL to fallbackCoverUrl.trim().ifBlank { null },
                PlaylistFields.IS_PUBLIC to isPublic,
                PlaylistFields.IS_COLLABORATIVE to false,
                PlaylistFields.LAST_EDITED_BY to uid,
                PlaylistFields.CREATED_AT to now,
                PlaylistFields.UPDATED_AT to now
            )
            batch.set(docRef, payload)

            remoteSongIds.forEachIndexed { index, songId ->
                val entryRef = firestore.collection(Collections.PLAYLIST_SONGS)
                    .document(FirestoreSchema.compositeId(docRef.id, songId))
                batch.set(
                    entryRef,
                    mapOf(
                        PlaylistSongFields.PLAYLIST_ID to docRef.id,
                        PlaylistSongFields.SONG_ID to songId,
                        PlaylistSongFields.POSITION to (index + 1),
                        PlaylistSongFields.ADDED_BY to uid,
                        PlaylistSongFields.ADDED_AT to now
                    )
                )
            }
            batch.commit().await()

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
            val raw = firestore.collection(Collections.SONGS)
                .whereEqualTo(SongFields.MODERATION_STATUS, ModerationStatus.APPROVED)
                .limit(AUTOPLAY_CANDIDATE_POOL_LIMIT)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
            catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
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
        private const val AUTOPLAY_CANDIDATE_POOL_LIMIT = 80L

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
         * Xếp hạng bài hát tương tự phục vụ Autoplay (ưu tiên cùng thể loại `genre_id`, nghệ sĩ `song_artists`,
         * cùng album và lượt nghe cao — bỏ phụ thuộc vào trường `mood` đã cắt bỏ).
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
            val seedAlbum = seedSong.albumId.trim()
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
                    if (seedAlbum.isNotBlank() && candidate.albumId.trim() == seedAlbum) {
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

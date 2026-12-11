package ntu.ntth.grandsoniq.feature.library.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import javax.inject.Inject
import javax.inject.Singleton

data class LibraryOverviewData(
    val user: User,
    val playlists: List<Playlist>,
    val favoriteSongs: List<Song>,
    val recentSongs: List<Song>,
    val savedAlbums: List<Album>,
    val followingArtists: List<Artist>,
    val savedPlaylistIds: Set<String>
)

data class AlbumDetailData(
    val album: Album,
    val artist: Artist?,
    val songs: List<Song>,
    val isSaved: Boolean,
    val favoriteSongIds: Set<String>
)

data class ArtistProfileData(
    val artist: Artist,
    val topSongs: List<Song>,
    val albums: List<Album>,
    val relatedPlaylists: List<Playlist>,
    val isFollowing: Boolean,
    val favoriteSongIds: Set<String>
)

data class ProfileOverviewData(
    val user: User,
    val myPlaylists: List<Playlist>,
    val recentSongs: List<Song>,
    val recentArtists: List<Artist>
)

@Singleton
class LibraryRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val accessControlManager: AccessControlManager,
    private val catalogHydrator: CatalogHydrator,
    private val playlistRepository: PlaylistRepository
) {
    fun currentUid(): String = auth.currentUser?.uid.orEmpty()

    suspend fun loadSongsByIds(ids: List<String>): List<Song> =
        catalogHydrator.fetchApprovedSongsByIds(ids)

    private fun guestUserFallback(): User = User(
        uid = "",
        displayName = "Khách",
        listeningTier = "guest"
    )

    suspend fun loadLibraryOverview(): LibraryOverviewData = coroutineScope {
        val uid = currentUid()
        val userDocDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(Collections.USERS).document(uid).get().await() }
        } else {
            null
        }
        val allPlaylistsDeferred = async {
            firestore.collection(Collections.PLAYLISTS).limit(50).get().await()
        }

        val userDoc = userDocDeferred?.await()
        val parsedUser = userDoc?.toUserSafe() ?: if (uid.isBlank()) guestUserFallback() else User(uid = uid, displayName = "Người dùng")
        val firebaseUser = auth.currentUser
        val user = if (firebaseUser != null && firebaseUser.uid == uid) {
            val firestoreAvatar = parsedUser.avatarUrl.trim()
            val firebasePhoto = firebaseUser.photoUrl?.toString()?.trim().orEmpty()
            val usableFirestoreAvatar = firestoreAvatar.takeUnless {
                it.contains("graph.facebook.com", ignoreCase = true) &&
                    !it.contains("access_token=", ignoreCase = true)
            }.orEmpty()
            parsedUser.copy(
                displayName = parsedUser.displayName.ifBlank { firebaseUser.displayName.orEmpty() },
                email = parsedUser.email.ifBlank { firebaseUser.email.orEmpty() },
                avatarUrl = usableFirestoreAvatar.ifBlank { firebasePhoto }.ifBlank { firestoreAvatar }
            )
        } else {
            parsedUser
        }
        @Suppress("UNCHECKED_CAST")
        val savedPlaylistIds = ((userDoc?.get("savedPlaylistIds") as? List<*>)
            ?.mapNotNull { it as? String } ?: emptyList()).toSet()

        val allPlaylists = catalogHydrator.hydratePlaylistsWithSongIds(
            allPlaylistsDeferred.await().documents.mapNotNull { it.toPlaylistSafe() }
        )
        val userPlaylists = if (uid.isBlank()) {
            emptyList()
        } else {
            allPlaylists.filter { playlist ->
                playlist.ownerId == uid ||
                    playlist.collaboratorIds.contains(uid) ||
                    playlist.memberRoles.containsKey(uid) ||
                    savedPlaylistIds.contains(playlist.id)
            }.sortedWith(
                compareByDescending<Playlist> { it.ownerId == uid || it.collaboratorIds.contains(uid) }
                    .thenByDescending { it.createdAt }
            )
        }

        val favDeferred = async { catalogHydrator.fetchApprovedSongsByIds(user.favoriteSongIds) }
        val recentDeferred = async { catalogHydrator.fetchApprovedSongsByIds(user.recentSongIds) }
        val albumsDeferred = async { fetchAlbumsByIds(user.savedAlbumIds) }
        val artistsDeferred = async { fetchArtistsByIds(user.followingArtistIds) }

        LibraryOverviewData(
            user = user,
            playlists = userPlaylists,
            favoriteSongs = favDeferred.await(),
            recentSongs = recentDeferred.await(),
            savedAlbums = albumsDeferred.await(),
            followingArtists = artistsDeferred.await(),
            savedPlaylistIds = savedPlaylistIds
        )
    }

    suspend fun loadProfileOverview(): ProfileOverviewData = coroutineScope {
        val uid = currentUid()
        if (uid.isBlank()) {
            return@coroutineScope ProfileOverviewData(
                user = guestUserFallback(),
                myPlaylists = emptyList(),
                recentSongs = emptyList(),
                recentArtists = emptyList()
            )
        }
        val userDocDeferred = async {
            firestore.collection(Collections.USERS).document(uid).get().await()
        }
        val ownedPlaylistsDeferred = async {
            playlistRepository.loadOwnedPlaylists()
        }

        val parsedUser = userDocDeferred.await().toUserSafe() ?: User(uid = uid, displayName = "Người dùng")
        val firebaseUser = auth.currentUser
        val user = if (firebaseUser != null && firebaseUser.uid == uid) {
            val firestoreAvatar = parsedUser.avatarUrl.trim()
            val firebasePhoto = firebaseUser.photoUrl?.toString()?.trim().orEmpty()
            val usableFirestoreAvatar = firestoreAvatar.takeUnless {
                it.contains("graph.facebook.com", ignoreCase = true) &&
                    !it.contains("access_token=", ignoreCase = true)
            }.orEmpty()
            parsedUser.copy(
                displayName = parsedUser.displayName.ifBlank { firebaseUser.displayName.orEmpty() },
                email = parsedUser.email.ifBlank { firebaseUser.email.orEmpty() },
                avatarUrl = usableFirestoreAvatar.ifBlank { firebasePhoto }.ifBlank { firestoreAvatar }
            )
        } else {
            parsedUser
        }

        val recentSongs = catalogHydrator.fetchApprovedSongsByIds(user.recentSongIds)
        val recentArtistIds = recentSongs
            .flatMap { it.resolvedArtistIds() }
            .ifEmpty { user.followingArtistIds }
            .distinct()
        val recentArtists = fetchArtistsByIds(recentArtistIds)

        ProfileOverviewData(
            user = user,
            myPlaylists = ownedPlaylistsDeferred.await(),
            recentSongs = recentSongs,
            recentArtists = recentArtists
        )
    }

    suspend fun loadAlbumDetail(albumId: String): AlbumDetailData = coroutineScope {
        val uid = currentUid()
        val catalogDeferred = async { catalogHydrator.loadAlbumDetailCatalog(albumId) }
        val userStateDeferred = async { loadUserAlbumAndFavoriteState(uid, albumId) }

        val catalog = catalogDeferred.await()
        val (isSaved, favoriteSongIds) = userStateDeferred.await()

        AlbumDetailData(
            album = catalog.album,
            artist = catalog.artist,
            songs = catalog.songs,
            isSaved = isSaved,
            favoriteSongIds = favoriteSongIds
        )
    }

    suspend fun loadArtistProfile(artistId: String): ArtistProfileData = coroutineScope {
        val uid = currentUid()
        val catalogDeferred = async { catalogHydrator.loadArtistCatalog(artistId) }
        val userStateDeferred = async { loadUserArtistAndFavoriteState(uid, artistId) }

        val catalog = catalogDeferred.await()
        val (isFollowing, favoriteSongIds) = userStateDeferred.await()

        ArtistProfileData(
            artist = catalog.artist,
            topSongs = catalog.topSongs,
            albums = catalog.albums,
            relatedPlaylists = catalog.relatedPlaylists,
            isFollowing = isFollowing,
            favoriteSongIds = favoriteSongIds
        )
    }

    private suspend fun loadUserAlbumAndFavoriteState(
        uid: String,
        albumId: String
    ): Pair<Boolean, Set<String>> = coroutineScope {
        if (uid.isBlank()) return@coroutineScope false to emptySet()
        val legacyUserDeferred = async {
            runCatching {
                firestore.collection(Collections.USERS).document(uid).get().await().toUserSafe()
            }.getOrNull()
        }
        val savedAlbumDeferred = async {
            runCatching {
                firestore.collection(Collections.USER_SAVED_ALBUMS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                    .whereEqualTo(LibraryRelationFields.ALBUM_ID, albumId)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .isNotEmpty()
            }.getOrDefault(false)
        }
        val favIdsDeferred = async { fetchUserFavoriteSongIds(uid) }

        val legacyUser = legacyUserDeferred.await()
        val isSaved = savedAlbumDeferred.await() ||
            (legacyUser?.savedAlbumIds?.contains(albumId) == true)
        val favIds = favIdsDeferred.await() + legacyUser?.favoriteSongIds.orEmpty()
        isSaved to favIds
    }

    private suspend fun loadUserArtistAndFavoriteState(
        uid: String,
        artistId: String
    ): Pair<Boolean, Set<String>> = coroutineScope {
        if (uid.isBlank()) return@coroutineScope false to emptySet()
        val legacyUserDeferred = async {
            runCatching {
                firestore.collection(Collections.USERS).document(uid).get().await().toUserSafe()
            }.getOrNull()
        }
        val followingDeferred = async {
            runCatching {
                firestore.collection(Collections.USER_FOLLOWING_ARTISTS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                    .whereEqualTo(LibraryRelationFields.ARTIST_ID, artistId)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .isNotEmpty()
            }.getOrDefault(false)
        }
        val favIdsDeferred = async { fetchUserFavoriteSongIds(uid) }

        val legacyUser = legacyUserDeferred.await()
        val isFollowing = followingDeferred.await() ||
            (legacyUser?.followingArtistIds?.contains(artistId) == true)
        val favIds = favIdsDeferred.await() + legacyUser?.favoriteSongIds.orEmpty()
        isFollowing to favIds
    }

    private suspend fun fetchUserFavoriteSongIds(uid: String): Set<String> = runCatching {
        firestore.collection(Collections.USER_FAVORITE_SONGS)
            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
            .get()
            .await()
            .documents
            .mapNotNull { it.data?.get(LibraryRelationFields.SONG_ID) as? String }
            .toSet()
    }.getOrDefault(emptySet())

    // --- Các hàm Playlist ủy quyền tạm thời sang PlaylistRepository trong Giai đoạn 0 ---

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun loadPlaylistDetail(playlistId: String): PlaylistDetailData =
        playlistRepository.loadPlaylistDetail(playlistId)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    fun observePlaylistDetail(playlistId: String): Flow<PlaylistDetailData> =
        playlistRepository.observePlaylistDetail(playlistId)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun loadOwnedPlaylists(): List<Playlist> =
        playlistRepository.loadOwnedPlaylists()

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun createPlaylist(
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean
    ): Playlist = playlistRepository.createPlaylist(name, description, isPublic, isCollaborative)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun updatePlaylist(
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean,
        coverUrl: String? = null
    ) = playlistRepository.updatePlaylist(playlistId, name, description, isPublic, isCollaborative, coverUrl)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun deletePlaylist(playlistId: String) =
        playlistRepository.deletePlaylist(playlistId)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun addSongToPlaylist(playlistId: String, song: Song) =
        playlistRepository.addSongToPlaylist(playlistId, song)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun removeSongFromPlaylist(playlistId: String, songId: String) =
        playlistRepository.removeSongFromPlaylist(playlistId, songId)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun reorderSongsInPlaylist(
        playlistId: String,
        reorderedSongIds: List<String>,
        expectedVersion: Long
    ) = playlistRepository.reorderSongsInPlaylist(playlistId, reorderedSongIds, expectedVersion)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun joinCollaborativePlaylistIfEligible(playlistId: String): Boolean =
        playlistRepository.joinCollaborativePlaylistIfEligible(playlistId)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun updateMemberRole(playlistId: String, memberUid: String, newRole: PlaylistRole) =
        playlistRepository.updateMemberRole(playlistId, memberUid, newRole)

    @Deprecated("Sử dụng PlaylistRepository trực tiếp")
    suspend fun removeMember(playlistId: String, memberUid: String) =
        playlistRepository.removeMember(playlistId, memberUid)

    // --- 5 bảng tương tác thư viện cá nhân (Thanh Nguyên nâng cấp hoàn chỉnh ở Giai đoạn 1) ---

    suspend fun toggleSavePlaylist(playlistId: String, currentlySaved: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val userRef = firestore.collection(Collections.USERS).document(uid)
        val op = if (currentlySaved) {
            FieldValue.arrayRemove(playlistId)
        } else {
            FieldValue.arrayUnion(playlistId)
        }
        userRef.set(mapOf("savedPlaylistIds" to op), SetOptions.merge()).await()
        return !currentlySaved
    }

    suspend fun toggleSaveAlbum(albumId: String, currentlySaved: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val userRef = firestore.collection(Collections.USERS).document(uid)
        val op = if (currentlySaved) {
            FieldValue.arrayRemove(albumId)
        } else {
            FieldValue.arrayUnion(albumId)
        }
        userRef.set(mapOf("savedAlbumIds" to op), SetOptions.merge()).await()
        return !currentlySaved
    }

    suspend fun toggleFavoriteSong(songId: String, currentlyFavorite: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val userRef = firestore.collection(Collections.USERS).document(uid)
        val op = if (currentlyFavorite) {
            FieldValue.arrayRemove(songId)
        } else {
            FieldValue.arrayUnion(songId)
        }
        userRef.set(mapOf("favoriteSongIds" to op), SetOptions.merge()).await()
        return !currentlyFavorite
    }

    suspend fun toggleFollowArtist(artistId: String, currentlyFollowing: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.SOCIAL_INTERACT)
        val uid = currentUid()
        val userRef = firestore.collection(Collections.USERS).document(uid)
        val artistRef = firestore.collection(Collections.ARTISTS).document(artistId)
        val batch = firestore.batch()
        if (currentlyFollowing) {
            batch.set(userRef, mapOf("followingArtistIds" to FieldValue.arrayRemove(artistId)), SetOptions.merge())
            batch.update(artistRef, "followerCount", FieldValue.increment(-1L))
        } else {
            batch.set(userRef, mapOf("followingArtistIds" to FieldValue.arrayUnion(artistId)), SetOptions.merge())
            batch.update(artistRef, "followerCount", FieldValue.increment(1L))
        }
        batch.commit().await()
        return !currentlyFollowing
    }

    suspend fun recordSongPlayed(songId: String) {
        if (songId.isBlank() || songId.startsWith("local_")) return
        val uid = currentUid()
        if (uid.isBlank() || accessControlManager.currentAccessSummary().accountStatus == AccountStatus.LOCKED) return
        runCatching {
            firestore.collection(Collections.SONGS).document(songId)
                .update("playCount", FieldValue.increment(1L))
                .await()
        }
        runCatching {
            val userRef = firestore.collection(Collections.USERS).document(uid)
            val currentRecent = userRef.get().await().toUserSafe()?.recentSongIds ?: emptyList()
            val updated = (listOf(songId) + currentRecent.filterNot { it == songId }).take(25)
            userRef.set(mapOf("recentSongIds" to updated), SetOptions.merge()).await()
        }
    }

    private suspend fun fetchAlbumsByIds(ids: List<String>): List<Album> {
        if (ids.isEmpty()) return emptyList()
        val map = fetchByDocumentIds(Collections.ALBUMS, ids) { it.toAlbumSafe() }
        val hydrated = catalogHydrator.hydrateAlbums(ids.mapNotNull { map[it] }, includeUnapproved = true)
            .associateBy { it.id }
        return ids.mapNotNull { hydrated[it] }
    }

    private suspend fun fetchArtistsByIds(ids: List<String>): List<Artist> {
        if (ids.isEmpty()) return emptyList()
        val map = catalogHydrator.fetchArtistsByIds(ids)
        return ids.mapNotNull { map[it] }
    }

    private suspend fun <T> fetchByDocumentIds(
        collection: String,
        ids: List<String>,
        mapper: (DocumentSnapshot) -> T?
    ): Map<String, T> = coroutineScope {
        val distinct = ids.distinct()
        val chunks = distinct.chunked(10)
        val docs = chunks.map { chunk ->
            async {
                firestore.collection(collection)
                    .whereIn(FieldPath.documentId(), chunk)
                    .get()
                    .await()
                    .documents
            }
        }.awaitAll().flatten()

        buildMap {
            for (doc in docs) {
                mapper(doc)?.let { put(doc.id, it) }
            }
        }
    }
}

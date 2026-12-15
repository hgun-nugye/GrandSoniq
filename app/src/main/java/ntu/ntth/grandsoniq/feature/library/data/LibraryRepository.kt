package ntu.ntth.grandsoniq.feature.library.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.common.PlaylistSyncCoordinator
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistConcurrentModificationException
import ntu.ntth.grandsoniq.core.model.PlaylistMember
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.hydrateSongArtists
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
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
    val savedPlaylistIds: Set<String>,
    val pinnedPlaylistIds: Set<String> = emptySet()
)

data class PlaylistDetailData(
    val playlist: Playlist,
    val ownerAvatarUrl: String,
    val songs: List<Song>,
    val isSaved: Boolean,
    val favoriteSongIds: Set<String>,
    val availableSongs: List<Song>,
    val members: List<PlaylistMember> = emptyList()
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
    private val catalogCacheStore: CatalogCacheStore,
    private val playlistSyncCoordinator: PlaylistSyncCoordinator,
    private val appLocaleManager: AppLocaleManager
) {
    fun currentUid(): String = auth.currentUser?.uid.orEmpty()

    suspend fun loadSongsByIds(ids: List<String>): List<Song> = fetchSongsByIds(ids)

    private fun guestUserFallback(): User = User(
        uid = "",
        displayName = appLocaleManager.getString(R.string.library_guest_name),
        listeningTier = "guest"
    )

    private fun resolveUserWithAuth(parsedUser: User, uid: String): User {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null || firebaseUser.uid != uid) return parsedUser
        val firestoreAvatar = parsedUser.avatarUrl.trim()
        val firebasePhoto = firebaseUser.photoUrl?.toString()?.trim().orEmpty()
        val usableFirestoreAvatar = firestoreAvatar.takeUnless {
            it.contains("graph.facebook.com", ignoreCase = true) &&
                !it.contains("access_token=", ignoreCase = true)
        }.orEmpty()
        return parsedUser.copy(
            displayName = parsedUser.displayName.ifBlank { firebaseUser.displayName.orEmpty() },
            email = parsedUser.email.ifBlank { firebaseUser.email.orEmpty() },
            avatarUrl = usableFirestoreAvatar.ifBlank { firebasePhoto }.ifBlank { firestoreAvatar }
        )
    }

    suspend fun loadLibraryOverview(): LibraryOverviewData = coroutineScope {
        val uid = currentUid()
        if (uid.isBlank()) {
            return@coroutineScope LibraryOverviewData(
                user = guestUserFallback(),
                playlists = emptyList(),
                favoriteSongs = emptyList(),
                recentSongs = emptyList(),
                savedAlbums = emptyList(),
                followingArtists = emptyList(),
                savedPlaylistIds = emptySet()
            )
        }

        val userDocDeferred = async { firestore.collection(COL_USERS).document(uid).get().await() }
        val favIdsDeferred = async { queryUserRelationIds(COL_USER_FAVORITE_SONGS, FIELD_SONG_ID, uid, FIELD_CREATED_AT) }
        val recentIdsDeferred = async {
            queryUserRelationIds(COL_USER_RECENT_PLAYS, FIELD_SONG_ID, uid, FIELD_PLAYED_AT)
                .filterNot { it.startsWith("local_") }
        }
        val savedAlbumIdsDeferred = async { queryUserRelationIds(COL_USER_SAVED_ALBUMS, FIELD_ALBUM_ID, uid, FIELD_CREATED_AT) }
        val savedPlaylistMetaDeferred = async {
            runCatching {
                firestore.collection(COL_USER_SAVED_PLAYLISTS)
                    .whereEqualTo(FIELD_USER_ID, uid)
                    .get()
                    .await()
                    .documents
                    .sortedByDescending { it.get(FIELD_CREATED_AT).toEpochMillis() }
                    .mapNotNull { doc ->
                        val pid = doc.getString(FIELD_PLAYLIST_ID)?.trim()?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        val pinned = doc.getBoolean("is_pinned") == true
                        pid to pinned
                    }
            }.getOrDefault(emptyList())
        }
        val followingArtistIdsDeferred = async { queryUserRelationIds(COL_USER_FOLLOWING_ARTISTS, FIELD_ARTIST_ID, uid, FIELD_CREATED_AT) }
        val ownedSnakeDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS).whereEqualTo(FIELD_OWNER_ID, uid).get().await()
                    .documents.mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val ownedLegacyDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS).whereEqualTo("ownerId", uid).get().await()
                    .documents.mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val memberPlaylistIdsDeferred = async { queryUserRelationIds(COL_PLAYLIST_MEMBERS, FIELD_PLAYLIST_ID, uid, "joined_at") }
        val legacyCollabDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS).whereArrayContains("collaboratorIds", uid).get().await()
                    .documents.mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }

        val userDoc = userDocDeferred.await()
        val parsedUser = userDoc.toUserSafe()
            ?: User(uid = uid, displayName = appLocaleManager.getString(R.string.library_default_user))
        val user = resolveUserWithAuth(parsedUser, uid)

        val savedPlaylistMeta = savedPlaylistMetaDeferred.await()
        val pinnedPlaylistIds = savedPlaylistMeta
            .filter { it.second }
            .map { it.first }
            .toSet()

        @Suppress("UNCHECKED_CAST")
        val legacySavedPlaylistIds = ((userDoc.get("savedPlaylistIds") as? List<*>)
            ?.mapNotNull { it as? String } ?: emptyList())
        val savedPlaylistIds = (savedPlaylistMeta.map { it.first } + legacySavedPlaylistIds)
            .filter { it.isNotBlank() }
            .toSet()

        val directPlaylists = (ownedSnakeDeferred.await() + ownedLegacyDeferred.await() + legacyCollabDeferred.await())
            .associateBy { it.id }
        val missingPlaylistIds = (memberPlaylistIdsDeferred.await() + savedPlaylistIds)
            .filter { it.isNotBlank() && it !in directPlaylists }
            .distinct()
        val extraPlaylists = if (missingPlaylistIds.isNotEmpty()) {
            fetchByDocumentIds(COL_PLAYLISTS, missingPlaylistIds) { it.toPlaylistSafe() }.values
        } else {
            emptyList()
        }

        val hydratedPlaylists = hydratePlaylists(
            (directPlaylists.values + extraPlaylists).distinctBy { it.id }
        ).filter { playlist ->
            !playlistSyncCoordinator.isDeleted(playlist.id) && (
                playlist.ownerId == uid ||
                    playlist.collaboratorIds.contains(uid) ||
                    playlist.memberRoles.containsKey(uid) ||
                    savedPlaylistIds.contains(playlist.id)
                )
        }.sortedWith(
            compareByDescending<Playlist> { it.ownerId == uid || it.collaboratorIds.contains(uid) || it.memberRoles.containsKey(uid) }
                .thenByDescending { it.createdAt }
        )

        val favSongIds = (favIdsDeferred.await() + user.favoriteSongIds).filter { it.isNotBlank() }.distinct()
        val recentSongIds = (recentIdsDeferred.await() + user.recentSongIds)
            .filter { it.isNotBlank() && !it.startsWith("local_") }
            .distinct()
        val savedAlbumIds = (savedAlbumIdsDeferred.await() + user.savedAlbumIds).filter { it.isNotBlank() }.distinct()
        val followingArtistIds = (followingArtistIdsDeferred.await() + user.preferredArtistIds).filter { it.isNotBlank() }.distinct()

        val favDeferred = async { fetchSongsByIds(favSongIds) }
        val recentDeferred = async { fetchSongsByIds(recentSongIds) }
        val albumsDeferred = async { fetchAlbumsByIds(savedAlbumIds) }
        val artistsDeferred = async { fetchArtistsByIds(followingArtistIds) }

        LibraryOverviewData(
            user = user,
            playlists = hydratedPlaylists,
            favoriteSongs = favDeferred.await(),
            recentSongs = recentDeferred.await(),
            savedAlbums = albumsDeferred.await(),
            followingArtists = artistsDeferred.await(),
            savedPlaylistIds = savedPlaylistIds,
            pinnedPlaylistIds = pinnedPlaylistIds
        )
    }

    suspend fun loadPlaylistDetail(playlistId: String): PlaylistDetailData = coroutineScope {
        if (playlistSyncCoordinator.isDeleted(playlistId)) {
            throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_deleted))
        }
        val uid = currentUid()
        val rawPlaylistDeferred = async {
            firestore.collection(COL_PLAYLISTS).document(playlistId).get().await().toPlaylistSafe()
        }
        val userDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(COL_USERS).document(uid).get().await() }
        } else {
            null
        }
        val catalogDeferred = async { fetchApprovedCatalogSongs() }

        val rawPlaylist = rawPlaylistDeferred.await()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val hydratedPlaylist = hydratePlaylists(listOf(rawPlaylist)).firstOrNull() ?: rawPlaylist

        return@coroutineScope hydratePlaylistDetail(
            playlist = hydratedPlaylist,
            uid = uid,
            userDoc = userDeferred?.await(),
            catalogSongs = catalogDeferred.await()
        )
    }

    /**
     * Đồng bộ chi tiết playlist cộng tác theo thời gian thực qua `playlists`, `playlist_songs` và `playlist_members`.
     */
    fun observePlaylistDetail(playlistId: String): Flow<PlaylistDetailData> = callbackFlow {
        val docRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val songsQuery = firestore.collection(COL_PLAYLIST_SONGS).whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
        val membersQuery = firestore.collection(COL_PLAYLIST_MEMBERS).whereEqualTo(FIELD_PLAYLIST_ID, playlistId)

        var latestRawPlaylist: Playlist? = null
        var refreshJob: Job? = null
        var cachedCatalog: List<Song>? = null

        fun scheduleHydration() {
            val rawPlaylist = latestRawPlaylist ?: return
            refreshJob = launchLatestRefresh(refreshJob) {
                val uid = currentUid()
                val hydratedPlaylist = hydratePlaylists(listOf(rawPlaylist)).firstOrNull() ?: rawPlaylist
                val userDoc = if (uid.isNotBlank()) {
                    firestore.collection(COL_USERS).document(uid).get().await()
                } else {
                    null
                }
                val catalog = cachedCatalog ?: fetchApprovedCatalogSongs().also { hydrated ->
                    ensureActive()
                    cachedCatalog = hydrated
                }

                hydratePlaylistDetail(
                    playlist = hydratedPlaylist,
                    uid = uid,
                    userDoc = userDoc,
                    catalogSongs = catalog
                )
            }
        }

        val playlistReg: ListenerRegistration = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists()) {
                close(IllegalStateException(appLocaleManager.getString(R.string.playlist_err_no_longer_exists)))
                return@addSnapshotListener
            }
            latestRawPlaylist = snapshot.toPlaylistSafe() ?: return@addSnapshotListener
            scheduleHydration()
        }

        val songsReg: ListenerRegistration = songsQuery.addSnapshotListener { snapshot, _ ->
            if (snapshot != null && latestRawPlaylist != null) {
                scheduleHydration()
            }
        }

        val membersReg: ListenerRegistration = membersQuery.addSnapshotListener { snapshot, _ ->
            if (snapshot != null && latestRawPlaylist != null) {
                scheduleHydration()
            }
        }

        awaitClose {
            refreshJob?.cancel()
            playlistReg.remove()
            songsReg.remove()
            membersReg.remove()
        }
    }

    private suspend fun hydratePlaylistDetail(
        playlist: Playlist,
        uid: String,
        userDoc: DocumentSnapshot?,
        catalogSongs: List<Song>
    ): PlaylistDetailData = coroutineScope {
        val platformUser = accessControlManager.currentUser.value
        val canPlatformModerate = PermissionChecker.check(platformUser, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(playlist, uid, PlaylistAction.VIEW_AND_LISTEN)
        }

        val user = userDoc?.toUserSafe() ?: if (uid.isBlank()) guestUserFallback() else User(uid = uid)
        @Suppress("UNCHECKED_CAST")
        val legacySavedPlaylistIds = ((userDoc?.get("savedPlaylistIds") as? List<*>)
            ?.mapNotNull { it as? String } ?: emptyList())
        val savedPlaylistDeferred = async {
            if (uid.isBlank()) {
                false
            } else {
                isUserRelationPresent(COL_USER_SAVED_PLAYLISTS, uid, FIELD_PLAYLIST_ID, playlist.id) ||
                    legacySavedPlaylistIds.contains(playlist.id)
            }
        }
        val favSongIdsDeferred = async {
            if (uid.isBlank()) {
                emptySet()
            } else {
                (queryUserRelationIds(COL_USER_FAVORITE_SONGS, FIELD_SONG_ID, uid, FIELD_CREATED_AT) +
                    user.favoriteSongIds).toSet()
            }
        }
        val songsDeferred = async {
            if (playlist.songIds.isNotEmpty()) {
                fetchSongsByIds(playlist.songIds)
            } else {
                emptyList()
            }
        }
        val membersDeferred = async { loadPlaylistMembers(playlist, uid, user) }

        val songs = songsDeferred.await().distinctBy { it.id }
        val isMember = PlaylistPermissionChecker.resolveRole(playlist, uid) != PlaylistRole.NONE
        val isSaved = isMember || savedPlaylistDeferred.await()
        val members = membersDeferred.await()
        val ownerAvatarUrl = members.firstOrNull { it.uid == playlist.ownerId }?.avatarUrl
            ?: if (playlist.ownerId == uid) {
                user.avatarUrl.ifBlank { auth.currentUser?.photoUrl?.toString().orEmpty() }
            } else {
                ""
            }

        PlaylistDetailData(
            playlist = playlist,
            ownerAvatarUrl = ownerAvatarUrl,
            songs = songs,
            isSaved = isSaved,
            favoriteSongIds = favSongIdsDeferred.await(),
            availableSongs = catalogSongs,
            members = members
        )
    }

    private suspend fun loadPlaylistMembers(
        playlist: Playlist,
        currentUid: String,
        currentUser: User
    ): List<PlaylistMember> {
        val memberUids = buildList {
            if (playlist.ownerId.isNotBlank()) add(playlist.ownerId)
            addAll(playlist.memberRoles.keys)
            addAll(playlist.collaboratorIds)
        }.filter { it.isNotBlank() }.distinct()

        if (memberUids.isEmpty()) return emptyList()

        val userMap = runCatching {
            fetchByDocumentIds(COL_USERS, memberUids) { it.toUserSafe() }
        }.getOrDefault(emptyMap())

        return memberUids.map { memberUid ->
            val fetched = userMap[memberUid] ?: if (memberUid == currentUid) currentUser else null
            val role = PlaylistPermissionChecker.resolveRole(playlist, memberUid)
            val fallbackName = when (role) {
                PlaylistRole.OWNER -> playlist.ownerName.ifBlank {
                    appLocaleManager.getString(R.string.playlist_role_owner)
                }
                else -> appLocaleManager.getString(R.string.playlist_member_fallback, memberUid.take(6))
            }
            val avatarUrl = fetched?.avatarUrl.orEmpty()
                .ifBlank {
                    if (memberUid == currentUid) auth.currentUser?.photoUrl?.toString().orEmpty() else ""
                }
            PlaylistMember(
                uid = memberUid,
                displayName = fetched?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName,
                email = fetched?.email.orEmpty(),
                avatarUrl = avatarUrl,
                role = role
            )
        }.sortedWith(
            compareBy<PlaylistMember>(
                {
                    when (it.role) {
                        PlaylistRole.OWNER -> 0
                        PlaylistRole.EDITOR -> 1
                        PlaylistRole.NONE -> 2
                    }
                },
                { it.displayName.lowercase() }
            )
        )
    }

    suspend fun loadOwnedPlaylists(): List<Playlist> = coroutineScope {
        val uid = currentUid()
        if (uid.isBlank()) return@coroutineScope emptyList()
        val snakeDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS).whereEqualTo(FIELD_OWNER_ID, uid).get().await()
                    .documents.mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val legacyDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS).whereEqualTo("ownerId", uid).get().await()
                    .documents.mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val combined = (snakeDeferred.await() + legacyDeferred.await()).distinctBy { it.id }
        hydratePlaylists(combined).sortedByDescending { it.createdAt }
    }

    suspend fun loadProfileOverview(
        visibility: ProfileVisibility,
        ownerUid: String? = null
    ): ProfileOverviewData = coroutineScope {
        val uid = ownerUid ?: currentUid()
        if (uid.isBlank()) {
            return@coroutineScope ProfileOverviewData(
                user = guestUserFallback(),
                myPlaylists = emptyList(),
                recentSongs = emptyList(),
                recentArtists = emptyList()
            )
        }

        val userDoc = async { firestore.collection(COL_USERS).document(uid).get().await() }
        val playlists = if (visibility.playlists) async {
            val documents = firestore.collection(COL_PLAYLISTS)
                .whereEqualTo(FIELD_OWNER_ID, uid)
                .whereEqualTo(FIELD_IS_PUBLIC, true)
                .get().await().documents
            hydratePlaylists(documents.mapNotNull { it.toPlaylistSafe() }).sortedByDescending { it.createdAt }
        } else null
        val recentIds = if (visibility.recent) async {
            queryUserRelationIds(COL_USER_RECENT_PLAYS, FIELD_SONG_ID, uid, FIELD_PLAYED_AT)
        } else null
        val parsedUser = userDoc.await().toUserSafe()
            ?: User(uid = uid, displayName = appLocaleManager.getString(R.string.library_default_user))
        val user = if (ownerUid == null) resolveUserWithAuth(parsedUser, uid) else parsedUser

        val recentSongs = if (recentIds != null) {
            val ids = (recentIds.await() + user.recentSongIds)
                .filter { it.isNotBlank() && !it.startsWith("local_") }
                .distinct()
            fetchSongsByIds(ids)
        } else emptyList()
        val recentArtists = if (visibility.recentArtists) {
            fetchArtistsByIds(recentSongs.flatMap { it.resolvedArtistIds() }.distinct())
        } else emptyList()

        ProfileOverviewData(
            user = user,
            myPlaylists = playlists?.await().orEmpty(),
            recentSongs = recentSongs.takeIf { visibility.recentSongs }.orEmpty(),
            recentArtists = recentArtists
        )
    }
    suspend fun loadProfileFollowIds(uid: String, followers: Boolean): List<String> {
        val relation = if (followers) "followers" else "following"
        return firestore.collection(COL_USERS).document(uid).collection(relation)
            .get(Source.SERVER).await().documents.map { it.id }
    }

    suspend fun loadProfileFollowUsers(uid: String, followers: Boolean): List<User> = coroutineScope {
        loadProfileFollowIds(uid, followers).map { memberUid ->
            async {
                firestore.collection(COL_USERS).document(memberUid).get().await()
                    .toUserSafe()?.copy(uid = memberUid)
            }
        }.mapNotNull { it.await() }.sortedBy { it.displayName }
    }

    suspend fun loadAlbumDetail(albumId: String): AlbumDetailData = coroutineScope {
        val uid = currentUid()
        val albumDeferred = async {
            firestore.collection(COL_ALBUMS).document(albumId).get().await().toAlbumSafe()
        }
        val userDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(COL_USERS).document(uid).get().await().toUserSafe() ?: User(uid = uid) }
        } else {
            null
        }
        val favIdsDeferred = if (uid.isNotBlank()) {
            async { queryUserRelationIds(COL_USER_FAVORITE_SONGS, FIELD_SONG_ID, uid, FIELD_CREATED_AT).toSet() }
        } else {
            null
        }
        val savedAlbumDeferred = if (uid.isNotBlank()) {
            async { isUserRelationPresent(COL_USER_SAVED_ALBUMS, uid, FIELD_ALBUM_ID, albumId) }
        } else {
            null
        }

        val rawAlbum = albumDeferred.await()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_album_not_found))
        val hydratedAlbum = hydrateAlbums(listOf(rawAlbum)).firstOrNull() ?: rawAlbum
        val user = userDeferred?.await() ?: guestUserFallback()

        val artistDeferred = async {
            if (hydratedAlbum.artistId.isNotBlank()) {
                fetchArtistsByIds(listOf(hydratedAlbum.artistId)).firstOrNull()
            } else {
                null
            }
        }
        val songsDeferred = async {
            val snakeDocs = runCatching {
                firestore.collection(COL_SONGS).whereEqualTo("album_id", albumId).get().await().documents
            }.getOrDefault(emptyList())
            val legacyDocs = runCatching {
                firestore.collection(COL_SONGS).whereEqualTo("albumId", albumId).get().await().documents
            }.getOrDefault(emptyList())

            val rawByQuery = (snakeDocs + legacyDocs)
                .distinctBy { it.id }
                .sortedBy { (it.get("track_number") as? Number)?.toInt() ?: Int.MAX_VALUE }
                .mapNotNull { it.toSongSafe() }

            if (rawByQuery.isNotEmpty()) {
                hydrateSongs(rawByQuery)
            } else if (hydratedAlbum.songIds.isNotEmpty()) {
                fetchSongsByIds(hydratedAlbum.songIds)
            } else {
                emptyList()
            }
        }

        val favIds = (favIdsDeferred?.await().orEmpty() + user.favoriteSongIds).toSet()
        val isSaved = (savedAlbumDeferred?.await() == true) || user.savedAlbumIds.contains(albumId)

        AlbumDetailData(
            album = hydratedAlbum,
            artist = artistDeferred.await(),
            songs = songsDeferred.await(),
            isSaved = isSaved,
            favoriteSongIds = favIds
        )
    }

    suspend fun loadArtistProfile(artistId: String): ArtistProfileData = coroutineScope {
        val uid = currentUid()
        val artistDeferred = async {
            fetchArtistsByIds(listOf(artistId)).firstOrNull()
        }
        val userDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(COL_USERS).document(uid).get().await().toUserSafe() ?: User(uid = uid) }
        } else {
            null
        }
        val followingDeferred = if (uid.isNotBlank()) {
            async { isUserRelationPresent(COL_USER_FOLLOWING_ARTISTS, uid, FIELD_ARTIST_ID, artistId) }
        } else {
            null
        }
        val favIdsDeferred = if (uid.isNotBlank()) {
            async { queryUserRelationIds(COL_USER_FAVORITE_SONGS, FIELD_SONG_ID, uid, FIELD_CREATED_AT).toSet() }
        } else {
            null
        }
        val songIdsFromJunctionDeferred = async {
            runCatching {
                firestore.collection(COL_SONG_ARTISTS)
                    .whereEqualTo(FIELD_ARTIST_ID, artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.getString(FIELD_SONG_ID) }
                    .distinct()
            }.getOrDefault(emptyList())
        }
        val songsByLegacyArrayDeferred = async {
            runCatching {
                firestore.collection(COL_SONGS)
                    .whereArrayContains("artistIds", artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
            }.getOrDefault(emptyList())
        }
        val albumsSnakeDeferred = async {
            runCatching {
                firestore.collection(COL_ALBUMS)
                    .whereEqualTo(FIELD_ARTIST_ID, artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }
            }.getOrDefault(emptyList())
        }
        val albumsLegacyDeferred = async {
            runCatching {
                firestore.collection(COL_ALBUMS)
                    .whereEqualTo("artistId", artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }
            }.getOrDefault(emptyList())
        }
        val playlistsSnakeDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS)
                    .whereEqualTo(FIELD_IS_PUBLIC, true)
                    .limit(30)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val playlistsLegacyDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS)
                    .whereEqualTo("isPublic", true)
                    .limit(30)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }

        val artist = artistDeferred.await()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_artist_not_found))
        val user = userDeferred?.await() ?: guestUserFallback()

        val junctionSongs = fetchSongsByIds(songIdsFromJunctionDeferred.await())
        val legacySongs = hydrateSongs(songsByLegacyArrayDeferred.await())
        val songs = (junctionSongs + legacySongs)
            .distinctBy { it.id }
            .sortedByDescending { it.playCount }

        val albums = hydrateAlbums(
            (albumsSnakeDeferred.await() + albumsLegacyDeferred.await()).distinctBy { it.id }
        ).sortedByDescending { it.releaseDate }

        val artistSongIds = songs.map { it.id }.toSet()
        val hydratedPlaylists = hydratePlaylists(
            (playlistsSnakeDeferred.await() + playlistsLegacyDeferred.await()).distinctBy { it.id }
        )
        val relatedPlaylists = hydratedPlaylists.filter { pl ->
            !playlistSyncCoordinator.isDeleted(pl.id) &&
                (pl.ownerId == artistId || pl.songIds.any { it in artistSongIds })
        }

        val isFollowing = (followingDeferred?.await() == true) || user.preferredArtistIds.contains(artistId)
        val favIds = (favIdsDeferred?.await().orEmpty() + user.favoriteSongIds).toSet()

        ArtistProfileData(
            artist = artist,
            topSongs = songs,
            albums = albums,
            relatedPlaylists = relatedPlaylists,
            isFollowing = isFollowing,
            favoriteSongIds = favIds
        )
    }

    suspend fun createPlaylist(
        name: String,
        description: String = "",
        isPublic: Boolean = true,
        isCollaborative: Boolean = false
    ): Playlist {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid().takeIf { it.isNotBlank() }
            ?: error(appLocaleManager.getString(R.string.playlist_err_login_create))
        val ownerName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: appLocaleManager.getString(R.string.library_you_name)
        val docRef = firestore.collection(COL_PLAYLISTS).document()
        val now = Timestamp.now()
        val cleanName = name.trim()
        val cleanDescription = description.trim()

        val payload = hashMapOf<String, Any?>(
            "id" to docRef.id,
            "name" to cleanName,
            "description" to cleanDescription.ifBlank { null },
            FIELD_OWNER_ID to uid,
            "cover_url" to "",
            FIELD_IS_PUBLIC to isPublic,
            "is_collaborative" to isCollaborative,
            "last_edited_by" to uid,
            FIELD_CREATED_AT to now,
            FIELD_UPDATED_AT to now
        )
        docRef.set(payload).await()
        return Playlist(
            id = docRef.id,
            name = cleanName,
            description = cleanDescription,
            ownerId = uid,
            ownerName = ownerName,
            coverUrl = "",
            category = "user",
            songIds = emptyList(),
            isPublic = isPublic,
            isCollaborative = isCollaborative,
            collaboratorIds = emptyList(),
            memberRoles = emptyMap(),
            version = 1L,
            updatedAt = now.toDate().time,
            lastEditedBy = uid,
            createdAt = now.toDate().time
        )
    }

    /**
     * Lưu một playlist do AI / hệ thống tự phối thành bản sao playlist cá nhân thuộc sở hữu người dùng
     * (tách biệt hoàn toàn với thao tác bookmark `user_saved_playlists` và không chỉnh sửa playlist gốc).
     */
    suspend fun saveAiPlaylistAsPersonalCopy(
        sourcePlaylist: Playlist,
        songs: List<Song>,
        customName: String,
        description: String = sourcePlaylist.description,
        isPublic: Boolean = false
    ): Playlist {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid().takeIf { it.isNotBlank() }
            ?: error(appLocaleManager.getString(R.string.playlist_err_login_create))
        val cleanName = customName.trim()
        require(cleanName.isNotBlank()) { appLocaleManager.getString(R.string.player_err_empty_playlist_name) }

        val cleanDescription = description.trim()
        val remoteSongIds = (songs.map { it.id } + sourcePlaylist.songIds)
            .filter { it.isNotBlank() && !it.startsWith("local_") }
            .distinct()
        val coverUrl = sourcePlaylist.coverUrl.trim().ifBlank {
            songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl?.trim().orEmpty()
        }
        val ownerName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: appLocaleManager.getString(R.string.library_you_name)

        val docRef = firestore.collection(COL_PLAYLISTS).document()
        val now = Timestamp.now()
        val payload = hashMapOf<String, Any?>(
            "id" to docRef.id,
            "name" to cleanName,
            "description" to cleanDescription.ifBlank { null },
            FIELD_OWNER_ID to uid,
            "cover_url" to coverUrl,
            "category" to "user",
            FIELD_IS_PUBLIC to isPublic,
            "is_collaborative" to false,
            "last_edited_by" to uid,
            FIELD_CREATED_AT to now,
            FIELD_UPDATED_AT to now
        )

        val batch = firestore.batch()
        batch.set(docRef, payload)
        remoteSongIds.forEachIndexed { index, songId ->
            val psRef = firestore.collection(COL_PLAYLIST_SONGS)
                .document(compositeId(docRef.id, songId))
            batch.set(
                psRef,
                mapOf(
                    FIELD_PLAYLIST_ID to docRef.id,
                    FIELD_SONG_ID to songId,
                    "position" to (index + 1),
                    "added_by" to uid,
                    "added_at" to now
                )
            )
        }
        batch.set(
            firestore.collection(COL_PLAYLIST_MEMBERS)
                .document(compositeId(docRef.id, uid)),
            mapOf(
                FIELD_PLAYLIST_ID to docRef.id,
                FIELD_USER_ID to uid,
                "member_role" to "owner",
                "joined_at" to now
            )
        )
        batch.commit().await()

        return Playlist(
            id = docRef.id,
            name = cleanName,
            description = cleanDescription,
            ownerId = uid,
            ownerName = ownerName,
            coverUrl = coverUrl,
            category = "user",
            songIds = remoteSongIds,
            isPublic = isPublic,
            isCollaborative = false,
            collaboratorIds = emptyList(),
            memberRoles = mapOf(uid to "owner"),
            version = 1L,
            updatedAt = now.toDate().time,
            lastEditedBy = uid,
            createdAt = now.toDate().time
        )
    }

    suspend fun updatePlaylist(
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean,
        coverUrl: String? = null
    ) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val docRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        val memberRolesMap = loadMemberRolesMap(playlistId)
        firestore.runTransaction { tx ->
            val rawExisting = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
            val existing = rawExisting.withMergedMemberRoles(memberRolesMap)
            if (!canPlatformModerate) {
                PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_METADATA)
            }
            val updates = mutableMapOf<String, Any?>(
                "name" to name.trim(),
                "description" to description.trim().ifBlank { null },
                FIELD_IS_PUBLIC to isPublic,
                "is_collaborative" to isCollaborative,
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
            if (coverUrl != null) {
                updates["cover_url"] = coverUrl.trim()
            }
            tx.update(docRef, updates)
        }.await()
    }

    suspend fun deletePlaylist(playlistId: String) {
        val cleanId = playlistId.trim()
        require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.playlist_err_missing_id) }
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        if (uid.isBlank()) throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_login_delete))

        val playlistRef = firestore.collection(COL_PLAYLISTS).document(cleanId)
        val rawPlaylist = runCatching { playlistRef.get(Source.SERVER).await() }.getOrNull()?.toPlaylistSafe()
            ?: playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(cleanId)
        val playlist = rawPlaylist.withMergedMemberRoles(memberRolesMap)

        val isAdmin = PermissionChecker.hasAdminRole(user, AdminRole.ADMIN)
        val canModerateSystemPlaylist = !playlist.isPersonalUserPlaylist &&
            PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        // Playlist cá nhân chỉ chủ sở hữu (hoặc Admin) mới được phép xóa để tránh ảnh hưởng playlist người khác.
        if (!isAdmin && !canModerateSystemPlaylist) {
            PlaylistPermissionChecker.requireCanPerform(playlist, uid, PlaylistAction.DELETE_PLAYLIST)
        }

        // Xóa document gốc trên Firestore trước để tránh lỗi phân quyền dọn liên kết của người dùng khác làm hủy việc xóa playlist.
        playlistRef.delete().await()

        // Dọn cache & phát tín hiệu cập nhật ngay cho mọi màn hình (Khám phá, Tìm kiếm, Trang chủ, Thư viện).
        runCatching { catalogCacheStore.removePlaylistFromCache(cleanId) }
        playlistSyncCoordinator.notifyPlaylistDeleted(cleanId)

        // Dọn dẹp best-effort các bảng quan hệ liên kết.
        val songLinks = runCatching {
            firestore.collection(COL_PLAYLIST_SONGS).whereEqualTo(FIELD_PLAYLIST_ID, cleanId).get().await().documents
        }.getOrDefault(emptyList())
        val memberLinks = runCatching {
            firestore.collection(COL_PLAYLIST_MEMBERS).whereEqualTo(FIELD_PLAYLIST_ID, cleanId).get().await().documents
        }.getOrDefault(emptyList())

        val ownSavedRef = firestore.collection(COL_USER_SAVED_PLAYLISTS).document(compositeId(uid, cleanId))
        runCatching { ownSavedRef.delete().await() }

        val relatedRefs = (songLinks + memberLinks).map { it.reference }
        relatedRefs.chunked(400).forEach { chunk ->
            runCatching {
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }
        }
    }

    private suspend fun fetchApprovedCatalogSongs(limit: Long = CATALOG_SONG_LIMIT): List<Song> {
        val rawSongs = firestore.collection(COL_SONGS)
            .limit(limit)
            .get()
            .await()
            .documents
            .mapNotNull { doc ->
                val status = doc.getString("moderation_status").orEmpty().lowercase()
                if (status in MODERATION_HIDDEN_STATUSES) null else doc.toSongSafe()
            }
        return hydrateSongs(rawSongs)
    }

    suspend fun addSongToPlaylist(playlistId: String, song: Song) {
        if (song.id.isBlank() || song.id.startsWith("local_")) {
            throw IllegalArgumentException(appLocaleManager.getString(R.string.playlist_err_no_local_online))
        }
        addSongsToPlaylist(playlistId, listOf(song))
    }

    suspend fun addSongsToPlaylist(playlistId: String, songs: List<Song>): Int {
        val remoteSongs = songs
            .filter { it.id.isNotBlank() && !it.id.startsWith("local_") }
            .distinctBy { it.id }
        if (remoteSongs.isEmpty()) {
            if (songs.any { it.id.startsWith("local_") }) {
                throw IllegalArgumentException(appLocaleManager.getString(R.string.playlist_err_no_local_online))
            }
            return 0
        }

        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
        }

        val existingLinks = firestore.collection(COL_PLAYLIST_SONGS)
            .whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
            .get()
            .await()
            .documents
        val existingIds = existingLinks.mapNotNull { it.getString(FIELD_SONG_ID) }.toSet() + existing.songIds
        val songsToAdd = remoteSongs.filterNot { it.id in existingIds }
        if (songsToAdd.isEmpty()) return 0

        var nextPosition = (existingLinks.maxOfOrNull { (it.get("position") as? Number)?.toInt() ?: 0 } ?: 0) + 1
        var coverUpdated = existing.coverUrl.isNotBlank()

        songsToAdd.chunked(MAX_BATCH_SONG_WRITES).forEachIndexed { chunkIndex, chunk ->
            val batch = firestore.batch()
            chunk.forEach { song ->
                val linkRef = firestore.collection(COL_PLAYLIST_SONGS).document(compositeId(playlistId, song.id))
                batch.set(
                    linkRef,
                    mapOf(
                        FIELD_PLAYLIST_ID to playlistId,
                        FIELD_SONG_ID to song.id,
                        "position" to nextPosition++,
                        "added_by" to uid,
                        "added_at" to now
                    )
                )
            }
            if (chunkIndex == 0) {
                val playlistUpdates = mutableMapOf<String, Any>(
                    FIELD_UPDATED_AT to now,
                    "last_edited_by" to uid
                )
                if (!coverUpdated) {
                    val candidateCover = songsToAdd.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                    if (candidateCover.isNotBlank()) {
                        playlistUpdates["cover_url"] = candidateCover
                        coverUpdated = true
                    }
                }
                batch.update(playlistRef, playlistUpdates)
            }
            batch.commit().await()
        }
        return songsToAdd.size
    }

    suspend fun removeSongFromPlaylist(playlistId: String, songId: String) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
        }

        val matchingDocs = firestore.collection(COL_PLAYLIST_SONGS)
            .whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
            .whereEqualTo(FIELD_SONG_ID, songId)
            .get()
            .await()
            .documents

        val batch = firestore.batch()
        batch.delete(firestore.collection(COL_PLAYLIST_SONGS).document(compositeId(playlistId, songId)))
        matchingDocs.forEach { batch.delete(it.reference) }
        batch.update(
            playlistRef,
            mapOf(
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
        )
        batch.commit().await()
    }

    suspend fun reorderSongsInPlaylist(
        playlistId: String,
        reorderedSongIds: List<String>,
        expectedVersion: Long
    ) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
        }
        if (expectedVersion > 0L && existing.version > 0L && existing.version != expectedVersion) {
            throw PlaylistConcurrentModificationException()
        }

        val existingDocs = firestore.collection(COL_PLAYLIST_SONGS)
            .whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
            .get()
            .await()
            .documents
        val docBySongId = existingDocs.associateBy { it.getString(FIELD_SONG_ID).orEmpty() }
        val existingSongIds = existingDocs
            .sortedBy { (it.get("position") as? Number)?.toInt() ?: Int.MAX_VALUE }
            .mapNotNull { it.getString(FIELD_SONG_ID) }
            .ifEmpty { existing.songIds }

        val sanitized = reorderedSongIds.distinct().filter { it in existingSongIds.toSet() } +
            existingSongIds.filterNot { it in reorderedSongIds.toSet() }

        val batch = firestore.batch()
        sanitized.forEachIndexed { index, songId ->
            val ref = docBySongId[songId]?.reference
                ?: firestore.collection(COL_PLAYLIST_SONGS).document(compositeId(playlistId, songId))
            batch.set(
                ref,
                mapOf(
                    FIELD_PLAYLIST_ID to playlistId,
                    FIELD_SONG_ID to songId,
                    "position" to (index + 1)
                ),
                SetOptions.merge()
            )
        }
        batch.update(
            playlistRef,
            mapOf(
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
        )
        batch.commit().await()
    }

    suspend fun joinCollaborativePlaylistIfEligible(playlistId: String): Boolean {
        val uid = currentUid()
        if (uid.isBlank() || playlistId.isBlank()) return false
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val memberRef = firestore.collection(COL_PLAYLIST_MEMBERS).document(compositeId(playlistId, uid))
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!existing.isPublic || !existing.isCollaborative) return false
        if (existing.ownerId == uid) return false
        if (PlaylistPermissionChecker.resolveRole(existing, uid) != PlaylistRole.NONE) return false

        val batch = firestore.batch()
        batch.set(
            memberRef,
            mapOf(
                FIELD_PLAYLIST_ID to playlistId,
                FIELD_USER_ID to uid,
                "member_role" to PlaylistRole.EDITOR.firestoreValue,
                "joined_at" to now
            )
        )
        batch.update(
            playlistRef,
            mapOf(
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
        )
        batch.commit().await()
        return true
    }

    suspend fun updateMemberRole(
        playlistId: String,
        memberUid: String,
        newRole: PlaylistRole
    ) {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        require(newRole in PlaylistRole.assignableRoles) {
            appLocaleManager.getString(
                R.string.playlist_err_assign_role,
                appLocaleManager.getString(newRole.displayNameRes)
            )
        }
        val uid = currentUid()
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val memberRef = firestore.collection(COL_PLAYLIST_MEMBERS).document(compositeId(playlistId, memberUid))
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!PlaylistPermissionChecker.canChangeMemberRole(existing, uid, memberUid, newRole)) {
            throw SecurityException(appLocaleManager.getString(R.string.playlist_err_owner_role))
        }

        val batch = firestore.batch()
        batch.set(
            memberRef,
            mapOf(
                FIELD_PLAYLIST_ID to playlistId,
                FIELD_USER_ID to memberUid,
                "member_role" to newRole.firestoreValue,
                "joined_at" to now
            ),
            SetOptions.merge()
        )
        batch.update(
            playlistRef,
            mapOf(
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
        )
        batch.commit().await()
    }

    suspend fun removeMember(playlistId: String, memberUid: String) {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val playlistRef = firestore.collection(COL_PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val memberRolesMap = loadMemberRolesMap(playlistId)
        val existing = rawPlaylist.withMergedMemberRoles(memberRolesMap)
        if (!PlaylistPermissionChecker.canRemoveMember(existing, uid, memberUid)) {
            throw SecurityException(appLocaleManager.getString(R.string.playlist_err_owner_remove_member))
        }

        val matchingDocs = firestore.collection(COL_PLAYLIST_MEMBERS)
            .whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
            .whereEqualTo(FIELD_USER_ID, memberUid)
            .get()
            .await()
            .documents

        val batch = firestore.batch()
        batch.delete(firestore.collection(COL_PLAYLIST_MEMBERS).document(compositeId(playlistId, memberUid)))
        matchingDocs.forEach { batch.delete(it.reference) }
        batch.update(
            playlistRef,
            mapOf(
                FIELD_UPDATED_AT to now,
                "last_edited_by" to uid
            )
        )
        batch.commit().await()
    }

    suspend fun toggleSavePlaylist(playlistId: String, currentlySaved: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        return toggleUserRelationDoc(
            collection = COL_USER_SAVED_PLAYLISTS,
            uid = uid,
            targetField = FIELD_PLAYLIST_ID,
            targetId = playlistId,
            currentlyExists = currentlySaved
        )
    }

    suspend fun toggleSaveAlbum(albumId: String, currentlySaved: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        return toggleUserRelationDoc(
            collection = COL_USER_SAVED_ALBUMS,
            uid = uid,
            targetField = FIELD_ALBUM_ID,
            targetId = albumId,
            currentlyExists = currentlySaved
        )
    }

    suspend fun toggleFavoriteSong(songId: String, currentlyFavorite: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        return toggleUserRelationDoc(
            collection = COL_USER_FAVORITE_SONGS,
            uid = uid,
            targetField = FIELD_SONG_ID,
            targetId = songId,
            currentlyExists = currentlyFavorite
        )
    }

    suspend fun toggleFollowArtist(artistId: String, currentlyFollowing: Boolean): Boolean {
        accessControlManager.requireFresh(AppPermission.SOCIAL_INTERACT)
        val uid = currentUid()
        return toggleUserRelationDoc(
            collection = COL_USER_FOLLOWING_ARTISTS,
            uid = uid,
            targetField = FIELD_ARTIST_ID,
            targetId = artistId,
            currentlyExists = currentlyFollowing
        )
    }

    suspend fun recordSongPlayed(songId: String) {
        if (songId.isBlank() || songId.startsWith("local_")) return
        val uid = currentUid()
        if (uid.isBlank() || accessControlManager.currentAccessSummary().accountStatus == AccountStatus.LOCKED) return
        runCatching {
            firestore.collection(COL_SONGS).document(songId)
                .update("play_count", FieldValue.increment(1L))
                .await()
        }
        runCatching {
            firestore.collection(COL_USER_RECENT_PLAYS)
                .document(compositeId(uid, songId))
                .set(
                    mapOf(
                        FIELD_USER_ID to uid,
                        FIELD_SONG_ID to songId,
                        FIELD_PLAYED_AT to FieldValue.serverTimestamp(),
                        "play_count_by_user" to FieldValue.increment(1L)
                    ),
                    SetOptions.merge()
                )
                .await()
        }
    }

    private suspend fun toggleUserRelationDoc(
        collection: String,
        uid: String,
        targetField: String,
        targetId: String,
        currentlyExists: Boolean
    ): Boolean {
        val docRef = firestore.collection(collection).document(compositeId(uid, targetId))
        if (currentlyExists) {
            val legacyDocs = runCatching {
                firestore.collection(collection)
                    .whereEqualTo(FIELD_USER_ID, uid)
                    .whereEqualTo(targetField, targetId)
                    .get()
                    .await()
                    .documents
            }.getOrDefault(emptyList())
            val batch = firestore.batch()
            batch.delete(docRef)
            legacyDocs.forEach { batch.delete(it.reference) }
            batch.commit().await()
        } else {
            docRef.set(
                mapOf(
                    FIELD_USER_ID to uid,
                    targetField to targetId,
                    FIELD_CREATED_AT to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        }
        return !currentlyExists
    }

    private suspend fun isUserRelationPresent(
        collection: String,
        uid: String,
        targetField: String,
        targetId: String
    ): Boolean {
        val byId = runCatching {
            firestore.collection(collection).document(compositeId(uid, targetId)).get().await().exists()
        }.getOrDefault(false)
        if (byId) return true
        return runCatching {
            !firestore.collection(collection)
                .whereEqualTo(FIELD_USER_ID, uid)
                .whereEqualTo(targetField, targetId)
                .limit(1)
                .get()
                .await()
                .isEmpty
        }.getOrDefault(false)
    }

    private suspend fun queryUserRelationIds(
        collection: String,
        targetField: String,
        uid: String,
        orderField: String
    ): List<String> = runCatching {
        firestore.collection(collection)
            .whereEqualTo(FIELD_USER_ID, uid)
            .get()
            .await()
            .documents
            .sortedByDescending { it.get(orderField).toEpochMillis() }
            .mapNotNull { doc -> doc.getString(targetField)?.takeIf { it.isNotBlank() } }
            .distinct()
    }.getOrDefault(emptyList())

    suspend fun fetchSongsByIds(ids: List<String>): List<Song> {
        val cleanIds = ids.filter { it.isNotBlank() && !it.startsWith("local_") }.distinct()
        if (cleanIds.isEmpty()) return emptyList()
        val rawMap = fetchByDocumentIds(COL_SONGS, cleanIds) { it.toSongSafe() }
        val orderedRaw = cleanIds.mapNotNull { rawMap[it] }
        val hydratedMap = hydrateSongs(orderedRaw).associateBy { it.id }
        return ids.mapNotNull { hydratedMap[it] }
    }

    private suspend fun fetchAlbumsByIds(ids: List<String>): List<Album> {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return emptyList()
        val rawMap = fetchByDocumentIds(COL_ALBUMS, cleanIds) { it.toAlbumSafe() }
        val orderedRaw = cleanIds.mapNotNull { rawMap[it] }
        val hydratedMap = hydrateAlbums(orderedRaw).associateBy { it.id }
        return ids.mapNotNull { hydratedMap[it] }
    }

    private suspend fun fetchArtistsByIds(ids: List<String>): List<Artist> = coroutineScope {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyList()
        val rawMap = fetchByDocumentIds(COL_ARTISTS, cleanIds) { it.toArtistSafe() }
        val countsById = cleanIds.map { artistId ->
            async {
                val existingCount = rawMap[artistId]?.followerCount ?: 0L
                val count = if (existingCount > 0L) {
                    existingCount
                } else {
                    runCatching {
                        firestore.collection(COL_USER_FOLLOWING_ARTISTS)
                            .whereEqualTo(FIELD_ARTIST_ID, artistId)
                            .get()
                            .await()
                            .size()
                            .toLong()
                    }.getOrDefault(0L)
                }
                artistId to count
            }
        }.awaitAll().toMap()

        ids.mapNotNull { id ->
            rawMap[id]?.let { artist ->
                val resolvedCount = countsById[id] ?: artist.followerCount
                if (resolvedCount != artist.followerCount) artist.copy(followerCount = resolvedCount) else artist
            }
        }
    }

    private suspend fun hydrateSongs(songs: List<Song>): List<Song> = coroutineScope {
        if (songs.isEmpty()) return@coroutineScope emptyList()
        val songIds = songs.map { it.id }.filter { it.isNotBlank() && !it.startsWith("local_") }.distinct()
        if (songIds.isEmpty()) return@coroutineScope songs

        val chunks = songIds.chunked(WHERE_IN_CHUNK)
        val songsWithArtists = async { firestore.hydrateSongArtists(songs) }
        val audioTierDocsDeferred = chunks.map { chunk ->
            async {
                runCatching {
                    firestore.collection(COL_SONG_AUDIO_TIERS)
                        .whereIn(FIELD_SONG_ID, chunk)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
            }
        }

        val audioTierDocs = audioTierDocsDeferred.awaitAll().flatten()

        val audioTiersBySongId = audioTierDocs
            .groupBy { it.getString(FIELD_SONG_ID).orEmpty() }
            .mapValues { (_, docs) ->
                var normal = ""
                var high = ""
                var lossless = ""
                for (doc in docs) {
                    val url = doc.getString("audio_url").orEmpty().trim()
                    if (url.isBlank()) continue
                    when (doc.getString("quality_tier")?.trim()?.lowercase()) {
                        "normal" -> normal = url
                        "high" -> high = url
                        "lossless" -> lossless = url
                    }
                }
                AudioUrls(normal = normal, high = high, lossless = lossless)
            }

        songsWithArtists.await().map { song ->
            val tierUrls = audioTiersBySongId[song.id]
            val mergedUrls = AudioUrls(
                normal = tierUrls?.normal?.ifBlank { song.audioUrls.normal } ?: song.audioUrls.normal,
                high = tierUrls?.high?.ifBlank { song.audioUrls.high } ?: song.audioUrls.high,
                lossless = tierUrls?.lossless?.ifBlank { song.audioUrls.lossless } ?: song.audioUrls.lossless
            )
            val fallbackAudioUrl = mergedUrls.high
                .ifBlank { mergedUrls.normal }
                .ifBlank { mergedUrls.lossless }
                .ifBlank { song.audioUrl }

            song.copy(
                audioUrls = mergedUrls,
                audioUrl = fallbackAudioUrl
            )
        }
    }

    private suspend fun hydrateAlbums(albums: List<Album>): List<Album> = coroutineScope {
        if (albums.isEmpty()) return@coroutineScope emptyList()
        val artistIds = albums.mapNotNull { it.artistId.takeIf(String::isNotBlank) }.distinct()
        val albumIds = albums.mapNotNull { it.id.takeIf(String::isNotBlank) }.distinct()

        val artistsDeferred = async {
            if (artistIds.isNotEmpty()) {
                fetchByDocumentIds(COL_ARTISTS, artistIds) { it.toArtistSafe() }
            } else {
                emptyMap()
            }
        }
        val songsByAlbumDeferred = async {
            if (albumIds.isNotEmpty()) {
                albumIds.chunked(WHERE_IN_CHUNK).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection(COL_SONGS)
                                .whereIn("album_id", chunk)
                                .get()
                                .await()
                                .documents
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
                    .groupBy { it.getString("album_id").orEmpty() }
                    .mapValues { (_, docs) ->
                        docs.sortedBy { (it.get("track_number") as? Number)?.toInt() ?: Int.MAX_VALUE }
                            .map { it.id }
                    }
            } else {
                emptyMap()
            }
        }

        val artistMap = artistsDeferred.await()
        val songIdsMap = songsByAlbumDeferred.await()

        val fallbackArtist = appLocaleManager.getString(R.string.common_artist)
        albums.map { album ->
            val resolvedArtistName = album.artistName.ifBlank {
                artistMap[album.artistId]?.name.orEmpty()
            }.ifBlank { fallbackArtist }
            val resolvedSongIds = songIdsMap[album.id]?.takeIf { it.isNotEmpty() } ?: album.songIds
            album.copy(
                artistName = resolvedArtistName,
                songIds = resolvedSongIds
            )
        }
    }

    private suspend fun hydratePlaylists(playlists: List<Playlist>): List<Playlist> = coroutineScope {
        if (playlists.isEmpty()) return@coroutineScope emptyList()
        val playlistIds = playlists.map { it.id }.filter { it.isNotBlank() }.distinct()
        val ownerIds = playlists.mapNotNull { it.ownerId.takeIf(String::isNotBlank) }.distinct()
        val chunks = playlistIds.chunked(WHERE_IN_CHUNK)

        val ownersDeferred = async {
            if (ownerIds.isNotEmpty()) {
                fetchByDocumentIds(COL_USERS, ownerIds) { it.toUserSafe() }
            } else {
                emptyMap()
            }
        }
        val playlistSongsDeferred = async {
            chunks.map { chunk ->
                async {
                    runCatching {
                        firestore.collection(COL_PLAYLIST_SONGS)
                            .whereIn(FIELD_PLAYLIST_ID, chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
                .groupBy { it.getString(FIELD_PLAYLIST_ID).orEmpty() }
                .mapValues { (_, docs) ->
                    docs.sortedWith(
                        compareBy<DocumentSnapshot> { (it.get("position") as? Number)?.toInt() ?: Int.MAX_VALUE }
                            .thenBy { it.get("added_at").toEpochMillis() }
                    ).mapNotNull { it.getString(FIELD_SONG_ID)?.takeIf(String::isNotBlank) }.distinct()
                }
        }
        val playlistMembersDeferred = async {
            chunks.map { chunk ->
                async {
                    runCatching {
                        firestore.collection(COL_PLAYLIST_MEMBERS)
                            .whereIn(FIELD_PLAYLIST_ID, chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
                .groupBy { it.getString(FIELD_PLAYLIST_ID).orEmpty() }
                .mapValues { (_, docs) ->
                    buildMap {
                        for (doc in docs) {
                            val memberUid = doc.getString(FIELD_USER_ID)?.trim().orEmpty()
                            val role = doc.getString("member_role")?.trim()?.lowercase().orEmpty()
                            if (memberUid.isNotBlank() && role.isNotBlank()) {
                                put(memberUid, role)
                            }
                        }
                    }
                }
        }

        val ownersMap = ownersDeferred.await()
        val songsMap = playlistSongsDeferred.await()
        val membersMap = playlistMembersDeferred.await()

        playlists.map { playlist ->
            val merged = playlist.withMergedMemberRoles(membersMap[playlist.id].orEmpty())
            val resolvedSongIds = songsMap[playlist.id]?.takeIf { it.isNotEmpty() } ?: merged.songIds
            val resolvedOwnerName = merged.ownerName.ifBlank {
                ownersMap[merged.ownerId]?.displayName.orEmpty()
            }.ifBlank { "GrandSoniq" }

            merged.copy(
                ownerName = resolvedOwnerName,
                songIds = resolvedSongIds
            )
        }
    }

    private suspend fun loadMemberRolesMap(playlistId: String): Map<String, String> = runCatching {
        firestore.collection(COL_PLAYLIST_MEMBERS)
            .whereEqualTo(FIELD_PLAYLIST_ID, playlistId)
            .get()
            .await()
            .documents
            .mapNotNull { doc ->
                val memberUid = doc.getString(FIELD_USER_ID)?.trim().orEmpty()
                val role = doc.getString("member_role")?.trim()?.lowercase().orEmpty()
                if (memberUid.isNotBlank() && role.isNotBlank()) memberUid to role else null
            }
            .toMap()
    }.getOrDefault(emptyMap())

    private fun Playlist.withMergedMemberRoles(extraRoles: Map<String, String>): Playlist {
        if (extraRoles.isEmpty()) return this
        val mergedRoles = (memberRoles + extraRoles).filterKeys { it.isNotBlank() && it != ownerId }
        val mergedCollaborators = PlaylistPermissionChecker.normalizedCollaboratorIds(
            ownerId = ownerId,
            memberRoles = mergedRoles
        ).ifEmpty { collaboratorIds }
        return copy(
            memberRoles = mergedRoles,
            collaboratorIds = mergedCollaborators
        )
    }

    private suspend fun <T> fetchByDocumentIds(
        collection: String,
        ids: List<String>,
        mapper: (DocumentSnapshot) -> T?
    ): Map<String, T> = coroutineScope {
        val distinct = ids.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return@coroutineScope emptyMap()
        val docs = distinct.chunked(WHERE_IN_CHUNK).map { chunk ->
            async {
                runCatching {
                    firestore.collection(collection)
                        .whereIn(FieldPath.documentId(), chunk)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()

        buildMap {
            for (doc in docs) {
                mapper(doc)?.let { put(doc.id, it) }
            }
        }
    }

    private fun compositeId(first: String, second: String): String = "${first}__${second}"

    private companion object {
        const val WHERE_IN_CHUNK = 10
        const val CATALOG_SONG_LIMIT = 200L
        const val MAX_BATCH_SONG_WRITES = 400

        const val COL_USERS = "users"
        const val COL_SONGS = "songs"
        const val COL_SONG_ARTISTS = "song_artists"
        const val COL_SONG_AUDIO_TIERS = "song_audio_tiers"
        const val COL_ALBUMS = "albums"
        const val COL_ARTISTS = "artists"
        const val COL_PLAYLISTS = "playlists"
        const val COL_PLAYLIST_SONGS = "playlist_songs"
        const val COL_PLAYLIST_MEMBERS = "playlist_members"
        const val COL_USER_FAVORITE_SONGS = "user_favorite_songs"
        const val COL_USER_RECENT_PLAYS = "user_recent_plays"
        const val COL_USER_FOLLOWING_ARTISTS = "user_following_artists"
        const val COL_USER_SAVED_ALBUMS = "user_saved_albums"
        const val COL_USER_SAVED_PLAYLISTS = "user_saved_playlists"

        const val FIELD_USER_ID = "user_id"
        const val FIELD_SONG_ID = "song_id"
        const val FIELD_ALBUM_ID = "album_id"
        const val FIELD_ARTIST_ID = "artist_id"
        const val FIELD_PLAYLIST_ID = "playlist_id"
        const val FIELD_OWNER_ID = "owner_id"
        const val FIELD_IS_PUBLIC = "is_public"
        const val FIELD_CREATED_AT = "created_at"
        const val FIELD_UPDATED_AT = "updated_at"
        const val FIELD_PLAYED_AT = "played_at"

        val MODERATION_HIDDEN_STATUSES = setOf("rejected", "removed")
    }
}

/**
 * Chạy tác vụ nạp lại dữ liệu cho [callbackFlow] (latest-wins) mà không đóng stream khi job cũ bị hủy.
 */
internal fun <T> ProducerScope<T>.launchLatestRefresh(
    previousJob: Job?,
    block: suspend CoroutineScope.() -> T
): Job {
    previousJob?.cancel()
    return launch {
        try {
            val value = block()
            ensureActive()
            trySend(value)
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            close(err)
        }
    }
}

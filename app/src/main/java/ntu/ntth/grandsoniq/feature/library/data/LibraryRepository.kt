package ntu.ntth.grandsoniq.feature.library.data

import ntu.ntth.grandsoniq.core.network.traceFirestoreRead
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections.USER_FOLLOWING_USERS
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields.FOLLOWER_UID
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields.TARGET_UID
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.common.PlaylistSyncCoordinator
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistConcurrentModificationException
import ntu.ntth.grandsoniq.core.model.PlaylistMember
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema
import ntu.ntth.grandsoniq.core.network.hydrateSongArtists
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toHomeBannerSafe
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toPublisherSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.core.notifications.AppNotificationTriggers
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.notifications.UserNotificationRepository
import ntu.ntth.grandsoniq.navigation.AppDestination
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

data class PublisherProfileData(
    val publisher: Publisher,
    val topSongs: List<Song>,
    val albums: List<Album>,
    val playlists: List<Playlist>,
    val isFollowing: Boolean,
    val favoriteSongIds: Set<String>
)

data class ProfileOverviewData(
    val user: User,
    val myPlaylists: List<Playlist>,
    val recentSongs: List<Song>,
    val recentArtists: List<Artist>,
    val followerCount: Int = 0,
    val followingUserCount: Int = 0,
    val followingArtistCount: Int = 0,
    val publishedAlbums: List<Album> = emptyList(),
    val publishedSongs: List<Song> = emptyList(),
    val pendingSubmissions: List<CatalogSubmission> = emptyList(),
    val relatedPlaylists: List<Playlist> = emptyList(),
    val linkedArtists: List<Artist> = emptyList(),
    val recentBanners: List<HomeBanner> = emptyList()
)

@Singleton
class LibraryRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val accessControlManager: AccessControlManager,
    private val catalogCacheStore: CatalogCacheStore,
    private val catalogHydrator: CatalogHydrator,
    private val playlistSyncCoordinator: PlaylistSyncCoordinator,
    private val appLocaleManager: AppLocaleManager,
    private val userNotificationRepository: UserNotificationRepository
) {
    private val overviewCacheLock = Any()
    @Volatile private var cachedOverviewUid: String? = null
    @Volatile private var cachedOverviewData: LibraryOverviewData? = null
    @Volatile private var cachedOverviewAtMs: Long = 0L
    @Volatile private var cachedOverviewMutationVersion: Long = -1L

    /** Xóa cache RAM của Thư viện sau khi người dùng tạo/sửa/xóa playlist hoặc đổi quan hệ yêu thích. */
    fun invalidateOverviewCache() {
        synchronized(overviewCacheLock) {
            cachedOverviewUid = null
            cachedOverviewData = null
            cachedOverviewAtMs = 0L
            cachedOverviewMutationVersion = -1L
        }
    }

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
            avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                usableFirestoreAvatar,
                firebasePhoto,
                firestoreAvatar
            )
        )
    }

    private val overviewFetchMutex = Mutex()

    // Concurrent widget, Auto and Library requests recheck the same UID/version cache after waiting.
    suspend fun loadLibraryOverview(forceRefresh: Boolean = false): LibraryOverviewData =
        overviewFetchMutex.withLock { fetchLibraryOverview(forceRefresh) }

    private suspend fun fetchLibraryOverview(forceRefresh: Boolean): LibraryOverviewData = coroutineScope {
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
        val currentMutationVersion = playlistSyncCoordinator.mutationVersion.value
        if (!forceRefresh) {
            val now = System.currentTimeMillis()
            val cached = synchronized(overviewCacheLock) {
                val snapshot = cachedOverviewData
                if (
                    snapshot != null &&
                    cachedOverviewUid == uid &&
                    cachedOverviewMutationVersion == currentMutationVersion &&
                    (now - cachedOverviewAtMs) <= LIBRARY_OVERVIEW_TTL_MS
                ) {
                    snapshot
                } else {
                    null
                }
            }
            if (cached != null) {
                return@coroutineScope cached.copy(
                    playlists = cached.playlists.filterNot { playlistSyncCoordinator.isDeleted(it.id) }
                )
            }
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
            .take(MAX_RECENT_SONGS_LIMIT)
        val savedAlbumIds = (savedAlbumIdsDeferred.await() + user.savedAlbumIds).filter { it.isNotBlank() }.distinct()
        val followingArtistIds = followingArtistIdsDeferred.await().filter { it.isNotBlank() }.distinct()

        val favDeferred = async { fetchSongsByIds(favSongIds) }
        val recentDeferred = async { fetchSongsByIds(recentSongIds) }
        val albumsDeferred = async { fetchAlbumsByIds(savedAlbumIds) }
        val artistsDeferred = async { fetchArtistsByIds(followingArtistIds) }

        val result = LibraryOverviewData(
            user = user,
            playlists = hydratedPlaylists,
            favoriteSongs = favDeferred.await(),
            recentSongs = recentDeferred.await(),
            savedAlbums = albumsDeferred.await(),
            followingArtists = artistsDeferred.await(),
            savedPlaylistIds = savedPlaylistIds,
            pinnedPlaylistIds = pinnedPlaylistIds
        )
        synchronized(overviewCacheLock) {
            if (playlistSyncCoordinator.mutationVersion.value == currentMutationVersion) {
                cachedOverviewUid = uid
                cachedOverviewData = result
                cachedOverviewAtMs = System.currentTimeMillis()
                cachedOverviewMutationVersion = currentMutationVersion
            }
        }
        result
    }

    suspend fun loadPlaylistDetail(
        playlistId: String,
        includeAvailableSongs: Boolean = true
    ): PlaylistDetailData = coroutineScope {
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
        val catalogDeferred = if (includeAvailableSongs) {
            async { fetchApprovedCatalogSongs() }
        } else {
            null
        }

        val rawPlaylist = rawPlaylistDeferred.await()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_not_found))
        val hydratedPlaylist = hydratePlaylists(listOf(rawPlaylist)).firstOrNull() ?: rawPlaylist

        return@coroutineScope hydratePlaylistDetail(
            playlist = hydratedPlaylist,
            uid = uid,
            userDoc = userDeferred?.await(),
            catalogSongs = catalogDeferred?.await().orEmpty()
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
        var songIds: List<String>? = null
        // Guests can read public playlists, but cannot query playlist_members.
        var roles: Map<String, String>? = if (currentUid().isBlank()) emptyMap() else null
        var usedSongLinks = false
        var usedMemberLinks = false
        var lastPlaylist: Playlist? = null
        var cachedCatalog: List<Song>? = null
        var cachedUserDoc: DocumentSnapshot? = null
        var cachedUserUid: String = ""
        var cachedSongs = emptyMap<String, Song>()
        var previousDetail: PlaylistDetailData? = null

        fun scheduleHydration() {
            val raw = latestRawPlaylist ?: return
            val ids = songIds ?: return
            val members = roles ?: return
            // Keep legacy embedded data only until normalized rows have been observed.
            val hydratedPlaylist = raw.copy(
                songIds = if (usedSongLinks) ids else raw.songIds,
                memberRoles = if (usedMemberLinks) emptyMap() else raw.memberRoles,
                collaboratorIds = if (usedMemberLinks) emptyList() else raw.collaboratorIds
            ).withMergedMemberRoles(members)
            if (lastPlaylist == hydratedPlaylist) return
            lastPlaylist = hydratedPlaylist
            refreshJob = launchLatestRefresh(refreshJob) {
                val uid = currentUid()
                if (uid != cachedUserUid) previousDetail = null
                val userDoc = if (uid.isNotBlank()) {
                    if (cachedUserUid == uid && cachedUserDoc != null) {
                        cachedUserDoc
                    } else {
                        firestore.collection(COL_USERS).document(uid).get().await().also {
                            cachedUserDoc = it
                            cachedUserUid = uid
                        }
                    }
                } else {
                    cachedUserDoc = null
                    cachedUserUid = ""
                    null
                }
                val songsForPlaylist = resolvePlaylistSongs(hydratedPlaylist.songIds, cachedSongs) { missing ->
                    traceFirestoreRead("playlist.missingSongs count=${missing.size}")
                    fetchSongsByIds(missing)
                }
                ensureActive()
                cachedSongs = songsForPlaylist.associateBy { it.id }
                // Suggestions use local data. Only opening the picker can fetch the full catalog.
                val catalog = cachedCatalog ?: catalogCacheStore.readSongsIfFresh(
                    CatalogCacheStore.KEY_HOME_SONGS, APPROVED_CATALOG_TTL_MS
                ).orEmpty().filter { it.isPubliclyApproved }.also { cachedCatalog = it }

                val previous = previousDetail
                val sameMembers = previous?.playlist?.let {
                    it.ownerId == hydratedPlaylist.ownerId &&
                        it.memberRoles == hydratedPlaylist.memberRoles &&
                        it.collaboratorIds == hydratedPlaylist.collaboratorIds
                } == true
                hydratePlaylistDetail(
                    playlist = hydratedPlaylist,
                    uid = uid,
                    userDoc = userDoc,
                    catalogSongs = catalog,
                    preloadedSongs = songsForPlaylist,
                    preloadedMembers = if (sameMembers) previous?.members else null
                ).also {
                    ensureActive()
                    previousDetail = it
                }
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

        val songsReg = songsQuery.addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            val docs = snapshot?.documents ?: return@addSnapshotListener
            traceFirestoreRead("playlist.songs.snapshot", snapshot)
            songIds = orderedSongIds(docs)
            if (docs.isNotEmpty()) usedSongLinks = true
            scheduleHydration()
        }

        val membersReg = if (roles == null) membersQuery.addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            val docs = snapshot?.documents ?: return@addSnapshotListener
            traceFirestoreRead("playlist.members.snapshot", snapshot)
            roles = memberRolesByUid(docs)
            if (docs.isNotEmpty()) usedMemberLinks = true
            scheduleHydration()
        } else null

        awaitClose {
            refreshJob?.cancel()
            playlistReg.remove()
            songsReg.remove()
            membersReg?.remove()
        }
    }

    private suspend fun hydratePlaylistDetail(
        playlist: Playlist,
        uid: String,
        userDoc: DocumentSnapshot?,
        catalogSongs: List<Song>,
        preloadedSongs: List<Song>? = null,
        preloadedMembers: List<PlaylistMember>? = null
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
        val isMember = PlaylistPermissionChecker.resolveRole(playlist, uid) != PlaylistRole.NONE
        val savedPlaylistDeferred = async {
            if (uid.isBlank() || isMember) {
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
            if (preloadedSongs != null) {
                preloadedSongs
            } else if (playlist.songIds.isNotEmpty()) {
                fetchSongsByIds(playlist.songIds)
            } else {
                emptyList()
            }
        }
        val membersDeferred = async { preloadedMembers ?: loadPlaylistMembers(playlist, uid, user) }

        val songs = songsDeferred.await().distinctBy { it.id }
        val isSaved = isMember || savedPlaylistDeferred.await()
        val members = membersDeferred.await()
        val ownerAvatarUrl = members.firstOrNull { it.uid == playlist.ownerId }?.avatarUrl
            ?: if (playlist.ownerId == uid) {
                user.avatarUrl.ifBlank { auth.currentUser?.photoUrl?.toString().orEmpty() }
            } else {
                ""
            }

        PlaylistDetailData(
            playlist = playlist.copy(
                ownerName = CatalogHydrator.resolvePlaylistDisplayOwnerName(
                    playlist, members.firstOrNull { it.uid == playlist.ownerId }?.displayName.orEmpty(),
                    appLocaleManager.getString(R.string.app_name)
                )
            ),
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
            val appName = runCatching { appLocaleManager.getString(R.string.app_name) }.getOrDefault("GrandSoniq")
            val fallbackName = when (role) {
                PlaylistRole.OWNER -> playlist.ownerName.ifBlank {
                    appLocaleManager.getString(R.string.playlist_role_owner)
                }
                else -> appLocaleManager.getString(R.string.playlist_member_fallback, memberUid.take(6))
            }
            val isSystemPlaylistOwner = role == PlaylistRole.OWNER && !playlist.isPersonalUserPlaylist
            val resolvedMemberName = if (isSystemPlaylistOwner) {
                appName
            } else {
                fetched?.displayName?.takeIf {
                    it.isNotBlank() && !CatalogHydrator.isLegacyOrDemoPublisherName(it)
                } ?: fallbackName
            }
            val avatarUrl = if (isSystemPlaylistOwner) {
                ""
            } else {
                fetched?.avatarUrl.orEmpty()
                    .ifBlank {
                        if (memberUid == currentUid) auth.currentUser?.photoUrl?.toString().orEmpty() else ""
                    }
            }
            PlaylistMember(
                uid = memberUid,
                displayName = resolvedMemberName,
                email = if (isSystemPlaylistOwner) "" else fetched?.email.orEmpty(),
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
        val followerCountDeferred = if (ownerUid == null) async {
            firestore.collection(USER_FOLLOWING_USERS).whereEqualTo(TARGET_UID, uid)
                .count().get(AggregateSource.SERVER).await().count.toInt()
        } else null
        val followingUserCountDeferred = if (ownerUid == null) async {
            firestore.collection(USER_FOLLOWING_USERS).whereEqualTo(FOLLOWER_UID, uid)
                .count().get(AggregateSource.SERVER).await().count.toInt()
        } else null
        val followingArtistCountDeferred = if (ownerUid == null) async {
            firestore.collection(COL_USER_FOLLOWING_ARTISTS).whereEqualTo(FIELD_USER_ID, uid)
                .count().get(AggregateSource.SERVER).await().count.toInt()
        } else null
        val parsedUser = userDoc.await().toUserSafe()
            ?: User(uid = uid, displayName = appLocaleManager.getString(R.string.library_default_user))
        val baseUser = if (ownerUid == null) resolveUserWithAuth(parsedUser, uid) else parsedUser
        val authUserOverlay = if (ownerUid == null) {
            accessControlManager.currentUser.value?.takeIf { it.uid == uid }
        } else {
            null
        }
        val loadedPublishers = runCatching {
            firestore.collection(COL_PUBLISHERS)
                .whereEqualTo("representative_uid", uid)
                .get().await().documents
                .mapNotNull { it.toPublisherSafe() }
        }.getOrDefault(emptyList())
        val mergedPublishers = (loadedPublishers + authUserOverlay?.representedPublishers.orEmpty())
            .groupBy { it.id }
            .map { (_, group) ->
                val fresh = group.first()
                val realLogo = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                    fresh.logoUrl,
                    baseUser.avatarUrl,
                    *group.drop(1).map { it.logoUrl }.toTypedArray()
                )
                fresh.copy(logoUrl = realLogo)
            }
        val primaryMergedPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(mergedPublishers, baseUser.displayName)
        val baseUserWithPubs = if (authUserOverlay != null) {
            baseUser.copy(
                avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                    primaryMergedPub?.logoUrl,
                    baseUser.avatarUrl,
                    authUserOverlay.effectiveAvatarUrl
                ),
                adminRoles = authUserOverlay.adminRoles.ifEmpty { baseUser.adminRoles },
                managedArtistIds = (baseUser.managedArtistIds + authUserOverlay.managedArtistIds).distinct(),
                representedPublishers = mergedPublishers
            )
        } else {
            if (mergedPublishers.isNotEmpty()) {
                baseUser.copy(
                    avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        primaryMergedPub?.logoUrl,
                        baseUser.avatarUrl
                    ),
                    representedPublishers = mergedPublishers
                )
            } else {
                baseUser
            }
        }
        val user = baseUserWithPubs
        val accessSummary = PermissionChecker.summarize(user)
        val isEditorProfile = accessSummary.workspaceMode == AppWorkspaceMode.EDITOR
        if (isEditorProfile) {
            val editorPlaylistsDeferred = async {
                runCatching {
                    val docs = firestore.collection(COL_PLAYLISTS)
                        .whereEqualTo(FIELD_OWNER_ID, uid)
                        .get().await().documents
                    hydratePlaylists(docs.mapNotNull { it.toPlaylistSafe() })
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                        .take(15)
                }.getOrDefault(emptyList())
            }
            val editorBannersDeferred = async {
                runCatching {
                    val rawBanners = firestore.collection("home_banners")
                        .whereEqualTo("updated_by", uid)
                        .get().await().documents
                        .mapNotNull { it.toHomeBannerSafe() }
                        .sortedByDescending { it.updatedAt }
                        .take(15)
                    hydrateEditorBanners(rawBanners)
                }.getOrDefault(emptyList())
            }
            return@coroutineScope ProfileOverviewData(
                user = user,
                myPlaylists = editorPlaylistsDeferred.await(),
                recentSongs = emptyList(),
                recentArtists = emptyList(),
                recentBanners = editorBannersDeferred.await()
            )
        }

        val isPublisherProfile = accessSummary.workspaceMode == AppWorkspaceMode.PUBLISHER ||
            user.representedPublishers.isNotEmpty() ||
            accessSummary.adminRoles.contains(AdminRole.PUBLISHER)

        if (isPublisherProfile) {
            val pubIds = user.representedPublishers.map { it.id }.distinct().take(WHERE_IN_CHUNK)
            val allPubAlbumsDeferred = async<List<Album>> {
                if (pubIds.isEmpty()) {
                    emptyList()
                } else {
                    runCatching {
                        val rawAlbums = firestore.collection(COL_ALBUMS)
                            .whereIn(FIELD_PUBLISHER_ID, pubIds)
                            .get().await().documents
                            .mapNotNull { it.toAlbumSafe() }
                        hydrateAlbums(rawAlbums)
                            .sortedByDescending { maxOf(it.releaseDate, it.createdAt) }
                    }.getOrDefault(emptyList())
                }
            }
            val allPubSongsDeferred = async<List<Song>> {
                if (pubIds.isEmpty()) {
                    emptyList()
                } else {
                    runCatching {
                        val raw = firestore.collection(COL_SONGS)
                            .whereIn(FIELD_PUBLISHER_ID, pubIds)
                            .get().await().documents
                            .mapNotNull { it.toSongSafe() }
                        hydrateSongs(raw, includeUnapproved = (ownerUid == null)).sortedByDescending { it.createdAt }
                    }.getOrDefault(emptyList())
                }
            }
            val pubPlaylistsDeferred = async<List<Playlist>> {
                runCatching {
                    val docs = firestore.collection(COL_PLAYLISTS)
                        .whereEqualTo(FIELD_OWNER_ID, uid)
                        .let { query -> if (ownerUid != null) query.whereEqualTo(FIELD_IS_PUBLIC, true) else query }
                        .get().await().documents
                    hydratePlaylists(docs.mapNotNull { it.toPlaylistSafe() })
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                }.getOrDefault(emptyList())
            }
            val pubFollowersDeferred = if (ownerUid == null) {
                async {
                    val userFollows = followerCountDeferred?.await() ?: 0
                    val pubFollows = if (pubIds.isEmpty()) 0 else {
                        runCatching {
                            firestore.collection(COL_USER_FOLLOWING_PUBLISHERS)
                                .whereIn(FIELD_PUBLISHER_ID, pubIds)
                                .get().await().documents
                                .mapNotNull { it.getString(FIELD_USER_ID)?.takeIf(String::isNotBlank) }
                                .distinct()
                                .size
                        }.getOrDefault(0)
                    }
                    userFollows + pubFollows
                }
            } else null

            val allPubAlbums = allPubAlbumsDeferred.await()
            val allPubSongs = allPubSongsDeferred.await()
            val approvedAlbums = allPubAlbums.filter { it.isPubliclyApproved }
            val approvedSongs = allPubSongs.filter { it.isPubliclyApproved }
            val relatedPlaylistsDeferred = async<List<Playlist>> {
                val trackIds = approvedSongs.map { it.id }.toSet()
                if (trackIds.isEmpty()) return@async emptyList()
                runCatching {
                    val docs = firestore.collection(COL_PLAYLISTS)
                        .whereEqualTo(FIELD_IS_PUBLIC, true)
                        .limit(80)
                        .get().await().documents
                    val matching = docs.mapNotNull { it.toPlaylistSafe() }
                        .filter { pl -> pl.songIds.any { it in trackIds } && pl.ownerId != uid }
                    hydratePlaylists(matching)
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                }.getOrDefault(emptyList())
            }
            val pendingSubmissions = if (ownerUid == null) {
                (allPubSongs.filter { !it.isPubliclyApproved }.map { song ->
                    CatalogSubmission(
                        id = song.id,
                        type = "song",
                        title = song.title,
                        publisherId = song.publisherId,
                        artistId = song.artistId,
                        artistName = song.artistName,
                        coverUrl = song.coverUrl,
                        audioUrl = song.audioUrl,
                        lyrics = song.lyrics,
                        moderationStatus = song.moderationStatus,
                        submittedByUid = song.submittedByUid,
                        reviewNote = song.reviewNote,
                        createdAt = song.createdAt
                    )
                } + allPubAlbums.filter { !it.isPubliclyApproved }.map { album ->
                    CatalogSubmission(
                        id = album.id,
                        type = "album",
                        title = album.title,
                        publisherId = album.publisherId,
                        artistId = album.artistId,
                        artistName = album.artistName,
                        coverUrl = album.coverUrl,
                        moderationStatus = album.moderationStatus,
                        submittedByUid = album.submittedByUid,
                        reviewNote = album.reviewNote,
                        createdAt = album.createdAt
                    )
                }).sortedByDescending { it.createdAt }
            } else emptyList()

            val primaryPub = user.primaryPublisher
            val syncedPubUser = if (primaryPub != null) {
                user.copy(
                    displayName = primaryPub.name.ifBlank { user.displayName },
                    avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        primaryPub.logoUrl,
                        user.avatarUrl
                    )
                )
            } else {
                user
            }

            return@coroutineScope ProfileOverviewData(
                user = syncedPubUser,
                myPlaylists = pubPlaylistsDeferred.await(),
                recentSongs = emptyList(),
                recentArtists = emptyList(),
                followerCount = pubFollowersDeferred?.await() ?: 0,
                followingUserCount = followingUserCountDeferred?.await() ?: 0,
                followingArtistCount = followingArtistCountDeferred?.await() ?: 0,
                publishedAlbums = approvedAlbums,
                publishedSongs = approvedSongs,
                pendingSubmissions = pendingSubmissions,
                relatedPlaylists = relatedPlaylistsDeferred.await()
            )
        }

        if (ownerUid == null &&
            (accessSummary.workspaceMode == AppWorkspaceMode.ADMIN || accessSummary.workspaceMode == AppWorkspaceMode.EDITOR)
        ) {
            return@coroutineScope ProfileOverviewData(
                user = user,
                myPlaylists = emptyList(),
                recentSongs = emptyList(),
                recentArtists = emptyList()
            )
        }

        val isArtistProfile = AdminRole.ARTIST in accessSummary.adminRoles || user.managedArtistIds.isNotEmpty()
        if (isArtistProfile) {
            val linkedArtists = runCatching {
                val ownedByUid = firestore.collection(COL_ARTISTS)
                    .whereEqualTo("owner_uid", uid)
                    .get().await().documents.mapNotNull { it.toArtistSafe() }
                val missingIds = user.managedArtistIds.filter { mid -> ownedByUid.none { it.id == mid } }
                val byManagedIds = if (missingIds.isNotEmpty()) fetchArtistsByIds(missingIds) else emptyList()
                (ownedByUid + byManagedIds).distinctBy { it.id }
            }.getOrDefault(emptyList())
            val artistIds = (user.managedArtistIds + linkedArtists.map { it.id }).distinct().take(WHERE_IN_CHUNK)
            val primaryArtist = linkedArtists.firstOrNull()

            val songDocsDeferred = async {
                val bySubmitter = runCatching {
                    firestore.collection(COL_SONGS)
                        .whereEqualTo("submitted_by_uid", uid)
                        .limit(80).get().await().documents
                }.getOrDefault(emptyList())
                val byJunctionIds = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_SONG_ARTISTS)
                            .whereIn(FIELD_ARTIST_ID, artistIds)
                            .get().await().documents
                            .mapNotNull { it.getString(FIELD_SONG_ID)?.takeIf(String::isNotBlank) }
                            .distinct()
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byJunctionDocs = if (byJunctionIds.isNotEmpty()) {
                    byJunctionIds.chunked(WHERE_IN_CHUNK).flatMap { chunk ->
                        runCatching {
                            firestore.collection(COL_SONGS)
                                .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                                .get().await().documents
                        }.getOrDefault(emptyList())
                    }
                } else {
                    emptyList()
                }
                val byArtistApproved = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_SONGS)
                            .whereIn(FIELD_ARTIST_ID, artistIds)
                            .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                            .limit(80).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byArtistAll = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_SONGS)
                            .whereIn(FIELD_ARTIST_ID, artistIds)
                            .limit(80).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byArtistIdsArray = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_SONGS)
                            .whereArrayContainsAny("artist_ids", artistIds)
                            .limit(80).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byLegacyArtistArray = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_SONGS)
                            .whereArrayContainsAny("artistIds", artistIds)
                            .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                            .limit(80).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                (bySubmitter + byJunctionDocs + byArtistApproved + byArtistAll + byArtistIdsArray + byLegacyArtistArray)
                    .distinctBy { it.id }
            }
            val albumDocsDeferred = async {
                val bySubmitter = runCatching {
                    firestore.collection(COL_ALBUMS)
                        .whereEqualTo("submitted_by_uid", uid)
                        .limit(60).get().await().documents
                }.getOrDefault(emptyList())
                val byArtistApproved = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_ALBUMS)
                            .whereIn(FIELD_ARTIST_ID, artistIds)
                            .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                            .limit(60).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byArtistAll = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_ALBUMS)
                            .whereIn(FIELD_ARTIST_ID, artistIds)
                            .limit(60).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val byLegacyArtist = if (artistIds.isNotEmpty()) {
                    runCatching {
                        firestore.collection(COL_ALBUMS)
                            .whereIn("artistId", artistIds)
                            .limit(60).get().await().documents
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                (bySubmitter + byArtistApproved + byArtistAll + byLegacyArtist).distinctBy { it.id }
            }
            val artistPlaylistsDeferred = async<List<Playlist>> {
                runCatching {
                    val docs = firestore.collection(COL_PLAYLISTS)
                        .whereEqualTo(FIELD_OWNER_ID, uid)
                        .let { q -> if (ownerUid != null) q.whereEqualTo(FIELD_IS_PUBLIC, true) else q }
                        .get().await().documents
                    hydratePlaylists(docs.mapNotNull { it.toPlaylistSafe() })
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                }.getOrDefault(emptyList())
            }
            val allArtistSongs = hydrateSongs(
                songDocsDeferred.await().mapNotNull { it.toSongSafe() },
                includeUnapproved = (ownerUid == null)
            )
                .sortedByDescending { it.createdAt }
            val allArtistAlbums = hydrateAlbums(albumDocsDeferred.await().mapNotNull { it.toAlbumSafe() })
                .sortedByDescending { maxOf(it.releaseDate, it.createdAt) }
            val approvedSongs = allArtistSongs.filter { it.isPubliclyApproved }
            val approvedAlbums = allArtistAlbums.filter { it.isPubliclyApproved }

            val relatedPlaylistsDeferred = async<List<Playlist>> {
                val trackIds = approvedSongs.map { it.id }.toSet()
                if (trackIds.isEmpty()) return@async emptyList()
                runCatching {
                    val publicPlaylists = firestore.collection(COL_PLAYLISTS)
                        .whereEqualTo(FIELD_IS_PUBLIC, true)
                        .limit(80)
                        .get().await().documents
                        .mapNotNull { it.toPlaylistSafe() }
                        .filter { pl -> pl.songIds.any { it in trackIds } && pl.ownerId != uid }
                    hydratePlaylists(publicPlaylists)
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                }.getOrDefault(emptyList())
            }
            val pendingSubmissions = if (ownerUid == null) {
                (allArtistSongs.filter { !it.isPubliclyApproved }.map { song ->
                    CatalogSubmission(
                        id = song.id,
                        type = "song",
                        title = song.title,
                        publisherId = song.publisherId,
                        artistId = song.artistId,
                        artistName = song.artistName,
                        coverUrl = song.coverUrl,
                        audioUrl = song.audioUrl,
                        lyrics = song.lyrics,
                        moderationStatus = song.moderationStatus,
                        submittedByUid = song.submittedByUid,
                        reviewNote = song.reviewNote,
                        createdAt = song.createdAt
                    )
                } + allArtistAlbums.filter { !it.isPubliclyApproved }.map { album ->
                    val albumFallbackCover = album.coverUrl.ifBlank {
                        album.songIds.firstNotNullOfOrNull { sid ->
                            allArtistSongs.firstOrNull { it.id == sid && it.coverUrl.isNotBlank() }?.coverUrl
                        } ?: allArtistSongs.firstOrNull { it.albumId == album.id && it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                    }
                    CatalogSubmission(
                        id = album.id,
                        type = "album",
                        title = album.title,
                        publisherId = album.publisherId,
                        artistId = album.artistId,
                        artistName = album.artistName,
                        coverUrl = albumFallbackCover,
                        songIds = album.songIds,
                        moderationStatus = album.moderationStatus,
                        submittedByUid = album.submittedByUid,
                        reviewNote = album.reviewNote,
                        createdAt = album.createdAt
                    )
                }).sortedByDescending { it.createdAt }
            } else emptyList()

            val syncedUser = if (primaryArtist != null) {
                user.copy(
                    displayName = primaryArtist.name.ifBlank { user.displayName },
                    avatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        primaryArtist.avatarUrl,
                        user.avatarUrl
                    ),
                    managedArtistIds = artistIds
                )
            } else user.copy(managedArtistIds = artistIds)

            val artistFollowerCount = maxOf(
                followerCountDeferred?.await() ?: 0,
                linkedArtists.sumOf { it.followerCount.toInt() }
            )

            return@coroutineScope ProfileOverviewData(
                user = syncedUser,
                myPlaylists = artistPlaylistsDeferred.await(),
                recentSongs = emptyList(),
                recentArtists = emptyList(),
                followerCount = artistFollowerCount,
                followingUserCount = followingUserCountDeferred?.await() ?: 0,
                followingArtistCount = followingArtistCountDeferred?.await() ?: 0,
                publishedAlbums = approvedAlbums,
                publishedSongs = approvedSongs,
                pendingSubmissions = pendingSubmissions,
                relatedPlaylists = relatedPlaylistsDeferred.await(),
                linkedArtists = linkedArtists
            )
        }

        val recentSongs = if (recentIds != null) {
            val ids = (recentIds.await() + user.recentSongIds)
                .filter { it.isNotBlank() && !it.startsWith("local_") }
                .distinct()
                .take(MAX_RECENT_SONGS_LIMIT)
            fetchSongsByIds(ids)
        } else emptyList()
        val recentArtists = if (visibility.recentArtists) {
            fetchArtistsByIds(recentSongs.flatMap { it.resolvedArtistIds() }.distinct())
        } else emptyList()

        ProfileOverviewData(
            user = user,
            myPlaylists = playlists?.await().orEmpty(),
            recentSongs = recentSongs.takeIf { visibility.recentSongs }.orEmpty(),
            recentArtists = recentArtists,
            followerCount = followerCountDeferred?.await() ?: 0,
            followingUserCount = followingUserCountDeferred?.await() ?: 0,
            followingArtistCount = followingArtistCountDeferred?.await() ?: 0
        )
    }
    suspend fun loadProfileFollowIds(uid: String, followers: Boolean): List<String> {
        val ownerField = if (followers) TARGET_UID else FOLLOWER_UID
        val otherField = if (followers) FOLLOWER_UID else TARGET_UID
        val directIds = firestore.collection(USER_FOLLOWING_USERS).whereEqualTo(ownerField, uid)
            .limit(MAX_FOLLOW_LIST_LIMIT)
            .get()
            .await()
            .documents
            .mapNotNull { it.getString(otherField) }
        if (!followers) return directIds

        val pubFollowerIds = runCatching {
            val pubIds = firestore.collection(COL_PUBLISHERS)
                .whereEqualTo("representative_uid", uid)
                .get().await().documents.map { it.id }.take(WHERE_IN_CHUNK)
            if (pubIds.isEmpty()) emptyList() else {
                firestore.collection(COL_USER_FOLLOWING_PUBLISHERS)
                    .whereIn(FIELD_PUBLISHER_ID, pubIds)
                    .limit(MAX_FOLLOW_LIST_LIMIT)
                    .get().await().documents
                    .mapNotNull { it.getString(FIELD_USER_ID) }
            }
        }.getOrDefault(emptyList())

        val artistFollowerIds = runCatching {
            val artistIds = firestore.collection(COL_ARTISTS)
                .whereEqualTo("owner_uid", uid)
                .get().await().documents.map { it.id }.take(WHERE_IN_CHUNK)
            if (artistIds.isEmpty()) emptyList() else {
                firestore.collection(COL_USER_FOLLOWING_ARTISTS)
                    .whereIn(FIELD_ARTIST_ID, artistIds)
                    .limit(MAX_FOLLOW_LIST_LIMIT)
                    .get().await().documents
                    .mapNotNull { it.getString(FIELD_USER_ID) }
            }
        }.getOrDefault(emptyList())

        return (directIds + pubFollowerIds + artistFollowerIds)
            .filter { it.isNotBlank() && it != uid }
            .distinct()
    }

    suspend fun loadProfileFollowUsers(uid: String, followers: Boolean): List<User> {
        val memberUids = loadProfileFollowIds(uid, followers)
            .filter { it.isNotBlank() }
            .distinct()
        if (memberUids.isEmpty()) return emptyList()
        // Projection tối thiểu chỉ trả uid, display_name, avatar_url để bảo mật dữ liệu người dùng.
        val usersById = fetchByDocumentIds(COL_USERS, memberUids) { doc ->
            doc.toUserSafe()?.let { safe ->
                User(
                    uid = doc.id,
                    displayName = safe.displayName,
                    avatarUrl = safe.avatarUrl
                )
            }
        }
        return memberUids.mapNotNull { usersById[it] }.sortedBy { it.displayName }
    }

    suspend fun loadProfileFollowArtists(ownerUid: String): List<Artist> {
        val artistIds = firestore.collection(COL_USER_FOLLOWING_ARTISTS)
            .whereEqualTo(FIELD_USER_ID, ownerUid)
            .get()
            .await()
            .documents
            .mapNotNull { it.getString(FIELD_ARTIST_ID)?.takeIf(String::isNotBlank) }
            .distinct()
        if (artistIds.isEmpty()) return emptyList()
        return fetchByDocumentIds(COL_ARTISTS, artistIds) { it.toArtistSafe() }
            .values.sortedBy { it.name }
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
            fetchArtistsByIds(listOf(artistId), includeFollowerCount = true).firstOrNull()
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
        val artist = artistDeferred.await()
            ?: throw IllegalStateException(appLocaleManager.getString(R.string.playlist_err_artist_not_found))
        val user = userDeferred?.await() ?: guestUserFallback()

        val junctionSongs = fetchSongsByIds(songIdsFromJunctionDeferred.await())
        val legacySongs = hydrateSongs(songsByLegacyArrayDeferred.await())
        val songs = (junctionSongs + legacySongs)
            .distinctBy { it.id }
            .sortedByDescending { it.playCount }

        val albumsDeferred = async {
            hydrateAlbums(
                (albumsSnakeDeferred.await() + albumsLegacyDeferred.await()).distinctBy { it.id }
            ).sortedByDescending { it.releaseDate }
        }
        val artistSongIds = songs.map { it.id }.toSet()
        val relatedPlaylistsDeferred = async {
            loadRelatedPublicPlaylistsForArtist(artistId, artistSongIds)
        }

        val isFollowing = followingDeferred?.await() == true
        val favIds = (favIdsDeferred?.await().orEmpty() + user.favoriteSongIds).toSet()

        ArtistProfileData(
            artist = artist,
            topSongs = songs,
            albums = albumsDeferred.await(),
            relatedPlaylists = relatedPlaylistsDeferred.await(),
            isFollowing = isFollowing,
            favoriteSongIds = favIds
        )
    }

    suspend fun loadPublisherProfile(publisherId: String): PublisherProfileData = coroutineScope {
        val uid = currentUid()
        val pubDeferred = async {
            val freshPub = runCatching {
                firestore.collection(COL_PUBLISHERS).document(publisherId).get().await().toPublisherSafe()
            }.getOrNull() ?: catalogHydrator.fetchPublisherById(publisherId)
            val baseResolved = freshPub ?: throw IllegalStateException(
                appLocaleManager.getString(R.string.publisher_err_not_found)
            )
            val resolved = if (ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(baseResolved.logoUrl) &&
                baseResolved.representativeUid.isNotBlank()
            ) {
                val repAvatar = runCatching {
                    firestore.collection(COL_USERS)
                        .document(baseResolved.representativeUid.trim())
                        .get()
                        .await()
                        .let { doc -> doc.getString("avatar_url") ?: doc.getString("avatarUrl") }
                }.getOrNull()
                baseResolved.copy(
                    logoUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(baseResolved.logoUrl, repAvatar)
                )
            } else {
                baseResolved
            }
            val count = maxOf(
                resolved.followerCount,
                runCatching {
                    firestore.collection(COL_USER_FOLLOWING_PUBLISHERS)
                        .whereEqualTo(FIELD_PUBLISHER_ID, publisherId)
                        .count()
                        .get(AggregateSource.SERVER)
                        .await()
                        .count
                }.getOrDefault(0L)
            )
            resolved.copy(followerCount = count)
        }
        val userDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(COL_USERS).document(uid).get().await().toUserSafe() ?: User(uid = uid) }
        } else null
        val followingDeferred = if (uid.isNotBlank()) {
            async { isUserRelationPresent(COL_USER_FOLLOWING_PUBLISHERS, uid, FIELD_PUBLISHER_ID, publisherId) }
        } else null
        val favIdsDeferred = if (uid.isNotBlank()) {
            async { queryUserRelationIds(COL_USER_FAVORITE_SONGS, FIELD_SONG_ID, uid, FIELD_CREATED_AT).toSet() }
        } else null
        val songsDeferred = async {
            runCatching {
                val raw = firestore.collection(COL_SONGS)
                    .whereEqualTo(FIELD_PUBLISHER_ID, publisherId)
                    .get().await().documents
                    .mapNotNull { it.toSongSafe() }
                    .filter { it.isPubliclyApproved }
                hydrateSongs(raw).sortedByDescending { it.playCount }
            }.getOrDefault(emptyList())
        }
        val albumsDeferred = async {
            runCatching {
                val raw = firestore.collection(COL_ALBUMS)
                    .whereEqualTo(FIELD_PUBLISHER_ID, publisherId)
                    .get().await().documents
                    .mapNotNull { it.toAlbumSafe() }
                    .filter { it.isPubliclyApproved }
                hydrateAlbums(raw).sortedByDescending { maxOf(it.releaseDate, it.createdAt) }
            }.getOrDefault(emptyList())
        }

        val publisher = pubDeferred.await()
        val playlistsDeferred = async {
            runCatching {
                val ownerIds = listOfNotNull(
                    publisher.representativeUid.takeIf { it.isNotBlank() },
                    publisher.id.takeIf { it.isNotBlank() }
                ).distinct()
                if (ownerIds.isEmpty()) {
                    emptyList()
                } else {
                    val docs = firestore.collection(COL_PLAYLISTS)
                        .whereIn(FIELD_OWNER_ID, ownerIds.take(WHERE_IN_CHUNK))
                        .whereEqualTo(FIELD_IS_PUBLIC, true)
                        .get().await().documents
                    hydratePlaylists(docs.mapNotNull { it.toPlaylistSafe() })
                        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
                }
            }.getOrDefault(emptyList())
        }

        val user = userDeferred?.await() ?: guestUserFallback()
        val favIds = (favIdsDeferred?.await().orEmpty() + user.favoriteSongIds).toSet()
        PublisherProfileData(
            publisher = publisher,
            topSongs = songsDeferred.await(),
            albums = albumsDeferred.await(),
            playlists = playlistsDeferred.await(),
            isFollowing = followingDeferred?.await() == true,
            favoriteSongIds = favIds
        )
    }

    /** Tải playlist công khai liên quan theo `owner_id` và bảng nối `playlist_songs` thay vì quét mù 60 playlist. */
    private suspend fun loadRelatedPublicPlaylistsForArtist(
        artistId: String,
        artistSongIds: Set<String>
    ): List<Playlist> = coroutineScope {
        val ownerSnakeDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS)
                    .whereEqualTo(FIELD_OWNER_ID, artistId)
                    .limit(MAX_RELATED_PLAYLISTS.toLong())
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val ownerLegacyDeferred = async {
            runCatching {
                firestore.collection(COL_PLAYLISTS)
                    .whereEqualTo("ownerId", artistId)
                    .limit(MAX_RELATED_PLAYLISTS.toLong())
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toPlaylistSafe() }
            }.getOrDefault(emptyList())
        }
        val topSongIds = artistSongIds.take(MAX_ARTIST_SONG_PLAYLIST_PROBE)
        val junctionPlaylistIdsDeferred = if (topSongIds.isEmpty()) {
            null
        } else {
            async {
                topSongIds.chunked(WHERE_IN_CHUNK).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection(COL_PLAYLIST_SONGS)
                                .whereIn(FIELD_SONG_ID, chunk)
                                .limit(20)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.getString(FIELD_PLAYLIST_ID)?.trim() }
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten().filter { it.isNotBlank() }.distinct().take(MAX_RELATED_PLAYLISTS)
            }
        }
        val directOwned = (ownerSnakeDeferred.await() + ownerLegacyDeferred.await()).associateBy { it.id }
        val matchedIds = junctionPlaylistIdsDeferred?.await().orEmpty()
            .filterNot { it in directOwned || playlistSyncCoordinator.isDeleted(it) }
        val fetchedMatched = if (matchedIds.isNotEmpty()) {
            fetchByDocumentIds(COL_PLAYLISTS, matchedIds) { it.toPlaylistSafe() }.values
        } else {
            emptyList()
        }
        val candidates = (directOwned.values + fetchedMatched)
            .distinctBy { it.id }
            .filter { it.isPublic && !playlistSyncCoordinator.isDeleted(it.id) }
            .take(MAX_RELATED_PLAYLISTS)
        hydratePlaylists(candidates).filter { pl ->
            !playlistSyncCoordinator.isDeleted(pl.id) &&
                pl.isPublic &&
                (pl.ownerId == artistId || pl.songIds.any { it in artistSongIds })
        }
    }

    suspend fun createPlaylist(
        name: String,
        description: String = "",
        isPublic: Boolean = true,
        isCollaborative: Boolean = false
    ): Playlist {
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
            "category" to "user",
            FIELD_IS_PUBLIC to isPublic,
            "is_collaborative" to isCollaborative,
            "last_edited_by" to uid,
            FIELD_CREATED_AT to now,
            FIELD_UPDATED_AT to now
        )
        docRef.set(payload).await()
        invalidateOverviewCache()
        val created = Playlist(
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
        playlistSyncCoordinator.notifyPlaylistUpserted(created)
        return created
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
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()

        val created = Playlist(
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
        playlistSyncCoordinator.notifyPlaylistUpserted(created)
        return created
    }

    suspend fun updatePlaylist(
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean,
        coverUrl: String? = null
    ) {
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
    }

    suspend fun deletePlaylist(playlistId: String) {
        val cleanId = playlistId.trim()
        require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.playlist_err_missing_id) }
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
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

    suspend fun loadSongPickerCatalog(): List<Song> = fetchApprovedCatalogSongs()

    private suspend fun fetchApprovedCatalogSongs(limit: Long = CATALOG_SONG_LIMIT): List<Song> {
        catalogCacheStore.readSongsIfFresh(CatalogCacheStore.KEY_APPROVED_CATALOG_SONGS, APPROVED_CATALOG_TTL_MS)
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        catalogCacheStore.readSongsIfFresh(CatalogCacheStore.KEY_HOME_SONGS, APPROVED_CATALOG_TTL_MS)
            ?.takeIf { it.size >= 20 }
            ?.let { return it }

        val rawSongs = firestore.collection(COL_SONGS)
            .limit(limit)
            .get()
            .await()
            .documents
            .mapNotNull { doc ->
                doc.toSongSafe()?.takeIf { it.isPubliclyApproved }
            }
        val hydrated = hydrateSongs(rawSongs)
        if (hydrated.isNotEmpty()) {
            runCatching {
                catalogCacheStore.saveSongs(CatalogCacheStore.KEY_APPROVED_CATALOG_SONGS, hydrated)
            }
        }
        return hydrated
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

        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
        if (existing.ownerId.isNotBlank() && existing.ownerId != uid) {
            val actorName = AppNotificationTriggers.resolveDisplayName(firestore, auth, uid, appLocaleManager)
            val firstTitle = songsToAdd.firstOrNull()?.title?.trim().orEmpty().ifBlank { "Bài hát mới" }
            val plName = existing.name.trim().ifBlank { "Playlist" }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = existing.ownerId,
                request = PushNavigationRequest(
                    notificationId = "collab_track_${playlistId}_${songsToAdd.first().id}_$uid",
                    category = PushNotificationCategory.SOCIAL,
                    title = appLocaleManager.getString(R.string.notif_collab_track_title, plName),
                    body = appLocaleManager.getString(R.string.notif_collab_track_body, actorName, firstTitle),
                    playlistId = playlistId,
                    songId = songsToAdd.first().id,
                    actorUid = uid
                ),
                source = FirestoreSchema.NotificationSources.SOCIAL
            )
        }
        return songsToAdd.size
    }

    suspend fun removeSongFromPlaylist(playlistId: String, songId: String) {
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
    }

    suspend fun reorderSongsInPlaylist(
        playlistId: String,
        reorderedSongIds: List<String>,
        expectedVersion: Long
    ) {
        val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
    }

    suspend fun joinCollaborativePlaylistIfEligible(playlistId: String): Boolean {
        val uid = currentUid()
        if (uid.isBlank() || playlistId.isBlank()) return false
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
        if (existing.ownerId.isNotBlank() && existing.ownerId != uid) {
            val actorName = AppNotificationTriggers.resolveDisplayName(firestore, auth, uid, appLocaleManager)
            val plName = existing.name.trim().ifBlank { "Playlist" }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = existing.ownerId,
                request = PushNavigationRequest(
                    notificationId = "collab_joined_${playlistId}_$uid",
                    category = PushNotificationCategory.SOCIAL,
                    title = appLocaleManager.getString(R.string.notif_collab_added_title),
                    body = appLocaleManager.getString(R.string.notif_collab_added_body, actorName, plName),
                    playlistId = playlistId,
                    actorUid = uid,
                    targetRoute = AppDestination.PlaylistDetail.createRoute(playlistId)
                ),
                source = FirestoreSchema.NotificationSources.SOCIAL
            )
        }
        return true
    }

    suspend fun updateMemberRole(
        playlistId: String,
        memberUid: String,
        newRole: PlaylistRole
    ) {
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
        if (memberUid.isNotBlank() && memberUid != uid) {
            val actorName = AppNotificationTriggers.resolveDisplayName(firestore, auth, uid, appLocaleManager)
            val plName = existing.name.trim().ifBlank { "Playlist" }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = memberUid,
                request = PushNavigationRequest(
                    notificationId = "collab_role_${playlistId}_$memberUid",
                    category = PushNotificationCategory.SOCIAL,
                    title = appLocaleManager.getString(R.string.notif_collab_added_title),
                    body = appLocaleManager.getString(R.string.notif_collab_added_body, actorName, plName),
                    playlistId = playlistId,
                    actorUid = uid,
                    targetRoute = AppDestination.PlaylistDetail.createRoute(playlistId, isCollabInvite = true)
                ),
                source = FirestoreSchema.NotificationSources.SOCIAL
            )
        }
    }

    suspend fun removeMember(playlistId: String, memberUid: String) {
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        invalidateOverviewCache()
        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
    }

    suspend fun toggleSavePlaylist(playlistId: String, currentlySaved: Boolean): Boolean {
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
        accessControlManager.requireSessionFresh(AppPermission.SOCIAL_INTERACT)
        val uid = currentUid()
        val nowFollowing = toggleUserRelationDoc(
            collection = COL_USER_FOLLOWING_ARTISTS,
            uid = uid,
            targetField = FIELD_ARTIST_ID,
            targetId = artistId,
            currentlyExists = currentlyFollowing
        )
        if (nowFollowing) {
            AppNotificationTriggers.notifyArtistOwnerOnFollow(
                firestore = firestore,
                auth = auth,
                userNotificationRepository = userNotificationRepository,
                appLocaleManager = appLocaleManager,
                followerUid = uid,
                artistId = artistId
            )
        }
        return nowFollowing
    }

    suspend fun toggleFollowPublisher(publisherId: String, currentlyFollowing: Boolean): Boolean {
        accessControlManager.requireSessionFresh(AppPermission.SOCIAL_INTERACT)
        val uid = currentUid()
        val nowFollowing = toggleUserRelationDoc(
            collection = COL_USER_FOLLOWING_PUBLISHERS,
            uid = uid,
            targetField = FIELD_PUBLISHER_ID,
            targetId = publisherId,
            currentlyExists = currentlyFollowing
        )
        if (nowFollowing) {
            AppNotificationTriggers.notifyPublisherOwnerOnFollow(
                firestore = firestore,
                auth = auth,
                userNotificationRepository = userNotificationRepository,
                appLocaleManager = appLocaleManager,
                followerUid = uid,
                publisherId = publisherId
            )
        }
        return nowFollowing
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
        invalidateOverviewCache()
        if (collection == COL_USER_SAVED_PLAYLISTS) {
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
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
        val queryLimit = if (collection == COL_USER_RECENT_PLAYS) {
            RECENT_PLAYS_QUERY_LIMIT
        } else {
            DEFAULT_RELATION_QUERY_LIMIT
        }
        firestore.collection(collection)
            .whereEqualTo(FIELD_USER_ID, uid)
            .limit(queryLimit)
            .get()
            .await()
            .documents
            .sortedByDescending { it.get(orderField).toEpochMillis() }
            .mapNotNull { doc -> doc.getString(targetField)?.takeIf { it.isNotBlank() } }
            .distinct()
    }.getOrDefault(emptyList())

    suspend fun fetchSongsByIds(
        ids: List<String>,
        includeUnapproved: Boolean = false
    ): List<Song> {
        val cleanIds = ids.filter { it.isNotBlank() && !it.startsWith("local_") }.distinct()
        if (cleanIds.isEmpty()) return emptyList()
        val cachedSongs = runCatching {
            (catalogCacheStore.readSongsIfFresh(CatalogCacheStore.KEY_HOME_SONGS, APPROVED_CATALOG_TTL_MS).orEmpty() +
                catalogCacheStore.readSongsIfFresh(CatalogCacheStore.KEY_DISCOVER_CHART, APPROVED_CATALOG_TTL_MS).orEmpty() +
                catalogCacheStore.readSongsIfFresh(CatalogCacheStore.KEY_APPROVED_CATALOG_SONGS, APPROVED_CATALOG_TTL_MS).orEmpty())
                .filter { it.id.isNotBlank() && (includeUnapproved || it.isPubliclyApproved) }
                .associateBy { it.id }
                .toMutableMap()
        }.getOrDefault(mutableMapOf())
        cleanIds.forEach { id ->
            if (id !in cachedSongs) {
                catalogHydrator.cachedApprovedSong(id)?.let { cachedSongs[id] = it }
            }
        }
        val missingIds = cleanIds.filterNot { it in cachedSongs }
        val fetchedMap = if (missingIds.isNotEmpty()) {
            val rawMap = fetchByDocumentIds(COL_SONGS, missingIds) { it.toSongSafe() }
            val orderedRaw = missingIds.mapNotNull { rawMap[it] }
            hydrateSongs(orderedRaw, includeUnapproved = includeUnapproved).associateBy { it.id }
        } else {
            emptyMap()
        }
        val combined = cachedSongs + fetchedMap
        return ids.mapNotNull { combined[it] }
    }

    private suspend fun fetchAlbumsByIds(ids: List<String>): List<Album> {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return emptyList()
        val rawMap = fetchByDocumentIds(COL_ALBUMS, cleanIds) { it.toAlbumSafe() }
        val orderedRaw = cleanIds.mapNotNull { rawMap[it] }
        val hydratedMap = hydrateAlbums(orderedRaw).associateBy { it.id }
        return ids.mapNotNull { hydratedMap[it] }
    }

    private suspend fun fetchArtistsByIds(
        ids: List<String>,
        includeFollowerCount: Boolean = false
    ): List<Artist> = coroutineScope {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyList()
        val artistMap = catalogHydrator.fetchArtistsByIds(cleanIds)
        if (!includeFollowerCount) {
            return@coroutineScope ids.mapNotNull { artistMap[it] }
        }
        val countsById = cleanIds.map { artistId ->
            async {
                val existingCount = artistMap[artistId]?.followerCount ?: 0L
                val count = if (existingCount > 0L) {
                    existingCount
                } else {
                    runCatching {
                        firestore.collection(COL_USER_FOLLOWING_ARTISTS)
                            .whereEqualTo(FIELD_ARTIST_ID, artistId)
                            .count()
                            .get(AggregateSource.SERVER)
                            .await()
                            .count
                    }.getOrDefault(0L)
                }
                artistId to count
            }
        }.awaitAll().toMap()

        ids.mapNotNull { id ->
            artistMap[id]?.let { artist ->
                val resolvedCount = countsById[id] ?: artist.followerCount
                if (resolvedCount != artist.followerCount) artist.copy(followerCount = resolvedCount) else artist
            }
        }
    }

    private suspend fun hydrateSongs(
        songs: List<Song>,
        includeUnapproved: Boolean = false
    ): List<Song> {
        if (songs.isEmpty()) return emptyList()
        return catalogHydrator.hydrateSongs(songs, includeUnapproved = includeUnapproved)
    }

    private suspend fun hydrateAlbums(albums: List<Album>): List<Album> = coroutineScope {
        if (albums.isEmpty()) return@coroutineScope emptyList()
        val artistIds = albums.mapNotNull { it.artistId.takeIf(String::isNotBlank) }.distinct()
        val publisherIds = albums.mapNotNull { it.publisherId.trim().takeIf(String::isNotBlank) }.distinct()
        val albumIds = albums.mapNotNull { it.id.takeIf(String::isNotBlank) }.distinct()

        val artistsDeferred = async {
            if (artistIds.isNotEmpty()) {
                catalogHydrator.fetchArtistsByIds(artistIds)
            } else {
                emptyMap()
            }
        }
        val publishersDeferred = async {
            if (publisherIds.isNotEmpty()) {
                catalogHydrator.fetchPublishersByIds(publisherIds)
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
                        val sortedDocs = docs.sortedBy { (it.get("track_number") as? Number)?.toInt() ?: Int.MAX_VALUE }
                        sortedDocs.map { it.id } to sortedDocs.firstNotNullOfOrNull { doc ->
                            (doc.getString("cover_url") ?: doc.getString("coverUrl"))?.trim()?.takeIf { it.isNotBlank() }
                        }.orEmpty()
                    }
            } else {
                emptyMap()
            }
        }

        val artistMap = artistsDeferred.await()
        val publisherMap = publishersDeferred.await()
        val songsMetaByAlbum = songsByAlbumDeferred.await()

        val fallbackArtist = appLocaleManager.getString(R.string.common_artist)
        val appName = appLocaleManager.getString(R.string.app_name)
        albums.map { album ->
            val resolvedArtistName = album.artistName.ifBlank {
                artistMap[album.artistId]?.name.orEmpty()
            }.ifBlank { fallbackArtist }
            val (fetchedSongIds, firstTrackCover) = songsMetaByAlbum[album.id] ?: (emptyList<String>() to "")
            val resolvedSongIds = fetchedSongIds.takeIf { it.isNotEmpty() } ?: album.songIds
            val resolvedCoverUrl = album.coverUrl.ifBlank { firstTrackCover }
            val resolvedPublisher = CatalogHydrator.resolveAlbumPublisher(
                publisherId = album.publisherId,
                existing = album.publisher,
                fetched = publisherMap[album.publisherId.trim()],
                appName = appName
            )
            album.copy(
                artistName = resolvedArtistName,
                coverUrl = resolvedCoverUrl,
                songIds = resolvedSongIds,
                publisher = resolvedPublisher
            )
        }
    }

    private fun orderedSongIds(docs: List<DocumentSnapshot>): List<String> =
        docs.sortedWith(
            compareBy<DocumentSnapshot> { (it.get("position") as? Number)?.toInt() ?: Int.MAX_VALUE }
                .thenBy { it.get("added_at").toEpochMillis() }
        ).mapNotNull { it.getString(FIELD_SONG_ID)?.takeIf(String::isNotBlank) }.distinct()

    private fun memberRolesByUid(docs: List<DocumentSnapshot>): Map<String, String> =
        buildMap {
            for (doc in docs) {
                val memberUid = doc.getString(FIELD_USER_ID)?.trim().orEmpty()
                val role = doc.getString("member_role")?.trim()?.lowercase().orEmpty()
                if (memberUid.isNotBlank() && role.isNotBlank()) {
                    put(memberUid, role)
                }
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
                    orderedSongIds(docs)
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
                    memberRolesByUid(docs)
                }
        }

        val ownersMap = ownersDeferred.await()
        val songsMap = playlistSongsDeferred.await()
        val membersMap = playlistMembersDeferred.await()

        val appName = appLocaleManager.getString(R.string.app_name)
        playlists.map { playlist ->
            val merged = playlist.withMergedMemberRoles(membersMap[playlist.id].orEmpty())
            val resolvedSongIds = songsMap[playlist.id]?.takeIf { it.isNotEmpty() } ?: merged.songIds
            val resolvedOwnerName = CatalogHydrator.resolvePlaylistDisplayOwnerName(
                playlist = merged,
                fetchedOwnerDisplayName = ownersMap[merged.ownerId]?.displayName.orEmpty(),
                appName = appName
            )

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

    /**
     * Đồng bộ ảnh bìa và phụ đề cho banner liên kết của Editor trên trang Profile giống HomeScreen.
     */
    private suspend fun hydrateEditorBanners(banners: List<HomeBanner>): List<HomeBanner> = coroutineScope {
        val linked = banners.filter { !it.isNewsBanner && !it.isPremiumBanner && it.targetId.isNotBlank() }
        if (linked.isEmpty()) return@coroutineScope banners

        suspend fun fetchDocsByIds(collection: String, ids: List<String>): Map<String, DocumentSnapshot> =
            ids.distinct().chunked(WHERE_IN_CHUNK).map { chunk ->
                async {
                    runCatching {
                        firestore.collection(collection)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().associateBy { it.id }

        val albumIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_ALBUM }.map { it.targetId.trim() }
        val artistIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_ARTIST }.map { it.targetId.trim() }
        val playlistIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_PLAYLIST }.map { it.targetId.trim() }
        val songIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_SONG }.map { it.targetId.trim() }

        val albumsDef = async { fetchDocsByIds(COL_ALBUMS, albumIds) }
        val artistsDef = async { catalogHydrator.fetchArtistsByIds(artistIds) }
        val playlistsDef = async { fetchDocsByIds(COL_PLAYLISTS, playlistIds) }
        val songsDef = async { catalogHydrator.fetchApprovedSongsByIds(songIds).associateBy { it.id } }

        val albumDocs = albumsDef.await()
        val parsedAlbums = albumDocs.mapValues { (_, doc) -> doc.toAlbumSafe() }
        val albumArtistIds = parsedAlbums.values
            .filterNotNull()
            .filter { it.artistName.isBlank() && it.artistId.isNotBlank() }
            .map { it.artistId.trim() }
        val baseArtists = artistsDef.await()
        val missingArtistIds = albumArtistIds.filter { it !in baseArtists }.distinct()
        val artistsById = if (missingArtistIds.isEmpty()) {
            baseArtists
        } else {
            baseArtists + catalogHydrator.fetchArtistsByIds(missingArtistIds)
        }
        val parsedPlaylists = playlistsDef.await().mapValues { (_, doc) -> doc.toPlaylistSafe() }
        val songsById = songsDef.await()

        val blankCoverPlaylistIds = parsedPlaylists.values
            .filterNotNull()
            .filter { it.coverUrl.isBlank() }
            .map { it.id }
        val playlistFallbackCovers = if (blankCoverPlaylistIds.isNotEmpty()) {
            val playlistSongIds = runCatching {
                catalogHydrator.fetchPlaylistSongIds(blankCoverPlaylistIds)
            }.getOrDefault(emptyMap())
            val firstIds = blankCoverPlaylistIds.mapNotNull { pid ->
                playlistSongIds[pid]?.firstOrNull()?.takeIf(String::isNotBlank)
                    ?: parsedPlaylists[pid]?.songIds?.firstOrNull()?.takeIf(String::isNotBlank)
            }.distinct()
            val firstSongs = runCatching { catalogHydrator.fetchApprovedSongsByIds(firstIds) }
                .getOrDefault(emptyList())
                .associateBy { it.id }
            blankCoverPlaylistIds.associateWith { pid ->
                val orderedIds = playlistSongIds[pid].orEmpty().ifEmpty { parsedPlaylists[pid]?.songIds.orEmpty() }
                orderedIds.firstNotNullOfOrNull { sid -> firstSongs[sid]?.coverUrl?.takeIf(String::isNotBlank) }.orEmpty()
            }
        } else {
            emptyMap()
        }

        banners.map { banner ->
            if (banner.isNewsBanner || banner.isPremiumBanner) return@map banner
            val tid = banner.targetId.trim()
            val album = parsedAlbums[tid]
            val targetImage = when (banner.normalizedTargetType) {
                HomeBanner.TARGET_ALBUM -> album?.coverUrl.orEmpty()
                HomeBanner.TARGET_ARTIST -> ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(artistsById[tid]?.avatarUrl)
                HomeBanner.TARGET_PLAYLIST -> {
                    val direct = parsedPlaylists[tid]?.coverUrl.orEmpty()
                    direct.ifBlank { playlistFallbackCovers[tid].orEmpty() }
                }
                HomeBanner.TARGET_SONG -> songsById[tid]?.coverUrl.orEmpty()
                else -> ""
            }
            val fallbackSubtitle = if (banner.subtitle.isNotBlank()) {
                banner.subtitle
            } else {
                when (banner.normalizedTargetType) {
                    HomeBanner.TARGET_ALBUM -> album?.artistName?.takeIf { it.isNotBlank() }
                        ?: artistsById[album?.artistId.orEmpty()]?.name.orEmpty()
                    HomeBanner.TARGET_ARTIST -> artistsById[tid]?.name.orEmpty()
                    HomeBanner.TARGET_PLAYLIST -> parsedPlaylists[tid]?.ownerName.orEmpty()
                    HomeBanner.TARGET_SONG -> songsById[tid]?.artistName.orEmpty()
                    else -> ""
                }
            }
            banner.copy(
                imageUrl = targetImage.ifBlank { banner.imageUrl },
                subtitle = fallbackSubtitle
            )
        }
    }

    private companion object {
        const val WHERE_IN_CHUNK = 10
        const val CATALOG_SONG_LIMIT = 200L
        const val APPROVED_CATALOG_TTL_MS = 15L * 60_000L
        const val LIBRARY_OVERVIEW_TTL_MS = 2L * 60_000L
        const val MAX_RECENT_SONGS_LIMIT = 30
        const val MAX_FOLLOW_LIST_LIMIT = 200L
        const val MAX_RELATED_PLAYLISTS = 15
        const val MAX_ARTIST_SONG_PLAYLIST_PROBE = 20
        const val MAX_BATCH_SONG_WRITES = 400

        const val COL_USERS = "users"
        const val COL_SONGS = "songs"
        const val COL_SONG_ARTISTS = "song_artists"
        const val COL_SONG_AUDIO_TIERS = "song_audio_tiers"
        const val COL_ALBUMS = "albums"
        const val COL_ARTISTS = "artists"
        const val COL_PUBLISHERS = "publishers"
        const val COL_PLAYLISTS = "playlists"
        const val COL_PLAYLIST_SONGS = "playlist_songs"
        const val COL_PLAYLIST_MEMBERS = "playlist_members"
        const val COL_USER_FAVORITE_SONGS = "user_favorite_songs"
        const val COL_USER_RECENT_PLAYS = "user_recent_plays"
        const val COL_USER_FOLLOWING_ARTISTS = "user_following_artists"
        const val COL_USER_FOLLOWING_PUBLISHERS = "user_following_publishers"
        const val COL_USER_SAVED_ALBUMS = "user_saved_albums"
        const val COL_USER_SAVED_PLAYLISTS = "user_saved_playlists"

        const val FIELD_USER_ID = "user_id"
        const val FIELD_SONG_ID = "song_id"
        const val FIELD_ALBUM_ID = "album_id"
        const val FIELD_ARTIST_ID = "artist_id"
        const val FIELD_PUBLISHER_ID = "publisher_id"
        const val FIELD_PLAYLIST_ID = "playlist_id"
        const val FIELD_OWNER_ID = "owner_id"
        const val FIELD_IS_PUBLIC = "is_public"
        const val FIELD_CREATED_AT = "created_at"
        const val FIELD_UPDATED_AT = "updated_at"
        const val FIELD_PLAYED_AT = "played_at"

        const val DEFAULT_RELATION_QUERY_LIMIT = 200L
        const val RECENT_PLAYS_QUERY_LIMIT = 50L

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

internal suspend fun resolvePlaylistSongs(
    ids: List<String>,
    cached: Map<String, Song>,
    fetch: suspend (List<String>) -> List<Song>
): List<Song> {
    val missing = ids.distinct().filterNot(cached::containsKey)
    val loaded = if (missing.isEmpty()) emptyMap() else fetch(missing).associateBy { it.id }
    return ids.mapNotNull { cached[it] ?: loaded[it] }
}

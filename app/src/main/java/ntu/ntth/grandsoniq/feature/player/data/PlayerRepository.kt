package ntu.ntth.grandsoniq.feature.player.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.common.PlaylistSyncCoordinator
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections as FirestoreCollections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistMemberFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.notifications.AppNotificationTriggers
import ntu.ntth.grandsoniq.core.notifications.UserNotificationRepository
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import javax.inject.Inject
import javax.inject.Singleton

data class SongCredits(
    val artists: List<Artist> = emptyList(),
    val artistCredits: List<SongArtistCredit> = emptyList(),
    val publisher: Publisher? = null
)

/**
 * Contract dữ liệu cho Luồng 4 (chi tiết bài hát, yêu thích, lịch sử nghe, thêm vào playlist, Autoplay).
 */
interface PlayerRepository {
    suspend fun getSongById(songId: String): Result<Song>
    fun observeFavoriteSongIds(): Flow<Set<String>>
    suspend fun toggleFavoriteSong(songId: String): Result<Boolean>
    fun observeFollowingArtistIds(): Flow<Set<String>>
    fun observeFollowingPublisherIds(): Flow<Set<String>> = emptyFlow()
    suspend fun getCreditsForSong(song: Song): Result<SongCredits>
    suspend fun getArtistsForSong(song: Song): Result<List<Artist>> = getCreditsForSong(song).map { it.artists }
    suspend fun toggleFollowArtist(artistId: String): Result<Boolean>
    suspend fun toggleFollowPublisher(publisherId: String): Result<Boolean> = Result.success(false)
    suspend fun incrementPlayCount(songId: String)
    suspend fun recordRecentSong(songId: String)
    suspend fun syncListeningPresence(
        isPrivateListening: Boolean,
        songId: String?,
        songTitle: String?,
        artistName: String?
    ) {}
    suspend fun loadEditablePlaylists(): Result<List<Playlist>>
    suspend fun addSongToPlaylist(playlistId: String, songId: String): Result<Boolean>
    suspend fun addSongsToPlaylist(playlistId: String, songIds: List<String>): Result<Int>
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
class PlayerRepositoryImpl private constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val accessControlManager: AccessControlManager,
    private val catalogHydrator: CatalogHydrator,
    private val catalogCacheStore: CatalogCacheStore,
    private val playlistSyncCoordinator: PlaylistSyncCoordinator,
    private val appLocaleManager: AppLocaleManager,
    private val userNotificationRepository: UserNotificationRepository?,
    @Suppress("UNUSED_PARAMETER") internalMarker: Unit
) : PlayerRepository {

    @Inject
    constructor(
        firestore: FirebaseFirestore,
        auth: FirebaseAuth,
        accessControlManager: AccessControlManager,
        catalogHydrator: CatalogHydrator,
        catalogCacheStore: CatalogCacheStore,
        playlistSyncCoordinator: PlaylistSyncCoordinator,
        appLocaleManager: AppLocaleManager,
        userNotificationRepository: UserNotificationRepository
    ) : this(
        firestore = firestore,
        auth = auth,
        accessControlManager = accessControlManager,
        catalogHydrator = catalogHydrator,
        catalogCacheStore = catalogCacheStore,
        playlistSyncCoordinator = playlistSyncCoordinator,
        appLocaleManager = appLocaleManager,
        userNotificationRepository = userNotificationRepository,
        internalMarker = Unit
    )

    internal constructor(
        firestore: FirebaseFirestore,
        auth: FirebaseAuth,
        accessControlManager: AccessControlManager,
        catalogHydrator: CatalogHydrator,
        catalogCacheStore: CatalogCacheStore,
        playlistSyncCoordinator: PlaylistSyncCoordinator,
        appLocaleManager: AppLocaleManager
    ) : this(
        firestore = firestore,
        auth = auth,
        accessControlManager = accessControlManager,
        catalogHydrator = catalogHydrator,
        catalogCacheStore = catalogCacheStore,
        playlistSyncCoordinator = playlistSyncCoordinator,
        appLocaleManager = appLocaleManager,
        userNotificationRepository = null,
        internalMarker = Unit
    )

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sharedFavoriteSongIdsFlow: Flow<Set<String>> = observeUserRelationIds(
        collection = FirestoreCollections.USER_FAVORITE_SONGS,
        targetField = LibraryRelationFields.SONG_ID
    )
        .distinctUntilChanged()
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
            replay = 1
        )

    private val sharedFollowingArtistIdsFlow: Flow<Set<String>> = observeUserRelationIds(
        collection = FirestoreCollections.USER_FOLLOWING_ARTISTS,
        targetField = LibraryRelationFields.ARTIST_ID
    )
        .distinctUntilChanged()
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
            replay = 1
        )

    private val sharedFollowingPublisherIdsFlow: Flow<Set<String>> = observeUserRelationIds(
        collection = FirestoreCollections.USER_FOLLOWING_PUBLISHERS,
        targetField = LibraryRelationFields.PUBLISHER_ID
    )
        .distinctUntilChanged()
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
            replay = 1
        )

    private val activeUid: String?
        get() = auth.currentUser?.uid

    override suspend fun getSongById(songId: String): Result<Song> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = firestore.collection(FirestoreCollections.SONGS)
                .document(songId)
                .get()
                .await()
            val raw = doc.toSongSafe() ?: error(appLocaleManager.getString(R.string.player_err_song_not_found))
            catalogHydrator.hydrateSongs(listOf(raw), includeUnapproved = true).firstOrNull() ?: raw
        }
    }

    override fun observeFavoriteSongIds(): Flow<Set<String>> = sharedFavoriteSongIdsFlow

    override suspend fun toggleFavoriteSong(songId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val colRef = firestore.collection(FirestoreCollections.USER_FAVORITE_SONGS)
                val docRef = colRef.document(FirestoreSchema.compositeId(uid, songId))
                // Truy vấn collection trước để không lỗi PERMISSION_DENIED khi docId chưa tồn tại trên rules cũ.
                val matchingDocs = runCatching {
                    colRef.whereEqualTo(LibraryRelationFields.USER_ID, uid)
                        .whereEqualTo(LibraryRelationFields.SONG_ID, songId)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
                val exists = matchingDocs.any { it.id == docRef.id } || runCatching {
                    docRef.get().await().exists()
                }.getOrDefault(false)
                if (exists || matchingDocs.isNotEmpty()) {
                    val batch = firestore.batch()
                    batch.delete(docRef)
                    matchingDocs.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                    false
                } else {
                    docRef.set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.SONG_ID to songId,
                            LibraryRelationFields.CREATED_AT to Timestamp.now()
                        )
                    ).await()
                    true
                }
            }
        }

    override fun observeFollowingArtistIds(): Flow<Set<String>> = sharedFollowingArtistIdsFlow

    override fun observeFollowingPublisherIds(): Flow<Set<String>> = sharedFollowingPublisherIdsFlow

    private fun observeUserRelationIds(
        collection: String,
        targetField: String
    ): Flow<Set<String>> = callbackFlow {
        var activeRegistration: ListenerRegistration? = null
        var currentObservedUid: String? = null

        fun attachFor(uid: String?) {
            if (uid == currentObservedUid && (uid.isNullOrBlank() || activeRegistration != null)) return
            activeRegistration?.remove()
            activeRegistration = null
            currentObservedUid = uid
            if (uid.isNullOrBlank()) {
                trySend(emptySet())
                return
            }
            activeRegistration = firestore.collection(collection)
                .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                .limit(MAX_USER_RELATION_LISTENER_LIMIT)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    val ids = snapshot?.documents
                        ?.sortedByDescending { it.get(LibraryRelationFields.CREATED_AT).toEpochMillis() }
                        ?.mapNotNull { it.getString(targetField)?.trim()?.takeIf(String::isNotBlank) }
                        ?.toSet()
                        ?: emptySet()
                    trySend(ids)
                }
        }

        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            attachFor(firebaseAuth.currentUser?.uid)
        }
        attachFor(activeUid)
        auth.addAuthStateListener(authListener)

        awaitClose {
            auth.removeAuthStateListener(authListener)
            activeRegistration?.remove()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun getCreditsForSong(song: Song): Result<SongCredits> =
        withContext(Dispatchers.IO) {
            runCatching {
                coroutineScope {
                    val publisherDeferred = async {
                        val embedded = song.publisher
                        val targetPublisherId = song.publisherId.trim()
                        if (targetPublisherId.isNotBlank()) {
                            catalogHydrator.fetchPublisherById(targetPublisherId) ?: embedded
                        } else {
                            null
                        }
                    }
                    val freshCredits = if (song.id.isNotBlank() && !song.id.startsWith("local_")) {
                        catalogHydrator.fetchSongArtistCredits(song.id)
                    } else {
                        emptyList()
                    }
                    val effectiveCredits = freshCredits.ifEmpty { song.resolvedArtistCredits() }
                    val resolvedArtistIds = effectiveCredits.map { it.artistId }
                        .ifEmpty { song.resolvedArtistIds() }
                        .distinct()
                    val artistsById = catalogHydrator.fetchArtistsByIds(resolvedArtistIds)
                    val effectiveSong = if (resolvedArtistIds.isNotEmpty()) {
                        song.copy(artistIds = resolvedArtistIds, artistCredits = effectiveCredits)
                    } else {
                        song
                    }
                    SongCredits(
                        artists = mergeResolvedArtists(effectiveSong, artistsById),
                        artistCredits = effectiveCredits,
                        publisher = publisherDeferred.await()
                    )
                }
            }
        }

    override suspend fun toggleFollowArtist(artistId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(artistId.isNotBlank()) { appLocaleManager.getString(R.string.player_err_artist_missing) }
                accessControlManager.requireSessionFresh(AppPermission.SOCIAL_INTERACT)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val linkRef = firestore.collection(FirestoreCollections.USER_FOLLOWING_ARTISTS)
                    .document(FirestoreSchema.compositeId(uid, artistId))
                val currentlyFollowing = runCatching {
                    linkRef.get().await().exists()
                }.getOrDefault(false)
                if (currentlyFollowing) {
                    linkRef.delete().await()
                } else {
                    linkRef.set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.ARTIST_ID to artistId,
                            LibraryRelationFields.CREATED_AT to FieldValue.serverTimestamp()
                        )
                    ).await()
                    AppNotificationTriggers.notifyArtistOwnerOnFollow(
                        firestore = firestore,
                        auth = auth,
                        userNotificationRepository = userNotificationRepository,
                        appLocaleManager = appLocaleManager,
                        followerUid = uid,
                        artistId = artistId
                    )
                }
                !currentlyFollowing
            }
        }

    override suspend fun toggleFollowPublisher(publisherId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(publisherId.isNotBlank()) { appLocaleManager.getString(R.string.publisher_err_not_found) }
                accessControlManager.requireSessionFresh(AppPermission.SOCIAL_INTERACT)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val linkRef = firestore.collection(FirestoreCollections.USER_FOLLOWING_PUBLISHERS)
                    .document(FirestoreSchema.compositeId(uid, publisherId))
                val currentlyFollowing = runCatching {
                    linkRef.get().await().exists()
                }.getOrDefault(false)
                if (currentlyFollowing) {
                    linkRef.delete().await()
                } else {
                    linkRef.set(
                        mapOf(
                            LibraryRelationFields.USER_ID to uid,
                            LibraryRelationFields.PUBLISHER_ID to publisherId,
                            LibraryRelationFields.CREATED_AT to FieldValue.serverTimestamp()
                        )
                    ).await()
                    AppNotificationTriggers.notifyPublisherOwnerOnFollow(
                        firestore = firestore,
                        auth = auth,
                        userNotificationRepository = userNotificationRepository,
                        appLocaleManager = appLocaleManager,
                        followerUid = uid,
                        publisherId = publisherId
                    )
                }
                !currentlyFollowing
            }
        }

    override suspend fun incrementPlayCount(songId: String) {
        if (songId.isBlank() || songId.startsWith("local_")) return
        withContext(Dispatchers.IO) {
            val uid = activeUid ?: return@withContext
            if (uid.isBlank()) return@withContext
            val summary = accessControlManager.currentAccessSummary()
            if (summary.accountStatus == AccountStatus.LOCKED) return@withContext
            runCatching {
                firestore.collection(FirestoreCollections.SONGS)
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
                val docRef = firestore.collection(FirestoreCollections.USER_RECENT_PLAYS)
                    .document(FirestoreSchema.compositeId(uid, songId))
                docRef.set(
                    mapOf(
                        LibraryRelationFields.USER_ID to uid,
                        LibraryRelationFields.SONG_ID to songId,
                        LibraryRelationFields.PLAYED_AT to Timestamp.now(),
                        LibraryRelationFields.PLAY_COUNT_BY_USER to FieldValue.increment(1L)
                    ),
                    SetOptions.merge()
                ).await()
            }
        }
    }

    override suspend fun syncListeningPresence(
        isPrivateListening: Boolean,
        songId: String?,
        songTitle: String?,
        artistName: String?
    ) {
        val uid = activeUid ?: return
        withContext(Dispatchers.IO) {
            val resolvedArtist = artistName?.trim().orEmpty().ifBlank {
                appLocaleManager.getString(R.string.common_artist)
            }
            val statusUpdates = ntu.ntth.grandsoniq.core.network.FirestoreSchemaGuard.assertSnakeCasePayload(
                if (!songId.isNullOrBlank() && !isPrivateListening) {
                    mapOf(
                        "is_private_listening" to false,
                        "current_song_id" to songId,
                        "current_song_title" to songTitle.orEmpty(),
                        "current_song_artist" to resolvedArtist
                    )
                } else {
                    mapOf(
                        "is_private_listening" to isPrivateListening,
                        "current_song_id" to null,
                        "current_song_title" to null,
                        "current_song_artist" to null
                    )
                },
                "users/$uid"
            )
            runCatching {
                firestore.collection(FirestoreCollections.USERS)
                    .document(uid)
                    .set(statusUpdates, SetOptions.merge())
                    .await()
            }
        }
    }

    override suspend fun loadEditablePlaylists(): Result<List<Playlist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uid = activeUid ?: return@runCatching emptyList()
                val ownedQuery = firestore.collection(FirestoreCollections.PLAYLISTS)
                    .whereEqualTo(PlaylistFields.OWNER_ID, uid)
                    .get()
                    .await()
                val memberDocs = firestore.collection(FirestoreCollections.PLAYLIST_MEMBERS)
                    .whereEqualTo(PlaylistMemberFields.USER_ID, uid)
                    .get()
                    .await()
                    .documents

                val roleByPlaylistId = linkedMapOf<String, String>()
                val memberPlaylistIds = memberDocs.mapNotNull { doc ->
                    val plId = doc.getString(PlaylistMemberFields.PLAYLIST_ID)?.trim().orEmpty()
                    val role = doc.getString(PlaylistMemberFields.MEMBER_ROLE)?.trim()?.lowercase().orEmpty()
                    if (plId.isNotBlank() && role.isNotBlank()) {
                        roleByPlaylistId[plId] = role
                    }
                    plId.takeIf { it.isNotBlank() && (role == "owner" || role == "editor") }
                }.distinct()

                val collabDocs = coroutineScope {
                    memberPlaylistIds.chunked(FIRESTORE_WHERE_IN_LIMIT).map { chunk ->
                        async {
                            runCatching {
                                firestore.collection(FirestoreCollections.PLAYLISTS)
                                    .whereIn(FieldPath.documentId(), chunk)
                                    .get()
                                    .await()
                                    .documents
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll().flatten()
                }

                val merged = linkedMapOf<String, Playlist>()
                (ownedQuery.documents + collabDocs).forEach { doc ->
                    doc.toPlaylistSafe()?.let { raw ->
                        val role = roleByPlaylistId[raw.id]
                        val playlist = if (!role.isNullOrBlank()) {
                            raw.copy(memberRoles = raw.memberRoles + (uid to role))
                        } else {
                            raw
                        }
                        if (playlist.id.isNotBlank() &&
                            PlaylistPermissionChecker.canPerform(playlist, uid, PlaylistAction.EDIT_SONGS)
                        ) {
                            merged[playlist.id] = playlist
                        }
                    }
                }
                val songIdsByPlaylist = coroutineScope {
                    merged.keys.chunked(FIRESTORE_WHERE_IN_LIMIT).map { chunk ->
                        async { catalogHydrator.fetchPlaylistSongIds(chunk) }
                    }.awaitAll().fold(emptyMap<String, List<String>>()) { ids, chunk -> ids + chunk }
                }
                merged.values.map { playlist ->
                    val linkedSongIds = songIdsByPlaylist[playlist.id]
                    if (linkedSongIds.isNullOrEmpty()) playlist else playlist.copy(songIds = linkedSongIds)
                }.sortedBy { it.name.lowercase() }
            }
        }

    override suspend fun addSongToPlaylist(playlistId: String, songId: String): Result<Boolean> =
        addSongsToPlaylist(playlistId, listOf(songId)).map { it > 0 }

    override suspend fun addSongsToPlaylist(playlistId: String, songIds: List<String>): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
                val uid = activeUid ?: error(appLocaleManager.getString(R.string.player_err_not_signed_in))
                val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
                val playlistRef = firestore.collection(FirestoreCollections.PLAYLISTS).document(playlistId)
                val rawPlaylist = playlistRef.get().await().toPlaylistSafe()
                    ?: error(appLocaleManager.getString(R.string.playlist_err_not_found))
                val memberRole = firestore.collection(FirestoreCollections.PLAYLIST_MEMBERS)
                    .document(FirestoreSchema.compositeId(playlistId, uid))
                    .get()
                    .await()
                    .getString(PlaylistMemberFields.MEMBER_ROLE)
                    ?.trim()
                    ?.lowercase()
                val playlist = if (!memberRole.isNullOrBlank()) {
                    rawPlaylist.copy(memberRoles = rawPlaylist.memberRoles + (uid to memberRole))
                } else {
                    rawPlaylist
                }
                if (!canPlatformModerate) {
                    PlaylistPermissionChecker.requireCanPerform(playlist, uid, PlaylistAction.EDIT_SONGS)
                }

                val entries = firestore.collection(FirestoreCollections.PLAYLIST_SONGS)
                val existingEntries = entries
                    .whereEqualTo(PlaylistSongFields.PLAYLIST_ID, playlistId)
                    .get()
                    .await()
                    .documents
                val existingSongIds = existingEntries.mapNotNull {
                    it.getString(PlaylistSongFields.SONG_ID)
                }.toSet() + playlist.songIds
                val missingSongIds = songIds.distinct().filterNot { it in existingSongIds }
                var nextPosition = (existingEntries.mapNotNull {
                    (it.get(PlaylistSongFields.POSITION) as? Number)?.toInt()
                }.maxOrNull() ?: playlist.songIds.size) + 1

                // Leave one write in each batch for the playlist metadata update.
                for (ids in missingSongIds.chunked(499)) {
                    val now = Timestamp.now()
                    val batch = firestore.batch()
                    for (songId in ids) {
                        val entryRef = entries.document(FirestoreSchema.compositeId(playlistId, songId))
                        batch.set(
                            entryRef,
                            mapOf(
                                PlaylistSongFields.PLAYLIST_ID to playlistId,
                                PlaylistSongFields.SONG_ID to songId,
                                PlaylistSongFields.POSITION to nextPosition++,
                                PlaylistSongFields.ADDED_BY to uid,
                                PlaylistSongFields.ADDED_AT to now
                            )
                        )
                    }
                    batch.update(
                        playlistRef,
                        mapOf(
                            PlaylistFields.LAST_EDITED_BY to uid,
                            PlaylistFields.UPDATED_AT to now
                        )
                    )
                    batch.commit().await()
                }
                if (missingSongIds.isNotEmpty()) {
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                }
                missingSongIds.size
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
            val user = accessControlManager.requireSessionFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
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
            val docRef = firestore.collection(FirestoreCollections.PLAYLISTS).document()
            val now = Timestamp.now()

            val payload = hashMapOf(
                PlaylistFields.ID to docRef.id,
                PlaylistFields.NAME to cleanName,
                PlaylistFields.DESCRIPTION to description.trim().ifBlank { null },
                PlaylistFields.OWNER_ID to uid,
                PlaylistFields.COVER_URL to fallbackCoverUrl.trim().ifBlank { null },
                PlaylistFields.CATEGORY to "user",
                PlaylistFields.IS_PUBLIC to isPublic,
                PlaylistFields.IS_COLLABORATIVE to false,
                PlaylistFields.LAST_EDITED_BY to uid,
                PlaylistFields.CREATED_AT to now,
                PlaylistFields.UPDATED_AT to now
            )

            val batch = firestore.batch()
            batch.set(docRef, payload)
            remoteSongIds.forEachIndexed { index, songId ->
                val psRef = firestore.collection(FirestoreCollections.PLAYLIST_SONGS)
                    .document(FirestoreSchema.compositeId(docRef.id, songId))
                batch.set(
                    psRef,
                    mapOf(
                        PlaylistSongFields.PLAYLIST_ID to docRef.id,
                        PlaylistSongFields.SONG_ID to songId,
                        PlaylistSongFields.POSITION to (index + 1),
                        PlaylistSongFields.ADDED_BY to uid,
                        PlaylistSongFields.ADDED_AT to now
                    )
                )
            }
            batch.set(
                firestore.collection(FirestoreCollections.PLAYLIST_MEMBERS)
                    .document(FirestoreSchema.compositeId(docRef.id, uid)),
                mapOf(
                    PlaylistMemberFields.PLAYLIST_ID to docRef.id,
                    PlaylistMemberFields.USER_ID to uid,
                    PlaylistMemberFields.MEMBER_ROLE to "owner",
                    PlaylistMemberFields.JOINED_AT to now
                )
            )
            batch.commit().await()

            val created = Playlist(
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
                memberRoles = mapOf(uid to "owner"),
                version = 1L,
                updatedAt = now.toDate().time,
                lastEditedBy = uid,
                createdAt = now.toDate().time
            )
            playlistSyncCoordinator.notifyPlaylistUpserted(created)
            created
        }
    }

    override suspend fun findSimilarSongs(
        seedSong: Song,
        excludeIds: Set<String>,
        limit: Int
    ): List<Song> = withContext(Dispatchers.IO) {
        val cachedPool = runCatching {
            catalogCacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS)
                .filter {
                    it.audioUrl.isNotBlank() ||
                        it.audioUrls.normal.isNotBlank() ||
                        it.audioUrls.high.isNotBlank() ||
                        it.audioUrls.lossless.isNotBlank()
                }
        }.getOrDefault(emptyList())

        val isHomeFresh = runCatching {
            catalogCacheStore.isFresh(CatalogCacheStore.KEY_HOME_SONGS, AUTOPLAY_CACHE_TTL_MS)
        }.getOrDefault(false)

        val remotePool = if (cachedPool.size >= 25 && isHomeFresh) {
            emptyList()
        } else {
            runCatching {
                val raw = firestore.collection(FirestoreCollections.SONGS)
                    .limit(AUTOPLAY_CANDIDATE_POOL_LIMIT)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
            }.getOrDefault(emptyList())
        }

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
        private const val MAX_RECENT_SONGS = 20
        private const val AUTOPLAY_CANDIDATE_POOL_LIMIT = 80L
        private const val AUTOPLAY_CACHE_TTL_MS = 30L * 60_000L
        private const val FIRESTORE_WHERE_IN_LIMIT = FirestoreSchema.WHERE_IN_LIMIT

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
         * Xếp hạng bài hát tương tự phục vụ Autoplay (ưu tiên cùng `genre_id`, nghệ sĩ `song_artists`,
         * cùng `album_id`, hỗ trợ tương thích fallback `mood` cũ và lượt nghe cao).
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
                    if (seedAlbum.isNotBlank() && candidate.albumId.trim() == seedAlbum) {
                        score += 3
                    }
                    if (seedMood.isNotBlank() && candidate.mood.trim().lowercase() == seedMood) {
                        score += 2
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

        private const val MAX_USER_RELATION_LISTENER_LIMIT = 200L
    }
}

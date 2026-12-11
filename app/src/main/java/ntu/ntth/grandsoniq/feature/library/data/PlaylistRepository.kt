package ntu.ntth.grandsoniq.feature.library.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistConcurrentModificationException
import ntu.ntth.grandsoniq.core.model.PlaylistMember
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistMemberFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import javax.inject.Inject
import javax.inject.Singleton

data class PlaylistDetailData(
    val playlist: Playlist,
    val ownerAvatarUrl: String,
    val songs: List<Song>,
    val isSaved: Boolean,
    val favoriteSongIds: Set<String>,
    val availableSongs: List<Song>,
    val members: List<PlaylistMember> = emptyList()
)

/**
 * Repository chuyên trách CRUD Playlist và Playlist cộng tác (`14. playlists`, `15. playlist_songs`, `16. playlist_members`).
 * Được tách riêng khỏi [LibraryRepository] từ Giai đoạn 0 để giảm xung đột khi chỉnh sửa song song.
 */
@Singleton
class PlaylistRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val accessControlManager: AccessControlManager,
    private val catalogHydrator: CatalogHydrator
) {
    fun currentUid(): String = auth.currentUser?.uid.orEmpty()

    suspend fun loadPlaylistDetail(playlistId: String): PlaylistDetailData = coroutineScope {
        val uid = currentUid()
        val playlistDeferred = async {
            firestore.collection(Collections.PLAYLISTS).document(playlistId).get().await().toPlaylistSafe()
        }
        val userDeferred = if (uid.isNotBlank()) {
            async { firestore.collection(Collections.USERS).document(uid).get().await() }
        } else {
            null
        }
        val catalogDeferred = async {
            val raw = firestore.collection(Collections.SONGS)
                .limit(50)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
            catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
        }

        val playlist = playlistDeferred.await()
            ?: throw IllegalStateException("Không tìm thấy playlist")
        hydratePlaylistDetail(
            playlist = playlist,
            uid = uid,
            userDoc = userDeferred?.await(),
            catalogSongs = catalogDeferred.await()
        )
    }

    /**
     * Đồng bộ chi tiết playlist cộng tác theo thời gian thực qua Firestore `addSnapshotListener`.
     */
    fun observePlaylistDetail(playlistId: String): Flow<PlaylistDetailData> = callbackFlow {
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        var refreshJob: Job? = null
        var cachedCatalog: List<Song>? = null

        val registration = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            if (snapshot == null || !snapshot.exists()) {
                close(IllegalStateException("Playlist không còn tồn tại hoặc đã bị xóa"))
                return@addSnapshotListener
            }
            val playlist = snapshot.toPlaylistSafe() ?: return@addSnapshotListener
            refreshJob?.cancel()
            refreshJob = launch {
                runCatching {
                    val uid = currentUid()
                    val userDoc = if (uid.isNotBlank()) {
                        firestore.collection(Collections.USERS).document(uid).get().await()
                    } else {
                        null
                    }
                    val catalog = cachedCatalog ?: run {
                        val raw = firestore.collection(Collections.SONGS)
                            .limit(50)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toSongSafe() }
                        catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                            .also { cachedCatalog = it }
                    }

                    hydratePlaylistDetail(
                        playlist = playlist,
                        uid = uid,
                        userDoc = userDoc,
                        catalogSongs = catalog
                    )
                }.onSuccess { detail ->
                    trySend(detail)
                }.onFailure { err ->
                    close(err)
                }
            }
        }

        awaitClose {
            refreshJob?.cancel()
            registration.remove()
        }
    }

    private suspend fun hydratePlaylistDetail(
        playlist: Playlist,
        uid: String,
        userDoc: DocumentSnapshot?,
        catalogSongs: List<Song>
    ): PlaylistDetailData = coroutineScope {
        val normalizedMembersDeferred = async {
            runCatching {
                firestore.collection(Collections.PLAYLIST_MEMBERS)
                    .whereEqualTo(PlaylistMemberFields.PLAYLIST_ID, playlist.id)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val memberUid = (data[PlaylistMemberFields.USER_ID] as? String)?.trim().orEmpty()
                        val role = (data[PlaylistMemberFields.MEMBER_ROLE] as? String)?.trim().orEmpty()
                        if (memberUid.isBlank() || role.isBlank()) null else memberUid to role
                    }
                    .toMap()
            }.getOrDefault(emptyMap())
        }

        val normalizedMemberRoles = normalizedMembersDeferred.await()
        val effectiveMemberRoles = if (normalizedMemberRoles.isNotEmpty()) {
            normalizedMemberRoles
        } else {
            playlist.memberRoles
        }
        val playlistWithRoles = if (effectiveMemberRoles != playlist.memberRoles) {
            playlist.copy(
                memberRoles = effectiveMemberRoles,
                collaboratorIds = PlaylistPermissionChecker.normalizedCollaboratorIds(
                    ownerId = playlist.ownerId,
                    memberRoles = effectiveMemberRoles
                )
            )
        } else {
            playlist
        }

        val platformUser = accessControlManager.currentUser.value
        val canPlatformModerate = PermissionChecker.check(platformUser, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(playlistWithRoles, uid, PlaylistAction.VIEW_AND_LISTEN)
        }

        val user = userDoc?.toUserSafe() ?: if (uid.isBlank()) User(uid = "", displayName = "Khách", listeningTier = "guest") else User(uid = uid)
        @Suppress("UNCHECKED_CAST")
        val legacySavedPlaylistIds = ((userDoc?.get("savedPlaylistIds") as? List<*>)
            ?.mapNotNull { it as? String } ?: emptyList()).toSet()

        val savedFlagDeferred = async {
            if (uid.isBlank()) {
                false
            } else {
                val relExists = runCatching {
                    firestore.collection(Collections.USER_SAVED_PLAYLISTS)
                        .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                        .whereEqualTo(LibraryRelationFields.PLAYLIST_ID, playlistWithRoles.id)
                        .limit(1)
                        .get()
                        .await()
                        .documents
                        .isNotEmpty()
                }.getOrDefault(false)
                relExists || legacySavedPlaylistIds.contains(playlistWithRoles.id)
            }
        }

        val favoriteIdsDeferred = async {
            if (uid.isBlank()) {
                emptySet()
            } else {
                val relIds = runCatching {
                    firestore.collection(Collections.USER_FAVORITE_SONGS)
                        .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.data?.get(LibraryRelationFields.SONG_ID) as? String }
                        .toSet()
                }.getOrDefault(emptySet())
                relIds + user.favoriteSongIds
            }
        }

        val playlistSongsFromTableDeferred = async {
            runCatching {
                firestore.collection(Collections.PLAYLIST_SONGS)
                    .whereEqualTo(PlaylistSongFields.PLAYLIST_ID, playlistWithRoles.id)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val sid = (data[PlaylistSongFields.SONG_ID] as? String)?.trim().orEmpty()
                        val pos = (data[PlaylistSongFields.POSITION] as? Number)?.toInt() ?: Int.MAX_VALUE
                        if (sid.isBlank()) null else sid to pos
                    }
                    .sortedBy { it.second }
                    .map { it.first }
                    .distinct()
            }.getOrDefault(emptyList())
        }

        val tableSongIds = playlistSongsFromTableDeferred.await()
        val resolvedSongIds = tableSongIds.ifEmpty { playlistWithRoles.songIds }
        val songsDeferred = async {
            if (resolvedSongIds.isNotEmpty()) {
                catalogHydrator.fetchApprovedSongsByIds(resolvedSongIds)
            } else {
                emptyList()
            }
        }
        val legacyBackRefDeferred = async {
            if (tableSongIds.isNotEmpty()) {
                emptyList()
            } else {
                runCatching {
                    val raw = firestore.collection(Collections.SONGS)
                        .whereArrayContains("playlistIds", playlistWithRoles.id)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                    catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                }.getOrDefault(emptyList())
            }
        }
        val membersDeferred = async { loadPlaylistMembers(playlistWithRoles, uid, user) }

        val listSongs = songsDeferred.await()
        val listSongIds = listSongs.map { it.id }.toSet()
        val extraBackRefSongs = legacyBackRefDeferred.await().filter { it.id !in listSongIds }
        val songs = (listSongs + extraBackRefSongs).distinctBy { it.id }

        val hydratedPlaylist = if (songs.isNotEmpty()) {
            playlistWithRoles.copy(songIds = songs.map { it.id })
        } else {
            playlistWithRoles
        }

        val isMember = PlaylistPermissionChecker.resolveRole(hydratedPlaylist, uid) != PlaylistRole.NONE
        val isSaved = isMember || savedFlagDeferred.await()
        val members = membersDeferred.await()
        val ownerAvatarUrl = members.firstOrNull { it.uid == hydratedPlaylist.ownerId }?.avatarUrl
            ?: if (hydratedPlaylist.ownerId == uid) {
                user.avatarUrl.ifBlank { auth.currentUser?.photoUrl?.toString().orEmpty() }
            } else {
                ""
            }

        PlaylistDetailData(
            playlist = hydratedPlaylist,
            ownerAvatarUrl = ownerAvatarUrl,
            songs = songs,
            isSaved = isSaved,
            favoriteSongIds = favoriteIdsDeferred.await(),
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
            fetchUsersByIds(memberUids)
        }.getOrDefault(emptyMap())

        return memberUids.map { memberUid ->
            val fetched = userMap[memberUid] ?: if (memberUid == currentUid) currentUser else null
            val role = PlaylistPermissionChecker.resolveRole(playlist, memberUid)
            val fallbackName = when (role) {
                PlaylistRole.OWNER -> playlist.ownerName.ifBlank { "Chủ playlist" }
                else -> "Thành viên (${memberUid.take(6)})"
            }
            PlaylistMember(
                uid = memberUid,
                displayName = fetched?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName,
                email = fetched?.email.orEmpty(),
                avatarUrl = fetched?.avatarUrl.orEmpty(),
                role = role
            )
        }.sortedWith(
            compareBy<PlaylistMember>(
                {
                    when (it.role) {
                        PlaylistRole.OWNER -> 0
                        PlaylistRole.EDITOR -> 1
                        PlaylistRole.VIEWER -> 2
                        PlaylistRole.NONE -> 3
                    }
                },
                { it.displayName.lowercase() }
            )
        )
    }

    suspend fun loadOwnedPlaylists(): List<Playlist> {
        val uid = currentUid()
        if (uid.isBlank()) return emptyList()
        val bySnakeOwner = runCatching {
            firestore.collection(Collections.PLAYLISTS)
                .whereEqualTo(PlaylistFields.OWNER_ID, uid)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPlaylistSafe() }
        }.getOrDefault(emptyList())
        val byLegacyOwner = runCatching {
            firestore.collection(Collections.PLAYLISTS)
                .whereEqualTo("ownerId", uid)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPlaylistSafe() }
        }.getOrDefault(emptyList())

        return catalogHydrator.hydratePlaylistsWithSongIds(
            (bySnakeOwner + byLegacyOwner).distinctBy { it.id }
        ).sortedByDescending { it.createdAt }
    }

    suspend fun createPlaylist(
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean
    ): Playlist {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid().takeIf { it.isNotBlank() } ?: error("Bạn cần đăng nhập để tạo playlist")
        val ownerName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: "Bạn"
        val docRef = firestore.collection(Collections.PLAYLISTS).document()
        val now = Timestamp.now()

        val payload = hashMapOf(
            "id" to docRef.id,
            "name" to name.trim(),
            "description" to description.trim(),
            "ownerId" to uid,
            "ownerName" to ownerName,
            "coverUrl" to "",
            "category" to "user",
            "songIds" to emptyList<String>(),
            "isPublic" to isPublic,
            "isCollaborative" to isCollaborative,
            "collaboratorIds" to emptyList<String>(),
            "memberRoles" to emptyMap<String, String>(),
            "version" to 1L,
            "updatedAt" to now,
            "lastEditedBy" to uid,
            "createdAt" to now
        )
        docRef.set(payload).await()
        return Playlist(
            id = docRef.id,
            name = name.trim(),
            description = description.trim(),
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
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!canPlatformModerate) {
                PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_METADATA)
            }
            val updates = mutableMapOf<String, Any>(
                "name" to name.trim(),
                "description" to description.trim(),
                "isPublic" to isPublic,
                "isCollaborative" to isCollaborative,
                "version" to existing.version + 1L,
                "updatedAt" to now,
                "lastEditedBy" to uid
            )
            if (coverUrl != null) {
                updates["coverUrl"] = coverUrl.trim()
            }
            tx.update(docRef, updates)
        }.await()
    }

    suspend fun deletePlaylist(playlistId: String) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val playlistRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val playlist = playlistRef.get().await().toPlaylistSafe()
            ?: throw IllegalStateException("Không tìm thấy playlist")
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        if (!canPlatformModerate) {
            PlaylistPermissionChecker.requireCanPerform(playlist, uid, PlaylistAction.DELETE_PLAYLIST)
        }
        val playlistSongIds = playlist.songIds
        val taggedSongIds = runCatching {
            firestore.collection(Collections.SONGS)
                .whereArrayContains("playlistIds", playlistId)
                .get()
                .await()
                .documents
                .map { it.id }
        }.getOrDefault(emptyList())

        val affectedSongIds = (playlistSongIds + taggedSongIds)
            .filter { it.isNotBlank() && !it.startsWith("local_") }
            .distinct()

        playlistRef.delete().await()
        if (affectedSongIds.isNotEmpty()) {
            runCatching {
                val batch = firestore.batch()
                affectedSongIds.forEach { songId ->
                    val songRef = firestore.collection(Collections.SONGS).document(songId)
                    if (songRef.get().await().exists()) {
                        batch.update(songRef, "playlistIds", FieldValue.arrayRemove(playlistId))
                    }
                }
                batch.commit().await()
            }
        }
    }

    suspend fun addSongToPlaylist(playlistId: String, song: Song) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!canPlatformModerate) {
                PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
            }
            if (song.id !in existing.songIds) {
                val updates = mutableMapOf<String, Any>(
                    "songIds" to (existing.songIds + song.id).distinct(),
                    "version" to (existing.version + 1L),
                    "updatedAt" to now,
                    "lastEditedBy" to uid
                )
                if (existing.coverUrl.isBlank() && song.coverUrl.isNotBlank()) {
                    updates["coverUrl"] = song.coverUrl
                }
                tx.update(docRef, updates)
            }
        }.await()

        if (song.id.isNotBlank() && !song.id.startsWith("local_")) {
            runCatching {
                val songRef = firestore.collection(Collections.SONGS).document(song.id)
                if (songRef.get().await().exists()) {
                    songRef.update("playlistIds", FieldValue.arrayUnion(playlistId)).await()
                }
            }
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: String, songId: String) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!canPlatformModerate) {
                PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
            }
            if (songId in existing.songIds) {
                tx.update(
                    docRef,
                    mapOf(
                        "songIds" to existing.songIds.filterNot { it == songId },
                        "version" to (existing.version + 1L),
                        "updatedAt" to now,
                        "lastEditedBy" to uid
                    )
                )
            }
        }.await()

        if (songId.isNotBlank() && !songId.startsWith("local_")) {
            runCatching {
                val songRef = firestore.collection(Collections.SONGS).document(songId)
                if (songRef.get().await().exists()) {
                    songRef.update("playlistIds", FieldValue.arrayRemove(playlistId)).await()
                }
            }
        }
    }

    /**
     * Sắp xếp lại danh sách bài hát với kiểm tra đồng bộ đa người dùng (`version`).
     * Nếu phiên bản trên Firestore đã thay đổi từ lúc client đọc, ném [PlaylistConcurrentModificationException].
     */
    suspend fun reorderSongsInPlaylist(
        playlistId: String,
        reorderedSongIds: List<String>,
        expectedVersion: Long
    ) {
        val user = accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val canPlatformModerate = PermissionChecker.check(user, AppPermission.EDIT_PLATFORM_CATALOG).isAllowed
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!canPlatformModerate) {
                PlaylistPermissionChecker.requireCanPerform(existing, uid, PlaylistAction.EDIT_SONGS)
            }
            if (expectedVersion > 0L && existing.version != expectedVersion) {
                throw PlaylistConcurrentModificationException()
            }
            val sanitized = reorderedSongIds.distinct().filter { it in existing.songIds.toSet() } +
                existing.songIds.filterNot { it in reorderedSongIds.toSet() }
            tx.update(
                docRef,
                mapOf(
                    "songIds" to sanitized,
                    "version" to (existing.version + 1L),
                    "updatedAt" to now,
                    "lastEditedBy" to uid
                )
            )
        }.await()
    }

    suspend fun joinCollaborativePlaylistIfEligible(playlistId: String): Boolean {
        val uid = currentUid()
        if (uid.isBlank() || playlistId.isBlank()) return false
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        return firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!existing.isPublic || !existing.isCollaborative) return@runTransaction false
            if (existing.ownerId == uid) return@runTransaction false
            if (PlaylistPermissionChecker.resolveRole(existing, uid) != PlaylistRole.NONE) {
                return@runTransaction false
            }

            val updatedRoles = existing.memberRoles.toMutableMap().apply {
                put(uid, PlaylistRole.EDITOR.firestoreValue)
            }
            val updatedCollaborators = PlaylistPermissionChecker.normalizedCollaboratorIds(
                ownerId = existing.ownerId,
                memberRoles = updatedRoles
            )
            tx.update(
                docRef,
                mapOf(
                    "memberRoles" to updatedRoles,
                    "collaboratorIds" to updatedCollaborators,
                    "version" to (existing.version + 1L),
                    "updatedAt" to now,
                    "lastEditedBy" to uid
                )
            )
            true
        }.await()
    }

    suspend fun updateMemberRole(
        playlistId: String,
        memberUid: String,
        newRole: PlaylistRole
    ) {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        require(newRole in PlaylistRole.assignableRoles) {
            "Không thể gán vai trò ${newRole.displayNameVi}"
        }
        val uid = currentUid()
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!PlaylistPermissionChecker.canChangeMemberRole(existing, uid, memberUid, newRole)) {
                throw SecurityException("Chỉ chủ playlist mới được thay đổi quyền thành viên")
            }
            val updatedRoles = existing.memberRoles.toMutableMap().apply {
                put(memberUid, newRole.firestoreValue)
            }
            val updatedCollaborators = PlaylistPermissionChecker.normalizedCollaboratorIds(
                ownerId = existing.ownerId,
                memberRoles = updatedRoles
            )
            tx.update(
                docRef,
                mapOf(
                    "memberRoles" to updatedRoles,
                    "collaboratorIds" to updatedCollaborators,
                    "version" to (existing.version + 1L),
                    "updatedAt" to now,
                    "lastEditedBy" to uid
                )
            )
        }.await()
    }

    suspend fun removeMember(playlistId: String, memberUid: String) {
        accessControlManager.requireFresh(AppPermission.MANAGE_PERSONAL_LIBRARY)
        val uid = currentUid()
        val docRef = firestore.collection(Collections.PLAYLISTS).document(playlistId)
        val now = Timestamp.now()

        firestore.runTransaction { tx ->
            val existing = tx.get(docRef).toPlaylistSafe()
                ?: throw IllegalStateException("Không tìm thấy playlist")
            if (!PlaylistPermissionChecker.canRemoveMember(existing, uid, memberUid)) {
                throw SecurityException("Chỉ chủ playlist mới có quyền xóa thành viên")
            }
            val updatedRoles = existing.memberRoles.toMutableMap().apply {
                remove(memberUid)
            }
            val updatedCollaborators = existing.collaboratorIds
                .filter { it != memberUid && it != existing.ownerId }
                .ifEmpty {
                    PlaylistPermissionChecker.normalizedCollaboratorIds(existing.ownerId, updatedRoles)
                }
            tx.update(
                docRef,
                mapOf(
                    "memberRoles" to updatedRoles,
                    "collaboratorIds" to updatedCollaborators,
                    "isCollaborative" to (updatedCollaborators.isNotEmpty() || existing.isCollaborative),
                    "version" to (existing.version + 1L),
                    "updatedAt" to now,
                    "lastEditedBy" to uid
                )
            )
        }.await()
    }

    private suspend fun fetchUsersByIds(ids: List<String>): Map<String, User> = coroutineScope {
        val distinct = ids.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return@coroutineScope emptyMap()
        val docs = distinct.chunked(10).map { chunk ->
            async {
                firestore.collection(Collections.USERS)
                    .whereIn(FieldPath.documentId(), chunk)
                    .get()
                    .await()
                    .documents
            }
        }.awaitAll().flatten()

        buildMap {
            for (doc in docs) {
                doc.toUserSafe()?.let { put(doc.id, it) }
            }
        }
    }
}

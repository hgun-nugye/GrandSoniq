package ntu.ntth.grandsoniq.feature.social.data

import androidx.compose.runtime.Immutable
import javax.inject.Inject
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

import javax.inject.Singleton

@Immutable
internal data class FriendProfile(
    val id: String,
    val name: String,
    val avatarUrl: String,
    val mutualFriends: Int = 0,
    val username: String = id,
    val lastListenedMinutesAgo: Int? = null,
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val totalViews: Long = 0L,
    val isPrivateListening: Boolean = false,
    val currentSongId: String? = null,
    val currentSongTitle: String? = null,
    val currentSongArtist: String? = null,
    val currentSongCover: String? = null,
    val recentReactionEmoji: String? = null,
    val listenedTrackCount: Int = 0,
    val publicPlaylists: List<FriendPlaylist> = emptyList(),
    val isJamming: Boolean = false,
    val jamRoomId: String? = null,
    val jamMemberCount: Int? = null,
    val isPaused: Boolean = false
) {
    val trendingScore: Double
        get() = (followerCount * 1.5) + (totalViews * 0.8)

    val isNowPlaying: Boolean
        get() = !isPrivateListening && !currentSongTitle.isNullOrBlank()

    val hasEnoughDataForBlend: Boolean
        get() = listenedTrackCount >= 5
}

@Immutable
internal data class FriendPlaylist(val title: String, val songCount: Int, val coverUrl: String)

@Immutable
internal data class FriendConnections(
    val following: Set<String> = emptySet(),
    val followers: Set<String> = emptySet()
) {
    val friends: Set<String> get() = following.intersect(followers)
    val followBackSuggestions: Set<String> get() = followers - following
}

internal const val DEFAULT_MEMBER_AVATAR_URI = "file:///android_asset/social/member-avatar.png"

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
internal class SocialRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore
) {
    val profileAvatar = DEFAULT_MEMBER_AVATAR_URI

    /** Tên hiển thị của người dùng hiện tại (displayName, nếu trống thì phần trước @ của email). */
    val myDisplayName: String
        get() = auth.currentUser?.let { user ->
            user.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: user.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
        }.orEmpty()
    private val currentUid: String? get() = auth.currentUser?.uid

    val connections: Flow<FriendConnections> = callbackFlow {
        var followingReg: com.google.firebase.firestore.ListenerRegistration? = null
        var followersReg: com.google.firebase.firestore.ListenerRegistration? = null
        var followingSet = emptySet<String>()
        var followerSet = emptySet<String>()

        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            followingReg?.remove()
            followersReg?.remove()
            followingSet = emptySet()
            followerSet = emptySet()

            val uid = firebaseAuth.currentUser?.uid
            if (uid == null) {
                trySend(FriendConnections())
                return@AuthStateListener
            }

            followingReg = db.collection("users").document(uid).collection("following")
                .addSnapshotListener { snapshot, _ ->
                    followingSet = snapshot?.documents?.map { it.id }?.toSet().orEmpty()
                    trySend(FriendConnections(following = followingSet, followers = followerSet))
                }

            followersReg = db.collection("users").document(uid).collection("followers")
                .addSnapshotListener { snapshot, _ ->
                    followerSet = snapshot?.documents?.map { it.id }?.toSet().orEmpty()
                    trySend(FriendConnections(following = followingSet, followers = followerSet))
                }
        }

        auth.addAuthStateListener(authListener)
        awaitClose {
            auth.removeAuthStateListener(authListener)
            followingReg?.remove()
            followersReg?.remove()
        }
    }

    val people: Flow<List<FriendProfile>> = callbackFlow {
        var latestDocs: List<com.google.firebase.firestore.DocumentSnapshot> = emptyList()

        fun emitFiltered() {
            val myUid = auth.currentUser?.uid
            val myEmail = auth.currentUser?.email

            val list = latestDocs
                .filter { doc ->
                    val docUid = doc.getString("uid") ?: doc.id
                    val docEmail = doc.getString("email")
                    val isMeById = myUid != null && (doc.id == myUid || docUid == myUid)
                    val isMeByEmail = !myEmail.isNullOrBlank() && docEmail.equals(myEmail, ignoreCase = true)
                    !isMeById && !isMeByEmail
                }
                .mapNotNull(::mapPerson)
                .sortedByDescending { it.trendingScore }

            trySend(list)
        }

        val authListener = FirebaseAuth.AuthStateListener { emitFiltered() }
        auth.addAuthStateListener(authListener)

        val listener = db.collection("users")
            .limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                latestDocs = snapshot?.documents.orEmpty()
                emitFiltered()
            }

        awaitClose {
            auth.removeAuthStateListener(authListener)
            listener.remove()
        }
    }

    suspend fun loadPerson(uid: String): FriendProfile? =
        db.collection("users").document(uid).get().await().takeIf { it.exists() }?.let(::mapPerson)

    private fun mapPerson(doc: DocumentSnapshot): FriendProfile? {
        val name = listOf("display_name", "name", "displayName", "username")
            .firstNotNullOfOrNull { key ->
                doc.getString(key)?.trim()?.takeIf { it.isNotEmpty() }
            }
            ?: return null
        val rawAvatar = listOf("avatar_url", "avatarUrl", "photoUrl", "photo_url")
            .firstNotNullOfOrNull { key ->
                doc.getString(key)?.trim()?.takeIf { it.isNotEmpty() }
            }
            .orEmpty()
        val resolvedAvatar = if (
            rawAvatar.isBlank() ||
            (rawAvatar.contains("graph.facebook.com", ignoreCase = true) &&
                !rawAvatar.contains("access_token=", ignoreCase = true))
        ) {
            profileAvatar
        } else {
            rawAvatar
        }
        return FriendProfile(
            id = doc.id,
            name = name,
            avatarUrl = resolvedAvatar,
            username = doc.getString("username") ?: doc.id,
            followerCount = (doc.getLong("followerCount") ?: 0L).toInt(),
            followingCount = (doc.getLong("followingCount") ?: 0L).toInt(),
            totalViews = doc.getLong("totalViews") ?: 0L,
            isPrivateListening = doc.getBoolean("isPrivateListening") ?: false,
            currentSongId = doc.getString("currentSongId"),
            currentSongTitle = doc.getString("currentSongTitle"),
            currentSongArtist = doc.getString("currentSongArtist"),
            currentSongCover = doc.getString("currentSongCover"),
            recentReactionEmoji = doc.getString("recentReactionEmoji"),
            listenedTrackCount = (doc.getLong("listenedTrackCount") ?: 0L).toInt()
        )
    }

    suspend fun toggleFollow(targetUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        if (targetUid == myUid) return@runCatching

        val myFollowingRef = db.collection("users").document(myUid).collection("following").document(targetUid)
        val targetFollowerRef = db.collection("users").document(targetUid).collection("followers").document(myUid)
        val myUserRef = db.collection("users").document(myUid)
        val targetUserRef = db.collection("users").document(targetUid)

        val alreadyFollowing = myFollowingRef.get().await().exists()

        db.runBatch { batch ->
            if (alreadyFollowing) {
                batch.delete(myFollowingRef)
                batch.delete(targetFollowerRef)
                batch.set(
                    myUserRef,
                    mapOf("followingCount" to FieldValue.increment(-1)),
                    SetOptions.merge()
                )
                batch.set(
                    targetUserRef,
                    mapOf("followerCount" to FieldValue.increment(-1)),
                    SetOptions.merge()
                )
            } else {
                val now = mapOf("created_at" to FieldValue.serverTimestamp())
                batch.set(myFollowingRef, now)
                batch.set(targetFollowerRef, now)
                batch.set(
                    myUserRef,
                    mapOf("followingCount" to FieldValue.increment(1)),
                    SetOptions.merge()
                )
                batch.set(
                    targetUserRef,
                    mapOf("followerCount" to FieldValue.increment(1)),
                    SetOptions.merge()
                )
            }
        }.await()
    }

    suspend fun sendOneTapReaction(targetUid: String, emoji: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val reactionData = mapOf(
            "fromUid" to myUid,
            "emoji" to emoji,
            "createdAt" to FieldValue.serverTimestamp()
        )
        db.collection("users").document(targetUid)
            .collection("reactions").add(reactionData).await()

        db.collection("users").document(targetUid)
            .set(mapOf("recentReactionEmoji" to emoji), com.google.firebase.firestore.SetOptions.merge())
            .await()
    }

    suspend fun setPrivateListening(enabled: Boolean): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val updates = mutableMapOf<String, Any?>(
            "isPrivateListening" to enabled
        )
        if (enabled) {
            updates["current_song_id"] = null
            updates["current_song_title"] = null
            updates["current_song_artist"] = null
            updates["current_song_cover"] = null
        }
        db.collection("users").document(myUid)
            .set(updates, com.google.firebase.firestore.SetOptions.merge())
            .await()
    }

    fun observeMyPrivateListening(): Flow<Boolean> = callbackFlow {
        val uid = currentUid
        if (uid == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val reg = db.collection("users").document(uid).addSnapshotListener { snap, _ ->
            trySend(snap?.getBoolean("isPrivateListening") ?: false)
        }
        awaitClose { reg.remove() }
    }

}

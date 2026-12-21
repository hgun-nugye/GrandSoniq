package ntu.ntth.grandsoniq.feature.social.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import javax.inject.Inject
import javax.inject.Singleton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Singleton
internal class SocialCollabRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore
) {
    private val currentUid: String? get() = auth.currentUser?.uid

    /** Uid của người dùng hiện tại, để UI nhận biết "Bạn" trong phòng. */
    val myUid: String? get() = currentUid

    // ==================== 1. BLEND (2 NGƯỜI, CẬP NHẬT HẰNG NGÀY) ====================

    suspend fun getOrCreateDailyBlend(friend: FriendProfile): Result<BlendSession> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val myDoc = db.collection("users").document(myUid).get().await()
        val myListenedCount = (myDoc.getLong("listenedTrackCount") ?: 0L).toInt()

        // Chỉ tạo khi cả hai đủ dữ liệu nghe (>= 5 bài không tính nghe riêng tư)
        if (myListenedCount < 5 || !friend.hasEnoughDataForBlend) {
            throw LocalizedSocialException(
                messageRes = R.string.social_err_blend_min_songs,
                fallbackMessage = "Cả hai cần nghe ít nhất 5 bài (ở chế độ công khai) để tạo Blend."
            )
        }

        val pairId = listOf(myUid, friend.id).sorted().joinToString("_")
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val blendRef = db.collection("blends").document(pairId)
        val existing = blendRef.get().await()

        if (existing.exists() && existing.getString("dateKey") == todayKey) {
            return@runCatching BlendSession(
                id = pairId,
                memberIds = listOf(myUid, friend.id),
                matchPercent = (existing.getLong("matchPercent") ?: 75L).toInt(),
                blendedSongIds = (existing.get("blendedSongIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                dateKey = todayKey
            )
        }

        val myTopArtists = (myDoc.get("topArtists") as? List<*>)?.filterIsInstance<String>().orEmpty().toSet()
        val friendDoc = db.collection("users").document(friend.id).get().await()
        val friendTopArtists = (friendDoc.get("topArtists") as? List<*>)?.filterIsInstance<String>().orEmpty().toSet()

        val commonArtists = myTopArtists.intersect(friendTopArtists)
        val totalUnique = (myTopArtists + friendTopArtists).size.coerceAtLeast(1)
        val matchPercent = (((commonArtists.size.toDouble() / totalUnique) * 60) + 40).toInt().coerceIn(40, 99)

        val myRecentSongs = (myDoc.get("recentSongIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val friendRecentSongs = (friendDoc.get("recentSongIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val blendedSongs = myRecentSongs.zip(friendRecentSongs)
            .flatMap { listOf(it.first, it.second) }
            .distinct()
            .take(20)

        val payload = mapOf(
            "memberIds" to listOf(myUid, friend.id),
            "matchPercent" to matchPercent,
            "blendedSongIds" to blendedSongs,
            "dateKey" to todayKey,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        blendRef.set(payload, SetOptions.merge()).await()

        BlendSession(
            id = pairId,
            memberIds = listOf(myUid, friend.id),
            matchPercent = matchPercent,
            blendedSongIds = blendedSongs,
            dateKey = todayKey
        )
    }

    /** Số bài đã nghe hợp lệ của mình, dùng để hiển thị trạng thái dữ liệu khi chưa tạo được Blend. */
    suspend fun getMyListenedTrackCount(): Result<Int> = runCatching {
        val myUid = currentUid ?: return@runCatching 0
        (db.collection("users").document(myUid).get().await().getLong("listenedTrackCount") ?: 0L).toInt()
    }

    // ==================== 2. LIVE JAM (4-6 NGƯỜI, ĐỒNG BỘ LỆCH 1-2S) ====================

    suspend fun createLiveJamRoomWithOptions(
        title: String = "Live Jam",
        maxMembers: Int = 6,
        accessMode: String = "Tất cả",
        guestCanControl: Boolean = true,
        initialTrackId: String = "",
        initialTrackTitle: String = "",
        initialTrackArtist: String = "",
        initialCoverUrl: String = ""
    ): Result<LiveJamRoom> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val now = System.currentTimeMillis()
        val data = mapOf(
            "host_id" to myUid,
            "room_name" to title,
            "memberIds" to listOf(myUid),
            "member_ids" to listOf(myUid),
            "maxMembers" to maxMembers,
            "max_members" to maxMembers,
            "accessMode" to accessMode,
            "current_song_id" to initialTrackId,
            "trackTitle" to initialTrackTitle,
            "track_title" to initialTrackTitle,
            "trackArtist" to initialTrackArtist,
            "track_artist" to initialTrackArtist,
            "coverUrl" to initialCoverUrl,
            "cover_url" to initialCoverUrl,
            "added_by" to myUid,
            "is_playing" to initialTrackId.isNotBlank(),
            "position_ms" to 0L,
            "updated_at" to now,
            "positionAtMs" to now,
            "guestCanControl" to guestCanControl,
            "guest_can_control" to guestCanControl,
            "guestCanInvite" to true,
            "guest_can_invite" to true,
            "showReactions" to true,
            "show_reactions" to true,
            "queue" to emptyList<Map<String, Any>>()
        )
        // Mã phòng là 8 chữ số ngẫu nhiên, dùng luôn làm id tài liệu; thử lại nếu bị trùng.
        repeat(8) {
            val code = (10_000_000..99_999_999).random().toString()
            val ref = db.collection("listening_rooms").document(code)
            val created = db.runTransaction { tx ->
                if (tx.get(ref).exists()) {
                    false
                } else {
                    tx.set(ref, data)
                    true
                }
            }.await()
            if (created) {
                return@runCatching LiveJamRoom(
                    roomId = code,
                    hostId = myUid,
                    title = title,
                    memberIds = listOf(myUid),
                    maxMembers = maxMembers,
                    trackId = initialTrackId,
                    trackTitle = initialTrackTitle,
                    trackArtist = initialTrackArtist,
                    coverUrl = initialCoverUrl,
                    addedByUid = myUid,
                    isPlaying = initialTrackId.isNotBlank(),
                    positionMs = 0L,
                    updatedAtMs = now,
                    positionAtMs = now,
                    guestCanControl = guestCanControl,
                    guestCanInvite = true,
                    showReactions = true,
                    queue = emptyList()
                )
            }
        }
        error("Không thể tạo mã phòng, vui lòng thử lại")
    }

    suspend fun createLiveJamRoom(
        initialTrackId: String = "",
        initialTrackTitle: String = "",
        initialTrackArtist: String = "",
        initialCoverUrl: String = ""
    ): Result<LiveJamRoom> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val now = System.currentTimeMillis()
        val data = mapOf(
            "host_id" to myUid,
            "memberIds" to listOf(myUid),
            "member_ids" to listOf(myUid),
            "maxMembers" to 6,
            "max_members" to 6,
            "current_song_id" to initialTrackId,
            "trackTitle" to initialTrackTitle,
            "track_title" to initialTrackTitle,
            "trackArtist" to initialTrackArtist,
            "track_artist" to initialTrackArtist,
            "coverUrl" to initialCoverUrl,
            "cover_url" to initialCoverUrl,
            "added_by" to myUid,
            "is_playing" to initialTrackId.isNotBlank(),
            "position_ms" to 0L,
            "updated_at" to now,
            "positionAtMs" to now,
            "guestCanControl" to true,
            "guest_can_control" to true,
            "guestCanInvite" to true,
            "guest_can_invite" to true,
            "showReactions" to true,
            "show_reactions" to true,
            "queue" to emptyList<Map<String, Any>>()
        )
        // Mã phòng là 8 chữ số ngẫu nhiên, dùng luôn làm id tài liệu; thử lại nếu bị trùng.
        repeat(8) {
            val code = (10_000_000..99_999_999).random().toString()
            val ref = db.collection("listening_rooms").document(code)
            val created = db.runTransaction { tx ->
                if (tx.get(ref).exists()) {
                    false
                } else {
                    tx.set(ref, data)
                    true
                }
            }.await()
            if (created) {
                return@runCatching LiveJamRoom(
                    roomId = code,
                    hostId = myUid,
                    memberIds = listOf(myUid),
                    maxMembers = 6,
                    trackId = initialTrackId,
                    trackTitle = initialTrackTitle,
                    trackArtist = initialTrackArtist,
                    coverUrl = initialCoverUrl,
                    addedByUid = myUid,
                    isPlaying = initialTrackId.isNotBlank(),
                    positionMs = 0L,
                    updatedAtMs = now,
                    positionAtMs = now,
                    guestCanControl = true,
                    guestCanInvite = true,
                    showReactions = true,
                    queue = emptyList()
                )
            }
        }
        error("Không thể tạo mã phòng, vui lòng thử lại")
    }

    /** Gửi lời mời vào phòng tới một người bạn (người đó sẽ thấy lời mời trong app). */
    suspend fun inviteToLiveJam(roomId: String, friendUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        db.collection("listening_rooms").document(roomId).update(
            mapOf(
                "invitedIds" to FieldValue.arrayUnion(friendUid),
                "invitedBy.$friendUid" to myUid
            )
        ).await()
    }

    /** Bỏ lời mời của mình (khi từ chối hoặc đã tham gia). */
    suspend fun dismissLiveJamInvite(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        db.collection("listening_rooms").document(roomId)
            .update("invitedIds", FieldValue.arrayRemove(myUid)).await()
    }

    /** Các phòng đang mời mình. */
    fun observeLiveJamInvites(): Flow<List<LiveJamInvite>> = callbackFlow {
        val myUid = currentUid
        if (myUid == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = db.collection("listening_rooms")
            .whereArrayContains("invitedIds", myUid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    android.util.Log.e("SocialCollabRepo", "Observe live jam invites failed", error)
                    return@addSnapshotListener
                }
                val invites = snap?.documents.orEmpty().map { doc ->
                    LiveJamInvite(
                        room = LiveJamRoom(
                            roomId = doc.id,
                            hostId = doc.getString("host_id").orEmpty(),
                            memberIds = (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                            maxMembers = (doc.getLong("maxMembers") ?: 6L).toInt(),
                            updatedAtMs = doc.getLong("updated_at") ?: 0L
                        ),
                        fromUid = (doc.get("invitedBy") as? Map<*, *>)?.get(myUid) as? String
                            ?: doc.getString("host_id").orEmpty()
                    )
                }
                trySend(invites)
            }
        awaitClose { reg.remove() }
    }

    /** Hai người theo dõi lẫn nhau thì là bạn bè. */
    private suspend fun areMutualFriends(a: String, b: String): Boolean {
        val users = db.collection("users")
        val aFollowsB = users.document(a).collection("following").document(b).get().await().exists()
        if (!aFollowsB) return false
        return users.document(b).collection("following").document(a).get().await().exists()
    }

    suspend fun joinLiveJamRoom(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val roomRef = db.collection("listening_rooms").document(roomId)
        // Chỉ cần biết có phải bạn của Host không khi phòng giới hạn "Bạn bè".
        val preview = roomRef.get().await()
        val isFriendOfHost = preview.getString("accessMode") == LiveJamAccess.FRIENDS &&
            preview.getString("host_id").orEmpty().let { it.isNotBlank() && areMutualFriends(myUid, it) }

        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) {
                throw IllegalStateException("Không tìm thấy phòng Live Jam này.")
            }
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val max = (snap.getLong("maxMembers") ?: 6L).toInt()
            if (myUid !in members) {
                val kicked = (snap.get("kickedIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
                if (myUid in kicked) {
                    throw IllegalStateException("Bạn đã bị Host xóa khỏi phòng này.")
                }
                val invited = (snap.get("invitedIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
                when (snap.getString("accessMode") ?: LiveJamAccess.ALL) {
                    LiveJamAccess.INVITED -> if (myUid !in invited) {
                        throw IllegalStateException("Phòng này chỉ dành cho người được mời.")
                    }
                    LiveJamAccess.FRIENDS -> if (!isFriendOfHost && myUid !in invited) {
                        throw IllegalStateException("Phòng này chỉ dành cho bạn bè của Host.")
                    }
                }
                if (members.size >= max) {
                    throw LocalizedSocialException(
                        messageRes = R.string.social_err_live_jam_full,
                        formatArgs = listOf(max),
                        fallbackMessage = "Phòng Live Jam đã đạt tối đa $max người."
                    )
                }
                tx.update(
                    roomRef,
                    "memberIds", members + myUid,
                    "updated_at", System.currentTimeMillis()
                )
            }
            null
        }.await()
        Unit
    }

    /** Tìm ngẫu nhiên một phòng còn chỗ trống (chưa có mình, còn mới). Trả về null nếu không có. */
    suspend fun findRandomOpenLiveJamRoomId(): Result<String?> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val since = System.currentTimeMillis() - LIVE_JAM_STALE_MS
        val snaps = db.collection("listening_rooms")
            .whereGreaterThan("updated_at", since)
            .orderBy("updated_at", Query.Direction.DESCENDING)
            .limit(30)
            .get()
            .await()
        snaps.documents.filter { doc ->
            val members = (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val max = (doc.getLong("maxMembers") ?: 6L).toInt()
            val open = (doc.getString("accessMode") ?: LiveJamAccess.ALL) == LiveJamAccess.ALL
            open && myUid !in members && members.size < max
        }.randomOrNull()?.id
    }

    /** Rời phòng: xóa mình khỏi danh sách, chuyển chủ phòng nếu cần, xóa phòng nếu không còn ai. */
    suspend fun leaveLiveJamRoom(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) return@runTransaction null
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (myUid !in members) return@runTransaction null
            val remaining = members - myUid
            if (remaining.isEmpty()) {
                tx.delete(roomRef)
            } else {
                val updates = mutableMapOf<String, Any>(
                    "memberIds" to remaining,
                    "updated_at" to System.currentTimeMillis()
                )
                if (snap.getString("host_id") == myUid) updates["host_id"] = remaining.first()
                tx.update(roomRef, updates)
            }
            null
        }.await()
        Unit
    }

    /** Kết thúc Jam cho tất cả mọi người (chỉ Host thực hiện). */
    suspend fun endLiveJamForEveryone(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        val snap = roomRef.get().await()
        if (snap.getString("host_id") == myUid) {
            roomRef.delete().await()
        }
    }

    /** Chuyển quyền Host cho thành viên khác trong phòng. */
    suspend fun transferHost(roomId: String, newHostUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            check(snap.exists()) { "Phòng không còn tồn tại." }
            check(snap.getString("host_id") == myUid) { "Chỉ Host mới được chuyển quyền." }
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            check(newHostUid != myUid && newHostUid in members) { "Người này không còn ở trong phòng." }
            tx.update(roomRef, "host_id", newHostUid, "updated_at", System.currentTimeMillis())
            null
        }.await()
        Unit
    }

    /** Xóa một thành viên ra khỏi phòng (Host kick). Người bị xóa không vào lại được bằng mã. */
    suspend fun kickMember(roomId: String, targetUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            check(snap.exists()) { "Phòng không còn tồn tại." }
            check(snap.getString("host_id") == myUid) { "Chỉ Host mới được xóa thành viên." }
            check(targetUid != myUid) { "Bạn không thể tự xóa mình." }
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            check(targetUid in members) { "Người này không còn ở trong phòng." }
            tx.update(
                roomRef,
                "memberIds", members - targetUid,
                "kickedIds", FieldValue.arrayUnion(targetUid),
                "updated_at", System.currentTimeMillis()
            )
            null
        }.await()
        Unit
    }

    /** Cập nhật quyền của Guest (cho phép điều khiển phát / cho phép mời người). Chỉ Host. */
    suspend fun updateGuestPermissions(
        roomId: String,
        guestCanControl: Boolean,
        guestCanInvite: Boolean
    ): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            check(snap.exists()) { "Phòng không còn tồn tại." }
            check(snap.getString("host_id") == myUid) { "Chỉ Host mới được đổi quyền của khách." }
            tx.update(
                roomRef,
                "guestCanControl", guestCanControl,
                "guestCanInvite", guestCanInvite,
                "updated_at", System.currentTimeMillis()
            )
            null
        }.await()
        Unit
    }

    /**
     * Chạy [build] trong transaction nếu người gọi là Host, hoặc là thành viên và Host cho phép khách
     * điều khiển. [build] trả về các trường cần ghi.
     */
    private suspend fun mutateRoomAsController(
        roomId: String,
        build: (snap: DocumentSnapshot, now: Long) -> Map<String, Any>
    ) {
        val myUid = currentUid ?: error("Chưa đăng nhập")
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            check(snap.exists()) { "Phòng không còn tồn tại." }
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            check(myUid in members) { "Bạn không còn ở trong phòng này." }
            val isHost = snap.getString("host_id") == myUid
            check(isHost || (snap.getBoolean("guestCanControl") ?: true)) {
                "Host đã tắt quyền điều khiển của khách."
            }
            tx.update(roomRef, build(snap, System.currentTimeMillis()))
            null
        }.await()
    }

    /** Phát / tạm dừng cho cả phòng, giữ nguyên vị trí hiện tại. */
    suspend fun setLiveJamPlaying(roomId: String, playing: Boolean): Result<Unit> = runCatching {
        mutateRoomAsController(roomId) { snap, now ->
            val wasPlaying = snap.getBoolean("is_playing") ?: false
            val base = snap.getLong("position_ms") ?: 0L
            val anchor = (snap.getLong("positionAtMs") ?: 0L).takeIf { it > 0L }
                ?: snap.getLong("updated_at") ?: now
            val position = if (wasPlaying) base + (now - anchor).coerceAtLeast(0L) else base
            mapOf(
                "is_playing" to playing,
                "position_ms" to position,
                "positionAtMs" to now,
                "updated_at" to now
            )
        }
    }

    /** Tua tới [positionMs] cho cả phòng. */
    suspend fun seekLiveJam(roomId: String, positionMs: Long): Result<Unit> = runCatching {
        mutateRoomAsController(roomId) { _, now ->
            mapOf(
                "position_ms" to positionMs.coerceAtLeast(0L),
                "positionAtMs" to now,
                "updated_at" to now
            )
        }
    }

    suspend fun syncLiveJamPlayback(
        roomId: String,
        trackId: String,
        trackTitle: String,
        trackArtist: String,
        isPlaying: Boolean,
        positionMs: Long,
        coverUrl: String = ""
    ): Result<Unit> = runCatching {
        db.collection("listening_rooms").document(roomId).set(
            mapOf(
                "current_song_id" to trackId,
                "trackTitle" to trackTitle,
                "trackArtist" to trackArtist,
                "coverUrl" to coverUrl,
                "is_playing" to isPlaying,
                "position_ms" to positionMs,
                "positionAtMs" to System.currentTimeMillis(),
                "updated_at" to System.currentTimeMillis()
            ),
            SetOptions.merge()
        ).await()
    }

    suspend fun sendLiveJamReaction(roomId: String, emoji: String, senderName: String = ""): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        db.collection("listening_rooms").document(roomId).set(
            mapOf(
                "lastReactionEmoji" to emoji,
                "lastReactionFrom" to myUid,
                "lastReactionFromName" to senderName,
                "reactionAtMs" to System.currentTimeMillis()
            ),
            SetOptions.merge()
        ).await()
    }

    /**
     * Thêm bài vào Hàng đợi. Nếu phòng chưa phát bài nào thì phát luôn bài này.
     * Giới hạn [MAX_JAM_QUEUE] bài và không cho trùng bài.
     */
    suspend fun addToJamQueue(roomId: String, track: LiveJamQueueTrack): Result<Unit> = runCatching {
        val myUid = currentUid ?: error("Chưa đăng nhập")
        val roomRef = db.collection("listening_rooms").document(roomId)
        val adder = track.addedByUid.ifBlank { myUid }
        val trackMap = mapOf(
            "id" to track.id,
            "song_id" to track.songId,
            "title" to track.title,
            "artist" to track.artist,
            "coverUrl" to track.coverUrl,
            "durationSeconds" to track.durationSeconds,
            "added_by" to adder,
            "addedByName" to track.addedByName
        )
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            check(snap.exists()) { "Phòng không còn tồn tại." }
            val members = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            check(myUid in members) { "Bạn không còn ở trong phòng này." }
            val now = System.currentTimeMillis()
            if (snap.getString("current_song_id").orEmpty().isBlank()) {
                tx.update(
                    roomRef,
                    mapOf(
                        "current_song_id" to track.songId,
                        "trackTitle" to track.title,
                        "trackArtist" to track.artist,
                        "coverUrl" to track.coverUrl,
                        "durationSeconds" to track.durationSeconds,
                        "added_by" to adder,
                        "addedByName" to track.addedByName,
                        "is_playing" to true,
                        "position_ms" to 0L,
                        "positionAtMs" to now,
                        "updated_at" to now
                    )
                )
            } else {
                val queue = (snap.get("queue") as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()
                check(queue.size < MAX_JAM_QUEUE) { "Hàng đợi đã đầy ($MAX_JAM_QUEUE bài)." }
                check(queue.none { it["song_id"] == track.songId }) { "Bài này đã có trong hàng đợi." }
                tx.update(roomRef, "queue", queue + trackMap, "updated_at", now)
            }
            null
        }.await()
        Unit
    }

    /** Xóa bài hát khỏi Hàng đợi. */
    suspend fun removeFromJamQueue(roomId: String, trackId: String): Result<Unit> = runCatching {
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            val currentQueue = (snap.get("queue") as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()
            val updated = currentQueue.filterNot { (it["id"] as? String) == trackId }
            tx.update(roomRef, "queue", updated, "updated_at", System.currentTimeMillis())
            null
        }.await()
    }

    /** Phát bài tiếp theo trong Hàng đợi; hết hàng đợi thì dừng phát. */
    suspend fun skipJamToNext(roomId: String): Result<Unit> = runCatching {
        mutateRoomAsController(roomId) { snap, now ->
            val queue = (snap.get("queue") as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()
            val next = queue.firstOrNull()
            if (next == null) {
                mapOf(
                    "is_playing" to false,
                    "position_ms" to 0L,
                    "positionAtMs" to now,
                    "updated_at" to now
                )
            } else {
                mapOf(
                    "current_song_id" to (next["song_id"] as? String ?: ""),
                    "trackTitle" to (next["title"] as? String ?: ""),
                    "trackArtist" to (next["artist"] as? String ?: ""),
                    "coverUrl" to (next["coverUrl"] as? String ?: ""),
                    "durationSeconds" to ((next["durationSeconds"] as? Number)?.toInt() ?: 0),
                    "added_by" to (next["added_by"] as? String ?: ""),
                    "addedByName" to (next["addedByName"] as? String ?: ""),
                    "is_playing" to true,
                    "position_ms" to 0L,
                    "positionAtMs" to now,
                    "queue" to queue.drop(1),
                    "updated_at" to now
                )
            }
        }
    }

    fun observeLiveJamRoom(roomId: String): Flow<LiveJamRoom?> = callbackFlow {
        val reg = db.collection("listening_rooms").document(roomId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    android.util.Log.e("SocialCollabRepo", "Observe live jam room failed", error)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                if (!snap.exists()) {
                    // Snapshot rỗng lấy từ cache chưa chắc là phòng đã bị xóa.
                    if (!snap.metadata.isFromCache) trySend(null)
                    return@addSnapshotListener
                }
                val rawQueue = (snap.get("queue") as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()
                val parsedQueue = rawQueue.map { item ->
                    LiveJamQueueTrack(
                        id = item["id"] as? String ?: "",
                        songId = item["song_id"] as? String ?: "",
                        title = item["title"] as? String ?: "",
                        artist = item["artist"] as? String ?: "",
                        coverUrl = item["coverUrl"] as? String ?: "",
                        durationSeconds = (item["durationSeconds"] as? Number)?.toInt() ?: 0,
                        addedByUid = item["added_by"] as? String ?: "",
                        addedByName = item["addedByName"] as? String ?: ""
                    )
                }
                trySend(
                    LiveJamRoom(
                        roomId = snap.id,
                        hostId = snap.getString("host_id").orEmpty(),
                        title = snap.getString("room_name").orEmpty().ifBlank { "Live Jam" },
                        memberIds = (snap.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                        maxMembers = (snap.getLong("maxMembers") ?: 6L).toInt(),
                        accessMode = snap.getString("accessMode") ?: LiveJamAccess.ALL,
                        trackId = snap.getString("current_song_id").orEmpty(),
                        trackTitle = snap.getString("trackTitle").orEmpty(),
                        trackArtist = snap.getString("trackArtist").orEmpty(),
                        coverUrl = snap.getString("coverUrl").orEmpty(),
                        addedByUid = snap.getString("added_by").orEmpty(),
                        addedByName = snap.getString("addedByName").orEmpty(),
                        durationSeconds = (snap.getLong("durationSeconds") ?: 0L).toInt(),
                        isPlaying = snap.getBoolean("is_playing") ?: false,
                        positionMs = snap.getLong("position_ms") ?: 0L,
                        updatedAtMs = snap.getLong("updated_at") ?: System.currentTimeMillis(),
                        positionAtMs = snap.getLong("positionAtMs") ?: 0L,
                        guestCanControl = snap.getBoolean("guestCanControl") ?: true,
                        guestCanInvite = snap.getBoolean("guestCanInvite") ?: true,
                        showReactions = snap.getBoolean("showReactions") ?: true,
                        queue = parsedQueue,
                        lastReactionEmoji = snap.getString("lastReactionEmoji"),
                        lastReactionFrom = snap.getString("lastReactionFrom"),
                        lastReactionFromName = snap.getString("lastReactionFromName"),
                        reactionAtMs = snap.getLong("reactionAtMs") ?: 0L
                    )
                )
            }
        awaitClose { reg.remove() }
    }

    // ==================== 3. PLAYLIST CỘNG TÁC (CHỦ / CỘNG TÁC VIÊN / CHỈ XEM) ====================

    private fun toCollabPlaylist(doc: DocumentSnapshot) = CollaborativePlaylist(
        id = doc.id,
        title = doc.getString("name").orEmpty(),
        ownerId = doc.getString("owner_id").orEmpty(),
        members = (doc.get("members") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to CollaboratorRole.fromRaw(v as? String) } }
            ?.toMap().orEmpty(),
        songIds = (doc.get("songIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        updatedAtMs = doc.getTimestamp("updated_at")?.toDate()?.time ?: 0L
    )

    /** Các playlist mình sở hữu (để mời cộng tác) và các playlist được người khác mời vào. */
    fun observeCollaborativePlaylists(): Flow<List<CollaborativePlaylist>> = callbackFlow {
        val uid = currentUid
        if (uid == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        var owned = emptyList<CollaborativePlaylist>()
        var shared = emptyList<CollaborativePlaylist>()
        fun emit() {
            trySend(
                (owned + shared).distinctBy { it.id }
                    .sortedByDescending { it.updatedAtMs }
            )
        }
        val ownedReg = db.collection("playlists").whereEqualTo("owner_id", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) return@addSnapshotListener
                owned = snap?.documents.orEmpty().map { toCollabPlaylist(it) }
                emit()
            }
        val sharedReg = db.collection("playlists").whereArrayContains("collaboratorIds", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) return@addSnapshotListener
                shared = snap?.documents.orEmpty().map { toCollabPlaylist(it) }
                emit()
            }
        awaitClose {
            ownedReg.remove()
            sharedReg.remove()
        }
    }

    /** Mời bạn làm Cộng tác viên hoặc đổi quyền. Chỉ Chủ playlist; không đặt được quyền Chủ. */
    suspend fun setCollaboratorRole(
        playlistId: String,
        targetUid: String,
        role: CollaboratorRole
    ): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        check(role != CollaboratorRole.OWNER) { "Không thể đặt thêm một Chủ playlist." }
        check(targetUid != myUid) { "Bạn đã là Chủ của playlist này." }
        val ref = db.collection("playlists").document(playlistId)
        val snap = ref.get().await()
        if (snap.getString("owner_id") != myUid) {
            throw LocalizedSocialException(
                messageRes = R.string.social_err_owner_only_roles,
                fallbackMessage = "Chỉ Chủ playlist mới được phân quyền."
            )
        }

        ref.set(
            mapOf(
                "members" to mapOf(targetUid to role.name),
                "collaboratorIds" to FieldValue.arrayUnion(targetUid),
                "updated_at" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
    }

    /** Chủ xóa một cộng tác viên, hoặc chính cộng tác viên đó tự rời playlist. */
    suspend fun removeCollaborator(playlistId: String, targetUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: error("Chưa đăng nhập")
        val ref = db.collection("playlists").document(playlistId)
        val ownerId = ref.get().await().getString("owner_id").orEmpty()
        check(targetUid != ownerId) { "Không thể xóa Chủ playlist." }
        check(myUid == ownerId || myUid == targetUid) { "Chỉ Chủ playlist mới được xóa người khác." }
        ref.update(
            FieldPath.of("members", targetUid), FieldValue.delete(),
            "collaboratorIds", FieldValue.arrayRemove(targetUid),
            "updated_at", FieldValue.serverTimestamp()
        ).await()
    }

    private suspend fun requireEditor(playlistId: String): com.google.firebase.firestore.DocumentReference {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val ref = db.collection("playlists").document(playlistId)
        val snap = ref.get().await()
        val ownerId = snap.getString("owner_id").orEmpty()
        val role = (snap.get("members") as? Map<*, *>)?.get(myUid) as? String
        val canEdit = myUid == ownerId ||
            CollaboratorRole.fromRaw(role).let { role != null && (it == CollaboratorRole.EDITOR || it == CollaboratorRole.OWNER) }
        if (!canEdit) {
            throw LocalizedSocialException(
                messageRes = R.string.social_err_not_collaborator,
                fallbackMessage = "Bạn không có quyền chỉnh sửa playlist này."
            )
        }
        return ref
    }

    suspend fun addTrackToCollaborativePlaylist(playlistId: String, songId: String): Result<Unit> = runCatching {
        requireEditor(playlistId).update(
            "songIds", FieldValue.arrayUnion(songId),
            "updated_at", FieldValue.serverTimestamp()
        ).await()
    }

    suspend fun removeTrackFromCollaborativePlaylist(playlistId: String, songId: String): Result<Unit> = runCatching {
        requireEditor(playlistId).update(
            "songIds", FieldValue.arrayRemove(songId),
            "updated_at", FieldValue.serverTimestamp()
        ).await()
    }
}

private const val MAX_JAM_QUEUE = 50

private const val LIVE_JAM_STALE_MS = 6 * 60 * 60 * 1000L

/** Lời mời vào Live Jam: phòng và người mời. */
internal data class LiveJamInvite(val room: LiveJamRoom, val fromUid: String)

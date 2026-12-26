package ntu.ntth.grandsoniq.feature.social.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.network.FirestoreSchema
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.notifications.UserNotificationRepository
import ntu.ntth.grandsoniq.navigation.AppDestination
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class SocialCollabRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val userNotificationRepository: UserNotificationRepository? = null,
    private val appLocaleManager: AppLocaleManager? = null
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
        val myListenedCount = (myDoc.getLong("listened_track_count") ?: myDoc.getLong("listenedTrackCount") ?: 0L).toInt()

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

        if (existing.exists() && (existing.getString("date_key") ?: existing.getString("dateKey")) == todayKey) {
            return@runCatching BlendSession(
                id = pairId,
                memberIds = listOf(myUid, friend.id),
                matchPercent = (existing.getLong("match_percent") ?: existing.getLong("matchPercent") ?: 75L).toInt(),
                blendedSongIds = ((existing.get("blended_song_ids") ?: existing.get("blendedSongIds")) as? List<*>)
                    ?.filterIsInstance<String>().orEmpty(),
                dateKey = todayKey
            )
        }

        val myTopArtists = ((myDoc.get("top_artists") ?: myDoc.get("topArtists")) as? List<*>)
            ?.filterIsInstance<String>().orEmpty().toSet()
        val friendDoc = db.collection("users").document(friend.id).get().await()
        val friendTopArtists = ((friendDoc.get("top_artists") ?: friendDoc.get("topArtists")) as? List<*>)
            ?.filterIsInstance<String>().orEmpty().toSet()

        val commonArtists = myTopArtists.intersect(friendTopArtists)
        val totalUnique = (myTopArtists + friendTopArtists).size.coerceAtLeast(1)
        val matchPercent = (((commonArtists.size.toDouble() / totalUnique) * 60) + 40).toInt().coerceIn(40, 99)

        val myRecentSongs = ((myDoc.get("recent_song_ids") ?: myDoc.get("recentSongIds")) as? List<*>)
            ?.filterIsInstance<String>().orEmpty()
        val friendRecentSongs = ((friendDoc.get("recent_song_ids") ?: friendDoc.get("recentSongIds")) as? List<*>)
            ?.filterIsInstance<String>().orEmpty()
        val blendedSongs = myRecentSongs.zip(friendRecentSongs)
            .flatMap { listOf(it.first, it.second) }
            .distinct()
            .take(20)

        val payload = mapOf(
            "member_ids" to listOf(myUid, friend.id),
            "match_percent" to matchPercent,
            "blended_song_ids" to blendedSongs,
            "date_key" to todayKey,
            "updated_at" to FieldValue.serverTimestamp()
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
        val doc = db.collection("users").document(myUid).get().await()
        (doc.getLong("listened_track_count") ?: doc.getLong("listenedTrackCount") ?: 0L).toInt()
    }

    // ==================== 2. LIVE JAM (4-6 NGƯỜI, ĐỒNG BỘ LỆCH 1-2S) ====================

    suspend fun createLiveJamRoom(
        initialTrackId: String = "",
        initialTrackTitle: String = "",
        initialTrackArtist: String = "",
        title: String = "",
        discoverable: Boolean = true,
        initialIsPlaying: Boolean = true,
        initialPositionMs: Long = 0L
    ): Result<LiveJamRoom> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val hostName = resolveActorNameOrNull(myUid).orEmpty()
        val now = System.currentTimeMillis()
        val cleanTitle = title.trim().take(40)
        val isPlaying = initialTrackId.isNotBlank() && initialIsPlaying
        val startMs = if (initialTrackId.isBlank()) 0L else initialPositionMs.coerceAtLeast(0L)
        val data = mapOf(
            "title" to cleanTitle,
            "host_id" to myUid,
            "member_ids" to listOf(myUid),
            "max_members" to 6,
            "track_id" to initialTrackId,
            "track_title" to initialTrackTitle,
            "track_artist" to initialTrackArtist,
            "is_playing" to isPlaying,
            "position_ms" to startMs,
            "updated_at_ms" to now,
            "active_at_ms" to serverNowMs(),
            "last_seen" to mapOf(myUid to FieldValue.serverTimestamp()),
            "updated_at_server" to FieldValue.serverTimestamp(),
            "is_discoverable" to discoverable
        )
        // Mã phòng cũng là ID tài liệu; trùng mã thì sinh mã khác, không ghi đè phòng của người khác
        repeat(ROOM_CODE_ATTEMPTS) {
            val code = LiveJamRoomCode.generate(hostName)
            val roomRef = db.collection("listening_rooms").document(code)
            val created = db.runTransaction { tx ->
                if (tx.get(roomRef).exists()) {
                    false
                } else {
                    tx.set(roomRef, data)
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
                    isPlaying = isPlaying,
                    positionMs = startMs,
                    updatedAtMs = now,
                    title = cleanTitle
                )
            }
        }
        error("Không tạo được mã phòng, vui lòng thử lại.")
    }

    /** Hỏi thẳng máy chủ xem mình còn ở trong phòng không (dùng khi khôi phục phòng đã lưu). */
    suspend fun isLiveJamMember(roomId: String): Result<Boolean> = runCatching {
        val myUid = currentUid ?: return@runCatching false
        val snap = db.collection("listening_rooms").document(roomId).get(Source.SERVER).await()
        val members = (snap.get("member_ids") ?: snap.get("memberIds")) as? List<*>
        members?.contains(myUid) == true
    }

    suspend fun joinLiveJamRoom(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) {
                throw IllegalStateException("Không tìm thấy phòng Live Jam này.")
            }
            val members = ((snap.get("member_ids") ?: snap.get("memberIds")) as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            val max = (snap.getLong("max_members") ?: snap.getLong("maxMembers") ?: 6L).toInt()
            if (myUid !in members) {
                if (members.size >= max) {
                    throw LocalizedSocialException(
                        messageRes = R.string.social_err_live_jam_full,
                        formatArgs = listOf(max),
                        fallbackMessage = "Phòng Live Jam đã đạt tối đa $max người."
                    )
                }
                // Không đụng updated_at_ms: đó là mốc tính vị trí phát
                tx.update(
                    roomRef,
                    "member_ids", members + myUid,
                    "last_seen.$myUid", FieldValue.serverTimestamp(),
                    "active_at_ms", serverNowMs()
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
        syncServerClock()
        val since = serverNowMs() - LIVE_JAM_ACTIVE_WINDOW_MS
        val snaps = db.collection("listening_rooms")
            .whereGreaterThan("active_at_ms", since)
            .orderBy("active_at_ms", Query.Direction.DESCENDING)
            .limit(30)
            .get()
            .await()
        snaps.documents.filter { doc ->
            val members = ((doc.get("member_ids") ?: doc.get("memberIds")) as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            val max = (doc.getLong("max_members") ?: doc.getLong("maxMembers") ?: 6L).toInt()
            doc.getBoolean("is_discoverable") != false &&
                members.isNotEmpty() && myUid !in members && members.size < max
        }.randomOrNull()?.id
    }

    /** Rời phòng: xóa mình khỏi danh sách, chuyển chủ phòng nếu cần, xóa phòng nếu không còn ai. */
    suspend fun leaveLiveJamRoom(roomId: String, newHostId: String? = null): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) return@runTransaction null
            val members = ((snap.get("member_ids") ?: snap.get("memberIds")) as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            if (myUid !in members) return@runTransaction null
            val remaining = members - myUid
            if (remaining.isEmpty()) {
                tx.delete(roomRef)
            } else {
                val updates = mutableMapOf<String, Any>("member_ids" to remaining)
                val currentHost = snap.getString("host_id") ?: snap.getString("hostId")
                if (currentHost == myUid) updates["host_id"] = newHostId?.takeIf { it in remaining } ?: remaining.first()
                tx.update(roomRef, updates)
            }
            null
        }.await()
        Unit
    }

    private fun serverNowMs(): Long = System.currentTimeMillis() + clockOffsetMs

    /**
     * Báo mình còn trong phòng, đồng thời loại tối đa một thành viên đã mất kết nối
     * (mỗi lần một người để Security Rules kiểm tra được). Chủ phòng mất kết nối thì chuyển quyền.
     */
    suspend fun heartbeatLiveJam(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val ref = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val members = (snap.get("member_ids") as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (myUid !in members) return@runTransaction null
            val seen = snap.get("last_seen") as? Map<*, *>
            val limit = serverNowMs() - LIVE_JAM_MEMBER_TIMEOUT_MS
            val gone = members.firstOrNull { id ->
                val at = (seen?.get(id) as? com.google.firebase.Timestamp)?.toDate()?.time
                id != myUid && at != null && at < limit
            }
            val updates = mutableMapOf<String, Any>(
                "last_seen.$myUid" to FieldValue.serverTimestamp(),
                "active_at_ms" to serverNowMs()
            )
            if (gone != null) {
                updates["member_ids"] = members - gone
                if (snap.getString("host_id") == gone) updates["host_id"] = myUid
            }
            tx.update(ref, updates)
            null
        }.await()
        Unit
    }

    /** Chủ phòng đóng phòng cho tất cả thành viên. */
    suspend fun closeLiveJamRoom(roomId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            val host = snap.getString("host_id") ?: snap.getString("hostId")
            if (snap.exists() && host == myUid) tx.delete(roomRef)
            null
        }.await()
        Unit
    }

    suspend fun syncLiveJamPlayback(
        roomId: String,
        trackId: String,
        trackTitle: String,
        trackArtist: String,
        isPlaying: Boolean,
        positionMs: Long
    ): Result<Unit> = runCatching {
        db.collection("listening_rooms").document(roomId).update(
            mapOf(
                "track_id" to trackId,
                "track_title" to trackTitle,
                "track_artist" to trackArtist,
                "is_playing" to isPlaying,
                "position_ms" to positionMs,
                "updated_at_ms" to System.currentTimeMillis(),
                "updated_at_server" to FieldValue.serverTimestamp()
            )
        ).await()
        Unit
    }

    suspend fun sendLiveJamReaction(roomId: String, emoji: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: return@runCatching
        db.collection("listening_rooms").document(roomId).update(
            mapOf(
                "last_reaction_emoji" to emoji,
                "last_reaction_from" to myUid,
                "reaction_counts.$emoji" to FieldValue.increment(1),
                "reaction_at_ms" to System.currentTimeMillis()
            )
        ).await()
        Unit
    }

    // ---- Giờ server: bù lệch đồng hồ giữa các máy ----
    @Volatile private var clockOffsetMs = 0L

    suspend fun syncServerClock() {
        val uid = currentUid ?: return
        runCatching {
            val ref = db.collection("users").document(uid)
            val start = System.currentTimeMillis()
            ref.set(mapOf("clock_ping" to FieldValue.serverTimestamp()), SetOptions.merge()).await()
            val end = System.currentTimeMillis()
            val server = ref.get(com.google.firebase.firestore.Source.SERVER).await()
                .getTimestamp("clock_ping")?.toDate()?.time
            if (server != null) clockOffsetMs = server - (start + end) / 2
        }.onFailure { android.util.Log.w("SocialCollabRepo", "Clock sync failed", it) }
    }

    /** Mã bài kèm chữ để tìm (tên bài, nghệ sĩ). Đọc tối đa 500 bài. */
    suspend fun loadSongSearchIndex(): Result<List<Pair<String, String>>> = runCatching {
        db.collection("songs").limit(500).get().await().documents.map { doc ->
            doc.id to listOf("title", "artist_name", "artistName", "artist")
                .mapNotNull { doc.get(it) as? String }
                .joinToString(" ")
        }
    }

    // ---- Hàng chờ chung ----
    private fun parseQueue(raw: Any?): List<LiveJamTrack> = (raw as? List<*>).orEmpty().mapNotNull { item ->
        val map = item as? Map<*, *> ?: return@mapNotNull null
        LiveJamTrack(
            id = map["id"] as? String ?: return@mapNotNull null,
            title = map["title"] as? String ?: "",
            artist = map["artist"] as? String ?: "",
            durationMs = (map["duration_ms"] as? Number)?.toLong() ?: 0L,
            addedBy = map["added_by"] as? String ?: "",
            voters = (map["voters"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        )
    }

    private fun queueData(queue: List<LiveJamTrack>): List<Map<String, Any>> = queue.map {
        mapOf(
            "id" to it.id, "title" to it.title, "artist" to it.artist,
            "duration_ms" to it.durationMs, "added_by" to it.addedBy, "voters" to it.voters
        )
    }

    /** Sửa hàng chờ trong transaction; [change] trả về null nếu không được phép. */
    private suspend fun editQueue(
        roomId: String,
        change: (queue: List<LiveJamTrack>, uid: String, isHost: Boolean, allowed: (String) -> Boolean) -> List<LiveJamTrack>?
    ): Result<Unit> = runCatching {
        val uid = currentUid ?: return@runCatching
        val ref = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            if (uid !in (snap.get("member_ids") as? List<*>).orEmpty()) return@runTransaction null
            val isHost = snap.getString("host_id") == uid
            val next = change(parseQueue(snap.get("queue")), uid, isHost) { field ->
                isHost || (snap.getBoolean(field) ?: (field == "allow_add"))
            }
            if (next != null) tx.update(ref, "queue", queueData(next))
            null
        }.await()
        Unit
    }

    suspend fun addToLiveJamQueue(roomId: String, track: LiveJamTrack) =
        editQueue(roomId) { queue, uid, _, allowed ->
            if (!allowed("allow_add") || queue.size >= 50 || queue.any { it.id == track.id }) null
            else queue + track.copy(addedBy = uid)
        }

    suspend fun voteLiveJamTrack(roomId: String, trackId: String) =
        editQueue(roomId) { queue, uid, _, _ ->
            queue.map {
                if (it.id != trackId) it
                else it.copy(voters = if (uid in it.voters) it.voters - uid else it.voters + uid)
            }
        }

    suspend fun moveLiveJamTrack(roomId: String, trackId: String, delta: Int) =
        editQueue(roomId) { queue, _, _, allowed ->
            val from = queue.indexOfFirst { it.id == trackId }
            val to = from + delta
            if (!allowed("allow_reorder") || from < 0 || to !in queue.indices) null
            else queue.toMutableList().apply { add(to, removeAt(from)) }
        }

    suspend fun removeLiveJamTrack(roomId: String, trackId: String) =
        editQueue(roomId) { queue, uid, isHost, _ ->
            queue.filterNot { it.id == trackId && (isHost || it.addedBy == uid) }
        }

    /** Chuyển bài: bài host chọn, nếu không thì bài nhiều phiếu nhất (bằng phiếu lấy bài đứng trước). */
    suspend fun playNextLiveJamTrack(roomId: String, fromTrackId: String, pickId: String?): Result<Unit> = runCatching {
        val uid = currentUid ?: return@runCatching
        val ref = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val isHost = snap.getString("host_id") == uid
            val canSkip = isHost || (pickId == null && snap.getBoolean("allow_skip") == true)
            // Bài đã đổi rồi thì bỏ qua, tránh hai người bấm cùng lúc nhảy 2 bài
            if (!canSkip || snap.getString("track_id").orEmpty() != fromTrackId) return@runTransaction null
            val queue = parseQueue(snap.get("queue"))
            val next = (if (pickId != null) queue.firstOrNull { it.id == pickId }
            else queue.maxByOrNull { it.voters.size }) ?: return@runTransaction null
            tx.update(
                ref,
                mapOf(
                    "track_id" to next.id,
                    "track_title" to next.title,
                    "track_artist" to next.artist,
                    "queue" to queueData(queue.filterNot { it.id == next.id }),
                    "is_playing" to true,
                    "position_ms" to 0L,
                    "updated_at_ms" to System.currentTimeMillis(),
                    "updated_at_server" to FieldValue.serverTimestamp()
                )
            )
            null
        }.await()
        Unit
    }

    suspend fun setLiveJamPermission(roomId: String, field: String, value: Boolean): Result<Unit> = runCatching {
        db.collection("listening_rooms").document(roomId).update(field, value).await()
        Unit
    }

    fun observeLiveJamRoom(roomId: String): Flow<LiveJamRoom?> = callbackFlow {
        val reg = db.collection("listening_rooms").document(roomId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    android.util.Log.e("SocialCollabRepo", "Observe live jam room failed", error)
                    close(error)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                if (!snap.exists()) {
                    // Bộ nhớ đệm chưa có tài liệu không có nghĩa là phòng đã đóng
                    if (!snap.metadata.isFromCache) trySend(null)
                    return@addSnapshotListener
                }
                trySend(
                    LiveJamRoom(
                        roomId = snap.id,
                        title = snap.getString("title").orEmpty(),
                        reactionCounts = (snap.get("reaction_counts") as? Map<*, *>)
                            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toInt() ?: 0) } }
                            ?.toMap().orEmpty(),
                        queue = parseQueue(snap.get("queue")),
                        allowAdd = snap.getBoolean("allow_add") ?: true,
                        allowReorder = snap.getBoolean("allow_reorder") ?: false,
                        allowSkip = snap.getBoolean("allow_skip") ?: false,
                        hostId = snap.getString("host_id") ?: snap.getString("hostId").orEmpty(),
                        memberIds = ((snap.get("member_ids") ?: snap.get("memberIds")) as? List<*>)
                            ?.filterIsInstance<String>().orEmpty(),
                        maxMembers = (snap.getLong("max_members") ?: snap.getLong("maxMembers") ?: 6L).toInt(),
                        trackId = snap.getString("track_id") ?: snap.getString("trackId").orEmpty(),
                        trackTitle = snap.getString("track_title") ?: snap.getString("trackTitle").orEmpty(),
                        trackArtist = snap.getString("track_artist") ?: snap.getString("trackArtist").orEmpty(),
                        isPlaying = snap.getBoolean("is_playing") ?: snap.getBoolean("isPlaying") ?: false,
                        positionMs = snap.getLong("position_ms") ?: snap.getLong("positionMs") ?: 0L,
                        updatedAtMs = snap.getTimestamp("updated_at_server")?.toDate()?.time?.minus(clockOffsetMs)
                            ?: snap.getLong("updated_at_ms") ?: snap.getLong("updatedAtMs") ?: System.currentTimeMillis(),
                        lastReactionEmoji = snap.getString("last_reaction_emoji") ?: snap.getString("lastReactionEmoji"),
                        lastReactionFrom = snap.getString("last_reaction_from") ?: snap.getString("lastReactionFrom")
                    )
                )
            }
        awaitClose { reg.remove() }
    }

    // ==================== 3. PLAYLIST CỘNG TÁC (CHỦ / BIÊN TẬP / CHỈ XEM) ====================

    suspend fun setCollaboratorRole(
        playlistId: String,
        targetUid: String,
        role: CollaboratorRole
    ): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val ref = db.collection("playlists").document(playlistId)
        val snap = ref.get().await()
        val ownerId = snap.getString("owner_id") ?: snap.getString("ownerId")
        if (ownerId != myUid) {
            throw LocalizedSocialException(
                messageRes = R.string.social_err_owner_only_roles,
                fallbackMessage = "Chỉ Chủ playlist mới được phân quyền."
            )
        }

        ref.set(
            mapOf(
                "members" to mapOf(targetUid to role.name),
                "collaborator_ids" to FieldValue.arrayUnion(targetUid)
            ),
            SetOptions.merge()
        ).await()
        if (targetUid != myUid) {
            runCatching {
                val actorName = resolveActorName(myUid)
                val playlistTitle = (snap.getString("name") ?: "").trim().ifBlank { "Playlist" }
                userNotificationRepository?.recordNotification(
                    uid = targetUid,
                    request = PushNavigationRequest(
                        notificationId = "collab_role_${playlistId}_$targetUid",
                        category = PushNotificationCategory.SOCIAL,
                        title = appLocaleManager?.getString(R.string.notif_collab_added_title)
                            ?: "Bạn được mời cộng tác playlist",
                        body = appLocaleManager?.getString(R.string.notif_collab_added_body, actorName, playlistTitle)
                            ?: "$actorName đã mời bạn tham gia playlist \"$playlistTitle\".",
                        playlistId = playlistId,
                        actorUid = myUid,
                        targetRoute = AppDestination.PlaylistDetail.createRoute(playlistId, isCollabInvite = true)
                    ),
                    source = FirestoreSchema.NotificationSources.SOCIAL
                )
            }
        }
    }

    suspend fun addTrackToCollaborativePlaylist(playlistId: String, songId: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val ref = db.collection("playlists").document(playlistId)
        val snap = ref.get().await()
        val ownerId = (snap.getString("owner_id") ?: snap.getString("ownerId")).orEmpty()
        val membersMap = snap.get("members") as? Map<*, *>
        if (myUid != ownerId && membersMap?.containsKey(myUid) != true) {
            throw LocalizedSocialException(
                messageRes = R.string.social_err_not_collaborator,
                fallbackMessage = "Bạn không phải cộng tác viên của playlist này."
            )
        }
        ref.update("song_ids", FieldValue.arrayUnion(songId)).await()
        if (ownerId.isNotBlank() && ownerId != myUid) {
            runCatching {
                val actorName = resolveActorName(myUid)
                val playlistTitle = (snap.getString("name") ?: "").trim().ifBlank { "Playlist" }
                val songTitle = runCatching {
                    db.collection("songs").document(songId).get().await().getString("title")?.trim()
                }.getOrNull().orEmpty().ifBlank { "Bài hát mới" }
                userNotificationRepository?.recordNotification(
                    uid = ownerId,
                    request = PushNavigationRequest(
                        notificationId = "collab_track_${playlistId}_${songId}_$myUid",
                        category = PushNotificationCategory.SOCIAL,
                        title = appLocaleManager?.getString(R.string.notif_collab_track_title, playlistTitle)
                            ?: "Playlist \"$playlistTitle\" có bài hát mới",
                        body = appLocaleManager?.getString(R.string.notif_collab_track_body, actorName, songTitle)
                            ?: "$actorName vừa thêm \"$songTitle\".",
                        playlistId = playlistId,
                        songId = songId,
                        actorUid = myUid
                    ),
                    source = FirestoreSchema.NotificationSources.SOCIAL
                )
            }
        }
    }

    suspend fun inviteFriendToLiveJam(roomId: String, targetUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        require(roomId.isNotBlank() && targetUid.isNotBlank() && targetUid != myUid)
        val actorName = resolveActorName(myUid)
        userNotificationRepository?.recordNotification(
            uid = targetUid,
            request = PushNavigationRequest(
                notificationId = "livejam_${roomId}_$myUid",
                category = PushNotificationCategory.SOCIAL,
                title = appLocaleManager?.getString(R.string.notif_live_jam_invite_title, actorName)
                    ?: "$actorName mời bạn tham gia Live Jam",
                body = appLocaleManager?.getString(R.string.notif_live_jam_invite_body)
                    ?: "Vào nghe nhạc trực tiếp cùng phòng ngay!",
                actorUid = myUid,
                targetRoute = "livejam/$roomId"
            ),
            source = FirestoreSchema.NotificationSources.SOCIAL
        )?.getOrThrow()
        Unit
    }

    /** Chủ phòng đá thành viên ra khỏi phòng Live Jam. */
    suspend fun kickLiveJamMember(roomId: String, memberUid: String): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        require(memberUid.isNotBlank() && memberUid != myUid) {
            "Không thể tự mời ra khỏi phòng của chính mình."
        }
        val roomRef = db.collection("listening_rooms").document(roomId)
        db.runTransaction { tx ->
            val snap = tx.get(roomRef)
            if (!snap.exists()) return@runTransaction null
            val hostId = snap.getString("host_id") ?: snap.getString("hostId")
            if (hostId != myUid) {
                throw SecurityException("Chỉ chủ phòng mới được mời thành viên ra khỏi phòng.")
            }
            val members = ((snap.get("member_ids") ?: snap.get("memberIds")) as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            // Không đụng updated_at_ms: đó là mốc tính vị trí phát
            tx.update(roomRef, "member_ids", members - memberUid)
            null
        }.await()
        Unit
    }

    /** Thành viên trong phòng thêm bài hát vào `room_queue`. */
    suspend fun addSongToRoomQueue(
        roomId: String,
        songId: String,
        songTitle: String,
        artistName: String
    ): Result<Unit> = runCatching {
        val myUid = currentUid ?: throw LocalizedSocialException(
            messageRes = R.string.social_err_not_signed_in,
            fallbackMessage = "Chưa đăng nhập"
        )
        val queueRef = db.collection("room_queue").document("${roomId}__${songId}__${System.currentTimeMillis()}")
        queueRef.set(
            mapOf(
                "id" to queueRef.id,
                "room_id" to roomId,
                "song_id" to songId,
                "song_title" to songTitle,
                "artist_name" to artistName,
                "added_by_uid" to myUid,
                "created_at" to com.google.firebase.Timestamp.now()
            )
        ).await()
        Unit
    }

    private suspend fun resolveActorName(uid: String): String =
        resolveActorNameOrNull(uid)
            ?: appLocaleManager?.getString(R.string.notif_user_follow_fallback)
            ?: "Một người dùng"

    private suspend fun resolveActorNameOrNull(uid: String): String? {
        val authName = auth.currentUser?.displayName?.trim().orEmpty()
        if (authName.isNotEmpty()) return authName
        val doc = runCatching { db.collection("users").document(uid).get().await() }.getOrNull()
        return listOf("display_name", "name", "displayName", "username")
            .firstNotNullOfOrNull { key -> doc?.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }
    }
}

private const val LIVE_JAM_ACTIVE_WINDOW_MS = 5 * 60 * 1000L
private const val LIVE_JAM_MEMBER_TIMEOUT_MS = 90 * 1000L
private const val ROOM_CODE_ATTEMPTS = 8

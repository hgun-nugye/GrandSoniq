package ntu.ntth.grandsoniq.feature.social.data

import androidx.compose.runtime.Immutable
import javax.inject.Inject
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import javax.inject.Singleton

@Immutable
internal data class BlendSummary(
    val id: String,
    val name: String,
    val memberIds: List<String>,
    val matchPercent: Int,
    val songCount: Int,
    val updatedAtMs: Long,
    val isFavorite: Boolean,
    val songIds: List<String>,
    val description: String,
    val source: String,
    val frequency: String,
    val allowAdd: Boolean,
    val notify: Boolean,
    val isNew: Boolean
) {
    val isDue: Boolean get() {
        val days = when (frequency) { "daily" -> 1; "weekly" -> 7; else -> return false }
        return System.currentTimeMillis() - updatedAtMs >= days * DAY_MS
    }
}

internal const val DAY_MS = 86_400_000L

@Immutable
internal data class BlendDraft(
    val name: String,
    val friendIds: List<String>,
    val source: String,
    val frequency: String,
    val description: String,
    val allowAdd: Boolean,
    val notify: Boolean
)

@Singleton
internal class BlendLibraryRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore
) {
    val myUid: String? get() = auth.currentUser?.uid

    fun observeMyBlends(): Flow<List<BlendSummary>> = callbackFlow {
        val uid = myUid
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val reg = db.collection("blends").whereArrayContains("memberIds", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                trySend(snap?.documents.orEmpty().map { toSummary(it, uid) }.sortedByDescending { it.updatedAtMs })
            }
        awaitClose { reg.remove() }
    }

    private fun toSummary(doc: DocumentSnapshot, uid: String) = BlendSummary(
        id = doc.id,
        name = doc.getString("name").orEmpty(),
        memberIds = strings(doc, "memberIds"),
        matchPercent = (doc.getLong("matchPercent") ?: 0L).toInt(),
        songCount = (strings(doc, "addedSongIds") + strings(doc, "blendedSongIds")).distinct().size,
        updatedAtMs = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: 0L,
        isFavorite = uid in strings(doc, "favoriteBy"),
        songIds = (strings(doc, "addedSongIds") + strings(doc, "blendedSongIds")).distinct(),
        description = doc.getString("description").orEmpty(),
        source = doc.getString("source") ?: "all",
        frequency = doc.getString("frequency") ?: "daily",
        allowAdd = doc.getBoolean("allowMemberAdd") ?: false,
        notify = doc.getBoolean("notifyOnUpdate") ?: false,
        isNew = doc.get("seenBy") != null && uid !in strings(doc, "seenBy")
    )

    private fun strings(doc: DocumentSnapshot, key: String): List<String> =
        (doc.get(key) as? List<*>)?.filterIsInstance<String>().orEmpty()

    suspend fun setFavorite(blendId: String, favorite: Boolean): Result<Unit> = runCatching {
        val uid = myUid ?: return@runCatching
        val change = if (favorite) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)
        db.collection("blends").document(blendId).update("favoriteBy", change).await()
    }

    suspend fun create(draft: BlendDraft): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        check(draft.friendIds.isNotEmpty()) { "Hãy chọn ít nhất một người bạn." }
        check(draft.friendIds.size <= 5) { "Một Blend có tối đa 6 người." }
        val members = (listOf(uid) + draft.friendIds).distinct()
        val docs = members.map { db.collection("users").document(it).get().await() }
        check(docs.all { (it.getLong("listenedTrackCount") ?: 0L) >= 5 }) {
            "Mỗi thành viên cần nghe ít nhất 5 bài ở chế độ công khai."
        }
        val (match, songs) = mix(docs, draft.source)

        val blends = db.collection("blends")
        val ref = if (members.size == 2) blends.document(members.sorted().joinToString("_")) else blends.document()
        ref.set(
            mapOf(
                "memberIds" to members,
                "name" to draft.name,
                "description" to draft.description,
                "source" to draft.source,
                "frequency" to draft.frequency,
                "allowMemberAdd" to draft.allowAdd,
                "notifyOnUpdate" to draft.notify,
                "matchPercent" to match,
                "blendedSongIds" to songs,
                "seenBy" to if (draft.notify) listOf(uid) else members,
                "dateKey" to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        ).await()
    }

    private fun mix(docs: List<DocumentSnapshot>, source: String): Pair<Int, List<String>> {
        val mine = strings(docs.first(), "topArtists").toSet()
        // Độ trùng gu: trung bình giữa người đầu tiên và từng người còn lại.
        val match = docs.drop(1).map { doc ->
            val theirs = strings(doc, "topArtists").toSet()
            val total = (mine + theirs).size.coerceAtLeast(1)
            (mine.intersect(theirs).size * 60.0 / total + 40).toInt().coerceIn(40, 99)
        }.average().toInt()

        val cutoff = when (source) {
            "30d" -> System.currentTimeMillis() - 30 * DAY_MS
            "6m" -> System.currentTimeMillis() - 182 * DAY_MS
            else -> 0L
        }
        val perMember = docs.map { doc ->
            val played = (doc.get("playedAt") as? Map<*, *>).orEmpty().entries
                .mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toLong() ?: 0L) } }
            val timed = played.filter { it.second >= cutoff }.sortedByDescending { it.second }.map { it.first }
            // Dữ liệu cũ chưa có thời điểm nghe nên chỉ dùng cho "Mọi lúc" hoặc khi chưa có playedAt.
            if (source == "all" || played.isEmpty()) (timed + strings(doc, "recentSongIds").asReversed()).distinct()
            else timed
        }
        val songs = (0 until (perMember.maxOfOrNull { it.size } ?: 0))
            .flatMap { i -> perMember.mapNotNull { it.getOrNull(i) } }
            .distinct().take(20)
        return match to songs
    }

    private fun ref(id: String) = db.collection("blends").document(id)

    suspend fun refresh(blend: BlendSummary): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        val docs = blend.memberIds.map { db.collection("users").document(it).get().await() }
        val (match, songs) = mix(docs, blend.source)
        ref(blend.id).update(
            mapOf(
                "matchPercent" to match,
                "blendedSongIds" to songs,
                "dateKey" to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                "updatedAt" to FieldValue.serverTimestamp(),
                "seenBy" to if (blend.notify) listOf(uid) else blend.memberIds
            )
        ).await()
    }

    suspend fun markSeen(id: String): Result<Unit> = runCatching {
        val uid = myUid ?: return@runCatching
        ref(id).update("seenBy", FieldValue.arrayUnion(uid)).await()
    }

    suspend fun addMyCurrentSong(id: String): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        val songId = db.collection("users").document(uid).get().await().getString("currentSongId")
        check(!songId.isNullOrBlank()) { "Hãy phát một bài (không ở chế độ riêng tư) rồi thử lại." }
        ref(id).update("addedSongIds", FieldValue.arrayUnion(songId)).await()
    }

    /** Tra cứu thông tin bài hát (tên, nghệ sĩ, ảnh bìa) theo id, giữ nguyên thứ tự; bỏ bài không tồn tại. */
    suspend fun lookupSongs(ids: List<String>): Result<List<BlendSong>> = runCatching {
        coroutineScope {
            ids.map { id ->
                async {
                    val doc = db.collection("songs").document(id).get().await()
                    val title = first(doc, "title", "name")
                    if (title.isEmpty()) null
                    else BlendSong(
                        id, title,
                        first(doc, "artist", "artistName", "artist_name"),
                        first(doc, "coverUrl", "cover_url", "imageUrl", "image_url", "thumbnail"),
                        ""
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    /** Lưu danh sách bài thành playlist riêng của mình (dùng cho Blend vừa tạo, chưa có BlendSummary). */
    suspend fun saveSongsAsPlaylist(title: String, songIds: List<String>): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        check(songIds.isNotEmpty()) { "Blend chưa có bài hát để lưu." }
        db.collection("playlists").add(
            mapOf(
                "owner_id" to uid,
                "name" to title,
                "songIds" to songIds,
                "created_at" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun saveAsPlaylist(blend: BlendSummary, title: String): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        check(blend.songIds.isNotEmpty()) { "Blend chưa có bài hát để lưu." }
        db.collection("playlists").add(
            mapOf(
                "owner_id" to uid,
                "name" to title,
                "songIds" to blend.songIds,
                "created_at" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun leave(blend: BlendSummary): Result<Unit> = runCatching {
        val uid = checkNotNull(myUid) { "Chưa đăng nhập" }
        if (blend.memberIds.size <= 2) ref(blend.id).delete().await()
        else ref(blend.id).update("memberIds", FieldValue.arrayRemove(uid)).await()
    }

    /** Tên collection và tên trường bài hát là giả định, sửa tại đây nếu khác. */
    suspend fun loadDetail(blend: BlendSummary): Result<BlendDetail> = runCatching {
        val users = blend.memberIds.map { db.collection("users").document(it).get().await() }
        val members = users.map {
            BlendMember(it.id, first(it, "avatar_url", "avatarUrl", "photoUrl"))
        }.sortedByDescending { it.id == myUid }
        val names = users.associate { it.id to first(it, "display_name", "name", "displayName", "username") }
        val heard = users.associate {
            it.id to (strings(it, "recentSongIds") + (it.get("playedAt") as? Map<*, *>).orEmpty().keys.filterIsInstance<String>()).toSet()
        }
        val songs = blend.songIds.mapNotNull { id ->
            val doc = db.collection("songs").document(id).get().await()
            val title = first(doc, "title", "name")
            if (title.isEmpty()) return@mapNotNull null
            val by = heard.filterValues { id in it }.keys
            val origin = when {
                by.size == users.size -> if (users.size == 2) "Cả hai cùng nghe" else "Cả nhóm cùng nghe"
                by.size == 1 && by.first() == myUid -> "Từ gu của bạn"
                by.size == 1 -> "Từ gu của ${names[by.first()]}"
                else -> ""
            }
            BlendSong(
                id, title,
                first(doc, "artist", "artistName", "artist_name"),
                first(doc, "coverUrl", "cover_url", "imageUrl", "image_url", "thumbnail"),
                origin
            )
        }
        BlendDetail(members, songs)
    }

    private fun first(doc: DocumentSnapshot, vararg keys: String): String =
        keys.firstNotNullOfOrNull { (doc.get(it) as? String)?.takeIf(String::isNotBlank) }.orEmpty()

    suspend fun removeSong(blendId: String, songId: String): Result<Unit> = runCatching {
        ref(blendId).update(
            "blendedSongIds", FieldValue.arrayRemove(songId),
            "addedSongIds", FieldValue.arrayRemove(songId)
        ).await()
    }
}

internal data class BlendMember(val id: String, val avatarUrl: String)
internal data class BlendSong(val id: String, val title: String, val artist: String, val coverUrl: String, val origin: String)
internal data class BlendDetail(val members: List<BlendMember>, val songs: List<BlendSong>)

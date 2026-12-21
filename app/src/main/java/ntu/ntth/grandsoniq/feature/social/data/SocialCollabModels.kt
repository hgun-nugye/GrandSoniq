package ntu.ntth.grandsoniq.feature.social.data

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import ntu.ntth.grandsoniq.R

internal class LocalizedSocialException(
    @param:StringRes val messageRes: Int,
    val formatArgs: List<Any> = emptyList(),
    fallbackMessage: String
) : IllegalStateException(fallbackMessage)

internal enum class CollaboratorRole(
    val label: String,
    @param:StringRes val labelRes: Int
) {
    OWNER("Chủ", R.string.social_collab_role_owner),
    EDITOR("Cộng tác viên", R.string.social_collab_role_editor),
    VIEWER("Chỉ xem", R.string.social_collab_role_viewer);

    companion object {
        fun fromRaw(value: String?): CollaboratorRole = when (value?.trim()?.lowercase()) {
            "owner" -> OWNER
            "viewer" -> VIEWER
            else -> EDITOR
        }
    }
}

@Immutable
internal data class CollaborativePlaylist(
    val id: String,
    val title: String,
    val ownerId: String,
    val members: Map<String, CollaboratorRole> = emptyMap(),
    val songIds: List<String> = emptyList(),
    val updatedAtMs: Long = 0L
) {
    fun roleOf(uid: String): CollaboratorRole =
        if (uid == ownerId) CollaboratorRole.OWNER else members[uid] ?: CollaboratorRole.EDITOR

    /** Chỉ Chủ và Cộng tác viên được thêm/xóa bài; "Chỉ xem" thì không. */
    fun canEdit(uid: String): Boolean =
        uid == ownerId || members[uid].let { it == CollaboratorRole.EDITOR || it == CollaboratorRole.OWNER }
}

/** Các chế độ truy cập của phòng Live Jam (khớp với lựa chọn trong CreateLiveJamSheet). */
internal object LiveJamAccess {
    const val ALL = "Tất cả"
    const val INVITED = "Người mời"
    const val FRIENDS = "Bạn bè"
    const val LINK = "Có liên kết"
}

@Immutable
internal data class BlendSession(
    val id: String,
    val memberIds: List<String>,
    val matchPercent: Int,
    val blendedSongIds: List<String>,
    val dateKey: String // Định dạng yyyy-MM-dd để tự động làm mới hằng ngày
)

@Immutable
internal data class LiveJamQueueTrack(
    val id: String,
    val songId: String,
    val title: String,
    val artist: String,
    val coverUrl: String = "",
    val durationSeconds: Int = 0,
    val addedByUid: String = "",
    val addedByName: String = ""
)

internal enum class LiveJamSyncStatus(val label: String) {
    SYNCED("Đã đồng bộ"),
    RESYNCING("Đang đồng bộ lại"),
    OUT_OF_SYNC("Mất đồng bộ")
}

@Immutable
internal data class LiveJamRoom(
    val roomId: String,
    val hostId: String,
    val title: String = "Live Jam",
    val memberIds: List<String> = emptyList(),
    val maxMembers: Int = 6,
    val accessMode: String = LiveJamAccess.ALL,
    val trackId: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val coverUrl: String = "",
    val addedByUid: String = "",
    val addedByName: String = "",
    val durationSeconds: Int = 0,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    /**
     * Mốc thời gian của [positionMs]. Chỉ đổi khi phát/tạm dừng/tua/đổi bài; còn [updatedAtMs]
     * đổi cả khi có người vào phòng, thêm hàng đợi... nên không dùng làm mốc tính vị trí phát.
     * 0 = phòng cũ chưa có trường này, dùng tạm [updatedAtMs].
     */
    val positionAtMs: Long = 0L,
    val guestCanControl: Boolean = true,
    val guestCanInvite: Boolean = true,
    val showReactions: Boolean = true,
    val queue: List<LiveJamQueueTrack> = emptyList(),
    val lastReactionEmoji: String? = null,
    val lastReactionFrom: String? = null,
    val lastReactionFromName: String? = null,
    val reactionAtMs: Long = 0L
) {
    val inviteLink: String get() = "grandsoniq://livejam/$roomId"

    /**
     * Tính vị trí phát chuẩn tại thời điểm hiện tại và kiểm tra độ lệch > 1.5 giây (1500ms)
     */
    fun expectedPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!isPlaying) return positionMs
        val anchor = if (positionAtMs > 0L) positionAtMs else updatedAtMs
        val elapsed = (nowMs - anchor).coerceAtLeast(0L)
        return positionMs + elapsed
    }

    fun resyncStatus(localPositionMs: Long, nowMs: Long = System.currentTimeMillis()): LiveJamSyncStatus {
        val diff = kotlin.math.abs(localPositionMs - expectedPositionMs(nowMs))
        return when {
            diff < 300L -> LiveJamSyncStatus.SYNCED
            diff <= 1_500L -> LiveJamSyncStatus.RESYNCING
            else -> LiveJamSyncStatus.OUT_OF_SYNC
        }
    }

    fun needsResync(localPositionMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        return kotlin.math.abs(localPositionMs - expectedPositionMs(nowMs)) > 1_500L
    }
}

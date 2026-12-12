package ntu.ntth.grandsoniq.feature.social.data

import androidx.annotation.StringRes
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
    EDITOR("Cộng tác viên", R.string.social_collab_role_editor);

    companion object {
        fun fromRaw(value: String?): CollaboratorRole = when (value?.trim()?.lowercase()) {
            "owner" -> OWNER
            else -> EDITOR
        }
    }
}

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

    fun canEdit(uid: String): Boolean =
        uid == ownerId || uid in members
}

internal data class BlendSession(
    val id: String,
    val memberIds: List<String>,
    val matchPercent: Int,
    val blendedSongIds: List<String>,
    val dateKey: String // Định dạng yyyy-MM-dd để tự động làm mới hằng ngày
)

internal data class LiveJamRoom(
    val roomId: String,
    val hostId: String,
    val memberIds: List<String> = emptyList(),
    val maxMembers: Int = 6,
    val trackId: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val lastReactionEmoji: String? = null,
    val lastReactionFrom: String? = null
) {
    val inviteLink: String get() = "grandsoniq://livejam/$roomId"

    /**
     * Tính vị trí phát chuẩn tại thời điểm hiện tại và kiểm tra độ lệch > 1.5 giây (1500ms)
     */
    fun expectedPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!isPlaying) return positionMs
        val elapsed = (nowMs - updatedAtMs).coerceAtLeast(0L)
        return positionMs + elapsed
    }

    fun needsResync(localPositionMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        return kotlin.math.abs(localPositionMs - expectedPositionMs(nowMs)) > 1_500L
    }
}

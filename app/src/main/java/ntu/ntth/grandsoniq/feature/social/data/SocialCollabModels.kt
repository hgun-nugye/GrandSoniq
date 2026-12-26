package ntu.ntth.grandsoniq.feature.social.data

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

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

internal data class LiveJamTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val durationMs: Long = 0L,
    val addedBy: String = "",
    val voters: List<String> = emptyList()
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
    val lastReactionFrom: String? = null,
    val title: String = "",
    val reactionCounts: Map<String, Int> = emptyMap(),
    val queue: List<LiveJamTrack> = emptyList(),
    val allowAdd: Boolean = true,
    val allowReorder: Boolean = false,
    val allowSkip: Boolean = false
) {
    val inviteLink: String get() = "grandsoniq://livejam/$roomId"

    /**
     * Tính vị trí phát chuẩn tại thời điểm hiện tại và kiểm tra độ lệch > 1.5 giây
     */
    fun expectedPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!isPlaying) return positionMs
        val elapsed = (nowMs - updatedAtMs).coerceAtLeast(0L)
        return positionMs + elapsed
    }

    fun needsResync(localPositionMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        return kotlin.math.abs(localPositionMs - expectedPositionMs(nowMs)) > LIVE_JAM_MAX_DRIFT_MS
    }
}

internal const val LIVE_JAM_MAX_DRIFT_MS = 1_500L
internal const val LIVE_JAM_HOST_DRIFT_MS = 1_000L

/** Mã phòng Live Jam: chữ cái đầu của tên người tạo + 6 chữ số, ví dụ T482913. */
internal object LiveJamRoomCode {
    private val CODE = Regex("[A-Za-z]\\d{6}")

    fun isCode(value: String): Boolean = CODE.matches(value)

    /** Bỏ dấu tiếng Việt: "Đức" -> D, "Ánh" -> A. Tên không có chữ cái Latin thì dùng U. */
    fun prefixFor(name: String): Char =
        Normalizer.normalize(name.uppercase(Locale.ROOT).replace('Đ', 'D'), Normalizer.Form.NFD)
            .firstOrNull { it in 'A'..'Z' } ?: 'U'

    fun generate(name: String, random: Random = Random.Default): String =
        prefixFor(name) + random.nextInt(1_000_000).toString().padStart(6, '0')

    /**
     * Nhận mã gõ tay ("t482 913", "T-482913") hoặc liên kết mời.
     * ID phòng kiểu cũ được giữ nguyên chữ hoa/thường.
     */
    fun normalize(raw: String): String {
        val cleaned = raw.trim()
            .substringAfterLast('/')
            .filterNot { it.isWhitespace() || it == '·' || it == '-' }
        return if (isCode(cleaned)) cleaned.uppercase(Locale.ROOT) else cleaned
    }
}

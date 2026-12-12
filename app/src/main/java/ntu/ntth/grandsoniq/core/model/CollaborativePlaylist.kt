package ntu.ntth.grandsoniq.core.model

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R

/**
 * Phân quyền trong Playlist cộng tác:
 * - [OWNER]: Chủ playlist (toàn quyền: xóa playlist, mời/xóa thành viên, sửa thông tin, thêm/xóa/sắp xếp bài hát).
 * - [EDITOR]: Cộng tác viên (được phép chỉnh sửa ngay: thêm, xóa, sắp xếp bài hát và nghe nhạc; không được xóa playlist hay quản lý thành viên).
 * - [NONE]: Người dùng chưa tham gia (chỉ xem/nghe nếu playlist công khai).
 */
enum class PlaylistRole(
    val firestoreValue: String,
    val displayNameVi: String,
    @param:StringRes val displayNameRes: Int
) {
    OWNER("owner", "Chủ playlist", R.string.playlist_role_owner),
    EDITOR("editor", "Cộng tác viên", R.string.playlist_role_editor),
    NONE("none", "Khách", R.string.playlist_role_none);

    companion object {
        fun fromFirestoreValue(raw: String?): PlaylistRole = when (raw?.trim()?.lowercase()) {
            "owner" -> OWNER
            "editor", "viewer" -> EDITOR
            else -> NONE
        }

        val assignableRoles: List<PlaylistRole> = listOf(EDITOR)
    }
}

enum class PlaylistAction {
    VIEW_AND_LISTEN,
    SHARE_PLAYLIST,
    EDIT_SONGS,
    EDIT_METADATA,
    MANAGE_MEMBERS,
    DELETE_PLAYLIST
}

data class PlaylistMember(
    val uid: String,
    val displayName: String,
    val email: String = "",
    val avatarUrl: String = "",
    val role: PlaylistRole
)

class PlaylistConcurrentModificationException(
    message: String = "Playlist vừa được thành viên khác cập nhật. Dữ liệu mới nhất đã được đồng bộ, vui lòng thử lại."
) : IllegalStateException(message)

/**
 * Bộ kiểm tra quyền tái sử dụng cho Playlist cộng tác trên cả UI, ViewModel và Repository.
 */
object PlaylistPermissionChecker {

    fun resolveRole(playlist: Playlist, uid: String): PlaylistRole {
        if (uid.isBlank()) return PlaylistRole.NONE
        if (playlist.ownerId == uid) return PlaylistRole.OWNER

        val mapped = playlist.memberRoles[uid]?.trim()?.lowercase()
        return when (mapped) {
            // Không bao giờ nâng quyền OWNER qua memberRoles để chống giả mạo dữ liệu.
            // Mọi thành viên được mời (kể cả dữ liệu cũ 'viewer') đều được phép chỉnh sửa bài hát ngay.
            "editor", "viewer" -> PlaylistRole.EDITOR
            null, "" -> if (uid in playlist.collaboratorIds) PlaylistRole.EDITOR else PlaylistRole.NONE
            else -> PlaylistRole.NONE
        }
    }

    fun canSharePlaylist(playlist: Playlist): Boolean = playlist.isPublic

    fun canPerform(playlist: Playlist, uid: String, action: PlaylistAction): Boolean {
        val role = resolveRole(playlist, uid)
        return when (action) {
            PlaylistAction.VIEW_AND_LISTEN -> playlist.isPublic || role != PlaylistRole.NONE
            PlaylistAction.SHARE_PLAYLIST -> canSharePlaylist(playlist)
            PlaylistAction.EDIT_SONGS -> role == PlaylistRole.OWNER || role == PlaylistRole.EDITOR
            PlaylistAction.EDIT_METADATA -> role == PlaylistRole.OWNER
            PlaylistAction.MANAGE_MEMBERS -> role == PlaylistRole.OWNER
            PlaylistAction.DELETE_PLAYLIST -> role == PlaylistRole.OWNER
        }
    }

    fun canChangeMemberRole(
        playlist: Playlist,
        actorUid: String,
        targetUid: String,
        newRole: PlaylistRole
    ): Boolean {
        if (actorUid.isBlank() || targetUid.isBlank()) return false
        if (playlist.ownerId != actorUid) return false
        if (targetUid == playlist.ownerId) return false
        if (targetUid == actorUid) return false
        return newRole == PlaylistRole.EDITOR
    }

    fun canRemoveMember(
        playlist: Playlist,
        actorUid: String,
        targetUid: String
    ): Boolean {
        if (actorUid.isBlank() || targetUid.isBlank()) return false
        if (targetUid == playlist.ownerId) return false
        return playlist.ownerId == actorUid
    }

    fun requireCanPerform(playlist: Playlist, uid: String, action: PlaylistAction) {
        if (canPerform(playlist, uid, action)) return
        val message = when (action) {
            PlaylistAction.DELETE_PLAYLIST ->
                "Chỉ chủ playlist mới có quyền xóa playlist này."
            PlaylistAction.MANAGE_MEMBERS ->
                "Chỉ chủ playlist mới có quyền mời hoặc xóa thành viên."
            PlaylistAction.EDIT_METADATA ->
                "Chỉ chủ playlist mới có quyền thay đổi thông tin playlist."
            PlaylistAction.EDIT_SONGS ->
                "Bạn không có quyền chỉnh sửa bài hát trong playlist này."
            PlaylistAction.SHARE_PLAYLIST ->
                "Playlist riêng tư không thể chia sẻ. Hãy chuyển sang chế độ Công khai để chia sẻ."
            PlaylistAction.VIEW_AND_LISTEN ->
                "Playlist này ở chế độ riêng tư."
        }
        throw SecurityException(message)
    }

    fun normalizedCollaboratorIds(
        ownerId: String,
        memberRoles: Map<String, String>
    ): List<String> = memberRoles.keys
        .filter { it.isNotBlank() && it != ownerId }
        .distinct()
}

package ntu.ntth.grandsoniq.core.model

/**
 * Bình luận trên bài hát hoặc playlist (Firestore collection: `comments`).
 * Dùng `toCommentSafe()` trong `core.network.FirestoreMappers` khi đọc từ Firestore để tránh lỗi `Timestamp -> Long`.
 */
@Deprecated("Bảng comments đã cắt bỏ khỏi CSDL 31 bảng 3NF; chỉ giữ tạm để nhánh Social dọn CommentsSheet.")
data class Comment(
    val id: String = "",
    val targetId: String = "",
    val targetType: String = "song",
    val userId: String = "",
    val userName: String = "",
    val userAvatar: String = "",
    val content: String = "",
    val songPositionMs: Long? = null,
    val createdAt: Long = 0L
)

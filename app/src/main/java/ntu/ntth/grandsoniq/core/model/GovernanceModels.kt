package ntu.ntth.grandsoniq.core.model

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole

/**
 * Trạng thái kiểm duyệt nội dung (`songs.moderation_status`, `albums.moderation_status`).
 * Chỉ nội dung `approved` mới được phát hành công khai.
 */
enum class ModerationStatus(
    val key: String,
    val displayName: String,
    @param:StringRes val displayNameRes: Int
) {
    DRAFT("draft", "Bản nháp", R.string.moderation_draft),
    PENDING("pending", "Chờ duyệt", R.string.moderation_pending),
    APPROVED("approved", "Đã duyệt", R.string.moderation_approved),
    REJECTED("rejected", "Từ chối", R.string.moderation_rejected),
    REMOVED("removed", "Đã gỡ vi phạm", R.string.moderation_removed);

    companion object {
        fun fromKey(raw: String?): ModerationStatus = when (raw?.trim()?.lowercase()) {
            "draft" -> DRAFT
            "pending", "pending_review" -> PENDING
            "rejected" -> REJECTED
            "removed" -> REMOVED
            else -> APPROVED
        }
    }
}

/**
 * Trạng thái hợp tác của đơn vị phát hành (`publishers.status`).
 * Publisher bị `suspended` không được gửi hoặc phát hành nội dung mới.
 */
enum class PublisherStatus(
    val key: String,
    val displayName: String,
    @param:StringRes val displayNameRes: Int
) {
    ACTIVE("active", "Đang hoạt động", R.string.pub_status_active),
    SUSPENDED("suspended", "Tạm đình chỉ", R.string.pub_status_suspended);

    companion object {
        fun fromKey(raw: String?): PublisherStatus = when (raw?.trim()?.lowercase()) {
            "suspended", "locked", "inactive" -> SUSPENDED
            else -> ACTIVE
        }
    }
}

/**
 * Đơn vị phát hành và sở hữu bản quyền (`publishers/{publisherId}`).
 * Không phải tài khoản User riêng; User đại diện được xác định qua `representative_uid`.
 */
data class Publisher(
    val id: String = "",
    val name: String = "",
    val representativeUid: String = "",
    val logoUrl: String = "",
    val isVerified: Boolean = false,
    val status: PublisherStatus = PublisherStatus.ACTIVE,
    val createdAt: Long = 0L
) {
    val isActive: Boolean get() = status == PublisherStatus.ACTIVE
}

/**
 * Bản ghi phân quyền trong `user_roles/{user_id}__{role_code}`.
 */
data class UserRoleAssignment(
    val id: String = "",
    val userId: String = "",
    val roleCode: AdminRole = AdminRole.PUBLISHER,
    val grantedBy: String = "",
    val grantedAt: Long = 0L
)

/**
 * Trạng thái xử lý phản hồi / báo lỗi (`feedback_reports.status`).
 */
enum class ReportStatus(
    val key: String,
    val displayName: String,
    @param:StringRes val displayNameRes: Int
) {
    OPEN("open", "Chờ xử lý", R.string.report_status_open),
    IN_REVIEW("in_review", "Đang xem xét", R.string.report_status_in_review),
    RESOLVED("resolved", "Đã xử lý", R.string.report_status_resolved),
    DISMISSED("dismissed", "Bỏ qua", R.string.report_status_dismissed);

    companion object {
        fun fromKey(raw: String?): ReportStatus = when (raw?.trim()?.lowercase()) {
            "in_review" -> IN_REVIEW
            "resolved" -> RESOLVED
            "dismissed" -> DISMISSED
            else -> OPEN
        }
    }
}

/**
 * Góp ý, báo lỗi và báo cáo vi phạm (`feedback_reports/{reportId}`).
 */
data class FeedbackReport(
    val id: String = "",
    val userId: String = "",
    val category: String = "feedback", // feedback | bug | content_violation
    val targetType: String = "app", // song | album | artist | app
    val targetId: String = "",
    val title: String = "",
    val content: String = "",
    val status: ReportStatus = ReportStatus.OPEN,
    val resolutionNote: String = "",
    val handledBy: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/**
 * Bài hát hoặc Album trong quy trình gửi & kiểm duyệt nội dung của Publisher -> Editor/Admin.
 */
data class CatalogSubmission(
    val id: String = "",
    val type: String = "song", // "song" | "album"
    val title: String = "",
    val publisherId: String = "",
    val publisherName: String = "",
    val artistId: String = "",
    val artistName: String = "",
    val submittedByUid: String = "",
    val moderationStatus: ModerationStatus = ModerationStatus.PENDING,
    val reviewedBy: String = "",
    val reviewedAt: Long? = null,
    val reviewNote: String = "",
    val playCount: Long = 0L,
    val createdAt: Long = 0L
)

/**
 * Thống kê nội dung & lượt nghe theo đơn vị phát hành (`publisher_id`).
 */
data class PublisherAnalyticsSummary(
    val publisherId: String = "",
    val publisherName: String = "",
    val status: PublisherStatus = PublisherStatus.ACTIVE,
    val isVerified: Boolean = false,
    val totalSongs: Int = 0,
    val approvedSongs: Int = 0,
    val pendingSongs: Int = 0,
    val rejectedSongs: Int = 0,
    val totalAlbums: Int = 0,
    val totalSongPlays: Long = 0L,
    val topSongs: List<Song> = emptyList()
)

/**
 * Bản ghi đơn hàng thanh toán (`payment_orders/{orderId}`) phục vụ Admin giám sát giao dịch.
 */
data class PaymentOrderRecord(
    val id: String = "",
    val userId: String = "",
    val planType: String = "monthly",
    val amount: Long = 0L,
    val status: String = "pending",
    val provider: String = "vnpay",
    val createdAt: Long = 0L,
    val paidAt: Long? = null
)

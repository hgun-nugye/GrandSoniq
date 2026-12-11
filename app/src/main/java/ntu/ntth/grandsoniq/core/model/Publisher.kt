package ntu.ntth.grandsoniq.core.model

/**
 * Đơn vị nắm giữ bản quyền / phát hành âm nhạc (Firestore collection: `publishers`, 7 cột 3NF).
 */
data class Publisher(
    val id: String = "",
    val name: String = "",
    val representativeUid: String = "",
    val logoUrl: String = "",
    val isVerified: Boolean = false,
    val status: String = "active",
    val createdAt: Long = 0L
) {
    val isActive: Boolean
        get() = status.trim().equals("active", ignoreCase = true)
}

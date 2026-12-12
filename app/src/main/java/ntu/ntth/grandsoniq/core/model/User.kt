package ntu.ntth.grandsoniq.core.model

import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.locale.AppLanguage

/**
 * Tài khoản người dùng (Firestore collection: `users`, Document ID = `uid`).
 * Tách biệt rõ:
 * - Gói nghe (`listeningTier`: free | premium) theo `tier_policies`
 * - Trạng thái tài khoản (`accountStatus`: active | locked)
 * - Vai trò nghiệp vụ (`adminRoles`: publisher | editor | admin) từ bảng `user_roles`
 * - Đơn vị phát hành đại diện (`representedPublishers`) từ bảng `publishers` (`representative_uid == uid`)
 *
 * Người nghe thông thường là User mặc định, không có bản ghi role riêng trong `user_roles`.
 */
data class User(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val emailVerified: Boolean = false,
    val emailVerifiedAt: Long? = null,
    val avatarUrl: String = "",
    val gender: String = "unspecified",
    val birthDate: Long? = null,
    val onboardingStatus: String = "pending",
    val listeningTier: String = "free",
    val isPremium: Boolean = false,
    val premiumActivatedAt: Long? = null,
    val premiumUntil: Long? = null,
    val accountStatus: String = "active",
    val lockReason: String = "",
    val lockedAt: Long? = null,
    val createdAt: Long = 0L,
    // Nạp runtime từ `user_roles` & `publishers`
    val adminRoles: List<AdminRole> = emptyList(),
    val representedPublishers: List<Publisher> = emptyList(),
    // Cache/tương thích runtime từ `user_favorite_songs`, `user_recent_plays`, `user_following_*`, `user_saved_albums`, `user_settings`
    val favoriteSongIds: List<String> = emptyList(),
    val recentSongIds: List<String> = emptyList(),
    val favoriteArtistIds: List<String> = emptyList(),
    val followingArtistIds: List<String> = emptyList(),
    val followingUserIds: List<String> = emptyList(),
    val savedAlbumIds: List<String> = emptyList(),
    val settings: UserSettings = UserSettings()
) {
    /** Hợp nhất nghệ sĩ yêu thích đã chọn khi đăng ký và nghệ sĩ đang theo dõi. */
    val preferredArtistIds: List<String>
        get() = (favoriteArtistIds + followingArtistIds).filter { it.isNotBlank() }.distinct()

    /** ID các Publisher mà User này được liên kết làm `representative_uid`. */
    val representedPublisherIds: List<String>
        get() = representedPublishers.mapNotNull { it.id.takeIf { id -> id.isNotBlank() } }.distinct()

    /** ID các Publisher đang `active` mà User này đại diện hợp lệ. */
    val activePublisherIds: List<String>
        get() = representedPublishers
            .filter { it.isActive && it.id.isNotBlank() && (it.representativeUid.isBlank() || it.representativeUid == uid) }
            .map { it.id }
            .distinct()
}

/**
 * Cấu hình cá nhân của người dùng (`user_settings/{uid}`).
 */
data class UserSettings(
    val languageCode: String = AppLanguage.DEFAULT_CODE,
    val audioQuality: String = "high",
    val wifiOnlyDownload: Boolean = true,
    val dataSaver: Boolean = false,
    val notifAccountSecurity: Boolean = true,
    val notifNewReleases: Boolean = true,
    val notifPremiumUpdates: Boolean = true,
    val notifSystemAnnouncements: Boolean = true
)

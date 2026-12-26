package ntu.ntth.grandsoniq.core.auth

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R

/**
 * Danh sách tài khoản demo khớp với `users`, `user_roles` và `publishers` trên Firestore
 * để nhóm dễ dàng đăng nhập kiểm thử từng gói nghe, vai trò nghiệp vụ và trường hợp biên.
 */
data class DemoRoleAccount(
    val id: String,
    @param:StringRes val labelRes: Int,
    @param:StringRes val tierBadgeRes: Int?,
    @param:StringRes val roleBadgeRes: Int?,
    @param:StringRes val statusBadgeRes: Int?,
    val email: String,
    val password: String,
    @param:StringRes val descriptionRes: Int,
    val isGuestMode: Boolean = false,
    val isRestricted: Boolean = false,
    val isPremiumBadge: Boolean = false
)

object DemoRoleAccounts {
    const val DEMO_PASSWORD = "GrandSoniq@123"

    val presets: List<DemoRoleAccount> = listOf(
        DemoRoleAccount(
            id = "guest",
            labelRes = R.string.demo_guest_label,
            tierBadgeRes = R.string.demo_tier_guest,
            roleBadgeRes = null,
            statusBadgeRes = null,
            email = "",
            password = "",
            descriptionRes = R.string.demo_guest_desc,
            isGuestMode = true
        ),
        DemoRoleAccount(
            id = "free",
            labelRes = R.string.demo_free_label,
            tierBadgeRes = R.string.demo_tier_free,
            roleBadgeRes = null,
            statusBadgeRes = null,
            email = "free@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_free_desc
        ),
        DemoRoleAccount(
            id = "premium",
            labelRes = R.string.demo_premium_label,
            tierBadgeRes = R.string.demo_tier_premium,
            roleBadgeRes = null,
            statusBadgeRes = null,
            email = "premium@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_premium_desc,
            isPremiumBadge = true
        ),
        DemoRoleAccount(
            id = "artist",
            labelRes = R.string.demo_artist_label,
            tierBadgeRes = null,
            roleBadgeRes = R.string.demo_role_artist,
            statusBadgeRes = null,
            email = "huonghuong1250@gmail.com",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_artist_desc
        ),
        DemoRoleAccount(
            id = "artist_den_vau",
            labelRes = R.string.demo_artist_den_label,
            tierBadgeRes = null,
            roleBadgeRes = R.string.demo_role_artist,
            statusBadgeRes = null,
            email = "denvau@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_artist_den_desc
        ),
        DemoRoleAccount(
            id = "publisher_premium",
            labelRes = R.string.demo_publisher_label,
            tierBadgeRes = null,
            roleBadgeRes = R.string.demo_role_publisher,
            statusBadgeRes = null,
            email = "artist.premium@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_publisher_desc
        ),
        DemoRoleAccount(
            id = "editor_free",
            labelRes = R.string.demo_editor_label,
            tierBadgeRes = null,
            roleBadgeRes = R.string.demo_role_editor,
            statusBadgeRes = null,
            email = "editor@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_editor_desc
        ),
        DemoRoleAccount(
            id = "admin",
            labelRes = R.string.demo_admin_label,
            tierBadgeRes = null,
            roleBadgeRes = R.string.demo_role_admin,
            statusBadgeRes = null,
            email = "admin@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_admin_desc
        ),
        DemoRoleAccount(
            id = "expired",
            labelRes = R.string.demo_expired_label,
            tierBadgeRes = R.string.demo_tier_expired,
            roleBadgeRes = null,
            statusBadgeRes = R.string.demo_status_downgraded,
            email = "expired@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_expired_desc,
            isRestricted = true
        ),
        DemoRoleAccount(
            id = "locked",
            labelRes = R.string.demo_locked_label,
            tierBadgeRes = R.string.demo_tier_free,
            roleBadgeRes = null,
            statusBadgeRes = R.string.demo_status_locked,
            email = "locked@grandsoniq.demo",
            password = DEMO_PASSWORD,
            descriptionRes = R.string.demo_locked_desc,
            isRestricted = true
        )
    )
}

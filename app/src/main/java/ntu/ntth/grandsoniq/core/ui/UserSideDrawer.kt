package ntu.ntth.grandsoniq.core.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import androidx.compose.ui.tooling.preview.Preview
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private val DrawerBackground = Color(0xFF1A1E1B)
private val DrawerDivider = Color(0xFF2D332E)
private val DrawerAvatarBorder = Color(0xFF343D36)

/**
 * Thanh bên tài khoản người dùng mở ra khi nhấn vào avatar trên các màn hình chính.
 */
@Composable
internal fun UserSideDrawerSheet(
    user: User?,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onUpgradeClick: () -> Unit,
    modifier: Modifier = Modifier,
    onWidgetsClick: () -> Unit = {},
    onGovernanceClick: () -> Unit = {}
) {
    val summary = PermissionChecker.summarize(user)
    val displayName = when {
        user != null -> user.displayName.ifBlank { stringResource(R.string.settings_account_fallback) }
        else -> stringResource(R.string.drawer_guest_name)
    }
    val email = user?.email?.trim().orEmpty()
    val roleLine = buildList {
        add(
            when {
                summary.isLocked -> stringResource(R.string.drawer_account_locked)
                summary.isPremiumRoleExempt -> stringResource(R.string.drawer_role_exempt_tier)
                summary.isPremiumExpired -> stringResource(R.string.drawer_premium_expired_tier)
                else -> stringResource(R.string.drawer_tier_format, stringResource(summary.effectiveTier.displayNameRes))
            }
        )
        if (summary.adminRoles.isNotEmpty()) {
            add(summary.adminRoles.map { stringResource(it.displayNameRes) }.joinToString(", "))
        }
        val firstPub = user?.primaryPublisher ?: summary.representedPublishers.firstOrNull()
        if (firstPub != null) {
            add(firstPub.name)
        }
    }.joinToString(" · ")

    ModalDrawerSheet(
        drawerShape = RectangleShape,
        drawerContainerColor = DrawerBackground,
        drawerContentColor = GrandSoniqTextPrimary,
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth(0.75f)
            .widthIn(min = 260.dp, max = 330.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onProfileClick)
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when {
                    summary.workspaceMode == ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.PUBLISHER -> PublisherAvatar(
                        name = displayName,
                        logoUrl = user?.effectiveAvatarUrl.orEmpty(),
                        size = 52.dp,
                        modifier = Modifier.border(1.dp, DrawerAvatarBorder, CircleShape)
                    )
                    AdminRole.ARTIST in summary.adminRoles &&
                        summary.workspaceMode == ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.LISTENER -> ArtistInitialAvatar(
                        name = displayName,
                        avatarUrl = user?.effectiveAvatarUrl.orEmpty(),
                        size = 52.dp,
                        modifier = Modifier.border(1.dp, DrawerAvatarBorder, CircleShape)
                    )
                    else -> GrandSoniqArtwork(
                        url = user?.effectiveAvatarUrl.orEmpty(),
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .border(1.dp, DrawerAvatarBorder, CircleShape),
                        shape = CircleShape,
                        fallbackIcon = GrandSoniqIcons.Person,
                        iconSizeFraction = 0.55f
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = displayName,
                        color = GrandSoniqTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (email.isNotEmpty()) {
                        Text(
                            text = email,
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = roleLine,
                        color = if (summary.isLocked || summary.isPremiumExpired) {
                            GrandSoniqError
                        } else {
                            GrandSoniqAccent
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = GrandSoniqIcons.ChevronRight,
                    contentDescription = null,
                    tint = GrandSoniqTextMuted,
                    modifier = Modifier.size(22.dp)
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp),
                color = DrawerDivider,
                thickness = 1.dp
            )

            DrawerAction(GrandSoniqIcons.Settings, stringResource(R.string.settings_title), onSettingsClick)
            if (!summary.isRestrictedFromPersonalDiscoveryAndLibrary) {
                DrawerAction(GrandSoniqIcons.Widget, stringResource(R.string.widget_manager_title), onWidgetsClick)
            }
            if (!summary.isLocked && summary.adminRoles.isNotEmpty()) {
                val govTitleRes = if (summary.adminRoles.size > 1 && !summary.isStrictGovernanceWorkspace) {
                    R.string.drawer_governance_title
                } else {
                    when (summary.workspaceMode) {
                        ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.ADMIN -> R.string.drawer_governance_admin_title
                        ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.EDITOR -> R.string.drawer_governance_editor_title
                        ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.PUBLISHER -> R.string.drawer_governance_publisher_title
                        ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode.LISTENER -> R.string.drawer_governance_artist_title
                    }
                }
                val rolesSubtitle = summary.adminRoles.map { stringResource(it.displayNameRes) }.joinToString(" · ")
                DrawerAction(
                    icon = GrandSoniqIcons.Security,
                    title = stringResource(govTitleRes),
                    onClick = onGovernanceClick,
                    subtitle = rolesSubtitle
                )
            }
            if (!summary.isStrictGovernanceWorkspace && !summary.isPremiumRoleExempt) {
                DrawerAction(
                    GrandSoniqIcons.Premium,
                    stringResource(if (summary.hasEffectivePremium) R.string.premium_already_active else R.string.premium_upgrade),
                    onUpgradeClick,
                    GrandSoniqAccent
                )
            }
        }
    }
}

@Composable
private fun DrawerAction(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    tint: Color = GrandSoniqTextPrimary,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = tint,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = GrandSoniqAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212, name = "Guest User")
@Composable
private fun UserSideDrawerSheetGuestPreview() {
    GrandSoniqTheme {
        UserSideDrawerSheet(
            user = null,
            onProfileClick = {},
            onSettingsClick = {},
            onUpgradeClick = {},
            onWidgetsClick = {},
            onGovernanceClick = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212, name = "Logged In User")
@Composable
private fun UserSideDrawerSheetUserPreview() {
    GrandSoniqTheme {
        UserSideDrawerSheet(
            user = User(
                // Bỏ id = "1", và nhấn Ctrl+Space để điền đúng các trường bắt buộc của User
                displayName = "Nguyễn Văn A",
                email = "nguyenvana@example.com",
                avatarUrl = ""
            ),
            onProfileClick = {},
            onSettingsClick = {},
            onUpgradeClick = {},
            onWidgetsClick = {},
            onGovernanceClick = {}
        )
    }
}

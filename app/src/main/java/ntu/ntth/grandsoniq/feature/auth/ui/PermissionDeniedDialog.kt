package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.auth.StringResArg
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

/**
 * Hộp thoại thông báo thống nhất khi người dùng không đủ quyền, hết hạn mức ngày,
 * hết thời lượng nghe thử Guest hoặc tài khoản bị khóa.
 */
@Composable
fun PermissionDeniedDialog(
    denial: PermissionCheckResult.Denied,
    onDismiss: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenPremium: () -> Unit
) {
    val icon = when (denial.reason) {
        PermissionDenialReason.ACCOUNT_LOCKED -> Icons.Outlined.Lock
        PermissionDenialReason.UNAUTHENTICATED_GUEST -> Icons.Outlined.PersonOutline
        PermissionDenialReason.PREVIEW_LIMIT_REACHED -> Icons.Outlined.TimerOff
        PermissionDenialReason.DAILY_QUOTA_EXCEEDED -> Icons.Outlined.HourglassTop
        PermissionDenialReason.PREMIUM_REQUIRED,
        PermissionDenialReason.PREMIUM_EXPIRED -> Icons.Outlined.WorkspacePremium
        PermissionDenialReason.INSUFFICIENT_ROLE -> Icons.Outlined.Lock
    }
    val isAlertRed = denial.reason == PermissionDenialReason.ACCOUNT_LOCKED ||
        denial.reason == PermissionDenialReason.PREMIUM_EXPIRED

    val primaryAction: Pair<String, () -> Unit>? = when (denial.reason) {
        PermissionDenialReason.UNAUTHENTICATED_GUEST,
        PermissionDenialReason.PREVIEW_LIMIT_REACHED -> stringResource(R.string.permission_action_login_now) to {
            onDismiss()
            onOpenAuth()
        }
        PermissionDenialReason.PREMIUM_REQUIRED,
        PermissionDenialReason.DAILY_QUOTA_EXCEEDED -> stringResource(R.string.permission_action_upgrade_premium) to {
            onDismiss()
            onOpenPremium()
        }
        PermissionDenialReason.PREMIUM_EXPIRED -> stringResource(R.string.permission_action_renew_premium) to {
            onDismiss()
            onOpenPremium()
        }
        PermissionDenialReason.ACCOUNT_LOCKED -> stringResource(R.string.permission_action_switch_account) to {
            onDismiss()
            onOpenAuth()
        }
        PermissionDenialReason.INSUFFICIENT_ROLE -> null
    }
    val context = LocalContext.current
    val resolvedTitle = stringResource(denial.titleRes)
    val resolvedMessage = resolvePermissionDeniedMessage(context, denial)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        textContentColor = GrandSoniqTextPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isAlertRed) GrandSoniqError.copy(alpha = 0.16f)
                            else GrandSoniqAccent.copy(alpha = 0.16f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isAlertRed) GrandSoniqError else GrandSoniqAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = resolvedTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = resolvedMessage,
                    color = GrandSoniqTextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                denial.quotaStatus?.let { quota ->
                    val limitText = quota.dailyLimit?.toString() ?: stringResource(R.string.permission_quota_unlimited)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(GrandSoniqElevated)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.permission_quota_usage_format,
                                stringResource(quota.type.displayNameRes),
                                quota.dateKey,
                                quota.usedToday,
                                limitText
                            ),
                            color = GrandSoniqTextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (primaryAction != null) {
                Button(
                    onClick = primaryAction.second,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAlertRed) GrandSoniqError else GrandSoniqAccent,
                        contentColor = if (isAlertRed) GrandSoniqTextPrimary else GrandSoniqOnAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(primaryAction.first, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            } else {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GrandSoniqAccent,
                        contentColor = GrandSoniqOnAccent
                    )
                ) {
                    Text(stringResource(R.string.common_understood), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        },
        dismissButton = {
            if (primaryAction != null) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_close), color = GrandSoniqTextMuted, fontSize = 13.sp)
                }
            }
        }
    )
}

fun resolvePermissionDeniedMessage(
    context: android.content.Context,
    denied: PermissionCheckResult.Denied
): String {
    val resId = denied.messageRes ?: return denied.message
    if (denied.messageArgs.isEmpty()) return context.getString(resId)
    val args = denied.messageArgs.map { arg ->
        when (arg) {
            is StringResArg -> {
                val str = context.getString(arg.resId)
                if (arg.lowercase) str.lowercase() else str
            }
            else -> arg
        }
    }.toTypedArray()
    return context.getString(resId, *args)
}

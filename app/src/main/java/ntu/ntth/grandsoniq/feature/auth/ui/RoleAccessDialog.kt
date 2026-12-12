package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccountAccessSummary
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.DailyQuotaUsage
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.QuotaType
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoleAccessDialog(
    user: User?,
    tierConfig: TierQuotaConfig = TierQuotaConfig(),
    dailyUsage: DailyQuotaUsage = DailyQuotaUsage(),
    onDismiss: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onTestSkip: () -> PermissionCheckResult = { PermissionChecker.check(user, AppPermission.SKIP_SONG, config = tierConfig, usage = dailyUsage) },
    onTestAiPlaylist: suspend () -> PermissionCheckResult = { PermissionChecker.check(user, AppPermission.GENERATE_AI_PLAYLIST, config = tierConfig, usage = dailyUsage) },
    onOpenGovernanceConsole: (() -> Unit)? = null,
    onAttemptSelfEscalation: suspend () -> Result<String>,
    onAttemptQuotaResetTamper: suspend () -> Result<String> = { Result.success("") }
) {
    val context = LocalContext.current
    val summary: AccountAccessSummary = remember(user, tierConfig) { PermissionChecker.summarize(user) }
    val skipQuota = remember(user, tierConfig, dailyUsage) {
        PermissionChecker.quotaStatus(user, QuotaType.SKIP_SONG, tierConfig, dailyUsage)
    }
    val aiQuota = remember(user, tierConfig, dailyUsage) {
        PermissionChecker.quotaStatus(user, QuotaType.AI_PLAYLIST, tierConfig, dailyUsage)
    }
    val coroutineScope = rememberCoroutineScope()
    var testResultBanner by remember(user) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isRunningRemoteCheck by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        textContentColor = GrandSoniqTextPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.role_access_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 450.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = user?.displayName?.ifBlank { stringResource(R.string.auth_default_user_name) }
                        ?: stringResource(R.string.role_access_guest_user),
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!user?.email.isNullOrBlank()) {
                    Text(
                        text = user?.email.orEmpty(),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tierLabel = when {
                        summary.isPremiumExpired -> stringResource(R.string.role_access_tier_expired)
                        else -> stringResource(R.string.role_access_tier_format, stringResource(summary.effectiveTier.displayNameRes))
                    }
                    AccessBadgeChip(
                        text = tierLabel,
                        container = if (summary.hasEffectivePremium) GrandSoniqAccent else GrandSoniqElevated,
                        content = if (summary.hasEffectivePremium) GrandSoniqOnAccent else GrandSoniqTextPrimary
                    )
                    if (summary.adminRoles.isEmpty()) {
                        AccessBadgeChip(
                            text = stringResource(R.string.role_access_default_role),
                            container = GrandSoniqElevated,
                            content = GrandSoniqTextMuted
                        )
                    } else {
                        summary.adminRoles.forEach { role ->
                            AccessBadgeChip(
                                text = stringResource(R.string.role_access_role_badge_format, stringResource(role.displayNameRes)),
                                container = Color(0xFF283A21),
                                content = GrandSoniqAccent
                            )
                        }
                    }
                    summary.representedPublishers.forEach { pub ->
                        AccessBadgeChip(
                            text = stringResource(
                                R.string.role_access_publisher_format,
                                pub.name,
                                stringResource(pub.status.displayNameRes)
                            ),
                            container = if (pub.isActive) Color(0xFF1E3228) else GrandSoniqError.copy(alpha = 0.2f),
                            content = if (pub.isActive) GrandSoniqAccent else GrandSoniqError
                        )
                    }
                    if (summary.isLocked) {
                        AccessBadgeChip(
                            text = stringResource(R.string.account_status_locked),
                            container = GrandSoniqError.copy(alpha = 0.22f),
                            content = GrandSoniqError
                        )
                    }
                }

                // Hạn mức ngày + Config từ Firebase
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(GrandSoniqElevated)
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (tierConfig.isFromServer) {
                                stringResource(R.string.role_access_policy_server, tierConfig.version)
                            } else {
                                stringResource(R.string.role_access_policy_cache)
                            },
                            color = GrandSoniqAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(
                                R.string.role_access_policy_preview,
                                tierConfig.freePreviewSeconds,
                                tierConfig.freeAllowedQualities.joinToString { context.getString(it.labelRes) }
                            ),
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp
                        )
                        val yesText = stringResource(R.string.common_yes)
                        val noText = stringResource(R.string.common_no)
                        Text(
                            text = stringResource(
                                R.string.role_access_policy_flags,
                                if (tierConfig.freeCanUseMusicDna) yesText else noText,
                                if (tierConfig.freeCanCreateLiveJam) yesText else noText
                            ),
                            color = GrandSoniqTextMuted,
                            fontSize = 11.sp
                        )
                        Text(
                            text = stringResource(
                                R.string.role_access_skip_today,
                                skipQuota.dateKey,
                                skipQuota.usedToday,
                                skipQuota.dailyLimit?.toString() ?: "∞"
                            ),
                            color = GrandSoniqTextPrimary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = stringResource(
                                R.string.role_access_ai_today,
                                aiQuota.usedToday,
                                aiQuota.dailyLimit ?: 0
                            ),
                            color = GrandSoniqTextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }

                if (summary.isLocked) {
                    WarningCallout(
                        text = stringResource(
                            R.string.role_access_locked_callout,
                            summary.lockReason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                        )
                    )
                } else if (summary.isPremiumExpired) {
                    WarningCallout(
                        text = stringResource(R.string.role_access_expired_callout)
                    )
                }

                testResultBanner?.let { (allowed, msg) ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (allowed) GrandSoniqAccent.copy(alpha = 0.14f)
                                else GrandSoniqError.copy(alpha = 0.14f)
                            )
                            .border(
                                1.dp,
                                if (allowed) GrandSoniqAccent else GrandSoniqError,
                                RoundedCornerShape(10.dp)
                            )
                            .padding(10.dp)
                    ) {
                        Text(
                            text = msg,
                            color = if (allowed) GrandSoniqAccent else GrandSoniqError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Nút thử tiêu thụ quota thật
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val res = onTestSkip()
                            testResultBanner = when (res) {
                                PermissionCheckResult.Allowed ->
                                    true to context.getString(R.string.role_access_skip_allowed)
                                is PermissionCheckResult.Denied ->
                                    false to resolvePermissionDeniedMessage(context, res)
                            }
                        },
                        enabled = !isRunningRemoteCheck,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.role_access_test_skip), fontSize = 11.sp, color = GrandSoniqTextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            isRunningRemoteCheck = true
                            coroutineScope.launch {
                                val res = onTestAiPlaylist()
                                testResultBanner = when (res) {
                                    PermissionCheckResult.Allowed ->
                                        true to context.getString(R.string.role_access_ai_allowed)
                                    is PermissionCheckResult.Denied ->
                                        false to resolvePermissionDeniedMessage(context, res)
                                }
                                isRunningRemoteCheck = false
                            }
                        },
                        enabled = !isRunningRemoteCheck,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.role_access_test_ai), fontSize = 11.sp, color = GrandSoniqTextPrimary)
                    }
                }

                HorizontalDivider(color = GrandSoniqDivider)

                Text(
                    text = stringResource(R.string.role_access_tier_perms_title),
                    color = GrandSoniqAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                AppPermission.entries.filterNot { it.isAdminScoped }.forEach { permission ->
                    val check = PermissionChecker.check(
                        user = user,
                        permission = permission,
                        config = tierConfig,
                        usage = dailyUsage
                    )
                    PermissionCheckRow(
                        permission = permission,
                        result = check,
                        onClick = {
                            testResultBanner = when (check) {
                                PermissionCheckResult.Allowed ->
                                    true to context.getString(
                                        R.string.role_access_perm_allowed_format,
                                        context.getString(permission.titleRes)
                                    )
                                is PermissionCheckResult.Denied ->
                                    false to resolvePermissionDeniedMessage(context, check)
                            }
                        }
                    )
                }

                HorizontalDivider(color = GrandSoniqDivider)

                Text(
                    text = stringResource(R.string.role_access_admin_perms_title),
                    color = GrandSoniqAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                AppPermission.entries.filter { it.isAdminScoped }.forEach { permission ->
                    val check = PermissionChecker.check(
                        user = user,
                        permission = permission,
                        config = tierConfig,
                        usage = dailyUsage
                    )
                    PermissionCheckRow(
                        permission = permission,
                        result = check,
                        onClick = {
                            testResultBanner = when (check) {
                                PermissionCheckResult.Allowed ->
                                    true to context.getString(
                                        R.string.role_access_perm_allowed_format,
                                        context.getString(permission.titleRes)
                                    )
                                is PermissionCheckResult.Denied ->
                                    false to resolvePermissionDeniedMessage(context, check)
                            }
                        }
                    )
                }

                Spacer(Modifier.height(2.dp))
                OutlinedButton(
                    onClick = {
                        if (!isRunningRemoteCheck) {
                            isRunningRemoteCheck = true
                            coroutineScope.launch {
                                val res = onAttemptSelfEscalation()
                                testResultBanner = res.fold(
                                    onSuccess = { msg -> true to msg },
                                    onFailure = { err -> false to (err.localizedMessage ?: context.getString(R.string.role_access_rejected)) }
                                )
                                isRunningRemoteCheck = false
                            }
                        }
                    },
                    enabled = !isRunningRemoteCheck,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.role_access_test_escalation),
                        color = GrandSoniqTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (!isRunningRemoteCheck) {
                            isRunningRemoteCheck = true
                            coroutineScope.launch {
                                val res = onAttemptQuotaResetTamper()
                                testResultBanner = res.fold(
                                    onSuccess = { msg ->
                                        true to msg.ifBlank { context.getString(R.string.role_access_server_test_unconfigured) }
                                    },
                                    onFailure = { err -> false to (err.localizedMessage ?: context.getString(R.string.role_access_rejected)) }
                                )
                                isRunningRemoteCheck = false
                            }
                        }
                    },
                    enabled = !isRunningRemoteCheck,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.role_access_test_quota_tamper),
                        color = GrandSoniqTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (onOpenGovernanceConsole != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenGovernanceConsole()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.role_access_open_governance),
                            color = GrandSoniqAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onSwitchAccount()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(stringResource(R.string.role_access_switch_demo), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (user != null) {
                    TextButton(onClick = {
                        onSignOut()
                        onDismiss()
                    }) {
                        Text(stringResource(R.string.common_sign_out), color = GrandSoniqError, fontSize = 13.sp)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_close), color = GrandSoniqTextMuted, fontSize = 13.sp)
                }
            }
        }
    )
}

@Composable
private fun AccessBadgeChip(
    text: String,
    container: Color,
    content: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = content,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun WarningCallout(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GrandSoniqError.copy(alpha = 0.14f))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = GrandSoniqError,
            modifier = Modifier.size(18.dp)
        )
        Text(text = text, color = GrandSoniqError, fontSize = 12.sp)
    }
}

@Composable
private fun PermissionCheckRow(
    permission: AppPermission,
    result: PermissionCheckResult,
    onClick: () -> Unit
) {
    val allowed = result.isAllowed
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GrandSoniqElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (allowed) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
            contentDescription = null,
            tint = if (allowed) GrandSoniqAccent else GrandSoniqTextMuted,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = stringResource(permission.titleRes),
            color = if (allowed) GrandSoniqTextPrimary else GrandSoniqTextMuted,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(if (allowed) R.string.role_access_perm_allow else R.string.role_access_perm_deny),
            color = if (allowed) GrandSoniqAccent else GrandSoniqError,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

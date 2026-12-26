package ntu.ntth.grandsoniq.feature.governance.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.common.GrandSoniqShareLinks
import ntu.ntth.grandsoniq.core.model.AuditLogEntry
import ntu.ntth.grandsoniq.core.model.DataExportLogEntry
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.GenreItem
import ntu.ntth.grandsoniq.core.model.OpenLiveJamSummary
import ntu.ntth.grandsoniq.core.model.PaymentOrderRecord
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.PublisherAvatar
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.auth.ui.resolvePermissionDeniedMessage
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal enum class AdminSubSection(@param:StringRes val labelRes: Int) {
    USERS(R.string.gov_sub_users),
    GENRES(R.string.gov_sub_genres),
    TIER_POLICIES(R.string.gov_sub_tiers),
    ORDERS_FEEDBACK(R.string.gov_sub_orders),
    MONITORING(R.string.gov_sub_monitoring),
    AUDIT_LOGS(R.string.gov_sub_audit_logs)
}

private const val SYSTEM_DEFAULT_AVATAR_URL = "${GrandSoniqShareLinks.BASE_HTTPS_URL}/logo.svg"
private const val ADMIN_LIST_PAGE_SIZE = 10

private enum class AdminTxTimeRange(@param:StringRes val labelRes: Int) {
    ALL(R.string.gov_tx_range_all),
    TODAY(R.string.gov_tx_range_today),
    LAST_7_DAYS(R.string.gov_tx_range_7d),
    LAST_30_DAYS(R.string.gov_tx_range_30d),
    THIS_MONTH(R.string.gov_tx_range_this_month),
    THIS_YEAR(R.string.gov_tx_range_this_year)
}

private sealed interface PendingAccountAction {
    data class ToggleLock(val user: User, val displayTitle: String, val lockNext: Boolean) : PendingAccountAction
    data class ToggleSuspendAccount(val user: User, val displayTitle: String, val suspendNext: Boolean) : PendingAccountAction
    data class ToggleSuspendPublisher(val publisher: Publisher, val suspendNext: Boolean) : PendingAccountAction
    data class DeletePublisher(val publisher: Publisher) : PendingAccountAction
}

private data class AdminTransactionRow(
    val id: String,
    val titleRes: Int,
    val fallbackTitle: String,
    val amount: Long,
    val currency: String,
    val status: String,
    val userEmail: String,
    val provider: String,
    val timestampMs: Long
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminGovernanceSection(
    user: User?,
    tierConfig: TierQuotaConfig,
    managedUsers: List<User>,
    publishers: List<Publisher>,
    reports: List<FeedbackReport>,
    subscriptions: List<Subscription>,
    paymentOrders: List<PaymentOrderRecord>,
    auditLogs: List<AuditLogEntry>,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, ntu.ntth.grandsoniq.core.network.AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onToggleLock: (User, String) -> Unit,
    onToggleSuspend: (User, String) -> Unit = { _, _ -> },
    onToggleRole: (User, AdminRole) -> Unit,
    onCreateAccount: (email: String, password: String, displayName: String, roles: Set<AdminRole>, publisherName: String, avatarUrl: String) -> Unit = { _, _, _, _, _, _ -> },
    onTogglePublisherStatus: (Publisher) -> Unit,
    onCreatePublisher: (name: String, representativeUid: String, logoUrl: String) -> Unit = { _, _, _ -> },
    onUpdateTierPolicies: (TierQuotaConfig) -> Unit,
    onResolveReport: (FeedbackReport) -> Unit,
    genres: List<GenreItem> = emptyList(),
    chartSongs: List<Song> = emptyList(),
    openLiveJamRooms: List<OpenLiveJamSummary> = emptyList(),
    dataExportLogs: List<DataExportLogEntry> = emptyList(),
    onUpsertGenre: (genreId: String, name: String) -> Unit = { _, _ -> },
    onDeleteGenre: (genreId: String) -> Unit = {},
    onTogglePublisherVerified: (Publisher, Boolean) -> Unit = { _, _ -> },
    onDeletePublisher: (Publisher) -> Unit = {},
    onCancelSubscription: (subscriptionId: String, reason: String) -> Unit = { _, _ -> },
    onCloseLiveJamRoom: (roomId: String, lockHost: Boolean, lockReason: String) -> Unit = { _, _, _ -> },
    auditCurrentPage: Int = 0,
    auditHasNextPage: Boolean = false,
    isAuditLoading: Boolean = false,
    onAuditPageChange: ((Int) -> Unit)? = null,
    initialSection: AdminSubSection = AdminSubSection.USERS,
    initialUserRoleFilter: String = "all",
    selectedSection: AdminSubSection? = null,
    onSelectSection: ((AdminSubSection) -> Unit)? = null,
    showSectionTabs: Boolean = true,
    onSectionChanged: (AdminSubSection) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canAdmin = PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES)
    if (canAdmin is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, canAdmin))
        return
    }

    var localSection by remember { mutableStateOf(initialSection) }
    val section = selectedSection ?: localSection
    val setSection: (AdminSubSection) -> Unit = { next ->
        if (onSelectSection != null) onSelectSection(next) else localSection = next
        onSectionChanged(next)
    }
    var pendingAccountAction by remember { mutableStateOf<PendingAccountAction?>(null) }

    pendingAccountAction?.let { pending ->
        AdminAccountActionDialog(
            pending = pending,
            onDismiss = { pendingAccountAction = null },
            onConfirm = { reason ->
                when (pending) {
                    is PendingAccountAction.ToggleLock -> onToggleLock(pending.user, reason)
                    is PendingAccountAction.ToggleSuspendAccount -> onToggleSuspend(pending.user, reason)
                    is PendingAccountAction.ToggleSuspendPublisher -> onTogglePublisherStatus(pending.publisher)
                    is PendingAccountAction.DeletePublisher -> onDeletePublisher(pending.publisher)
                }
                pendingAccountAction = null
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (section == AdminSubSection.USERS) {
            GovernanceSectionCard(title = stringResource(R.string.gov_dashboard_admin_title)) {
                val lockedCount = remember(managedUsers) {
                    managedUsers.count { it.accountStatus.trim().lowercase() in setOf("locked", "suspended") }
                }
                val openReportsCount = remember(reports) {
                    reports.count { it.status == ReportStatus.OPEN || it.status == ReportStatus.IN_REVIEW }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_users), managedUsers.size.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_locked), lockedCount.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_publishers), publishers.size.toString(), Modifier.weight(1f))
                    GovernanceKpiTile(stringResource(R.string.gov_kpi_open_reports), openReportsCount.toString(), Modifier.weight(1f))
                }
            }
        }
        if (showSectionTabs) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AdminSubSection.entries.forEach { item ->
                    GovernanceChip(
                        label = stringResource(item.labelRes),
                        selected = section == item,
                        onClick = { setSection(item) }
                    )
                }
            }
        }

        when (section) {
            AdminSubSection.USERS -> AdminUsersTabContent(
                currentAdminUid = user?.uid,
                managedUsers = managedUsers,
                publishers = publishers,
                initialUserRoleFilter = initialUserRoleFilter,
                onUploadImage = onUploadImage,
                onUploadAvatar = onUploadAvatar,
                onCreateAccount = onCreateAccount,
                onRequestAction = { pendingAccountAction = it },
                onTogglePublisherVerified = onTogglePublisherVerified
            )

            AdminSubSection.GENRES -> AdminGenresTabContent(
                genres = genres,
                onUpsertGenre = onUpsertGenre,
                onDeleteGenre = onDeleteGenre
            )

            AdminSubSection.TIER_POLICIES -> TierPoliciesEditorCard(
                tierConfig = tierConfig,
                onUpdateTierPolicies = onUpdateTierPolicies
            )

            AdminSubSection.ORDERS_FEEDBACK -> AdminTransactionsAndReportsTabContent(
                managedUsers = managedUsers,
                reports = reports,
                subscriptions = subscriptions,
                paymentOrders = paymentOrders,
                onResolveReport = onResolveReport,
                onCancelSubscription = onCancelSubscription
            )

            AdminSubSection.MONITORING -> AdminMonitoringTabContent(
                chartSongs = chartSongs,
                openLiveJamRooms = openLiveJamRooms,
                dataExportLogs = dataExportLogs,
                onCloseLiveJamRoom = onCloseLiveJamRoom
            )

            AdminSubSection.AUDIT_LOGS -> AdminAuditLogsTabContent(
                auditLogs = auditLogs,
                auditCurrentPage = auditCurrentPage,
                auditHasNextPage = auditHasNextPage,
                isAuditLoading = isAuditLoading,
                onAuditPageChange = onAuditPageChange
            )
        }
    }
}

@Composable
private fun AdminAccountActionDialog(
    pending: PendingAccountAction,
    onDismiss: () -> Unit,
    onConfirm: (reason: String) -> Unit
) {
    var actionReasonInput by remember(pending) { mutableStateOf("") }
    val showReasonInput = (pending is PendingAccountAction.ToggleLock && pending.lockNext) ||
        (pending is PendingAccountAction.ToggleSuspendAccount && pending.suspendNext)
    val isDestructiveAction = when (pending) {
        is PendingAccountAction.ToggleLock -> pending.lockNext
        is PendingAccountAction.ToggleSuspendAccount -> pending.suspendNext
        is PendingAccountAction.ToggleSuspendPublisher -> pending.suspendNext
        is PendingAccountAction.DeletePublisher -> true
    }
    val dialogTitle = when (pending) {
        is PendingAccountAction.ToggleLock -> stringResource(
            if (pending.lockNext) R.string.gov_confirm_lock_title else R.string.gov_confirm_unlock_title,
            pending.displayTitle
        )
        is PendingAccountAction.ToggleSuspendAccount -> stringResource(
            if (pending.suspendNext) R.string.gov_confirm_suspend_title else R.string.gov_confirm_unsuspend_title,
            pending.displayTitle
        )
        is PendingAccountAction.ToggleSuspendPublisher -> stringResource(
            if (pending.suspendNext) R.string.gov_confirm_pub_suspend_title else R.string.gov_confirm_pub_activate_title,
            pending.publisher.name
        )
        is PendingAccountAction.DeletePublisher ->
            "${stringResource(R.string.gov_pub_delete_btn)}: ${pending.publisher.name}"
    }
    val dialogBody = when (pending) {
        is PendingAccountAction.ToggleLock -> stringResource(
            if (pending.lockNext) R.string.gov_confirm_lock_body else R.string.gov_confirm_unlock_body
        )
        is PendingAccountAction.ToggleSuspendAccount -> stringResource(
            if (pending.suspendNext) R.string.gov_confirm_suspend_body else R.string.gov_confirm_unsuspend_body
        )
        is PendingAccountAction.ToggleSuspendPublisher -> stringResource(
            if (pending.suspendNext) R.string.gov_confirm_pub_suspend_body else R.string.gov_confirm_pub_activate_body
        )
        is PendingAccountAction.DeletePublisher -> stringResource(R.string.gov_confirm_pub_suspend_body)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = dialogTitle,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = GrandSoniqTextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = dialogBody,
                    fontSize = 13.sp,
                    color = GrandSoniqTextMuted
                )
                if (showReasonInput) {
                    GovernanceField(
                        value = actionReasonInput,
                        onValueChange = { actionReasonInput = it },
                        label = stringResource(R.string.gov_action_reason_label)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(actionReasonInput.trim()) }) {
                Text(
                    text = stringResource(R.string.gov_confirm_action_btn),
                    color = if (isDestructiveAction) GrandSoniqError else GrandSoniqAccent,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.gov_confirm_cancel),
                    color = GrandSoniqTextMuted
                )
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminUsersTabContent(
    currentAdminUid: String?,
    managedUsers: List<User>,
    publishers: List<Publisher>,
    initialUserRoleFilter: String,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, ntu.ntth.grandsoniq.core.network.AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onCreateAccount: (email: String, password: String, displayName: String, roles: Set<AdminRole>, publisherName: String, avatarUrl: String) -> Unit,
    onRequestAction: (PendingAccountAction) -> Unit,
    onTogglePublisherVerified: (Publisher, Boolean) -> Unit = { _, _ -> }
) {
    var userSearchQuery by remember { mutableStateOf("") }
    var userRoleFilter by remember { mutableStateOf(initialUserRoleFilter) }

    val publishersByRepUid = remember(publishers) {
        publishers
            .filter { it.representativeUid.isNotBlank() }
            .groupBy { it.representativeUid }
    }
    val publisherById = remember(publishers) { publishers.associateBy { it.id } }

    val roleCounts = remember(managedUsers) {
        mapOf(
            "all" to managedUsers.size,
            "user" to managedUsers.count { it.adminRoles.isEmpty() && it.representedPublishers.isEmpty() },
            "publisher" to managedUsers.count { AdminRole.PUBLISHER in it.adminRoles || it.representedPublishers.isNotEmpty() },
            "editor" to managedUsers.count { AdminRole.EDITOR in it.adminRoles },
            "artist" to managedUsers.count { AdminRole.ARTIST in it.adminRoles },
            "admin" to managedUsers.count { AdminRole.ADMIN in it.adminRoles },
            "locked" to managedUsers.count { it.accountStatus.trim().lowercase() in setOf("locked", "suspended") }
        )
    }

    val filteredUsers = remember(managedUsers, userSearchQuery, userRoleFilter) {
        val q = userSearchQuery.trim().lowercase()
        managedUsers.filter { u ->
            val matchesQuery = q.isEmpty() ||
                u.email.lowercase().contains(q) ||
                u.displayName.lowercase().contains(q) ||
                publishersByRepUid[u.uid].orEmpty().any { it.name.lowercase().contains(q) }
            val matchesFilter = when (userRoleFilter) {
                "user" -> u.adminRoles.isEmpty() && u.representedPublishers.isEmpty()
                "publisher" -> AdminRole.PUBLISHER in u.adminRoles || u.representedPublishers.isNotEmpty()
                "editor" -> AdminRole.EDITOR in u.adminRoles
                "artist" -> AdminRole.ARTIST in u.adminRoles
                "admin" -> AdminRole.ADMIN in u.adminRoles
                "locked" -> u.accountStatus.trim().lowercase() in setOf("locked", "suspended")
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    AdminCreateAccountCard(
        userRoleFilter = userRoleFilter,
        onUploadImage = onUploadImage,
        onUploadAvatar = onUploadAvatar,
        onCreateAccount = onCreateAccount
    )

    GovernanceSectionCard(title = stringResource(R.string.gov_users_header, filteredUsers.size)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "all" to R.string.gov_user_filter_all,
                "user" to R.string.gov_user_filter_listeners,
                "publisher" to R.string.gov_user_filter_publishers,
                "editor" to R.string.gov_user_filter_editors,
                "artist" to R.string.gov_user_filter_artists,
                "admin" to R.string.gov_user_filter_admins,
                "locked" to R.string.gov_user_filter_locked
            ).forEach { (key, labelRes) ->
                GovernanceChip(
                    label = "${stringResource(labelRes)} (${roleCounts[key] ?: 0})",
                    selected = userRoleFilter == key,
                    onClick = { userRoleFilter = key }
                )
            }
        }
        GovernanceField(
            value = userSearchQuery,
            onValueChange = { userSearchQuery = it },
            label = stringResource(R.string.gov_search_users_hint),
            leadingIcon = GrandSoniqIcons.Search
        )
        if (filteredUsers.isEmpty()) {
            Text(
                text = stringResource(R.string.gov_empty_role_users),
                fontSize = 12.sp,
                color = GrandSoniqTextMuted
            )
        }
        var usersPage by remember { mutableIntStateOf(0) }
        LaunchedEffect(userRoleFilter, userSearchQuery) { usersPage = 0 }
        val totalUserPages = ((filteredUsers.size + ADMIN_LIST_PAGE_SIZE - 1) / ADMIN_LIST_PAGE_SIZE).coerceAtLeast(1)
        val safeUsersPage = usersPage.coerceIn(0, totalUserPages - 1)
        val pagedUsers = remember(filteredUsers, safeUsersPage) {
            filteredUsers.drop(safeUsersPage * ADMIN_LIST_PAGE_SIZE).take(ADMIN_LIST_PAGE_SIZE)
        }
        pagedUsers.forEach { target ->
            val repPubs = (publishersByRepUid[target.uid].orEmpty() +
                target.representedPublishers.map { publisherById[it.id] ?: it })
                .distinctBy { it.id }
            val linkedPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(repPubs, target.displayName)
            val extraPublisherNames = repPubs
                .filter { it.id != linkedPub?.id }
                .map { it.name.trim() }
                .filter { it.isNotBlank() }
            AdminUserItemCard(
                target = target,
                linkedPub = linkedPub,
                extraPublisherNames = extraPublisherNames,
                canManageTarget = target.uid != currentAdminUid,
                onRequestAction = onRequestAction
            )
        }
        GovernancePaginationBar(
            currentPage = safeUsersPage,
            totalPages = totalUserPages,
            totalItems = filteredUsers.size,
            onPageChange = { usersPage = it }
        )
        if (userRoleFilter == "publisher") {
            val matchedRepIds = filteredUsers.mapTo(mutableSetOf()) { it.uid }
            publishers.filter { it.representativeUid !in matchedRepIds }.forEach { pub ->
                val repDisplay = managedUsers.firstOrNull { it.uid == pub.representativeUid }
                    ?.let { it.email.ifBlank { it.displayName } }
                    .orEmpty()
                AdminStandalonePublisherCard(
                    pub = pub,
                    repDisplay = repDisplay,
                    onRequestAction = onRequestAction,
                    onTogglePublisherVerified = onTogglePublisherVerified
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminCreateAccountCard(
    userRoleFilter: String,
    onUploadImage: suspend (Uri, String) -> Result<String>,
    onUploadAvatar: suspend (Uri, ntu.ntth.grandsoniq.core.network.AvatarScope, String) -> Result<String> = { uri, avatarScope, _ -> onUploadImage(uri, avatarScope.folder) },
    onCreateAccount: (email: String, password: String, displayName: String, roles: Set<AdminRole>, publisherName: String, avatarUrl: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isUploadingImage by remember { mutableStateOf(false) }
    var showCreateAccountForm by remember { mutableStateOf(false) }
    var newAccountRoleType by remember {
        mutableStateOf(
            when (userRoleFilter) {
                "artist" -> "artist"
                "publisher" -> "publisher"
                "editor" -> "editor"
                else -> "user"
            }
        )
    }
    var newAccountName by remember { mutableStateOf("") }
    var newAccountEmail by remember { mutableStateOf("") }
    var newAccountPassword by remember { mutableStateOf("") }
    var newAccountAvatarUrl by remember { mutableStateOf("") }
    var showNewPassword by remember { mutableStateOf(false) }

    val accountAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploadingImage = true
                val avatarScope = ntu.ntth.grandsoniq.core.network.AvatarScope.forAccountType(newAccountRoleType)
                onUploadAvatar(uri, avatarScope, "").onSuccess { newAccountAvatarUrl = it }
                isUploadingImage = false
            }
        }
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_create_account_card_title)) {
        OutlinedButton(
            onClick = {
                if (!showCreateAccountForm) {
                    newAccountRoleType = when (userRoleFilter) {
                        "artist" -> "artist"
                        "publisher" -> "publisher"
                        "editor" -> "editor"
                        else -> "user"
                    }
                }
                showCreateAccountForm = !showCreateAccountForm
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(
                    if (showCreateAccountForm) R.string.gov_confirm_cancel else R.string.gov_create_account_toggle_btn
                ),
                fontSize = 12.sp,
                color = GrandSoniqAccent,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (showCreateAccountForm) {
            PickerLabelText(stringResource(R.string.gov_create_account_type_label))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "user" to R.string.gov_account_type_user,
                    "artist" to R.string.gov_account_type_artist,
                    "publisher" to R.string.gov_account_type_publisher,
                    "editor" to R.string.gov_account_type_editor
                ).forEach { (key, labelRes) ->
                    GovernanceChip(
                        label = stringResource(labelRes),
                        selected = newAccountRoleType == key,
                        onClick = { newAccountRoleType = key }
                    )
                }
            }
            val nameLabelRes = when (newAccountRoleType) {
                "publisher" -> R.string.gov_create_account_pub_display_label
                "artist" -> R.string.gov_create_account_artist_display_label
                else -> R.string.gov_create_account_name_label
            }
            val effectivePreviewAvatar = newAccountAvatarUrl.ifBlank { SYSTEM_DEFAULT_AVATAR_URL }
            GovernanceItemCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (newAccountRoleType == "artist") {
                        ArtistInitialAvatar(
                            name = newAccountName.trim().ifBlank { stringResource(R.string.gov_account_type_artist) },
                            avatarUrl = newAccountAvatarUrl,
                            size = 44.dp
                        )
                    } else {
                        GrandSoniqArtwork(
                            url = effectivePreviewAvatar,
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            fallbackIcon = GrandSoniqIcons.Person
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = newAccountName.trim().ifBlank { stringResource(nameLabelRes) },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = GrandSoniqTextPrimary
                        )
                        Text(
                            text = if (newAccountAvatarUrl.isBlank()) {
                                stringResource(
                                    if (newAccountRoleType == "artist") {
                                        R.string.gov_create_account_artist_avatar_hint
                                    } else {
                                        R.string.gov_create_account_default_avatar_hint
                                    }
                                )
                            } else {
                                newAccountEmail.trim().ifBlank { stringResource(R.string.gov_preview_section_label) }
                            },
                            fontSize = 11.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                    TextButton(
                        enabled = !isUploadingImage,
                        onClick = {
                            runCatching {
                                accountAvatarPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.gov_pick_avatar_btn),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GrandSoniqAccent
                        )
                    }
                }
            }
            if (isUploadingImage) {
                Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
            }
            UploadedImageDemoCard(
                imageUrl = newAccountAvatarUrl,
                label = stringResource(R.string.gov_pick_avatar_btn),
                isCircle = true,
                onClear = { newAccountAvatarUrl = "" }
            )
            GovernanceField(
                value = newAccountName,
                onValueChange = { newAccountName = it },
                label = stringResource(nameLabelRes)
            )
            GovernanceField(
                value = newAccountEmail,
                onValueChange = { newAccountEmail = it },
                label = stringResource(R.string.gov_create_account_email_label)
            )
            GovernanceField(
                value = newAccountPassword,
                onValueChange = { newAccountPassword = it },
                label = stringResource(R.string.gov_create_account_password_label),
                visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showNewPassword = !showNewPassword }) {
                        Icon(
                            imageVector = if (showNewPassword) GrandSoniqIcons.VisibilityOff else GrandSoniqIcons.Visibility,
                            contentDescription = null,
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
            val isEmailValid = newAccountEmail.trim().contains("@") && newAccountEmail.trim().contains(".")
            val canCreate = newAccountName.trim().isNotBlank() && isEmailValid && newAccountPassword.length >= 6 && !isUploadingImage
            PrimaryActionButton(
                text = stringResource(R.string.gov_create_account_submit_btn),
                enabled = canCreate,
                onClick = {
                    val targetRoles = when (newAccountRoleType) {
                        "artist" -> setOf(AdminRole.ARTIST)
                        "publisher" -> setOf(AdminRole.PUBLISHER)
                        "editor" -> setOf(AdminRole.EDITOR)
                        else -> emptySet()
                    }
                    val cleanDisplayName = newAccountName.trim()
                    val finalAvatar = newAccountAvatarUrl.trim()
                    onCreateAccount(
                        newAccountEmail.trim(),
                        newAccountPassword,
                        cleanDisplayName,
                        targetRoles,
                        if (newAccountRoleType == "publisher") cleanDisplayName else "",
                        finalAvatar
                    )
                    newAccountName = ""
                    newAccountEmail = ""
                    newAccountPassword = ""
                    newAccountAvatarUrl = ""
                    showCreateAccountForm = false
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminUserItemCard(
    target: User,
    linkedPub: Publisher?,
    extraPublisherNames: List<String> = emptyList(),
    canManageTarget: Boolean,
    onRequestAction: (PendingAccountAction) -> Unit
) {
    val resolvedTitle = if (AdminRole.PUBLISHER in target.adminRoles && linkedPub != null) {
        linkedPub.name.ifBlank { target.displayName.ifBlank { target.email } }
    } else {
        target.displayName.ifBlank { target.email }
    }
    val statusKey = target.accountStatus.trim().lowercase()
    val isRestricted = statusKey == "locked" || statusKey == "suspended"

    GovernanceItemCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val resolvedCardAvatar = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                    linkedPub?.logoUrl,
                    target.effectiveAvatarUrl
                )
                if (linkedPub != null) {
                    PublisherAvatar(
                        name = resolvedTitle,
                        logoUrl = resolvedCardAvatar,
                        size = 40.dp
                    )
                } else {
                    GrandSoniqArtwork(
                        url = resolvedCardAvatar.ifBlank { SYSTEM_DEFAULT_AVATAR_URL },
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        fallbackIcon = GrandSoniqIcons.Person
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        resolvedTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = GrandSoniqTextPrimary
                    )
                    if (target.email.isNotBlank()) {
                        Text(
                            target.email,
                            fontSize = 11.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                    if (linkedPub != null) {
                        Text(
                            text = stringResource(
                                R.string.gov_pub_linked_org_status,
                                linkedPub.name,
                                stringResource(linkedPub.status.displayNameRes)
                            ),
                            fontSize = 11.sp,
                            color = if (linkedPub.isActive) GrandSoniqAccent else GrandSoniqError
                        )
                    }
                    if (extraPublisherNames.isNotEmpty()) {
                        Text(
                            text = "+${extraPublisherNames.size}: ${extraPublisherNames.joinToString(", ")}",
                            fontSize = 10.sp,
                            color = GrandSoniqTextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                StatusBadge(
                    label = resolveAccountStatusLabel(statusKey),
                    isPositive = !isRestricted,
                    isError = isRestricted
                )
                if (canManageTarget || linkedPub != null) {
                    var menuExpanded by remember(target.uid) { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = GrandSoniqIcons.MoreVert,
                                contentDescription = stringResource(R.string.gov_account_actions_desc),
                                tint = GrandSoniqTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            if (linkedPub != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                if (linkedPub.isActive) R.string.gov_pub_suspend_menu else R.string.gov_pub_activate_menu
                                            ),
                                            color = if (linkedPub.isActive) GrandSoniqError else GrandSoniqAccent
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestAction(
                                            PendingAccountAction.ToggleSuspendPublisher(
                                                publisher = linkedPub,
                                                suspendNext = linkedPub.isActive
                                            )
                                        )
                                    }
                                )
                            } else if (canManageTarget && statusKey != "locked") {
                                val suspendNext = statusKey != "suspended"
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                if (suspendNext) R.string.gov_account_suspend_btn else R.string.gov_account_unsuspend_btn
                                            ),
                                            color = if (suspendNext) GrandSoniqError else GrandSoniqAccent
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestAction(
                                            PendingAccountAction.ToggleSuspendAccount(
                                                user = target,
                                                displayTitle = resolvedTitle,
                                                suspendNext = suspendNext
                                            )
                                        )
                                    }
                                )
                            }
                            if (canManageTarget) {
                                val lockNext = statusKey != "locked"
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                if (lockNext) R.string.gov_account_lock_action else R.string.gov_account_unlock_action
                                            ),
                                            color = if (lockNext) GrandSoniqError else GrandSoniqAccent
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestAction(
                                            PendingAccountAction.ToggleLock(
                                                user = target,
                                                displayTitle = resolvedTitle,
                                                lockNext = lockNext
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (target.adminRoles.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    target.adminRoles.forEach { role ->
                        StatusBadge(
                            label = stringResource(role.displayNameRes),
                            isPositive = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminStandalonePublisherCard(
    pub: Publisher,
    repDisplay: String,
    onRequestAction: (PendingAccountAction) -> Unit,
    onTogglePublisherVerified: (Publisher, Boolean) -> Unit = { _, _ -> }
) {
    GovernanceItemCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PublisherAvatar(
                name = pub.name,
                logoUrl = pub.logoUrl,
                size = 38.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(pub.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqTextPrimary)
                Text(
                    "${repDisplay.ifBlank { pub.name }} · ${stringResource(pub.status.displayNameRes)}",
                    fontSize = 11.sp,
                    color = GrandSoniqTextMuted
                )
            }
            var pubMenuExpanded by remember(pub.id) { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { pubMenuExpanded = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = GrandSoniqIcons.MoreVert,
                        contentDescription = stringResource(R.string.gov_account_actions_desc),
                        tint = GrandSoniqTextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = pubMenuExpanded,
                    onDismissRequest = { pubMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gov_pub_verified_toggle), color = GrandSoniqTextPrimary) },
                        onClick = {
                            pubMenuExpanded = false
                            onTogglePublisherVerified(pub, !pub.isVerified)
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(
                                    if (pub.isActive) R.string.gov_pub_suspend_menu else R.string.gov_pub_activate_menu
                                ),
                                color = if (pub.isActive) GrandSoniqError else GrandSoniqAccent
                            )
                        },
                        onClick = {
                            pubMenuExpanded = false
                            onRequestAction(
                                PendingAccountAction.ToggleSuspendPublisher(
                                    publisher = pub,
                                    suspendNext = pub.isActive
                                )
                            )
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gov_pub_delete_btn), color = GrandSoniqError) },
                        onClick = {
                            pubMenuExpanded = false
                            onRequestAction(PendingAccountAction.DeletePublisher(pub))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminTransactionsAndReportsTabContent(
    managedUsers: List<User>,
    reports: List<FeedbackReport>,
    subscriptions: List<Subscription>,
    paymentOrders: List<PaymentOrderRecord>,
    onResolveReport: (FeedbackReport) -> Unit,
    onCancelSubscription: (String, String) -> Unit = { _, _ -> }
) {
    var pendingCancelSubId by remember { mutableStateOf<String?>(null) }
    var cancelSubReason by remember { mutableStateOf("") }
    pendingCancelSubId?.let { subId ->
        val cleanReason = cancelSubReason.trim()
        AlertDialog(
            onDismissRequest = { pendingCancelSubId = null },
            containerColor = GrandSoniqPanel,
            title = { Text(stringResource(R.string.gov_sub_cancel_title), color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                GovernanceField(
                    value = cancelSubReason,
                    onValueChange = { cancelSubReason = it },
                    label = stringResource(R.string.gov_sub_cancel_reason_label),
                    singleLine = false
                )
            },
            confirmButton = {
                TextButton(
                    enabled = cleanReason.isNotEmpty(),
                    onClick = {
                        onCancelSubscription(subId, cleanReason)
                        pendingCancelSubId = null
                        cancelSubReason = ""
                    }
                ) {
                    Text(
                        stringResource(R.string.gov_sub_cancel_btn),
                        color = if (cleanReason.isNotEmpty()) GrandSoniqError else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCancelSubId = null }) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }
    val emailByUid = remember(managedUsers) {
        managedUsers.associate { it.uid to it.email.ifBlank { it.displayName } }
    }
    val allTransactions = remember(subscriptions, paymentOrders, emailByUid) {
        val rows = buildList {
            subscriptions.forEach { sub ->
                val planTitleRes = when (sub.planType.trim().lowercase()) {
                    "yearly", "annual" -> R.string.gov_tx_plan_yearly
                    "monthly" -> R.string.gov_tx_plan_monthly
                    else -> R.string.gov_tx_plan_default
                }
                add(
                    AdminTransactionRow(
                        id = "sub_${sub.id}",
                        titleRes = planTitleRes,
                        fallbackTitle = sub.planType,
                        amount = sub.amount,
                        currency = sub.currency.ifBlank { "VND" },
                        status = sub.status,
                        userEmail = emailByUid[sub.userId].orEmpty(),
                        provider = sub.provider,
                        timestampMs = sub.startDate
                    )
                )
            }
            paymentOrders.forEach { ord ->
                val planTitleRes = when (ord.planType.trim().lowercase()) {
                    "yearly", "annual" -> R.string.gov_tx_plan_yearly
                    "monthly" -> R.string.gov_tx_plan_monthly
                    else -> R.string.gov_tx_plan_default
                }
                add(
                    AdminTransactionRow(
                        id = "ord_${ord.id}",
                        titleRes = planTitleRes,
                        fallbackTitle = ord.planType,
                        amount = ord.amount,
                        currency = "VND",
                        status = ord.status,
                        userEmail = emailByUid[ord.userId].orEmpty(),
                        provider = ord.provider,
                        timestampMs = ord.paidAt ?: ord.createdAt
                    )
                )
            }
        }
        rows.sortedByDescending { it.timestampMs }
    }

    var selectedTimeRange by remember { mutableStateOf(AdminTxTimeRange.ALL) }
    var txRangeDropdownExpanded by remember { mutableStateOf(false) }
    var txPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(selectedTimeRange) { txPage = 0 }

    val filteredTransactions = remember(allTransactions, selectedTimeRange) {
        if (selectedTimeRange == AdminTxTimeRange.ALL) {
            allTransactions
        } else {
            val minTimestampMs = resolveTimeRangeStartMs(selectedTimeRange)
            allTransactions.filter { it.timestampMs >= minTimestampMs }
        }
    }
    val totalTxPages = ((filteredTransactions.size + ADMIN_LIST_PAGE_SIZE - 1) / ADMIN_LIST_PAGE_SIZE).coerceAtLeast(1)
    val safeTxPage = txPage.coerceIn(0, totalTxPages - 1)
    val pagedTransactions = remember(filteredTransactions, safeTxPage) {
        filteredTransactions.drop(safeTxPage * ADMIN_LIST_PAGE_SIZE).take(ADMIN_LIST_PAGE_SIZE)
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_tx_header, filteredTransactions.size)) {
        Box {
            OutlinedButton(
                onClick = { txRangeDropdownExpanded = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = GrandSoniqIcons.Calendar,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${stringResource(R.string.gov_tx_range_label)}: ${stringResource(selectedTimeRange.labelRes)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GrandSoniqTextPrimary
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = GrandSoniqIcons.ArrowDropDown,
                    contentDescription = null,
                    tint = GrandSoniqTextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = txRangeDropdownExpanded,
                onDismissRequest = { txRangeDropdownExpanded = false }
            ) {
                AdminTxTimeRange.entries.forEach { range ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(range.labelRes),
                                fontWeight = if (range == selectedTimeRange) FontWeight.Bold else FontWeight.Normal,
                                color = if (range == selectedTimeRange) GrandSoniqAccent else GrandSoniqTextPrimary
                            )
                        },
                        onClick = {
                            selectedTimeRange = range
                            txRangeDropdownExpanded = false
                        }
                    )
                }
            }
        }
        if (filteredTransactions.isEmpty()) {
            Text(
                text = stringResource(R.string.gov_tx_empty),
                fontSize = 12.sp,
                color = GrandSoniqTextMuted
            )
        }
        val platformLocale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
        val numberFormatter = remember { NumberFormat.getNumberInstance(Locale.US) }
        val txDateFormatter = remember(platformLocale) { SimpleDateFormat("dd/MM/yyyy HH:mm", platformLocale) }
        pagedTransactions.forEach { row ->
            val amountFormatted = "${numberFormatter.format(row.amount)} ${row.currency}"
            val timeText = remember(row.timestampMs) {
                if (row.timestampMs > 0L) txDateFormatter.format(Date(row.timestampMs)) else ""
            }
            val planTitle = stringResource(row.titleRes)
            val providerLabel = resolveTransactionProviderLabel(row.provider)
            GovernanceItemCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "$planTitle · $amountFormatted",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = GrandSoniqTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        val normalizedStatus = row.status.trim().lowercase()
                        StatusBadge(
                            label = resolveTransactionStatusLabel(normalizedStatus),
                            isPositive = normalizedStatus in setOf("active", "paid", "completed", "success"),
                            isError = normalizedStatus in setOf("failed", "cancelled", "canceled", "expired")
                        )
                    }
                    val metaParts = buildList {
                        if (row.userEmail.isNotBlank()) add(row.userEmail)
                        if (providerLabel.isNotBlank()) add(providerLabel)
                        if (timeText.isNotBlank()) add(timeText)
                    }
                    Text(
                        text = metaParts.joinToString(" · ").ifBlank { planTitle },
                        fontSize = 11.sp,
                        color = GrandSoniqTextMuted
                    )
                    if (row.id.startsWith("sub_") && row.status.trim().lowercase() == "active") {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                cancelSubReason = ""
                                pendingCancelSubId = row.id.removePrefix("sub_")
                            }) {
                                Text(stringResource(R.string.gov_sub_cancel_btn), color = GrandSoniqError, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        GovernancePaginationBar(
            currentPage = safeTxPage,
            totalPages = totalTxPages,
            totalItems = filteredTransactions.size,
            onPageChange = { txPage = it }
        )
    }
    GovernanceSectionCard(title = stringResource(R.string.gov_reports_admin_header, reports.size)) {
        reports.forEach { rep ->
            val categoryLabel = resolveReportCategoryLabel(rep.category)
            val targetLabel = resolveAuditTargetLabel(rep.targetType)
            GovernanceItemCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$categoryLabel: ${rep.title.ifBlank { targetLabel }}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = GrandSoniqTextPrimary
                        )
                        Text("${rep.content} · ${stringResource(rep.status.displayNameRes)}", fontSize = 11.sp, color = GrandSoniqTextMuted)
                    }
                    TextButton(onClick = { onResolveReport(rep) }) {
                        Text(stringResource(R.string.gov_resolve_btn), color = GrandSoniqAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminAuditLogsTabContent(
    auditLogs: List<AuditLogEntry>,
    auditCurrentPage: Int,
    auditHasNextPage: Boolean,
    isAuditLoading: Boolean,
    onAuditPageChange: ((Int) -> Unit)?,
    auditTotalCount: Int? = null,
) {
    var logSearchQuery by remember { mutableStateOf("") }
    val auditMeta = auditLogs.map { log ->
        Triple(log, resolveAuditActionLabel(log.action), resolveAuditTargetLabel(log.targetType))
    }
    val filteredLogs = remember(auditMeta, logSearchQuery) {
        val q = logSearchQuery.trim().lowercase()
        if (q.isEmpty()) auditMeta
        else auditMeta.filter { (log, actionLabel, targetLabel) ->
            val cleanSummary = sanitizeAuditSummary(
                rawSummary = log.summary,
                actionLabel = actionLabel,
                targetLabel = targetLabel
            )
            actionLabel.lowercase().contains(q) ||
                targetLabel.lowercase().contains(q) ||
                log.actorEmail.lowercase().contains(q) ||
                cleanSummary.lowercase().contains(q)
        }
    }
    var localAuditPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(logSearchQuery) { localAuditPage = 0 }
    val totalLocalAuditPages = ((filteredLogs.size + ADMIN_LIST_PAGE_SIZE - 1) / ADMIN_LIST_PAGE_SIZE).coerceAtLeast(1)
    val safeLocalAuditPage = localAuditPage.coerceIn(0, totalLocalAuditPages - 1)
    val visibleLogs = remember(filteredLogs, onAuditPageChange, safeLocalAuditPage) {
        if (onAuditPageChange != null) {
            filteredLogs
        } else {
            filteredLogs.drop(safeLocalAuditPage * ADMIN_LIST_PAGE_SIZE).take(ADMIN_LIST_PAGE_SIZE)
        }
    }

    val totalLogsCount = auditTotalCount ?: filteredLogs.size

    GovernanceSectionCard(title = stringResource(R.string.gov_audit_logs_header, totalLogsCount)) {
        GovernanceField(
            value = logSearchQuery,
            onValueChange = { logSearchQuery = it },
            label = stringResource(R.string.gov_search_logs_hint),
            leadingIcon = GrandSoniqIcons.Search
        )
        if (isAuditLoading) {
            Text(
                text = stringResource(R.string.gov_audit_loading_page),
                fontSize = 12.sp,
                color = GrandSoniqAccent
            )
        } else if (visibleLogs.isEmpty()) {
            Text(stringResource(R.string.gov_audit_logs_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
        }
        val platformLocale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
        val logDateFormatter = remember(platformLocale) { SimpleDateFormat("dd/MM/yyyy HH:mm", platformLocale) }
        visibleLogs.forEach { (log, actionLabel, targetLabel) ->
            val isErrorLog = log.action.uppercase() in setOf(
                "LOCK_ACCOUNT",
                "SUSPEND_ACCOUNT",
                "REMOVE_VIOLATING_CONTENT"
            ) || log.action.uppercase().startsWith("DELETE_")
            val reasonText = log.details["reason"]?.trim().orEmpty()
                .ifBlank { log.details["lock_reason"]?.trim().orEmpty() }
            val actorText = log.actorEmail.ifBlank {
                log.actorRoles.mapNotNull { roleKey ->
                    AdminRole.fromKey(roleKey)?.let { stringResource(it.displayNameRes) }
                }.joinToString(", ")
            }
            val readableSummary = sanitizeAuditSummary(
                rawSummary = log.summary,
                actionLabel = actionLabel,
                targetLabel = targetLabel
            )
            GovernanceItemCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StatusBadge(
                            label = actionLabel,
                            isPositive = !isErrorLog,
                            isError = isErrorLog
                        )
                        if (log.createdAt > 0L) {
                            Text(
                                text = remember(log.createdAt) {
                                    logDateFormatter.format(Date(log.createdAt))
                                },
                                fontSize = 10.sp,
                                color = GrandSoniqTextMuted
                            )
                        }
                    }
                    Text(
                        text = readableSummary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GrandSoniqTextPrimary
                    )
                    Text(
                        text = stringResource(R.string.gov_log_target_format, targetLabel),
                        fontSize = 11.sp,
                        color = GrandSoniqAccent
                    )
                    if (reasonText.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.gov_log_reason, reasonText),
                            fontSize = 11.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                    if (actorText.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.gov_log_actor, actorText),
                            fontSize = 11.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                }
            }
        }
        if (onAuditPageChange != null) {
            if (auditCurrentPage > 0 || auditHasNextPage) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onAuditPageChange((auditCurrentPage - 1).coerceAtLeast(0)) },
                        enabled = auditCurrentPage > 0 && !isAuditLoading,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gov_page_prev),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (auditCurrentPage > 0 && !isAuditLoading) GrandSoniqAccent else GrandSoniqTextMuted
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.gov_audit_page_indicator,
                            auditCurrentPage + 1,
                            visibleLogs.size,
                            totalLogsCount
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = GrandSoniqTextMuted
                    )
                    OutlinedButton(
                        onClick = { onAuditPageChange(auditCurrentPage + 1) },
                        enabled = auditHasNextPage && !isAuditLoading,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gov_page_next),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (auditHasNextPage && !isAuditLoading) GrandSoniqAccent else GrandSoniqTextMuted
                        )
                    }
                }
            }
        } else {
            GovernancePaginationBar(
                currentPage = safeLocalAuditPage,
                totalPages = totalLocalAuditPages,
                totalItems = totalLogsCount,
                onPageChange = { localAuditPage = it }
            )
        }
    }
}

@Composable
private fun AdminGenresTabContent(
    genres: List<GenreItem>,
    onUpsertGenre: (genreId: String, name: String) -> Unit,
    onDeleteGenre: (genreId: String) -> Unit
) {
    var genreIdInput by remember { mutableStateOf("") }
    var genreNameInput by remember { mutableStateOf("") }

    GovernanceSectionCard(title = stringResource(R.string.gov_genre_add_title)) {
        GovernanceField(
            value = genreIdInput,
            onValueChange = { genreIdInput = it },
            label = stringResource(R.string.gov_genre_id_hint)
        )
        GovernanceField(
            value = genreNameInput,
            onValueChange = { genreNameInput = it },
            label = stringResource(R.string.gov_genre_name_hint)
        )
        PrimaryActionButton(
            text = stringResource(R.string.common_save),
            enabled = genreNameInput.trim().isNotEmpty(),
            onClick = {
                onUpsertGenre(genreIdInput.trim(), genreNameInput.trim())
                genreIdInput = ""
                genreNameInput = ""
            }
        )
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_sub_genres)) {
        if (genres.isEmpty()) {
            Text(stringResource(R.string.gov_queue_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
        }
        genres.forEach { genre ->
            val canDelete = genre.songCount <= 0
            GovernanceItemCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(genre.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqTextPrimary)
                            Text(
                                "${genre.id} · ${stringResource(R.string.gov_genre_usage_count, genre.songCount)}",
                                fontSize = 11.sp,
                                color = GrandSoniqTextMuted
                            )
                        }
                        TextButton(onClick = {
                            genreIdInput = genre.id
                            genreNameInput = genre.name
                        }) {
                            Text(stringResource(R.string.common_edit), color = GrandSoniqAccent, fontSize = 11.sp)
                        }
                        TextButton(
                            enabled = canDelete,
                            onClick = { onDeleteGenre(genre.id) }
                        ) {
                            Text(
                                stringResource(R.string.gov_delete_item_btn),
                                color = if (canDelete) GrandSoniqError else GrandSoniqTextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (!canDelete) {
                        Text(
                            text = stringResource(R.string.gov_genre_in_use_delete_disabled, genre.songCount),
                            fontSize = 10.sp,
                            color = GrandSoniqTextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminMonitoringTabContent(
    chartSongs: List<Song>,
    openLiveJamRooms: List<OpenLiveJamSummary>,
    dataExportLogs: List<DataExportLogEntry>,
    onCloseLiveJamRoom: (roomId: String, lockHost: Boolean, lockReason: String) -> Unit
) {
    var pendingLockJamRoom by remember { mutableStateOf<OpenLiveJamSummary?>(null) }
    var jamLockReason by remember { mutableStateOf("") }

    pendingLockJamRoom?.let { room ->
        val cleanReason = jamLockReason.trim()
        AlertDialog(
            onDismissRequest = { pendingLockJamRoom = null },
            containerColor = GrandSoniqPanel,
            title = { Text(stringResource(R.string.gov_livejam_lock_host_btn), color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                GovernanceField(
                    value = jamLockReason,
                    onValueChange = { jamLockReason = it },
                    label = stringResource(R.string.gov_lock_reason_label),
                    singleLine = false
                )
            },
            confirmButton = {
                TextButton(
                    enabled = cleanReason.isNotEmpty(),
                    onClick = {
                        onCloseLiveJamRoom(room.roomId, true, cleanReason)
                        pendingLockJamRoom = null
                        jamLockReason = ""
                    }
                ) {
                    Text(
                        stringResource(R.string.gov_livejam_lock_host_btn),
                        color = if (cleanReason.isNotEmpty()) GrandSoniqError else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLockJamRoom = null }) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_livejam_title)) {
        if (openLiveJamRooms.isEmpty()) {
            Text(stringResource(R.string.gov_livejam_open_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
        }
        openLiveJamRooms.forEach { room ->
            GovernanceItemCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${room.title} (${room.memberCount}/${room.maxMembers})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = GrandSoniqTextPrimary
                    )
                    Text(
                        text = listOfNotNull(room.hostName.takeIf { it.isNotBlank() }, room.trackTitle.takeIf { it.isNotBlank() }).joinToString(" · "),
                        fontSize = 11.sp,
                        color = GrandSoniqTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onCloseLiveJamRoom(room.roomId, false, "") }) {
                            Text(stringResource(R.string.gov_livejam_close_btn), color = GrandSoniqTextPrimary, fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = {
                            jamLockReason = ""
                            pendingLockJamRoom = room
                        }) {
                            Text(stringResource(R.string.gov_livejam_lock_host_btn), color = GrandSoniqError, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_sub_charts)) {
        chartSongs.take(15).forEachIndexed { idx, song ->
            GovernanceItemCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("#${idx + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrandSoniqAccent)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(song.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GrandSoniqTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${song.artistName} · ${song.playCount}", fontSize = 11.sp, color = GrandSoniqTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    GovernanceSectionCard(title = stringResource(R.string.gov_export_logs_title)) {
        if (dataExportLogs.isEmpty()) {
            Text(stringResource(R.string.gov_export_logs_empty), fontSize = 12.sp, color = GrandSoniqTextMuted)
        }
        dataExportLogs.forEach { entry ->
            GovernanceItemCard {
                Text(
                    text = "${entry.userId} · ${entry.format.uppercase()} · ${entry.scope} · ${entry.status}",
                    fontSize = 12.sp,
                    color = GrandSoniqTextPrimary
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Admin Governance")
@Composable
private fun AdminGovernanceSectionPreview() {
    AdminSubSectionPreviewShell(AdminSubSection.USERS)
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Admin Governance - Publishers")
@Composable
private fun AdminGovernancePublishersPreview() {
    AdminSubSectionPreviewShell(AdminSubSection.USERS, initialUserRoleFilter = "publisher")
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, name = "Admin Governance - Audit Logs")
@Composable
private fun AdminGovernanceAuditLogsPreview() {
    AdminSubSectionPreviewShell(AdminSubSection.AUDIT_LOGS)
}

@Composable
private fun AdminSubSectionPreviewShell(
    initialSection: AdminSubSection,
    initialUserRoleFilter: String = "all"
) {
    val adminUser = User(
        uid = "admin_001",
        displayName = "Quản trị viên",
        email = "admin@grandsoniq.com",
        listeningTier = "premium",
        adminRoles = listOf(AdminRole.ADMIN),
        accountStatus = "active"
    )
    val previewPublisher = Publisher(
        id = "pub_1",
        name = "M-TP Entertainment",
        representativeUid = "pub_user_001",
        isVerified = true,
        status = PublisherStatus.ACTIVE
    )
    val publisherUser = User(
        uid = "pub_user_001",
        displayName = "M-TP Entertainment",
        email = "publisher@grandsoniq.com",
        adminRoles = listOf(AdminRole.PUBLISHER),
        representedPublishers = listOf(previewPublisher),
        accountStatus = "active"
    )
    val editorUser = User(
        uid = "editor_001",
        displayName = "Minh Anh (Editor)",
        email = "editor@grandsoniq.com",
        adminRoles = listOf(AdminRole.EDITOR),
        accountStatus = "active"
    )
    val lockedUser = User(
        uid = "user_002",
        displayName = "Tài khoản vi phạm",
        email = "locked@grandsoniq.com",
        listeningTier = "free",
        accountStatus = "locked"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(modifier = Modifier.background(GrandSoniqBackground).padding(16.dp)) {
            AdminGovernanceSection(
                user = adminUser,
                tierConfig = TierQuotaConfig(freeDailySkipLimit = 6),
                managedUsers = listOf(adminUser, publisherUser, editorUser, lockedUser),
                publishers = listOf(
                    Publisher(
                        id = "pub_1",
                        name = "M-TP Entertainment",
                        representativeUid = "pub_user_001",
                        isVerified = true,
                        status = PublisherStatus.ACTIVE
                    )
                ),
                reports = emptyList(),
                subscriptions = emptyList(),
                paymentOrders = emptyList(),
                auditLogs = listOf(
                    AuditLogEntry(
                        id = "log_1",
                        action = "APPROVE_SONG",
                        targetType = "songs",
                        summary = "Duyệt bài hát Chúng Ta Của Tương Lai",
                        actorEmail = "editor@grandsoniq.com",
                        createdAt = 1_766_200_000_000L
                    )
                ),
                onUploadImage = { _, _ -> Result.success("") },
                onToggleLock = { _, _ -> },
                onToggleSuspend = { _, _ -> },
                onToggleRole = { _, _ -> },
                onTogglePublisherStatus = {},
                onCreatePublisher = { _, _, _ -> },
                onUpdateTierPolicies = {},
                onResolveReport = {},
                initialSection = initialSection,
                initialUserRoleFilter = initialUserRoleFilter
            )
        }
    }
}

@Composable
private fun resolveAccountStatusLabel(status: String): String = when (status.trim().lowercase()) {
    "locked" -> stringResource(R.string.account_status_locked)
    "suspended" -> stringResource(R.string.gov_account_status_suspended)
    else -> stringResource(R.string.account_status_active)
}

@Composable
private fun resolveTransactionStatusLabel(status: String): String = when (status.trim().lowercase()) {
    "paid", "completed", "success" -> stringResource(R.string.gov_tx_status_paid)
    "active" -> stringResource(R.string.gov_tx_status_active)
    "pending", "processing" -> stringResource(R.string.gov_tx_status_pending)
    "failed" -> stringResource(R.string.gov_tx_status_failed)
    "cancelled", "canceled" -> stringResource(R.string.gov_tx_status_cancelled)
    "expired" -> stringResource(R.string.gov_tx_status_expired)
    else -> stringResource(R.string.gov_tx_status_unknown)
}

@Composable
private fun resolveTransactionProviderLabel(provider: String): String {
    val platformLocale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
    return when (provider.trim().lowercase()) {
        "vnpay" -> "VNPay"
        "momo" -> "MoMo"
        "zalopay" -> "ZaloPay"
        "admin", "system" -> stringResource(R.string.gov_tx_provider_system)
        "demo" -> stringResource(R.string.gov_tx_provider_demo)
        else -> provider.trim().replaceFirstChar { it.titlecase(platformLocale) }
    }
}

@Composable
private fun resolveReportCategoryLabel(category: String): String = when (category.trim().lowercase()) {
    "bug" -> stringResource(R.string.gov_report_cat_bug)
    "content_violation", "violation" -> stringResource(R.string.gov_report_cat_violation)
    "copyright" -> stringResource(R.string.gov_report_cat_copyright)
    else -> stringResource(R.string.gov_report_cat_feedback)
}

private fun resolveTimeRangeStartMs(range: AdminTxTimeRange): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    when (range) {
        AdminTxTimeRange.ALL -> return 0L
        AdminTxTimeRange.TODAY -> Unit
        AdminTxTimeRange.LAST_7_DAYS -> cal.add(Calendar.DAY_OF_YEAR, -6)
        AdminTxTimeRange.LAST_30_DAYS -> cal.add(Calendar.DAY_OF_YEAR, -29)
        AdminTxTimeRange.THIS_MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
        AdminTxTimeRange.THIS_YEAR -> {
            cal.set(Calendar.MONTH, Calendar.JANUARY)
            cal.set(Calendar.DAY_OF_MONTH, 1)
        }
    }
    return cal.timeInMillis
}

@Composable
private fun resolveAuditActionLabel(action: String): String {
    val resId = when (action.trim().uppercase()) {
        "ADMIN_CREATE_ACCOUNT" -> R.string.gov_log_act_create_account
        "ASSIGN_REVOKE_ROLES" -> R.string.gov_log_act_assign_roles
        "LOCK_ACCOUNT" -> R.string.gov_log_act_lock_account
        "UNLOCK_ACCOUNT" -> R.string.gov_log_act_unlock_account
        "SUSPEND_ACCOUNT" -> R.string.gov_log_act_suspend_account
        "ACTIVATE_ACCOUNT" -> R.string.gov_log_act_activate_account
        "SET_PUBLISHER_STATUS" -> R.string.gov_log_act_pub_status
        "UPDATE_ACCOUNT_TIER" -> R.string.gov_log_act_update_tier_account
        "UPDATE_TIER_POLICY" -> R.string.gov_log_act_update_tier
        "HANDLE_FEEDBACK_REPORT" -> R.string.gov_log_act_handle_report
        "REVIEW_SUBMISSION" -> R.string.gov_log_act_review_submission
        "REMOVE_VIOLATING_CONTENT" -> R.string.gov_log_act_remove_violation
        "SUBMIT_PUBLISHER_SONG", "SUBMIT_ARTIST_SONG" -> R.string.gov_log_act_submit_song
        "UPDATE_ARTIST_SONG" -> R.string.gov_log_act_update_song
        "SUBMIT_PUBLISHER_ALBUM", "SUBMIT_ARTIST_ALBUM" -> R.string.gov_log_act_submit_album
        "UPDATE_ARTIST_ALBUM" -> R.string.gov_log_act_update_album
        "UPDATE_SONG_PARTICIPATING_ARTISTS" -> R.string.gov_log_act_update_song_artists
        "UPSERT_ARTIST_PROFILE", "UPDATE_OWN_ARTIST_PROFILE" -> R.string.gov_log_act_update_artist
        "DELETE_ARTIST_PROFILE" -> R.string.gov_log_act_delete_artist
        "UPDATE_PUBLISHER_PROFILE" -> R.string.gov_log_act_update_publisher
        "UPSERT_EDITORIAL_PLAYLIST" -> R.string.gov_log_act_upsert_playlist
        "DELETE_EDITORIAL_PLAYLIST" -> R.string.gov_log_act_delete_playlist
        "UPSERT_HOME_BANNER" -> R.string.gov_log_act_upsert_banner
        "DELETE_HOME_BANNER" -> R.string.gov_log_act_delete_banner
        "SEND_SYSTEM_NOTIFICATION" -> R.string.gov_log_act_send_notif
        else -> R.string.gov_log_act_default
    }
    return stringResource(resId)
}

@Composable
private fun resolveAuditTargetLabel(targetType: String): String {
    val resId = when (targetType.trim().lowercase()) {
        "user", "users" -> R.string.gov_log_target_user
        "song", "songs" -> R.string.gov_log_target_song
        "album", "albums" -> R.string.gov_log_target_album
        "artist", "artists" -> R.string.gov_log_target_artist
        "publisher", "publishers" -> R.string.gov_log_target_publisher
        "playlist", "playlists" -> R.string.gov_log_target_playlist
        "home_banner", "home_banners", "banner" -> R.string.gov_log_target_banner
        "feedback_report", "feedback_reports", "report" -> R.string.gov_log_target_report
        "tier_policy", "tier_policies" -> R.string.gov_log_target_tier
        "app" -> R.string.gov_log_target_app
        else -> R.string.gov_log_target_system
    }
    return stringResource(resId)
}

private fun sanitizeAuditSummary(
    rawSummary: String,
    actionLabel: String,
    targetLabel: String
): String {
    val cleaned = rawSummary.trim()
        .replace(Regex("""\s*\([a-z_]+:[A-Za-z0-9_-]+\)"""), "")
        .replace(Regex("""\s*\([A-Za-z0-9_-]{12,}\)"""), "")
        .replace(Regex("""\b[a-z]+_[a-z0-9_]+\b"""), targetLabel)
        .replace(Regex("""->\s*approved\b""", RegexOption.IGNORE_CASE), "· Đã duyệt")
        .replace(Regex("""->\s*rejected\b""", RegexOption.IGNORE_CASE), "· Từ chối")
        .replace(Regex("""->\s*removed\b""", RegexOption.IGNORE_CASE), "· Đã gỡ")
        .replace(Regex("""->\s*resolved\b""", RegexOption.IGNORE_CASE), "· Đã xử lý")
        .replace(Regex("""->\s*dismissed\b""", RegexOption.IGNORE_CASE), "· Bỏ qua")
        .replace(Regex("""->\s*pending\b""", RegexOption.IGNORE_CASE), "· Chờ duyệt")
        .replace(Regex("""->\s*suspended\b""", RegexOption.IGNORE_CASE), "· Tạm đình chỉ")
        .replace(Regex("""->\s*active\b""", RegexOption.IGNORE_CASE), "· Đang hoạt động")
        .replace(Regex("""\s+[A-Za-z0-9_-]{18,}$"""), "")
        .trim()
    return cleaned.ifBlank { "$actionLabel · $targetLabel" }
}

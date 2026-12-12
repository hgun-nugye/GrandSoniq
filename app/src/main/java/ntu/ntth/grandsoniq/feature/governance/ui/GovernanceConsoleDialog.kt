package ntu.ntth.grandsoniq.feature.governance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.annotation.StringRes
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.PaymentOrderRecord
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.feature.auth.ui.resolvePermissionDeniedMessage
import ntu.ntth.grandsoniq.feature.governance.data.AdminGovernanceService
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

private enum class GovernanceTab(@param:StringRes val labelRes: Int) {
    PUBLISHER(R.string.gov_tab_publisher),
    EDITOR(R.string.gov_tab_editor),
    ADMIN(R.string.gov_tab_admin)
}

private enum class AdminSubSection(@param:StringRes val labelRes: Int) {
    USERS(R.string.gov_sub_users),
    PUBLISHERS(R.string.gov_sub_publishers),
    ARTISTS(R.string.gov_sub_artists),
    TIER_POLICIES(R.string.gov_sub_tiers),
    ORDERS_FEEDBACK(R.string.gov_sub_orders)
}

/**
 * Bảng điều khiển quản trị thống nhất theo chuẩn 31 bảng & ma trận phân quyền:
 * - Publisher: thông tin đơn vị phát hành đại diện, gửi bài hát/album chờ duyệt (`pending`), theo dõi review_note.
 * - Editor: kiểm duyệt hàng đợi pending/rejected, cập nhật hồ sơ Artist (không phải Role đăng nhập), xử lý `feedback_reports`.
 * - Admin: 5 phân hệ quản trị dựa trên Permission thực tế (`Users & Role`, `Publishers`, `Artists`, `Tier Policies`, `Thuê bao & Phản hồi`).
 */
@Composable
fun GovernanceConsoleDialog(
    user: User?,
    tierConfig: TierQuotaConfig,
    governanceService: AdminGovernanceService,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val summary = remember(user) { PermissionChecker.summarize(user) }
    val availableTabs = remember(summary) {
        buildList {
            if (PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS).isAllowed) {
                add(GovernanceTab.PUBLISHER)
            }
            if (PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS).isAllowed) {
                add(GovernanceTab.EDITOR)
            }
            if (PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES).isAllowed) {
                add(GovernanceTab.ADMIN)
            }
        }.ifEmpty { listOf(GovernanceTab.PUBLISHER) }
    }

    val initialTab = remember(summary, availableTabs) {
        when {
            GovernanceTab.ADMIN in availableTabs && AdminRole.ADMIN in summary.adminRoles -> GovernanceTab.ADMIN
            GovernanceTab.EDITOR in availableTabs && AdminRole.EDITOR in summary.adminRoles -> GovernanceTab.EDITOR
            else -> availableTabs.first()
        }
    }
    var selectedTab by remember(user?.uid, initialTab) { mutableStateOf(initialTab) }
    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()

    var publisherSummaries by remember { mutableStateOf<List<PublisherAnalyticsSummary>>(emptyList()) }
    var publisherSubmissions by remember { mutableStateOf<List<CatalogSubmission>>(emptyList()) }
    var moderationQueue by remember { mutableStateOf<List<CatalogSubmission>>(emptyList()) }
    var managedArtists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var feedbackReports by remember { mutableStateOf<List<FeedbackReport>>(emptyList()) }
    var managedUsers by remember { mutableStateOf<List<User>>(emptyList()) }
    var allPublishers by remember { mutableStateOf<List<Publisher>>(emptyList()) }
    var subscriptions by remember { mutableStateOf<List<Subscription>>(emptyList()) }
    var paymentOrders by remember { mutableStateOf<List<PaymentOrderRecord>>(emptyList()) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab, user?.uid, refreshNonce) {
        isBusy = true
        when (selectedTab) {
            GovernanceTab.PUBLISHER -> {
                if (PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS).isAllowed) {
                    governanceService.loadMyPublisherOverview()
                        .onSuccess { (sums, subs) ->
                            publisherSummaries = sums
                            publisherSubmissions = subs
                        }
                        .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_load_publisher_failed)) }
                } else {
                    publisherSummaries = emptyList()
                    publisherSubmissions = emptyList()
                }
            }
            GovernanceTab.EDITOR -> {
                if (PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS).isAllowed) {
                    governanceService.loadModerationQueue().onSuccess { moderationQueue = it }
                    governanceService.loadArtists().onSuccess { managedArtists = it }
                    governanceService.loadFeedbackReports().onSuccess { feedbackReports = it }
                } else {
                    moderationQueue = emptyList()
                    managedArtists = emptyList()
                    feedbackReports = emptyList()
                }
            }
            GovernanceTab.ADMIN -> {
                if (PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES).isAllowed) {
                    governanceService.loadManagedUsers().onSuccess { managedUsers = it }
                    governanceService.loadAllPublishers().onSuccess { allPublishers = it }
                    governanceService.loadArtists().onSuccess { managedArtists = it }
                    governanceService.loadFeedbackReports().onSuccess { feedbackReports = it }
                    governanceService.loadSubscriptionsAndOrders().onSuccess { (subs, orders) ->
                        subscriptions = subs
                        paymentOrders = orders
                    }
                } else {
                    managedUsers = emptyList()
                    allPublishers = emptyList()
                    subscriptions = emptyList()
                    paymentOrders = emptyList()
                }
            }
        }
        isBusy = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        textContentColor = GrandSoniqTextPrimary,
        title = {
            Text(
                text = stringResource(R.string.gov_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GovernanceTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        val allowedForTab = when (tab) {
                            GovernanceTab.PUBLISHER -> PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS).isAllowed
                            GovernanceTab.EDITOR -> PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS).isAllowed
                            GovernanceTab.ADMIN -> PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES).isAllowed
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        active -> GrandSoniqAccent
                                        allowedForTab -> GrandSoniqElevated
                                        else -> GrandSoniqElevated.copy(alpha = 0.45f)
                                    }
                                )
                                .clickable {
                                    statusMessage = null
                                    selectedTab = tab
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(tab.labelRes),
                                color = if (active) GrandSoniqOnAccent else GrandSoniqTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                statusMessage?.let { (ok, msg) ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (ok) GrandSoniqAccent.copy(alpha = 0.14f) else GrandSoniqError.copy(alpha = 0.14f))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = msg,
                            color = if (ok) GrandSoniqAccent else GrandSoniqError,
                            fontSize = 11.sp
                        )
                    }
                }

                if (isBusy) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = GrandSoniqAccent)
                    }
                }

                when (selectedTab) {
                    GovernanceTab.PUBLISHER -> PublisherGovernanceSection(
                        user = user,
                        summaries = publisherSummaries,
                        submissions = publisherSubmissions,
                        onSubmitSong = { pubId, artistId, title, genreId, audioUrl, coverUrl ->
                            scope.launch {
                                isBusy = true
                                governanceService.submitSongForReview(pubId, artistId, title, genreId, audioUrl, coverUrl)
                                    .onSuccess { songId ->
                                        statusMessage = true to context.getString(R.string.gov_song_submitted, songId)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_submit_song_failed)) }
                                isBusy = false
                            }
                        },
                        onSubmitAlbum = { pubId, artistId, title, coverUrl ->
                            scope.launch {
                                isBusy = true
                                governanceService.submitAlbumForReview(pubId, artistId, title, coverUrl)
                                    .onSuccess { albumId ->
                                        statusMessage = true to context.getString(R.string.gov_album_submitted, albumId)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_submit_album_failed)) }
                                isBusy = false
                            }
                        },
                        onUpdatePublisherName = { pubId, newName ->
                            scope.launch {
                                isBusy = true
                                governanceService.updatePublisherProfile(pubId, newName)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_pub_updated)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_update_failed)) }
                                isBusy = false
                            }
                        }
                    )

                    GovernanceTab.EDITOR -> EditorGovernanceSection(
                        user = user,
                        queue = moderationQueue,
                        artists = managedArtists,
                        reports = feedbackReports,
                        onReview = { sub, status, note ->
                            scope.launch {
                                isBusy = true
                                governanceService.reviewSubmission(sub.type, sub.id, status, note)
                                    .onSuccess {
                                        statusMessage = true to context.getString(
                                            R.string.gov_review_updated,
                                            sub.title,
                                            context.getString(status.displayNameRes)
                                        )
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_review_failed)) }
                                isBusy = false
                            }
                        },
                        onSaveArtist = { id, name, bio, verified ->
                            scope.launch {
                                isBusy = true
                                governanceService.upsertArtist(id, name, bio, "", "", verified)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_artist_saved, name)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_save_failed)) }
                                isBusy = false
                            }
                        },
                        onResolveReport = { rep, note ->
                            scope.launch {
                                isBusy = true
                                governanceService.handleFeedbackReport(rep.id, ReportStatus.RESOLVED, note)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_report_resolved, rep.id)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_report_failed)) }
                                isBusy = false
                            }
                        }
                    )

                    GovernanceTab.ADMIN -> AdminGovernanceSection(
                        user = user,
                        tierConfig = tierConfig,
                        managedUsers = managedUsers,
                        publishers = allPublishers,
                        artists = managedArtists,
                        reports = feedbackReports,
                        subscriptions = subscriptions,
                        paymentOrders = paymentOrders,
                        onToggleLock = { target ->
                            scope.launch {
                                isBusy = true
                                val lockNext = target.accountStatus != "locked"
                                governanceService.setAccountLocked(
                                    target.uid,
                                    locked = lockNext,
                                    reason = if (lockNext) context.getString(R.string.gov_lock_reason_default) else ""
                                ).onSuccess {
                                    val accountLabel = target.email.ifBlank { target.uid }
                                    statusMessage = true to if (lockNext) {
                                        context.getString(R.string.gov_account_locked_msg, accountLabel)
                                    } else {
                                        context.getString(R.string.gov_account_unlocked_msg, accountLabel)
                                    }
                                    refreshNonce++
                                }.onFailure {
                                    statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_status_update_failed))
                                }
                                isBusy = false
                            }
                        },
                        onToggleRole = { target, role ->
                            scope.launch {
                                isBusy = true
                                val currentRoles = target.adminRoles.toMutableSet()
                                if (role in currentRoles) currentRoles.remove(role) else currentRoles.add(role)
                                governanceService.updateUserRoles(target.uid, currentRoles)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_roles_updated, target.email.ifBlank { target.uid })
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_roles_failed)) }
                                isBusy = false
                            }
                        },
                        onTogglePublisherStatus = { pub ->
                            scope.launch {
                                isBusy = true
                                val nextStatus = if (pub.isActive) PublisherStatus.SUSPENDED else PublisherStatus.ACTIVE
                                governanceService.setPublisherStatus(pub.id, nextStatus, pub.isVerified)
                                    .onSuccess {
                                        statusMessage = true to context.getString(
                                            R.string.gov_pub_status_updated,
                                            pub.name,
                                            context.getString(nextStatus.displayNameRes)
                                        )
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_pub_status_failed)) }
                                isBusy = false
                            }
                        },
                        onCreatePublisher = { name, repUid ->
                            scope.launch {
                                isBusy = true
                                governanceService.upsertPublisher(null, name, repUid, "", isVerified = false, status = PublisherStatus.ACTIVE)
                                    .onSuccess { id ->
                                        statusMessage = true to context.getString(R.string.gov_pub_created, name, id)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_pub_create_failed)) }
                                isBusy = false
                            }
                        },
                        onUpdateTierPolicies = { updated ->
                            scope.launch {
                                isBusy = true
                                governanceService.updateTierPolicies(updated)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_tiers_updated)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_tiers_failed)) }
                                isBusy = false
                            }
                        },
                        onSaveArtist = { id, name, bio, verified ->
                            scope.launch {
                                isBusy = true
                                governanceService.upsertArtist(id, name, bio, "", "", verified)
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_artist_saved, name)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_save_failed)) }
                                isBusy = false
                            }
                        },
                        onResolveReport = { rep ->
                            scope.launch {
                                isBusy = true
                                governanceService.handleFeedbackReport(
                                    rep.id,
                                    ReportStatus.RESOLVED,
                                    context.getString(R.string.gov_resolve_default_note)
                                )
                                    .onSuccess {
                                        statusMessage = true to context.getString(R.string.gov_report_resolved, rep.id)
                                        refreshNonce++
                                    }
                                    .onFailure { statusMessage = false to (it.localizedMessage ?: context.getString(R.string.gov_report_failed)) }
                                isBusy = false
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = GrandSoniqAccent, contentColor = GrandSoniqOnAccent)
            ) {
                Text(stringResource(R.string.common_close), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun PublisherGovernanceSection(
    user: User?,
    summaries: List<PublisherAnalyticsSummary>,
    submissions: List<CatalogSubmission>,
    onSubmitSong: (publisherId: String, artistId: String, title: String, genreId: String, audioUrl: String, coverUrl: String) -> Unit,
    onSubmitAlbum: (publisherId: String, artistId: String, title: String, coverUrl: String) -> Unit,
    onUpdatePublisherName: (publisherId: String, newName: String) -> Unit
) {
    val context = LocalContext.current
    val baseCheck = PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS)
    if (baseCheck is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, baseCheck))
        return
    }
    if (summaries.isEmpty()) {
        RoleGateNotice(stringResource(R.string.gov_no_linked_pub))
        return
    }

    val selectedPub = summaries.first()
    var pubNameInput by remember(selectedPub.publisherId) { mutableStateOf(selectedPub.publisherName) }
    var songTitle by remember { mutableStateOf("") }
    var albumTitle by remember { mutableStateOf("") }
    var artistId by remember { mutableStateOf("art_son_tung_m_tp") }
    var genreId by remember { mutableStateOf("vpop") }
    var audioUrl by remember { mutableStateOf("https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3") }
    var coverUrl by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GrandSoniqElevated)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "${selectedPub.publisherName} · ${stringResource(selectedPub.status.displayNameRes)}",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = if (selectedPub.status == PublisherStatus.ACTIVE) GrandSoniqAccent else GrandSoniqError
        )
        Text(
            text = stringResource(
                R.string.gov_pub_stats_format,
                selectedPub.totalSongs,
                selectedPub.approvedSongs,
                selectedPub.pendingSongs,
                selectedPub.rejectedSongs,
                selectedPub.totalAlbums,
                selectedPub.totalSongPlays
            ),
            fontSize = 11.sp,
            color = GrandSoniqTextMuted
        )
    }

    if (selectedPub.status != PublisherStatus.ACTIVE) {
        RoleGateNotice(stringResource(R.string.gov_pub_suspended_notice))
    }

    OutlinedTextField(
        value = pubNameInput,
        onValueChange = { pubNameInput = it },
        label = { Text(stringResource(R.string.gov_pub_name_label), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = { onUpdatePublisherName(selectedPub.publisherId, pubNameInput) },
        enabled = selectedPub.status == PublisherStatus.ACTIVE,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_pub_update_btn), fontSize = 12.sp)
    }

    HorizontalDivider(color = GrandSoniqDivider)
    Text(stringResource(R.string.gov_pub_submit_header), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(
        value = songTitle,
        onValueChange = { songTitle = it },
        label = { Text(stringResource(R.string.gov_song_title_label), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = artistId,
            onValueChange = { artistId = it },
            label = { Text(stringResource(R.string.gov_artist_id_label), fontSize = 11.sp) },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = genreId,
            onValueChange = { genreId = it },
            label = { Text(stringResource(R.string.gov_genre_id_label), fontSize = 11.sp) },
            modifier = Modifier.weight(1f)
        )
    }
    OutlinedButton(
        onClick = {
            if (songTitle.isNotBlank()) {
                onSubmitSong(selectedPub.publisherId, artistId, songTitle, genreId, audioUrl, coverUrl)
                songTitle = ""
            }
        },
        enabled = selectedPub.status == PublisherStatus.ACTIVE,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_submit_song_btn), fontSize = 12.sp)
    }

    OutlinedTextField(
        value = albumTitle,
        onValueChange = { albumTitle = it },
        label = { Text(stringResource(R.string.gov_album_title_label), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = {
            if (albumTitle.isNotBlank()) {
                onSubmitAlbum(selectedPub.publisherId, artistId, albumTitle, coverUrl)
                albumTitle = ""
            }
        },
        enabled = selectedPub.status == PublisherStatus.ACTIVE,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_submit_album_btn), fontSize = 12.sp)
    }

    HorizontalDivider(color = GrandSoniqDivider)
    Text(stringResource(R.string.gov_submissions_header, submissions.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    submissions.take(8).forEach { sub ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(GrandSoniqElevated)
                .padding(8.dp)
        ) {
            Text(
                "[${sub.type.uppercase()}] ${sub.title} · ${stringResource(sub.moderationStatus.displayNameRes)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (sub.moderationStatus == ModerationStatus.REJECTED) GrandSoniqError else GrandSoniqTextPrimary
            )
            if (sub.reviewNote.isNotBlank()) {
                Text(stringResource(R.string.gov_review_note_format, sub.reviewNote), fontSize = 10.sp, color = GrandSoniqError)
            }
        }
    }
}

@Composable
private fun EditorGovernanceSection(
    user: User?,
    queue: List<CatalogSubmission>,
    artists: List<Artist>,
    reports: List<FeedbackReport>,
    onReview: (CatalogSubmission, ModerationStatus, String) -> Unit,
    onSaveArtist: (id: String?, name: String, bio: String, verified: Boolean) -> Unit,
    onResolveReport: (FeedbackReport, String) -> Unit
) {
    val context = LocalContext.current
    val canReview = PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS)
    if (canReview is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, canReview))
        return
    }

    var rejectNoteInput by remember { mutableStateOf("") }
    var artistName by remember { mutableStateOf("") }
    var artistBio by remember { mutableStateOf("") }

    Text(stringResource(R.string.gov_queue_header, queue.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(
        value = rejectNoteInput,
        onValueChange = { rejectNoteInput = it },
        label = { Text(stringResource(R.string.gov_reject_note_label), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )

    if (queue.isEmpty()) {
        Text(stringResource(R.string.gov_queue_empty), fontSize = 11.sp, color = GrandSoniqTextMuted)
    }
    val approveDefaultNote = stringResource(R.string.gov_approve_default_note)
    val resolveDefaultNote = stringResource(R.string.gov_resolve_default_note)
    queue.take(6).forEach { item ->
        val isOwnSubmission = !user?.uid.isNullOrBlank() && item.submittedByUid == user?.uid
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(GrandSoniqElevated)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("[${item.type}] ${item.title}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${item.publisherName.ifBlank { item.publisherId }} · ${stringResource(item.moderationStatus.displayNameRes)}",
                    fontSize = 10.sp,
                    color = GrandSoniqTextMuted
                )
                if (item.submittedByUid.isNotBlank()) {
                    Text(stringResource(R.string.gov_submitter_format, item.submittedByUid), fontSize = 10.sp, color = GrandSoniqTextMuted)
                }
            }
            if (!isOwnSubmission) {
                TextButton(
                    onClick = { onReview(item, ModerationStatus.APPROVED, approveDefaultNote) },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text(stringResource(R.string.gov_approve_btn), color = GrandSoniqAccent, fontSize = 11.sp)
                }
                TextButton(
                    onClick = { onReview(item, ModerationStatus.REJECTED, rejectNoteInput) },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text(stringResource(R.string.gov_reject_btn), color = GrandSoniqError, fontSize = 11.sp)
                }
            } else {
                Text(stringResource(R.string.gov_self_submitted), fontSize = 10.sp, color = GrandSoniqError)
            }
        }
    }

    HorizontalDivider(color = GrandSoniqDivider)
    Text(stringResource(R.string.gov_artists_editor_header, artists.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    OutlinedTextField(
        value = artistName,
        onValueChange = { artistName = it },
        label = { Text(stringResource(R.string.gov_artist_new_name), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = artistBio,
        onValueChange = { artistBio = it },
        label = { Text(stringResource(R.string.gov_artist_bio), fontSize = 11.sp) },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = {
            if (artistName.isNotBlank()) {
                onSaveArtist(null, artistName, artistBio, false)
                artistName = ""
                artistBio = ""
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(stringResource(R.string.gov_artist_add_btn), fontSize = 12.sp)
    }

    HorizontalDivider(color = GrandSoniqDivider)
    Text(stringResource(R.string.gov_reports_header, reports.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    reports.take(4).forEach { rep ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(GrandSoniqElevated)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${rep.category}: ${rep.title.ifBlank { rep.targetType }}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("${rep.content} · ${stringResource(rep.status.displayNameRes)}", fontSize = 10.sp, color = GrandSoniqTextMuted)
            }
            TextButton(onClick = { onResolveReport(rep, resolveDefaultNote) }) {
                Text(stringResource(R.string.gov_resolve_btn), color = GrandSoniqAccent, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminGovernanceSection(
    user: User?,
    tierConfig: TierQuotaConfig,
    managedUsers: List<User>,
    publishers: List<Publisher>,
    artists: List<Artist>,
    reports: List<FeedbackReport>,
    subscriptions: List<Subscription>,
    paymentOrders: List<PaymentOrderRecord>,
    onToggleLock: (User) -> Unit,
    onToggleRole: (User, AdminRole) -> Unit,
    onTogglePublisherStatus: (Publisher) -> Unit,
    onCreatePublisher: (name: String, representativeUid: String) -> Unit,
    onUpdateTierPolicies: (TierQuotaConfig) -> Unit,
    onSaveArtist: (id: String?, name: String, bio: String, verified: Boolean) -> Unit,
    onResolveReport: (FeedbackReport) -> Unit
) {
    val context = LocalContext.current
    val canAdmin = PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES)
    if (canAdmin is PermissionCheckResult.Denied) {
        RoleGateNotice(resolvePermissionDeniedMessage(context, canAdmin))
        return
    }

    var section by remember { mutableStateOf(AdminSubSection.USERS) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AdminSubSection.entries.forEach { item ->
            val selected = section == item
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) GrandSoniqAccent else GrandSoniqElevated)
                    .clickable { section = item }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(
                    text = stringResource(item.labelRes),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) GrandSoniqOnAccent else GrandSoniqTextPrimary
                )
            }
        }
    }

    HorizontalDivider(color = GrandSoniqDivider)

    when (section) {
        AdminSubSection.USERS -> {
            Text(stringResource(R.string.gov_users_header, managedUsers.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            managedUsers.take(8).forEach { target ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(target.email.ifBlank { target.uid }, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "tier=${target.listeningTier} · status=${target.accountStatus} · roles=${target.adminRoles.joinToString { it.key }.ifBlank { "user (default)" }}",
                                fontSize = 10.sp,
                                color = GrandSoniqTextMuted
                            )
                        }
                        if (target.uid != user?.uid) {
                            TextButton(onClick = { onToggleLock(target) }) {
                                Text(
                                    text = stringResource(if (target.accountStatus == "locked") R.string.gov_unlock_btn else R.string.gov_lock_btn),
                                    color = if (target.accountStatus == "locked") GrandSoniqAccent else GrandSoniqError,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdminRole.entries.forEach { role ->
                            val held = role in target.adminRoles
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (held) GrandSoniqAccent.copy(alpha = 0.22f) else GrandSoniqPanel)
                                    .clickable { onToggleRole(target, role) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${if (held) "✓ " else "+ "}${stringResource(role.displayNameRes)}",
                                    fontSize = 10.sp,
                                    color = if (held) GrandSoniqAccent else GrandSoniqTextMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        AdminSubSection.PUBLISHERS -> {
            var newPubName by remember { mutableStateOf("") }
            var newRepUid by remember { mutableStateOf("") }
            Text(stringResource(R.string.gov_pubs_header, publishers.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = newPubName,
                onValueChange = { newPubName = it },
                label = { Text(stringResource(R.string.gov_pub_name_label), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newRepUid,
                onValueChange = { newRepUid = it },
                label = { Text(stringResource(R.string.gov_pub_rep_uid_label), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    if (newPubName.isNotBlank() && newRepUid.isNotBlank()) {
                        onCreatePublisher(newPubName, newRepUid)
                        newPubName = ""
                        newRepUid = ""
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.gov_pub_create_btn), fontSize = 12.sp)
            }
            publishers.take(8).forEach { pub ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${pub.name} ${if (pub.isVerified) "✓" else ""}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("rep_uid=${pub.representativeUid} · ${stringResource(pub.status.displayNameRes)}", fontSize = 10.sp, color = GrandSoniqTextMuted)
                    }
                    TextButton(onClick = { onTogglePublisherStatus(pub) }) {
                        Text(
                            text = stringResource(if (pub.isActive) R.string.gov_pub_suspend_btn else R.string.gov_pub_activate_btn),
                            color = if (pub.isActive) GrandSoniqError else GrandSoniqAccent,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        AdminSubSection.ARTISTS -> {
            var newArtistName by remember { mutableStateOf("") }
            var newArtistBio by remember { mutableStateOf("") }
            Text(stringResource(R.string.gov_artists_admin_header, artists.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = newArtistName,
                onValueChange = { newArtistName = it },
                label = { Text(stringResource(R.string.gov_artist_new_name), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newArtistBio,
                onValueChange = { newArtistBio = it },
                label = { Text(stringResource(R.string.gov_artist_bio_short), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    if (newArtistName.isNotBlank()) {
                        onSaveArtist(null, newArtistName, newArtistBio, true)
                        newArtistName = ""
                        newArtistBio = ""
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.gov_artist_add_admin_btn), fontSize = 12.sp)
            }
            artists.take(8).forEach { art ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${art.name} ${if (art.isVerified) "✓" else ""}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("id=${art.id}", fontSize = 10.sp, color = GrandSoniqTextMuted)
                    }
                }
            }
        }

        AdminSubSection.TIER_POLICIES -> {
            var previewSecInput by remember(tierConfig.freePreviewSeconds) {
                mutableStateOf(tierConfig.freePreviewSeconds.toString())
            }
            var freeAiInput by remember(tierConfig.freeDailyAiPlaylistLimit) {
                mutableStateOf(tierConfig.freeDailyAiPlaylistLimit.toString())
            }
            var premAiInput by remember(tierConfig.premiumDailyAiPlaylistLimit) {
                mutableStateOf(tierConfig.premiumDailyAiPlaylistLimit.toString())
            }
            var skipLimitInput by remember(tierConfig.freeDailySkipLimit) {
                mutableStateOf(tierConfig.freeDailySkipLimit.toString())
            }
            var freeMusicDna by remember(tierConfig.freeCanUseMusicDna) {
                mutableStateOf(tierConfig.freeCanUseMusicDna)
            }

            Text(stringResource(R.string.gov_tiers_header), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = previewSecInput,
                onValueChange = { previewSecInput = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.gov_tiers_preview_sec), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = skipLimitInput,
                onValueChange = { skipLimitInput = it.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.gov_tiers_skip_limit), fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = freeAiInput,
                    onValueChange = { freeAiInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.gov_tiers_free_ai), fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = premAiInput,
                    onValueChange = { premAiInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.gov_tiers_prem_ai), fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(
                onClick = { freeMusicDna = !freeMusicDna },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(
                        R.string.gov_tiers_free_dna_toggle,
                        stringResource(if (freeMusicDna) R.string.common_on else R.string.common_off)
                    ),
                    fontSize = 11.sp
                )
            }
            Button(
                onClick = {
                    onUpdateTierPolicies(
                        tierConfig.copy(
                            freePreviewSeconds = previewSecInput.toIntOrNull() ?: tierConfig.freePreviewSeconds,
                            guestPreviewSeconds = previewSecInput.toIntOrNull() ?: tierConfig.guestPreviewSeconds,
                            freeDailySkipLimit = skipLimitInput.toIntOrNull() ?: tierConfig.freeDailySkipLimit,
                            freeDailyAiPlaylistLimit = freeAiInput.toIntOrNull() ?: tierConfig.freeDailyAiPlaylistLimit,
                            premiumDailyAiPlaylistLimit = premAiInput.toIntOrNull() ?: tierConfig.premiumDailyAiPlaylistLimit,
                            freeCanUseMusicDna = freeMusicDna
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = GrandSoniqAccent, contentColor = GrandSoniqOnAccent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.gov_tiers_save_btn), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        AdminSubSection.ORDERS_FEEDBACK -> {
            Text(stringResource(R.string.gov_orders_header, subscriptions.size, paymentOrders.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            subscriptions.take(4).forEach { sub ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp)
                ) {
                    Text("${sub.planType} · ${sub.amount} ${sub.currency} · ${sub.status}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("uid=${sub.userId} · order=${sub.orderId}", fontSize = 10.sp, color = GrandSoniqTextMuted)
                }
            }
            paymentOrders.take(4).forEach { ord ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp)
                ) {
                    Text("Order #${ord.id}: ${ord.amount} VND · ${ord.status}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("uid=${ord.userId} · ${ord.provider}", fontSize = 10.sp, color = GrandSoniqTextMuted)
                }
            }
            HorizontalDivider(color = GrandSoniqDivider)
            Text(stringResource(R.string.gov_reports_admin_header, reports.size), color = GrandSoniqAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            reports.take(4).forEach { rep ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GrandSoniqElevated)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${rep.category}: ${rep.title.ifBlank { rep.targetType }}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("${rep.content} · ${stringResource(rep.status.displayNameRes)}", fontSize = 10.sp, color = GrandSoniqTextMuted)
                    }
                    TextButton(onClick = { onResolveReport(rep) }) {
                        Text(stringResource(R.string.gov_resolve_btn), color = GrandSoniqAccent, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleGateNotice(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GrandSoniqError.copy(alpha = 0.14f))
            .padding(10.dp)
    ) {
        Text(text = message, color = GrandSoniqError, fontSize = 12.sp)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun GovernanceConsoleDialogPreview() {
    val previewUser = User(
        uid = "admin_001",
        email = "admin@grandsoniq.com",
        listeningTier = "premium",
        adminRoles = listOf(AdminRole.ADMIN),
        accountStatus = "active"
    )
    AdminGovernanceSection(
        user = previewUser,
        tierConfig = TierQuotaConfig(freeDailySkipLimit = 6),
        managedUsers = emptyList(),
        publishers = emptyList(),
        artists = emptyList(),
        reports = emptyList(),
        subscriptions = emptyList(),
        paymentOrders = emptyList(),
        onToggleLock = {},
        onToggleRole = { _, _ -> },
        onTogglePublisherStatus = {},
        onCreatePublisher = { _, _ -> },
        onUpdateTierPolicies = {},
        onSaveArtist = { _, _, _, _ -> },
        onResolveReport = {}
    )
}

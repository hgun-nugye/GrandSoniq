package ntu.ntth.grandsoniq.feature.privacy.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.ListeningTier
import ntu.ntth.grandsoniq.core.model.AccountDeletionResult
import ntu.ntth.grandsoniq.core.model.PersonalDataExportResult
import ntu.ntth.grandsoniq.core.model.PersonalDataExportSummary
import ntu.ntth.grandsoniq.core.model.PersonalDataSecurityGuard
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.feature.offline.data.StorageManager
import ntu.ntth.grandsoniq.feature.privacy.viewmodel.PersonalDataUiState
import ntu.ntth.grandsoniq.feature.privacy.viewmodel.PersonalDataViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DangerRed = Color(0xFFFF6B6B)

@Composable
fun PersonalDataRoute(
    onBack: () -> Unit,
    onOpenAuth: () -> Unit,
    onAccountDeletedDone: () -> Unit,
    viewModel: PersonalDataViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showFeedback(msg)
        viewModel.clearFeedback()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        PersonalDataScreen(
            state = state,
            onBack = onBack,
            onOpenAuth = onOpenAuth,
            onRequestExport = viewModel::requestPersonalDataExport,
            onOpenExportedFile = { result ->
                val uri = result.shareUriString.toUri()
                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/json")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val shareFallback = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(viewIntent, context.getString(R.string.privacy_chooser_open_json)))
                }.onFailure {
                    runCatching {
                        context.startActivity(Intent.createChooser(shareFallback, context.getString(R.string.privacy_chooser_save_json)))
                    }
                }
            },
            onShareExportedFile = { result ->
                val uri = result.shareUriString.toUri()
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.privacy_chooser_share_subject, result.fileName))
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.privacy_chooser_share_title)))
                }
            },
            onOpenDeleteDialog = viewModel::openDeleteIdentityDialog,
            onDismissDeleteDialog = viewModel::dismissDeleteIdentityDialog,
            onConfirmDeleteAccount = viewModel::confirmIdentityAndDeleteAccount,
            onFinishAfterDeletion = {
                viewModel.dismissDeletionResult()
                onAccountDeletedDone()
            }
        )

        GrandSoniqSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }
}

@Composable
fun PersonalDataScreen(
    state: PersonalDataUiState,
    onBack: () -> Unit,
    onOpenAuth: () -> Unit,
    onRequestExport: () -> Unit,
    onOpenExportedFile: (PersonalDataExportResult) -> Unit,
    onShareExportedFile: (PersonalDataExportResult) -> Unit,
    onOpenDeleteDialog: () -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteAccount: (password: String, confirmationPhrase: String) -> Unit,
    onFinishAfterDeletion: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = GrandSoniqTextPrimary
                )
            }
            Text(
                text = stringResource(R.string.privacy_title),
                color = GrandSoniqTextPrimary,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Tài khoản sở hữu
            item {
                PrivacySection(title = stringResource(R.string.privacy_owner_section)) {
                    if (state.isSignedIn) {
                        val tierName = stringResource(state.listeningTier.displayNameRes)
                        PrivacyInfoRow(
                            title = state.ownerName.ifBlank { stringResource(R.string.settings_account_fallback) },
                            subtitle = buildString {
                                if (state.ownerEmail.isNotBlank()) append("${state.ownerEmail}\n")
                                append(stringResource(R.string.privacy_uid_tier_format, state.ownerUid, tierName))
                            }
                        )
                        PrivacyDivider()
                        PrivacyInfoRow(
                            title = stringResource(R.string.privacy_owner_policy_title),
                            subtitle = stringResource(R.string.privacy_owner_policy_desc)
                        )
                    } else {
                        PrivacyActionRow(
                            title = stringResource(R.string.privacy_signed_out_title),
                            subtitle = stringResource(R.string.privacy_signed_out_desc),
                            onClick = onOpenAuth
                        )
                    }
                }
            }

            // 2. Xuất dữ liệu cá nhân
            item {
                PrivacySection(title = stringResource(R.string.privacy_export_section)) {
                    PrivacyInfoRow(
                        title = stringResource(R.string.privacy_export_content_title),
                        subtitle = stringResource(R.string.privacy_export_content_desc)
                    )
                    PrivacyDivider()
                    PrivacyActionRow(
                        title = stringResource(R.string.privacy_export_action_title),
                        subtitle = stringResource(
                            if (state.isExporting) R.string.privacy_export_progress else R.string.privacy_export_hint
                        ),
                        enabled = state.isSignedIn && !state.isExporting && !state.isDeletingAccount,
                        isLoading = state.isExporting,
                        trailingLabel = if (state.isSignedIn) stringResource(R.string.privacy_export_btn) else null,
                        onClick = onRequestExport
                    )

                    state.exportResult?.let { result ->
                        val exportedTimeText = remember(result.exportedAtMillis) {
                            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                                .format(Date(result.exportedAtMillis))
                        }
                        PrivacyDivider()
                        PrivacyInfoRow(
                            title = stringResource(R.string.privacy_export_file_title, result.fileName),
                            subtitle = stringResource(
                                R.string.privacy_export_file_meta,
                                StorageManager.formatSize(result.fileSizeBytes),
                                result.displayLocation,
                                exportedTimeText,
                                result.summary.playlistCount,
                                result.summary.favoriteSongCount,
                                result.summary.followingArtistCount + result.summary.followingUserCount
                            ),
                            titleColor = GrandSoniqAccent
                        )
                        PrivacyDivider()
                        PrivacyActionRow(
                            title = stringResource(R.string.privacy_open_export_title),
                            subtitle = stringResource(R.string.privacy_open_export_desc),
                            onClick = { onOpenExportedFile(result) }
                        )
                        PrivacyDivider()
                        PrivacyActionRow(
                            title = stringResource(R.string.privacy_share_export_title),
                            subtitle = stringResource(R.string.privacy_share_export_desc),
                            onClick = { onShareExportedFile(result) }
                        )
                    }
                }
            }

            // 3. Xóa tài khoản & Chính sách xử lý
            item {
                PrivacySection(title = stringResource(R.string.privacy_delete_section)) {
                    PrivacyInfoRow(
                        title = stringResource(R.string.privacy_delete_server_title),
                        subtitle = "${stringResource(R.string.privacy_policy_firestore)}\n" +
                            "${stringResource(R.string.privacy_policy_storage)}\n" +
                            stringResource(R.string.privacy_policy_auth)
                    )
                    PrivacyDivider()
                    PrivacyInfoRow(
                        title = stringResource(R.string.privacy_delete_sub_title),
                        subtitle = stringResource(R.string.privacy_policy_subscription)
                    )
                    PrivacyDivider()
                    PrivacyInfoRow(
                        title = stringResource(R.string.privacy_delete_retention_title),
                        subtitle = stringResource(R.string.privacy_policy_retention)
                    )
                    PrivacyDivider()
                    PrivacyActionRow(
                        title = stringResource(R.string.privacy_delete_action_title),
                        subtitle = stringResource(R.string.privacy_delete_action_desc),
                        titleColor = if (state.isSignedIn) DangerRed else GrandSoniqTextMuted,
                        enabled = state.isSignedIn && !state.isDeletingAccount && !state.isExporting,
                        trailingLabel = if (state.isSignedIn) stringResource(R.string.common_delete) else null,
                        trailingColor = DangerRed,
                        onClick = onOpenDeleteDialog
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (state.showDeleteIdentityDialog) {
        IdentityVerificationDeleteDialog(
            state = state,
            onDismiss = onDismissDeleteDialog,
            onConfirm = onConfirmDeleteAccount
        )
    }

    state.deletionResult?.let { result ->
        AccountDeletionResultDialog(
            result = result,
            onConfirm = onFinishAfterDeletion
        )
    }
}

@Composable
private fun PrivacySection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = GrandSoniqAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GrandSoniqPanel)
                .border(1.dp, GrandSoniqDivider, RoundedCornerShape(16.dp))
        ) {
            content()
        }
    }
}

@Composable
private fun PrivacyDivider() {
    HorizontalDivider(
        color = GrandSoniqDivider,
        modifier = Modifier.padding(horizontal = 14.dp)
    )
}

@Composable
private fun PrivacyInfoRow(
    title: String,
    subtitle: String,
    titleColor: Color = GrandSoniqTextPrimary
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = title,
            color = titleColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = GrandSoniqTextMuted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun PrivacyActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    titleColor: Color = GrandSoniqTextPrimary,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    trailingLabel: String? = null,
    trailingColor: Color = GrandSoniqAccent
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                color = if (enabled) titleColor else GrandSoniqTextMuted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = GrandSoniqTextMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
        when {
            isLoading -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = GrandSoniqAccent,
                strokeWidth = 2.dp
            )
            trailingLabel != null -> Text(
                text = trailingLabel,
                color = if (enabled) trailingColor else GrandSoniqTextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            else -> Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = GrandSoniqTextMuted
            )
        }
    }
}

@Composable
private fun IdentityVerificationDeleteDialog(
    state: PersonalDataUiState,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmationPhrase by remember { mutableStateOf("") }
    var acceptedPolicy by remember { mutableStateOf(false) }

    val canSubmit = !state.isDeletingAccount &&
        acceptedPolicy &&
        PersonalDataSecurityGuard.isValidDeletionPhrase(confirmationPhrase) &&
        (!state.requiresPasswordReauth || password.isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = {
            Text(
                text = stringResource(R.string.privacy_delete_dialog_title),
                color = DangerRed,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = GrandSoniqElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, GrandSoniqDivider)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.privacy_account_label, state.ownerName.ifBlank { state.ownerEmail }),
                            color = GrandSoniqTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.privacy_auth_via_label, state.identityProviderDescription),
                            color = GrandSoniqTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }

                if (state.requiresPasswordReauth) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.privacy_current_password)) },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                Text(
                                    text = stringResource(if (passwordVisible) R.string.privacy_hide_short else R.string.privacy_show_short),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DangerRed,
                            unfocusedBorderColor = GrandSoniqDivider,
                            focusedTextColor = GrandSoniqTextPrimary,
                            unfocusedTextColor = GrandSoniqTextPrimary,
                            cursorColor = DangerRed,
                            focusedLabelColor = DangerRed,
                            unfocusedLabelColor = GrandSoniqTextMuted
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = stringResource(R.string.privacy_federated_reauth_note),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }

                OutlinedTextField(
                    value = confirmationPhrase,
                    onValueChange = { confirmationPhrase = it },
                    label = { Text(stringResource(R.string.privacy_confirm_phrase_label, PersonalDataSecurityGuard.DELETE_CONFIRMATION_PHRASE)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DangerRed,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary,
                        cursorColor = DangerRed,
                        focusedLabelColor = DangerRed,
                        unfocusedLabelColor = GrandSoniqTextMuted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { acceptedPolicy = !acceptedPolicy },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = acceptedPolicy,
                        onCheckedChange = { acceptedPolicy = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = DangerRed,
                            uncheckedColor = GrandSoniqTextMuted
                        )
                    )
                    Text(
                        text = stringResource(R.string.privacy_delete_ack),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password, confirmationPhrase) },
                enabled = canSubmit,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DangerRed,
                    contentColor = Color.White
                )
            ) {
                if (state.isDeletingAccount) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.privacy_deleting), fontWeight = FontWeight.Bold)
                } else {
                    Text(stringResource(R.string.privacy_delete_forever), fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.isDeletingAccount) {
                Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
            }
        }
    )
}

@Composable
private fun AccountDeletionResultDialog(
    result: AccountDeletionResult,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onConfirm,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = { Text(stringResource(R.string.privacy_delete_result_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = result.message,
                    color = GrandSoniqAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                HorizontalDivider(color = GrandSoniqDivider)
                Text(
                    text = stringResource(
                        R.string.privacy_result_firestore,
                        stringResource(if (result.firestoreCleaned) R.string.privacy_status_deleted else R.string.privacy_status_not_deleted),
                        result.deletedPlaylistsCount,
                        result.leftCollaborativePlaylistsCount,
                        result.deletedCommentsCount
                    ),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = stringResource(
                        R.string.privacy_result_storage,
                        result.storageFilesDeleted,
                        result.storageStatusNote
                    ),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = stringResource(
                        R.string.privacy_result_auth,
                        stringResource(if (result.authDeleted) R.string.privacy_result_auth_done else R.string.privacy_result_auth_not_done)
                    ),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    text = stringResource(R.string.privacy_result_subs, result.cancelledSubscriptionsCount),
                    color = GrandSoniqTextPrimary,
                    fontSize = 13.sp
                )
                if (result.legalRetentionRecordId.isNotBlank()) {
                    Text(
                        text = stringResource(
                            R.string.privacy_result_retention,
                            result.retainedSubscriptionRecordsCount,
                            result.retentionYears,
                            result.legalRetentionRecordId
                        ),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = Color.Black
                )
            ) {
                Text(stringResource(R.string.privacy_result_done), fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, heightDp = 880)
@Composable
private fun PersonalDataScreenPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        PersonalDataScreen(
            state = PersonalDataUiState(
                isSignedIn = true,
                ownerUid = "demo_premium_01",
                ownerName = "Minh Anh",
                ownerEmail = "minhanh@grandsoniq.app",
                listeningTier = ListeningTier.PREMIUM,
                requiresPasswordReauth = true,
                identityProviderDescription = "Email & Mật khẩu (minhanh@grandsoniq.app)",
                exportResult = PersonalDataExportResult(
                    fileName = "grandsoniq_personal_data_demo_pre_20261203.json",
                    fileSizeBytes = 14_820L,
                    shareUriString = "",
                    displayLocation = "Downloads/GrandSoniq/grandsoniq_personal_data.json",
                    exportedAtMillis = 1_764_756_000_000L,
                    summary = PersonalDataExportSummary(
                        ownerUid = "demo_premium_01",
                        displayName = "Minh Anh",
                        email = "minhanh@grandsoniq.app",
                        playlistCount = 4,
                        favoriteSongCount = 26,
                        savedAlbumCount = 5,
                        followingArtistCount = 8,
                        followingUserCount = 3
                    )
                )
            ),
            onBack = {},
            onOpenAuth = {},
            onRequestExport = {},
            onOpenExportedFile = {},
            onShareExportedFile = {},
            onOpenDeleteDialog = {},
            onDismissDeleteDialog = {},
            onConfirmDeleteAccount = { _, _ -> },
            onFinishAfterDeletion = {}
        )
    }
}

package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqConfirmDialog
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AccountAccess
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AccountStep
import ntu.ntth.grandsoniq.feature.auth.viewmodel.OnboardingRequest
import ntu.ntth.grandsoniq.feature.auth.viewmodel.OnboardingUiState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.OnboardingViewModel
import ntu.ntth.grandsoniq.feature.offline.ui.OfflineRoute
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private val OnboardingShape = RoundedCornerShape(12.dp)

private val OnboardingProviders = setOf("password", "google.com", "facebook.com")

internal fun onboardingProvider(providerIds: Set<String>, signInProvider: String? = null): String? {
    val providers = providerIds - "firebase"
    val active = if (providers.size == 1) providers.single() else signInProvider
    return active?.takeIf { it in providers && it in OnboardingProviders }
}

internal fun requiresEmailCode(provider: String): Boolean = provider == "password"

internal fun accountStep(
    provider: String,
    emailVerified: Boolean?,
    profileDetailsCompleted: Boolean?,
    profileSetupCompleted: Boolean?
): AccountStep = when {
    requiresEmailCode(provider) && emailVerified != true -> AccountStep.EmailCode
    profileSetupCompleted == true -> AccountStep.Home
    profileDetailsCompleted == true -> AccountStep.FavoriteArtists
    else -> AccountStep.PersonalDetails
}

@Composable
internal fun AccountGate(
    viewModel: OnboardingViewModel = hiltViewModel(),
    content: @Composable (uid: String?) -> Unit
) {
    val access by viewModel.access.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val account = access) {
        AccountAccess.SignedOut -> content(null)
        AccountAccess.Checking -> AccountStatus()
        AccountAccess.Unavailable -> AccountStatus(onRetry = viewModel::retryAccess, onSignOut = viewModel::signOut)
        is AccountAccess.OfflineLimited -> OfflineLimitedAccount(onSignOut = viewModel::signOut)
        is AccountAccess.NeedsNetworkForSetup -> AccountStatus(
            message = stringResource(R.string.account_setup_requires_network),
            onRetry = viewModel::retryAccess,
            onSignOut = viewModel::signOut
        )
        is AccountAccess.SignedIn -> {
            if (account.step == AccountStep.Home) {
                content(account.uid)
            } else {
                key(account.uid) {
                    var showExit by rememberSaveable { mutableStateOf(false) }
                    val onBack = { showExit = true }
                    BackHandler(onBack = onBack)
                    when (account.step) {
                        AccountStep.EmailCode -> {
                            LaunchedEffect(account.uid, account.email) {
                                viewModel.sendCode(account.uid, automatic = true)
                            }
                            EmailCodeScreen(
                                email = account.email,
                                state = state,
                                onBack = onBack,
                                onResend = { viewModel.sendCode(account.uid) },
                                onVerify = { viewModel.verifyCode(account.uid, it) }
                            )
                        }
                        AccountStep.PersonalDetails -> PersonalDetailsScreen(
                            initialName = account.displayName,
                            state = state,
                            onBack = onBack,
                            onSave = { name, birthday, gender ->
                                viewModel.savePersonalDetails(account.uid, name, birthday, gender)
                            },
                            onSkip = { viewModel.savePersonalDetails(account.uid, null, null, null) },
                            totalSteps = if (account.hasEmailStep) 3 else 2
                        )
                        AccountStep.FavoriteArtists -> {
                            LaunchedEffect(account.uid) { viewModel.loadArtists(account.uid) }
                            FavoriteArtistsScreen(
                                state = state,
                                onBack = onBack,
                                onRetry = { viewModel.loadArtists(account.uid) },
                                onConfirm = { viewModel.completeSetup(account.uid, it) },
                                onSkip = { viewModel.completeSetup(account.uid, emptySet()) },
                                totalSteps = if (account.hasEmailStep) 3 else 2
                            )
                        }
                        AccountStep.Home -> Unit
                    }
                    if (showExit) {
                        GrandSoniqConfirmDialog(
                            title = stringResource(R.string.onboarding_exit_title),
                            message = stringResource(R.string.onboarding_exit_message),
                            confirmText = stringResource(R.string.onboarding_sign_out),
                            dismissText = stringResource(R.string.onboarding_stay),
                            isDestructive = true,
                            onConfirm = viewModel::signOut,
                            onDismiss = { showExit = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineLimitedAccount(onSignOut: () -> Unit) {
    var showSignOutConfirmation by rememberSaveable { mutableStateOf(false) }
    BackHandler { showSignOutConfirmation = true }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        OfflineRoute(onBack = { showSignOutConfirmation = true })
    }
    if (showSignOutConfirmation) {
        GrandSoniqConfirmDialog(
            title = stringResource(R.string.onboarding_offline_exit_title),
            message = stringResource(R.string.onboarding_offline_exit_message),
            confirmText = stringResource(R.string.onboarding_sign_out),
            dismissText = stringResource(R.string.onboarding_stay),
            isDestructive = true,
            onConfirm = onSignOut,
            onDismiss = { showSignOutConfirmation = false }
        )
    }
}

@Composable
private fun AccountStatus(
    message: String = stringResource(R.string.onboarding_status_unavailable),
    onRetry: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null
) {
    Box(Modifier.fillMaxSize().background(GrandSoniqBackground).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (onRetry == null) {
                CircularProgressIndicator(color = GrandSoniqAccent)
                Text(stringResource(R.string.onboarding_status_checking), color = GrandSoniqTextMuted, textAlign = TextAlign.Center)
            } else {
                Text(message, color = GrandSoniqTextPrimary, textAlign = TextAlign.Center)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry), color = GrandSoniqAccent) }
                if (onSignOut != null) TextButton(onClick = onSignOut) { Text(stringResource(R.string.onboarding_sign_out), color = GrandSoniqTextMuted) }
            }
        }
    }
}

@Composable
private fun OnboardingPage(
    step: Int,
    totalSteps: Int = 3,
    onBack: () -> Unit,
    footer: @Composable () -> Unit,
    body: @Composable (Modifier) -> Unit
) {
    Box(Modifier.fillMaxSize().background(GrandSoniqBackground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(horizontal = 24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = GrandSoniqTextPrimary)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(totalSteps) { index ->
                        Box(
                            Modifier.weight(1f).height(5.dp).background(
                                if (index < step) GrandSoniqAccent else GrandSoniqDivider,
                                CircleShape
                            )
                        )
                    }
                }
                Text(stringResource(R.string.onboarding_step_format, step, totalSteps), color = GrandSoniqTextMuted, style = MaterialTheme.typography.bodyMedium)
            }
            body(Modifier.weight(1f).fillMaxWidth())
            footer()
        }
    }
}

@Composable
private fun PageTitle(title: String) {
    Text(
        title,
        modifier = Modifier.semantics { heading() },
        color = GrandSoniqTextPrimary,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.headlineMedium
    )
}

@Composable
private fun StepFooter(
    label: String,
    enabled: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onSkip: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (onSkip != null) {
            TextButton(onClick = onSkip, enabled = !busy) {
                Text(stringResource(R.string.onboarding_skip), color = GrandSoniqTextMuted, fontWeight = FontWeight.SemiBold)
            }
        }
        Button(
            onClick = onConfirm,
            enabled = enabled && !busy,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = OnboardingShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = GrandSoniqAccent,
                contentColor = GrandSoniqOnAccent,
                disabledContainerColor = GrandSoniqElevated,
                disabledContentColor = GrandSoniqTextMuted
            )
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = GrandSoniqAccent, strokeWidth = 2.dp)
            else Text(label, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EmailCodeScreen(
    email: String,
    state: OnboardingUiState,
    onBack: () -> Unit,
    onResend: () -> Unit,
    onVerify: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    val idle = state.request == null
    val canVerify = code.length == 6 && email.isNotBlank() && idle
    OnboardingPage(
        step = 1,
        onBack = onBack,
        footer = { StepFooter(stringResource(R.string.onboarding_confirm), canVerify, state.request == OnboardingRequest.Verifying, { onVerify(code) }) }
    ) { modifier ->
        Column(
            modifier = modifier.verticalScroll(rememberScrollState()).padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(56.dp), tint = GrandSoniqAccent)
            PageTitle(stringResource(R.string.onboarding_email_title))
            if (email.isBlank()) {
                Text(stringResource(R.string.onboarding_email_missing), color = GrandSoniqError)
            } else {
                Text(stringResource(R.string.onboarding_email_prompt, email), color = GrandSoniqTextMuted)
                CodeInput(code, enabled = idle, onChange = { code = it }, onConfirm = { if (canVerify) onVerify(code) })
                TextButton(onClick = onResend, enabled = idle && state.resendSeconds == 0) {
                    Text(
                        when {
                            state.request == OnboardingRequest.Sending -> stringResource(R.string.onboarding_code_sending)
                            state.resendSeconds > 0 -> stringResource(R.string.onboarding_code_resend_wait, state.resendSeconds)
                            else -> stringResource(R.string.onboarding_code_resend)
                        },
                        color = if (idle && state.resendSeconds == 0) GrandSoniqAccent else GrandSoniqTextMuted
                    )
                }
                if (state.request == OnboardingRequest.Sending) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = GrandSoniqAccent, strokeWidth = 2.dp)
                }
                state.notice?.let { Text(it, color = GrandSoniqTextMuted) }
            }
            state.error?.let { Text(it, color = GrandSoniqError) }
        }
    }
}

@Composable
private fun CodeInput(code: String, enabled: Boolean, onChange: (String) -> Unit, onConfirm: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val codeSemanticDesc = stringResource(R.string.onboarding_code_semantics)
    BasicTextField(
        value = code,
        onValueChange = { onChange(it.filter { digit -> digit in '0'..'9' }.take(6)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = codeSemanticDesc },
        textStyle = TextStyle(color = Color.Transparent),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onConfirm() }),
        decorationBox = { innerField ->
            Box {
                Box(Modifier.size(1.dp)) { innerField() }
                Row(
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(6) { index ->
                        val active = focused && index == code.length.coerceAtMost(5)
                        Box(
                            modifier = Modifier.weight(1f).height(55.dp)
                                .border(if (active) 2.dp else 1.dp, if (active) GrandSoniqAccent else GrandSoniqDivider, OnboardingShape)
                                .background(GrandSoniqPanel, OnboardingShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(code.getOrNull(index)?.toString().orEmpty(), color = GrandSoniqTextPrimary, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    )
}

private val GenderLabelRes = mapOf(
    "female" to R.string.gender_female,
    "male" to R.string.gender_male,
    "other" to R.string.gender_other,
    "unspecified" to R.string.gender_unspecified
)

@Composable
private fun PersonalDetailsScreen(
    initialName: String,
    state: OnboardingUiState,
    onBack: () -> Unit,
    onSave: (String, String?, String?) -> Unit,
    onSkip: () -> Unit,
    totalSteps: Int = 3
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var birthday by rememberSaveable { mutableStateOf<String?>(null) }
    var gender by rememberSaveable { mutableStateOf<String?>(null) }
    var showGenders by remember { mutableStateOf(false) }
    var showBirthdayPicker by rememberSaveable { mutableStateOf(false) }
    val saving = state.request == OnboardingRequest.Saving
    OnboardingPage(
        step = totalSteps - 1,
        totalSteps = totalSteps,
        onBack = onBack,
        footer = { StepFooter(stringResource(R.string.onboarding_continue), name.isNotBlank(), saving, { onSave(name, birthday, gender) }, onSkip) }
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            PageTitle(stringResource(R.string.onboarding_personal_title))
            OnboardingField(value = name, onChange = { name = it.take(80) }, label = stringResource(R.string.onboarding_full_name), enabled = !saving)
            val displayedDate = birthday?.split("-")?.reversed()?.joinToString("/")
            PickerField(
                label = stringResource(R.string.onboarding_birthday),
                value = displayedDate ?: stringResource(R.string.onboarding_birthday_pick),
                enabled = !saving,
                onClick = { showBirthdayPicker = true }
            ) { Icon(Icons.Outlined.DateRange, contentDescription = null, tint = GrandSoniqTextMuted) }
            Box {
                val genderValueText = gender?.let { GenderLabelRes[it] }?.let { stringResource(it) }
                    ?: stringResource(R.string.onboarding_gender_pick)
                PickerField(stringResource(R.string.onboarding_gender), genderValueText, !saving, { showGenders = true }) {
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = GrandSoniqTextMuted)
                }
                DropdownMenu(expanded = showGenders, onDismissRequest = { showGenders = false }) {
                    GenderLabelRes.forEach { (value, labelRes) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(labelRes)) },
                            onClick = {
                                gender = value
                                showGenders = false
                            }
                        )
                    }
                }
            }
            state.error?.let { Text(it, color = GrandSoniqError) }
        }
    }

    if (showBirthdayPicker) {
        BirthdayPickerSheet(
            value = birthday,
            onDismiss = { showBirthdayPicker = false },
            onConfirm = {
                birthday = it
                showBirthdayPicker = false
            }
        )
    }
}

@Composable
private fun PickerField(label: String, value: String, enabled: Boolean, onClick: () -> Unit, icon: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = GrandSoniqTextMuted, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth().clip(OnboardingShape).border(1.dp, GrandSoniqDivider, OnboardingShape)
                .background(GrandSoniqPanel).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(value, Modifier.weight(1f), color = GrandSoniqTextPrimary)
            icon()
        }
    }
}

@Composable
private fun OnboardingField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        leadingIcon = leadingIcon,
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = OnboardingShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = GrandSoniqAccent,
            unfocusedBorderColor = GrandSoniqDivider,
            focusedContainerColor = GrandSoniqPanel,
            unfocusedContainerColor = GrandSoniqPanel,
            unfocusedTextColor = GrandSoniqTextPrimary
        )
    )
}

@Composable
private fun FavoriteArtistsScreen(
    state: OnboardingUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
    onSkip: () -> Unit,
    totalSteps: Int = 3
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val saving = state.request == OnboardingRequest.Saving
    val filtered = remember(state.artists, query) {
        state.artists.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    OnboardingPage(
        step = totalSteps,
        totalSteps = totalSteps,
        onBack = onBack,
        footer = { StepFooter(stringResource(R.string.onboarding_finish), selected.isNotEmpty(), saving, { onConfirm(selected.toSet()) }, onSkip) }
    ) { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageTitle(stringResource(R.string.onboarding_artists_title))
            Text(stringResource(R.string.onboarding_artists_subtitle), color = GrandSoniqTextMuted)
            OnboardingField(query, { query = it }, stringResource(R.string.onboarding_artists_search), !saving) {
                Icon(Icons.Outlined.Search, contentDescription = null)
            }
            when {
                state.loadingArtists -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = GrandSoniqAccent)
                state.artistLoadFailed -> {
                    Text(stringResource(R.string.onboarding_artists_load_failed), color = GrandSoniqError)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry), color = GrandSoniqAccent) }
                }
                filtered.isEmpty() -> Text(
                    if (query.isBlank()) stringResource(R.string.onboarding_artists_empty) else stringResource(R.string.onboarding_artists_not_found),
                    color = GrandSoniqTextMuted
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { artist ->
                        val checked = artist.id in selected
                        Column(
                            modifier = Modifier.toggleable(checked, enabled = !saving, role = Role.Checkbox) { select ->
                                selected = if (select) selected + artist.id else selected - artist.id
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                                GrandSoniqArtwork(
                                    url = artist.avatarUrl.ifBlank { artist.coverUrl },
                                    shape = CircleShape,
                                    fallbackIcon = Icons.Rounded.Person,
                                    modifier = Modifier.fillMaxSize().border(
                                        if (checked) 2.dp else 0.dp,
                                        if (checked) GrandSoniqAccent else Color.Transparent,
                                        CircleShape
                                    )
                                )
                                if (checked) {
                                    Box(
                                        modifier = Modifier.align(Alignment.BottomEnd).size(26.dp).background(GrandSoniqAccent, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = null, tint = GrandSoniqOnAccent, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                            Text(
                                artist.name, textAlign = TextAlign.Center, color = GrandSoniqTextPrimary, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
            state.error?.let { Text(it, color = GrandSoniqError) }
        }
    }
}

@Preview(name = "Xác nhận email", widthDp = 360, heightDp = 780)
@Composable
private fun EmailCodePreview() = GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
    EmailCodeScreen("minhanh@example.com", OnboardingUiState(resendSeconds = 42), {}, {}, {})
}

@Preview(name = "Thông tin cá nhân", widthDp = 360, heightDp = 780)
@Composable
private fun PersonalDetailsPreview() = GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
    PersonalDetailsScreen("Minh Anh", OnboardingUiState(), {}, { _, _, _ -> }, {})
}

@Preview(name = "Nghệ sĩ yêu thích", widthDp = 360, heightDp = 780)
@Composable
private fun FavoriteArtistsPreview() = GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
    val samples = listOf("An Nhiên", "Minh Khang", "Hạ Miên", "Bảo Lam", "Gia Huy", "Hải An")
    FavoriteArtistsScreen(
        OnboardingUiState(artists = samples.map { Artist(id = it, name = it) }),
        {}, {}, {}, {}
    )
}

package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.DemoRoleAccount
import ntu.ntth.grandsoniq.core.auth.DemoRoleAccounts
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthMode
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthUiEvent
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthUiState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private val AuthFieldContainerColor = Color(0xFF171B18)
private val AuthButtonShape = RoundedCornerShape(12.dp)
private val AuthFieldShape = RoundedCornerShape(12.dp)

@Composable
fun AuthRoute(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onAuthSuccess: (displayName: String, email: String) -> Unit = { _, _ -> },
    viewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var hasNavigatedOut by remember { mutableStateOf(false) }
    val launchFacebookLogin = rememberFacebookLoginLauncher(
        onStart = viewModel::onFacebookLoginStarted,
        onTokenReceived = viewModel::onFacebookTokenReceived,
        onCancel = viewModel::onFacebookCancelled,
        onError = viewModel::onFacebookError
    )
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val launchGoogleLogin: () -> Unit = {
        if (viewModel.onGoogleLoginStarted()) {
            val resourceId = resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resourceId == 0) {
                viewModel.onGoogleLoginFinished(resources.getString(R.string.auth_google_not_configured))
            } else {
                coroutineScope.launch {
                    try {
                        val option = GetSignInWithGoogleOption.Builder(resources.getString(resourceId)).build()
                        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                        val result = CredentialManager.create(context).getCredential(context, request).credential
                        if (result is CustomCredential &&
                            result.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                        ) {
                            viewModel.onGoogleTokenReceived(GoogleIdTokenCredential.createFrom(result.data).idToken)
                        } else {
                            viewModel.onGoogleLoginFinished(resources.getString(R.string.auth_google_missing_credential))
                        }
                    } catch (_: GetCredentialCancellationException) {
                        viewModel.onGoogleLoginFinished()
                    } catch (cancelled: CancellationException) {
                        viewModel.onGoogleLoginFinished()
                        throw cancelled
                    } catch (_: Exception) {
                        viewModel.onGoogleLoginFinished(resources.getString(R.string.auth_google_launch_failed))
                    }
                }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AuthUiEvent.ShowMessage -> launch {
                    snackbarHostState.showFeedback(event.message)
                }
                is AuthUiEvent.AuthSuccess -> {
                    if (!hasNavigatedOut) {
                        hasNavigatedOut = true
                        onAuthSuccess(event.displayName, event.email)
                    }
                }
            }
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = GrandSoniqBackground,
        snackbarHost = { GrandSoniqSnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        AuthScreenContent(
            state = state,
            modifier = Modifier.padding(innerPadding),
            onBackFromLogin = onBack,
            onSwitchMode = viewModel::switchMode,
            onDisplayNameChanged = viewModel::onDisplayNameChanged,
            onEmailChanged = viewModel::onEmailChanged,
            onPasswordChanged = viewModel::onPasswordChanged,
            onConfirmPasswordChanged = viewModel::onConfirmPasswordChanged,
            onTogglePasswordVisibility = viewModel::togglePasswordVisibility,
            onToggleConfirmPasswordVisibility = viewModel::toggleConfirmPasswordVisibility,
            onForgotPasswordClick = viewModel::openForgotPasswordDialog,
            onSubmitLogin = viewModel::submitLogin,
            onSubmitRegister = viewModel::submitRegister,

            onGoogleClick = launchGoogleLogin,
            onFacebookClick = { if (viewModel.canStartSocialLogin()) launchFacebookLogin() },
            onDemoAccountClick = viewModel::loginWithDemoAccount,
            onContinueAsGuest = viewModel::continueAsGuest,
            onLanguageSelected = viewModel::selectLanguage
        )
    }

    if (state.showForgotPasswordDialog) {
        ForgotPasswordDemoDialog(
            email = state.resetPasswordEmail,
            onEmailChanged = viewModel::onResetEmailChanged,
            onDismiss = viewModel::dismissForgotPasswordDialog,
            onConfirm = viewModel::submitForgotPassword
        )
    }
}

/**
 * Giao diện không trạng thái (stateless) cho cả màn hình Đăng nhập và Đăng ký.
 */
@Composable
fun AuthScreenContent(
    state: AuthUiState,
    modifier: Modifier = Modifier,
    onBackFromLogin: (() -> Unit)? = null,
    onSwitchMode: (AuthMode) -> Unit,
    onDisplayNameChanged: (String) -> Unit,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onConfirmPasswordChanged: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onToggleConfirmPasswordVisibility: () -> Unit,
    onForgotPasswordClick: () -> Unit,
    onSubmitLogin: () -> Unit,
    onSubmitRegister: () -> Unit,
    onGoogleClick: () -> Unit,
    onFacebookClick: () -> Unit,
    onDemoAccountClick: (DemoRoleAccount) -> Unit = {},
    onContinueAsGuest: () -> Unit = {},
    onLanguageSelected: (AppLanguage) -> Unit = {}
) {
    AnimatedContent(
        targetState = state.mode,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "auth_mode_transition",
        modifier = modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) { mode ->
        when (mode) {
            AuthMode.LOGIN -> LoginScreenContent(
                email = state.email,
                password = state.password,
                isPasswordVisible = state.isPasswordVisible,
                isLoading = state.isLoading,
                errorMessage = state.errorMessage,
                currentLanguage = state.language,
                onLanguageSelected = onLanguageSelected,
                onBack = onBackFromLogin,
                onEmailChanged = onEmailChanged,
                onPasswordChanged = onPasswordChanged,
                onTogglePasswordVisibility = onTogglePasswordVisibility,
                onForgotPasswordClick = onForgotPasswordClick,
                onLoginClick = onSubmitLogin,
                onGoogleClick = onGoogleClick,
                onFacebookClick = onFacebookClick,
                onSwitchToRegister = { onSwitchMode(AuthMode.REGISTER) },
                onDemoAccountClick = onDemoAccountClick,
                onContinueAsGuest = onContinueAsGuest
            )

            AuthMode.REGISTER -> RegisterScreenContent(
                displayName = state.displayName,
                email = state.email,
                password = state.password,
                confirmPassword = state.confirmPassword,
                isPasswordVisible = state.isPasswordVisible,
                isConfirmPasswordVisible = state.isConfirmPasswordVisible,
                isLoading = state.isLoading,
                errorMessage = state.errorMessage,
                currentLanguage = state.language,
                onLanguageSelected = onLanguageSelected,
                onBack = { onSwitchMode(AuthMode.LOGIN) },
                onDisplayNameChanged = onDisplayNameChanged,
                onEmailChanged = onEmailChanged,
                onPasswordChanged = onPasswordChanged,
                onConfirmPasswordChanged = onConfirmPasswordChanged,
                onTogglePasswordVisibility = onTogglePasswordVisibility,
                onToggleConfirmPasswordVisibility = onToggleConfirmPasswordVisibility,
                onCreateAccountClick = onSubmitRegister,
                onGoogleClick = onGoogleClick,
                onFacebookClick = onFacebookClick,
                onSwitchToLogin = { onSwitchMode(AuthMode.LOGIN) }
            )
        }
    }
}

@Composable
fun LoginScreenContent(
    email: String,
    password: String,
    isPasswordVisible: Boolean,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onBack: (() -> Unit)? = null,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onForgotPasswordClick: () -> Unit,
    onLoginClick: () -> Unit,
    onGoogleClick: () -> Unit,
    onFacebookClick: () -> Unit,
    onSwitchToRegister: () -> Unit,
    modifier: Modifier = Modifier,
    onDemoAccountClick: (DemoRoleAccount) -> Unit = {},
    onContinueAsGuest: () -> Unit = {},
    currentLanguage: AppLanguage = AppLanguage.VI,
    onLanguageSelected: (AppLanguage) -> Unit = {}
) {
    AuthPageContainer(
        footerPromptText = stringResource(R.string.auth_no_account_prompt),
        footerActionText = stringResource(R.string.auth_register_title),
        onFooterActionClick = onSwitchToRegister,
        modifier = modifier
    ) {
        AuthTopBar(
            onBack = onBack,
            currentLanguage = currentLanguage,
            onLanguageSelected = onLanguageSelected
        )

        Spacer(Modifier.height(10.dp))

        AuthBrandHeader()

        Spacer(Modifier.height(24.dp))

        Text(
            text = stringResource(R.string.auth_login_title),
            color = GrandSoniqTextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(18.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_email_label),
            value = email,
            onValueChange = onEmailChanged,
            placeholder = stringResource(R.string.auth_email_placeholder),
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next
        )

        Spacer(Modifier.height(14.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_password_label),
            value = password,
            onValueChange = onPasswordChanged,
            placeholder = stringResource(R.string.auth_password_placeholder),
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            isPasswordField = true,
            isPasswordVisible = isPasswordVisible,
            onTogglePasswordVisibility = onTogglePasswordVisibility,
            onImeDone = onLoginClick
        )

        Spacer(Modifier.height(8.dp))

        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.auth_forgot_password),
                color = GrandSoniqAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onForgotPasswordClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = GrandSoniqError,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(18.dp))

        AuthPrimaryButton(
            text = stringResource(R.string.auth_login_title),
            isLoading = isLoading,
            onClick = onLoginClick
        )

        Spacer(Modifier.height(20.dp))

        AuthOrDivider()

        Spacer(Modifier.height(20.dp))

        SocialAuthButton(
            text = stringResource(R.string.auth_continue_google),
            enabled = !isLoading,
            onClick = onGoogleClick,
            leadingIcon = { GoogleBrandIcon(modifier = Modifier.size(20.dp)) }
        )

        Spacer(Modifier.height(12.dp))

        SocialAuthButton(
            text = stringResource(R.string.auth_continue_facebook),
            enabled = !isLoading,
            onClick = onFacebookClick,
            leadingIcon = { FacebookBrandIcon(modifier = Modifier.size(20.dp)) }
        )

        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = onContinueAsGuest,
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = AuthButtonShape,
            border = BorderStroke(1.dp, GrandSoniqDivider)
        ) {
            Text(
                text = stringResource(R.string.auth_continue_guest),
                color = GrandSoniqTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(Modifier.height(18.dp))

        DemoRoleLoginSection(
            isLoading = isLoading,
            onDemoClick = onDemoAccountClick
        )
    }
}

@Composable
private fun DemoRoleLoginSection(
    isLoading: Boolean,
    onDemoClick: (DemoRoleAccount) -> Unit
) {
    val accounts = remember { DemoRoleAccounts.presets.filterNot { it.isGuestMode } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GrandSoniqPanel)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.auth_demo_section_title),
            color = GrandSoniqAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.auth_demo_section_subtitle, DemoRoleAccounts.DEMO_PASSWORD),
            color = GrandSoniqTextMuted,
            fontSize = 11.sp
        )
        accounts.forEach { preset ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AuthFieldContainerColor)
                    .clickable(enabled = !isLoading) { onDemoClick(preset) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(preset.labelRes),
                        color = GrandSoniqTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    DemoTagPill(
                        text = stringResource(preset.tierBadgeRes),
                        highlighted = preset.isPremiumBadge,
                        warning = preset.isRestricted
                    )
                    preset.roleBadgeRes?.let { roleRes ->
                        DemoTagPill(text = stringResource(roleRes), highlighted = true, warning = false)
                    }
                    preset.statusBadgeRes?.let { statusRes ->
                        DemoTagPill(text = stringResource(statusRes), highlighted = false, warning = true)
                    }
                }
                Text(
                    text = preset.email,
                    color = GrandSoniqAccent.copy(alpha = 0.85f),
                    fontSize = 11.sp
                )
                Text(
                    text = stringResource(preset.descriptionRes),
                    color = GrandSoniqTextMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun DemoTagPill(
    text: String,
    highlighted: Boolean,
    warning: Boolean
) {
    val bg = when {
        warning -> GrandSoniqError.copy(alpha = 0.18f)
        highlighted -> GrandSoniqAccent.copy(alpha = 0.2f)
        else -> Color(0xFF28302A)
    }
    val fg = when {
        warning -> GrandSoniqError
        highlighted -> GrandSoniqAccent
        else -> GrandSoniqTextMuted
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun RegisterScreenContent(
    displayName: String,
    email: String,
    password: String,
    confirmPassword: String,
    isPasswordVisible: Boolean,
    isConfirmPasswordVisible: Boolean,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onBack: () -> Unit,
    onDisplayNameChanged: (String) -> Unit,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onConfirmPasswordChanged: (String) -> Unit,
    onTogglePasswordVisibility: () -> Unit,
    onToggleConfirmPasswordVisibility: () -> Unit,
    onCreateAccountClick: () -> Unit,
    onGoogleClick: () -> Unit,
    onFacebookClick: () -> Unit,
    onSwitchToLogin: () -> Unit,
    modifier: Modifier = Modifier,
    currentLanguage: AppLanguage = AppLanguage.VI,
    onLanguageSelected: (AppLanguage) -> Unit = {}
) {
    AuthPageContainer(
        footerPromptText = stringResource(R.string.auth_has_account_prompt),
        footerActionText = stringResource(R.string.auth_login_title),
        onFooterActionClick = onSwitchToLogin,
        modifier = modifier
    ) {
        AuthTopBar(
            onBack = onBack,
            currentLanguage = currentLanguage,
            onLanguageSelected = onLanguageSelected
        )

        Spacer(Modifier.height(10.dp))

        AuthBrandHeader()

        Spacer(Modifier.height(18.dp))

        Text(
            text = stringResource(R.string.auth_register_title),
            color = GrandSoniqTextPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(16.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_display_name_label),
            value = displayName,
            onValueChange = onDisplayNameChanged,
            placeholder = stringResource(R.string.auth_display_name_placeholder),
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Next
        )

        Spacer(Modifier.height(12.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_email_label),
            value = email,
            onValueChange = onEmailChanged,
            placeholder = stringResource(R.string.auth_email_placeholder),
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next
        )

        Spacer(Modifier.height(12.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_password_label),
            value = password,
            onValueChange = onPasswordChanged,
            placeholder = stringResource(R.string.auth_create_password_placeholder),
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Next,
            isPasswordField = true,
            isPasswordVisible = isPasswordVisible,
            onTogglePasswordVisibility = onTogglePasswordVisibility
        )

        Spacer(Modifier.height(12.dp))

        AuthLabeledTextField(
            label = stringResource(R.string.auth_confirm_password_label),
            value = confirmPassword,
            onValueChange = onConfirmPasswordChanged,
            placeholder = stringResource(R.string.auth_confirm_password_placeholder),
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            isPasswordField = true,
            isPasswordVisible = isConfirmPasswordVisible,
            onTogglePasswordVisibility = onToggleConfirmPasswordVisibility,
            onImeDone = onCreateAccountClick
        )

        if (!errorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = GrandSoniqError,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(18.dp))

        AuthPrimaryButton(
            text = stringResource(R.string.auth_create_account),
            isLoading = isLoading,
            onClick = onCreateAccountClick
        )

        Spacer(Modifier.height(18.dp))

        AuthOrDivider()

        Spacer(Modifier.height(18.dp))

        SocialAuthButton(
            text = stringResource(R.string.auth_register_google),
            enabled = !isLoading,
            onClick = onGoogleClick,
            leadingIcon = { GoogleBrandIcon(modifier = Modifier.size(20.dp)) }
        )

        Spacer(Modifier.height(12.dp))

        SocialAuthButton(
            text = stringResource(R.string.auth_register_facebook),
            enabled = !isLoading,
            onClick = onFacebookClick,
            leadingIcon = { FacebookBrandIcon(modifier = Modifier.size(20.dp)) }
        )
    }
}
@Composable
private fun AuthPageContainer(
    footerPromptText: String,
    footerActionText: String,
    onFooterActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(20.dp))
                AuthFooterSwitch(
                    promptText = footerPromptText,
                    actionText = footerActionText,
                    onActionClick = onFooterActionClick
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun AuthTopBar(
    onBack: (() -> Unit)?,
    currentLanguage: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (onBack != null) {
            AuthTopBackButton(onBack = onBack)
        } else {
            Spacer(Modifier.size(36.dp))
        }
        AuthLanguageSwitcher(
            currentLanguage = currentLanguage,
            onSelectLanguage = onLanguageSelected
        )
    }
}

@Composable
private fun AuthLanguageSwitcher(
    currentLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit
) {
    val switcherDesc = stringResource(R.string.auth_language_selector_desc)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(GrandSoniqPanel)
            .border(1.dp, GrandSoniqDivider, RoundedCornerShape(50))
            .padding(3.dp)
            .semantics { contentDescription = switcherDesc },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Language,
            contentDescription = null,
            tint = GrandSoniqTextMuted,
            modifier = Modifier
                .padding(start = 6.dp, end = 2.dp)
                .size(15.dp)
        )
        listOf(
            AppLanguage.VI to stringResource(R.string.language_name_vi),
            AppLanguage.EN to stringResource(R.string.language_name_en)
        ).forEach { (lang, label) ->
            val selected = lang == currentLanguage
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) GrandSoniqAccent else Color.Transparent)
                    .clickable(role = Role.Button) {
                        if (!selected) onSelectLanguage(lang)
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (selected) GrandSoniqOnAccent else GrandSoniqTextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun AuthTopBackButton(onBack: () -> Unit) {
    IconButton(
        onClick = onBack,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.common_back),
            tint = GrandSoniqTextPrimary
        )
    }
}

@Composable
private fun AuthBrandHeader() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.logo),
            contentDescription = "GrandSoniq",
            modifier = Modifier
                .size(74.dp)
                .clip(RoundedCornerShape(18.dp))
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "GrandSoniq",
            color = GrandSoniqTextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        )
    }
}

@Composable
private fun AuthLabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    isPasswordField: Boolean = false,
    isPasswordVisible: Boolean = false,
    onTogglePasswordVisibility: (() -> Unit)? = null,
    onImeDone: (() -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = GrandSoniqTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = AuthFieldShape,
            placeholder = {
                Text(
                    text = placeholder,
                    color = GrandSoniqTextMuted.copy(alpha = 0.72f),
                    fontSize = 14.sp
                )
            },
            visualTransformation = if (isPasswordField && !isPasswordVisible) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            trailingIcon = if (isPasswordField && onTogglePasswordVisibility != null) {
                {
                    IconButton(onClick = onTogglePasswordVisibility) {
                        Icon(
                            imageVector = if (isPasswordVisible) {
                                Icons.Outlined.Visibility
                            } else {
                                Icons.Outlined.VisibilityOff
                            },
                            contentDescription = if (isPasswordVisible) {
                                stringResource(R.string.auth_hide_password)
                            } else {
                                stringResource(R.string.auth_show_password)
                            },
                            tint = GrandSoniqTextMuted
                        )
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction
            ),
            keyboardActions = KeyboardActions(
                onDone = { onImeDone?.invoke() }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AuthFieldContainerColor,
                unfocusedContainerColor = AuthFieldContainerColor,
                focusedBorderColor = GrandSoniqAccent,
                unfocusedBorderColor = GrandSoniqDivider,
                focusedTextColor = GrandSoniqTextPrimary,
                unfocusedTextColor = GrandSoniqTextPrimary,
                cursorColor = GrandSoniqAccent
            )
        )
    }
}

@Composable
private fun AuthPrimaryButton(
    text: String,
    isLoading: Boolean = false,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = !isLoading,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        shape = AuthButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = GrandSoniqAccent,
            contentColor = GrandSoniqOnAccent,
            disabledContainerColor = GrandSoniqAccent.copy(alpha = 0.6f),
            disabledContentColor = GrandSoniqOnAccent
        ),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = GrandSoniqOnAccent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Text(
                text = text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun AuthOrDivider() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = GrandSoniqDivider
        )
        Text(
            text = stringResource(R.string.auth_or_divider),
            color = GrandSoniqTextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = GrandSoniqDivider
        )
    }
}

@Composable
private fun SocialAuthButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    leadingIcon: @Composable () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = AuthButtonShape,
        border = BorderStroke(1.dp, GrandSoniqDivider),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = AuthFieldContainerColor,
            contentColor = GrandSoniqTextPrimary
        ),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            leadingIcon()
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                color = GrandSoniqTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AuthFooterSwitch(
    promptText: String,
    actionText: String,
    onActionClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$promptText ",
            color = GrandSoniqTextMuted,
            fontSize = 13.sp
        )
        Text(
            text = actionText,
            color = GrandSoniqAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onActionClick)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun GoogleBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.21f
        val inset = strokeWidth / 2f + 1f
        val arcTopLeft = Offset(inset, inset)
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Butt)

        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -146f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = stroke
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 146f,
            sweepAngle = 68f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = stroke
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 42f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = stroke
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -4f,
            sweepAngle = 48f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = stroke
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.50f, size.height * 0.50f),
            end = Offset(size.width - inset + strokeWidth * 0.12f, size.height * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Butt
        )
    }
}

@Composable
private fun FacebookBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(color = Color(0xFF1877F2))

        val path = Path().apply {
            moveTo(w * 0.43f, h * 0.99f)
            lineTo(w * 0.57f, h * 0.99f)
            lineTo(w * 0.57f, h * 0.57f)
            lineTo(w * 0.69f, h * 0.57f)
            lineTo(w * 0.71f, h * 0.44f)
            lineTo(w * 0.57f, h * 0.44f)
            lineTo(w * 0.57f, h * 0.36f)
            cubicTo(
                w * 0.57f, h * 0.31f,
                w * 0.60f, h * 0.29f,
                w * 0.66f, h * 0.29f
            )
            lineTo(w * 0.72f, h * 0.29f)
            lineTo(w * 0.72f, h * 0.18f)
            lineTo(w * 0.61f, h * 0.18f)
            cubicTo(
                w * 0.49f, h * 0.18f,
                w * 0.43f, h * 0.25f,
                w * 0.43f, h * 0.35f
            )
            lineTo(w * 0.43f, h * 0.44f)
            lineTo(w * 0.33f, h * 0.44f)
            lineTo(w * 0.33f, h * 0.57f)
            lineTo(w * 0.43f, h * 0.57f)
            close()
        }
        drawPath(path = path, color = Color.White)
    }
}

@Composable
private fun ForgotPasswordDemoDialog(
    email: String,
    onEmailChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        textContentColor = GrandSoniqTextMuted,
        title = {
            Text(
                text = stringResource(R.string.auth_forgot_password),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.auth_forgot_password_desc),
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = onEmailChanged,
                    singleLine = true,
                    shape = AuthFieldShape,
                    placeholder = { Text(stringResource(R.string.auth_email_placeholder)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AuthFieldContainerColor,
                        unfocusedContainerColor = AuthFieldContainerColor,
                        focusedBorderColor = GrandSoniqAccent,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.auth_send_reset_link), color = GrandSoniqAccent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
            }
        }
    )
}

@Preview(name = "Màn hình Đăng Nhập", showBackground = true, backgroundColor = 0xFF111514, heightDp = 820)
@Composable
private fun LoginScreenPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        LoginScreenContent(
            email = "",
            password = "",
            isPasswordVisible = false,
            onEmailChanged = {},
            onPasswordChanged = {},
            onTogglePasswordVisibility = {},
            onForgotPasswordClick = {},
            onLoginClick = {},
            onGoogleClick = {},
            onFacebookClick = {},
            onSwitchToRegister = {}
        )
    }
}

@Preview(name = "Màn hình Đăng Ký", showBackground = true, backgroundColor = 0xFF111514, heightDp = 820)
@Composable
private fun RegisterScreenPreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        RegisterScreenContent(
            displayName = "",
            email = "",
            password = "",
            confirmPassword = "",
            isPasswordVisible = false,
            isConfirmPasswordVisible = false,
            onBack = {},
            onDisplayNameChanged = {},
            onEmailChanged = {},
            onPasswordChanged = {},
            onConfirmPasswordChanged = {},
            onTogglePasswordVisibility = {},
            onToggleConfirmPasswordVisibility = {},
            onCreateAccountClick = {},
            onGoogleClick = {},
            onFacebookClick = {},
            onSwitchToLogin = {}
        )
    }
}

@Preview(
    name = "Demo Đăng Nhập & Đăng Ký",
    showBackground = true,
    backgroundColor = 0xFF1F2220,
    widthDp = 820,
    heightDp = 840
)
@Composable
private fun AuthDemoSideBySidePreview() {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF1F2220))
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Màn hình Đăng Nhập",
                    color = GrandSoniqTextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    LoginScreenContent(
                        email = "",
                        password = "",
                        isPasswordVisible = false,
                        onEmailChanged = {},
                        onPasswordChanged = {},
                        onTogglePasswordVisibility = {},
                        onForgotPasswordClick = {},
                        onLoginClick = {},
                        onGoogleClick = {},
                        onFacebookClick = {},
                        onSwitchToRegister = {}
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Màn hình Đăng Ký",
                    color = GrandSoniqTextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    RegisterScreenContent(
                        displayName = "",
                        email = "",
                        password = "",
                        confirmPassword = "",
                        isPasswordVisible = false,
                        isConfirmPasswordVisible = false,
                        onBack = {},
                        onDisplayNameChanged = {},
                        onEmailChanged = {},
                        onPasswordChanged = {},
                        onConfirmPasswordChanged = {},
                        onTogglePasswordVisibility = {},
                        onToggleConfirmPasswordVisibility = {},
                        onCreateAccountClick = {},
                        onGoogleClick = {},
                        onFacebookClick = {},
                        onSwitchToLogin = {}
                    )
                }
            }
        }
    }
}

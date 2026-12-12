package ntu.ntth.grandsoniq.feature.auth.viewmodel

import android.content.Context
import android.util.Patterns
import androidx.lifecycle.ViewModel
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.DailyQuotaUsage
import ntu.ntth.grandsoniq.core.auth.DemoRoleAccount
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.governance.data.AdminGovernanceService
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import javax.inject.Inject

sealed interface AuthUiEvent {
    data class ShowMessage(val message: String) : AuthUiEvent
    data class AuthSuccess(val displayName: String, val email: String) : AuthUiEvent
}

/**
 * ViewModel điều phối xác thực Email và Facebook qua Firebase Authentication.
 */
@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val accessControlManager: AccessControlManager,
    val governanceService: AdminGovernanceService,
    private val networkMonitor: NetworkMonitor,
    private val settingsRepository: SettingsRepository,
    private val appLocaleManager: AppLocaleManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    val currentUser: StateFlow<User?> = authRepository.observeCurrentUser()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    val tierConfig: StateFlow<TierQuotaConfig> = accessControlManager.tierConfig
    val dailyUsage: StateFlow<DailyQuotaUsage> = accessControlManager.dailyUsage
    val denialEvents: SharedFlow<PermissionCheckResult.Denied> = accessControlManager.denialEvents

    private val _uiState = MutableStateFlow(
        AuthUiState(language = settingsRepository.language.value)
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.language.collect { lang ->
                _uiState.update { it.copy(language = lang) }
            }
        }
    }

    fun selectLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepository.setLanguage(language)
        }
    }

    private val _events = MutableSharedFlow<AuthUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<AuthUiEvent> = _events.asSharedFlow()

    fun switchMode(targetMode: AuthMode) {
        _uiState.update {
            it.copy(
                mode = targetMode,
                errorMessage = null,
                isPasswordVisible = false,
                isConfirmPasswordVisible = false
            )
        }
    }

    fun onDisplayNameChanged(value: String) {
        _uiState.update { it.copy(displayName = value, errorMessage = null) }
    }

    fun onEmailChanged(value: String) {
        _uiState.update { it.copy(email = value, errorMessage = null) }
    }

    fun onPasswordChanged(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun onConfirmPasswordChanged(value: String) {
        _uiState.update { it.copy(confirmPassword = value, errorMessage = null) }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun toggleConfirmPasswordVisibility() {
        _uiState.update { it.copy(isConfirmPasswordVisible = !it.isConfirmPasswordVisible) }
    }

    fun openForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = true,
                resetPasswordEmail = it.email,
                errorMessage = null
            )
        }
    }

    fun dismissForgotPasswordDialog() {
        _uiState.update { it.copy(showForgotPasswordDialog = false) }
    }

    fun onResetEmailChanged(value: String) {
        _uiState.update { it.copy(resetPasswordEmail = value) }
    }

    fun submitForgotPassword() {
        val email = _uiState.value.resetPasswordEmail.trim()
        if (!isValidEmail(email)) {
            emitMessage(appLocaleManager.getString(R.string.auth_invalid_email_reset))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            authRepository.sendPasswordResetEmail(email)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false, showForgotPasswordDialog = false) }
                    _events.emit(
                        AuthUiEvent.ShowMessage(appLocaleManager.getString(R.string.auth_reset_email_sent, email))
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false) }
                    _events.emit(
                        AuthUiEvent.ShowMessage(
                            err.localizedMessage ?: appLocaleManager.getString(R.string.auth_reset_email_failed)
                        )
                    )
                }
        }
    }

    fun submitLogin() {
        val state = _uiState.value
        if (state.isLoading) return
        val email = state.email.trim()
        when {
            !isValidEmail(email) -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_invalid_email)) }
                return
            }
            state.password.length < 6 -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_password_too_short)) }
                return
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            authRepository.signInWithEmail(email, state.password)
                .onSuccess { user ->
                    _uiState.update { it.copy(isLoading = false) }
                    when {
                        PermissionChecker.isLocked(user) -> {
                            _events.emit(
                                AuthUiEvent.ShowMessage(
                                    appLocaleManager.getString(
                                        R.string.auth_locked_login_notice,
                                        user.lockReason.ifBlank {
                                            appLocaleManager.getString(R.string.auth_locked_contact_admin)
                                        }
                                    )
                                )
                            )
                        }
                        PermissionChecker.isPremiumExpired(user) -> {
                            _events.emit(
                                AuthUiEvent.ShowMessage(
                                    appLocaleManager.getString(R.string.auth_premium_expired_login_notice)
                                )
                            )
                        }
                    }
                    _events.emit(AuthUiEvent.AuthSuccess(user.displayName, user.email))
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: appLocaleManager.getString(R.string.auth_login_failed)
                        )
                    }
                }
        }
    }

    fun submitRegister() {
        val state = _uiState.value
        if (state.isLoading) return
        val name = state.displayName.trim()
        val email = state.email.trim()
        when {
            name.isBlank() -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_missing_display_name)) }
                return
            }
            !isValidEmail(email) -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_invalid_email)) }
                return
            }
            state.password.length < 6 -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_password_too_short)) }
                return
            }
            state.confirmPassword != state.password -> {
                _uiState.update { it.copy(errorMessage = appLocaleManager.getString(R.string.auth_password_mismatch)) }
                return
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            authRepository.registerWithEmail(name, email, state.password)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(
                            mode = AuthMode.LOGIN,
                            isLoading = false,
                            password = "",
                            confirmPassword = "",
                            errorMessage = null
                        )
                    }
                    _events.emit(AuthUiEvent.AuthSuccess(user.displayName, user.email))
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: appLocaleManager.getString(R.string.auth_register_failed)
                        )
                    }
                }
        }
    }

    fun onFacebookLoginStarted() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
    }

    fun onFacebookTokenReceived(accessToken: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            authRepository.signInWithFacebookToken(accessToken)
                .onSuccess { user ->
                    _uiState.update { it.copy(isLoading = false) }
                    _events.emit(AuthUiEvent.AuthSuccess(user.displayName, user.email))
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: appLocaleManager.getString(R.string.auth_facebook_failed)
                        )
                    }
                }
        }
    }

    fun onFacebookCancelled() {
        _uiState.update { it.copy(isLoading = false) }
        emitMessage(appLocaleManager.getString(R.string.auth_facebook_cancelled))
    }

    fun onFacebookError(message: String) {
        _uiState.update { it.copy(isLoading = false, errorMessage = message) }
    }

    fun canStartSocialLogin(): Boolean = !_uiState.value.isLoading && requireLoginNetwork()

    fun onGoogleLoginStarted(): Boolean {
        if (!canStartSocialLogin()) return false
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        return true
    }

    fun onGoogleTokenReceived(idToken: String) {
        if (!requireLoginNetwork()) return
        viewModelScope.launch {
            authRepository.signInWithGoogle(idToken)
                .onSuccess { user ->
                    _uiState.update { it.copy(isLoading = false) }
                    _events.emit(AuthUiEvent.AuthSuccess(user.displayName, user.email))
                }
                .onFailure { error ->
                    when (error) {
                        is FirebaseNetworkException -> {
                            onGoogleLoginFinished()
                            _events.emit(AuthUiEvent.ShowMessage(appLocaleManager.getString(R.string.auth_google_network_error)))
                        }
                        is FirebaseAuthUserCollisionException -> onGoogleLoginFinished(
                            appLocaleManager.getString(R.string.auth_google_collision)
                        )
                        else -> onGoogleLoginFinished(appLocaleManager.getString(R.string.auth_google_sign_in_failed))
                    }
                }
        }
    }

    fun onGoogleLoginFinished(message: String? = null) {
        _uiState.update { it.copy(isLoading = false, errorMessage = message) }
    }

    private fun requireLoginNetwork(): Boolean {
        if (networkMonitor.currentStatus().isOnline) return true
        onGoogleLoginFinished()
        emitMessage(appLocaleManager.getString(R.string.auth_login_network_required))
        return false
    }

    fun signOut() {
        authRepository.signOut()
        emitMessage(appLocaleManager.getString(R.string.auth_signed_out_message))
    }

    fun continueAsGuest() {
        authRepository.signOut()
        viewModelScope.launch {
            _events.emit(AuthUiEvent.ShowMessage(appLocaleManager.getString(R.string.auth_guest_mode_message)))
            _events.emit(AuthUiEvent.AuthSuccess(appLocaleManager.getString(R.string.auth_guest_display_name), ""))
        }
    }

    fun loginWithDemoAccount(preset: DemoRoleAccount) {
        if (preset.isGuestMode) {
            continueAsGuest()
            return
        }
        _uiState.update {
            it.copy(
                mode = AuthMode.LOGIN,
                email = preset.email,
                password = preset.password,
                errorMessage = null
            )
        }
        submitLogin()
    }

    suspend fun attemptSelfPrivilegeEscalationTest(): Result<String> =
        accessControlManager.attemptSelfPrivilegeEscalationTest()

    suspend fun attemptQuotaResetTamperTest(): Result<String> =
        accessControlManager.attemptQuotaResetTamperTest()

    fun tryConsumeSkipTest(): PermissionCheckResult =
        accessControlManager.tryConsumeSkip(emitDenialEvent = false)

    suspend fun tryConsumeAiPlaylistTest(): PermissionCheckResult =
        accessControlManager.tryConsumeAiPlaylist(emitDenialEvent = false)

    fun checkPermissionTest(permission: AppPermission): PermissionCheckResult =
        accessControlManager.check(permission, emitDenialEvent = false)

    private fun emitMessage(message: String) {
        viewModelScope.launch {
            _events.emit(AuthUiEvent.ShowMessage(message))
        }
    }

    private fun isValidEmail(email: String): Boolean =
        email.isNotBlank() && Patterns.EMAIL_ADDRESS.matcher(email).matches()
}

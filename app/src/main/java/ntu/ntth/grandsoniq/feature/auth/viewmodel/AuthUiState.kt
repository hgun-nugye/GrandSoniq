package ntu.ntth.grandsoniq.feature.auth.viewmodel

import ntu.ntth.grandsoniq.core.locale.AppLanguage

enum class AuthMode {
    LOGIN,
    REGISTER
}

data class AuthUiState(
    val mode: AuthMode = AuthMode.LOGIN,
    val displayName: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isPasswordVisible: Boolean = false,
    val isConfirmPasswordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val showForgotPasswordDialog: Boolean = false,
    val resetPasswordEmail: String = "",
    val language: AppLanguage = AppLanguage.VI
)

package ntu.ntth.grandsoniq.feature.settings.viewmodel

import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.locale.AppLanguage

/**
 * StateFlow UiState cho màn hình Cài đặt.
 */
data class SettingsUiState(
    val language: AppLanguage = AppLanguage.VI,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val downloadAudioQuality: AudioQuality = AudioQuality.HIGH,
    val dataSaverEnabled: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val autoplayEnabled: Boolean = true,
    val gaplessEnabled: Boolean = true,
    val replayGainEnabled: Boolean = true,
    val equalizerEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    val crossfadeSeconds: Int = 0,
    val notifAccountSecurityEnabled: Boolean = true,
    val notifNewReleasesEnabled: Boolean = true,
    val notifPremiumUpdatesEnabled: Boolean = true,
    val notifSystemAnnouncementsEnabled: Boolean = true,
    val isSignedIn: Boolean = false,
    val userName: String = "",
    val userEmail: String = "",
    val showLanguageDialog: Boolean = false,
    val showQualityDialog: Boolean = false,
    val showDownloadQualityDialog: Boolean = false,
    val showEqPresetDialog: Boolean = false
)

sealed interface SettingsUiEvent {
    data class ShowMessage(val message: String) : SettingsUiEvent
}

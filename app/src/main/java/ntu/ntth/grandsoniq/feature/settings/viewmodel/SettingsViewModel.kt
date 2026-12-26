package ntu.ntth.grandsoniq.feature.settings.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.EqualizerController
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.database.NotificationPreferences
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.PlayerPreferences
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.player.service.AudioEngineHost
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import javax.inject.Inject

/**
 * ViewModel quản lý cài đặt phát nhạc, chất lượng stream/tải về riêng, tiết kiệm dữ liệu và thông tin tài khoản.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val playbackController: PlaybackController,
    private val accessControlManager: AccessControlManager,
    private val audioEngineHost: AudioEngineHost,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private data class NetworkPrefsBundle(
        val language: AppLanguage = AppLanguage.VI,
        val streamQuality: AudioQuality = AudioQuality.HIGH,
        val downloadQuality: AudioQuality = AudioQuality.HIGH,
        val dataSaver: Boolean = false,
        val wifiOnly: Boolean = true
    )

    private data class DialogVisibilityBundle(
        val languageDialog: Boolean = false,
        val streamQualityDialog: Boolean = false,
        val downloadQualityDialog: Boolean = false,
        val eqDialog: Boolean = false
    )

    private val showLanguageDialog = MutableStateFlow(false)
    private val showQualityDialog = MutableStateFlow(false)
    private val showDownloadQualityDialog = MutableStateFlow(false)
    private val showEqPresetDialog = MutableStateFlow(false)

    private val _events = MutableSharedFlow<SettingsUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsUiEvent> = _events.asSharedFlow()

    private val networkPrefsFlow = combine(
        settingsRepository.language,
        settingsRepository.audioQuality,
        settingsRepository.downloadAudioQuality,
        settingsRepository.dataSaver,
        settingsRepository.wifiOnlyDownload
    ) { language, streamQuality, downloadQuality, dataSaver, wifiOnly ->
        NetworkPrefsBundle(
            language = language,
            streamQuality = streamQuality,
            downloadQuality = downloadQuality,
            dataSaver = dataSaver,
            wifiOnly = wifiOnly
        )
    }

    private val dialogsFlow = combine(
        showLanguageDialog,
        showQualityDialog,
        showDownloadQualityDialog,
        showEqPresetDialog
    ) { langDialog, qDialog, dqDialog, eqDialog ->
        DialogVisibilityBundle(langDialog, qDialog, dqDialog, eqDialog)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        networkPrefsFlow,
        settingsRepository.observePlayerPreferences(),
        authRepository.observeCurrentUser(),
        dialogsFlow,
        settingsRepository.notificationPreferences
    ) { netPrefs, playerPrefs: PlayerPreferences, user, dialogs, notifPrefs: NotificationPreferences ->
        val accessSummary = PermissionChecker.summarize(user)
        SettingsUiState(
            language = netPrefs.language,
            audioQuality = netPrefs.streamQuality,
            downloadAudioQuality = netPrefs.downloadQuality,
            dataSaverEnabled = netPrefs.dataSaver,
            wifiOnlyDownload = netPrefs.wifiOnly,
            autoplayEnabled = playerPrefs.autoplayEnabled,
            gaplessEnabled = playerPrefs.gaplessEnabled,
            replayGainEnabled = playerPrefs.replayGainEnabled,
            equalizerEnabled = playerPrefs.equalizerEnabled,
            eqPreset = playerPrefs.eqPreset,
            crossfadeSeconds = playerPrefs.crossfadeSeconds,
            notifAccountSecurityEnabled = notifPrefs.accountSecurityEnabled,
            notifNewReleasesEnabled = notifPrefs.newReleasesEnabled,
            notifPremiumUpdatesEnabled = notifPrefs.premiumUpdatesEnabled,
            notifSystemAnnouncementsEnabled = notifPrefs.systemAnnouncementsEnabled,
            isSignedIn = user != null,
            isStrictGovernanceWorkspace = accessSummary.isStrictGovernanceWorkspace ||
                accessSummary.isRestrictedFromPersonalSettings,
            isPremiumRoleExempt = accessSummary.isPremiumRoleExempt,
            userName = user?.displayName.orEmpty(),
            userEmail = user?.email.orEmpty(),
            userAvatarUrl = user?.effectiveAvatarUrl.orEmpty(),
            showLanguageDialog = dialogs.languageDialog,
            showQualityDialog = dialogs.streamQualityDialog,
            showDownloadQualityDialog = dialogs.downloadQualityDialog,
            showEqPresetDialog = dialogs.eqDialog
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(language = settingsRepository.language.value)
    )

    fun setLanguageDialogVisible(visible: Boolean) {
        showLanguageDialog.value = visible
    }

    fun selectLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepository.setLanguage(language)
            showLanguageDialog.value = false
            val languageName = appLocaleManager.getString(
                if (language == AppLanguage.EN) R.string.language_name_en else R.string.language_name_vi
            )
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(R.string.settings_language_changed, languageName)
                )
            )
        }
    }

    fun setAudioQuality(quality: AudioQuality) {
        val permission = accessControlManager.checkAudioQuality(quality, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            showQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage(permission.localizedWith(appLocaleManager).message))
            return
        }
        viewModelScope.launch {
            settingsRepository.setAudioQuality(quality)
            playbackController.setAudioQuality(quality)
            showQualityDialog.value = false
            val label = appLocaleManager.getString(quality.labelRes)
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(R.string.settings_stream_quality_updated, label)
                )
            )
        }
    }

    fun setDownloadAudioQuality(quality: AudioQuality) {
        val permission = accessControlManager.checkAudioQuality(quality, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            showDownloadQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage(permission.localizedWith(appLocaleManager).message))
            return
        }
        viewModelScope.launch {
            settingsRepository.setDownloadAudioQuality(quality)
            showDownloadQualityDialog.value = false
            val label = appLocaleManager.getString(quality.labelRes)
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(R.string.settings_download_quality_updated, label)
                )
            )
        }
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDataSaver(enabled)
            playbackController.setDataSaverEnabled(enabled)
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(
                        if (enabled) R.string.settings_data_saver_on_msg else R.string.settings_data_saver_off_msg
                    )
                )
            )
        }
    }

    fun setWifiOnlyDownload(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnlyDownload(enabled)
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        playbackController.setAutoplayEnabled(enabled)
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(autoplayEnabled = enabled) }
        }
    }

    fun setGaplessEnabled(enabled: Boolean) {
        val crossfadeSec = audioEngineHost.crossfadeController.config.value.crossfadeSeconds
        audioEngineHost.crossfadeController.updateSettings(crossfadeSec, enabled)
        playbackController.refreshPreparedNextTrack()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(gaplessEnabled = enabled) }
        }
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        audioEngineHost.replayGainController.setEnabled(enabled)
        audioEngineHost.refreshVolumeScale()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(replayGainEnabled = enabled) }
        }
    }

    fun selectEqPreset(preset: String) {
        audioEngineHost.equalizerController.selectPreset(preset)
        val enabled = audioEngineHost.equalizerController.state.value.enabled
        val encodedBands = audioEngineHost.equalizerController.encodeCurrentBandsJson()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { current ->
                current.copy(
                    equalizerEnabled = enabled,
                    eqPreset = preset,
                    eqBandsJson = encodedBands
                )
            }
            showEqPresetDialog.value = false
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(R.string.settings_eq_saved_msg, preset)
                )
            )
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        val gapless = audioEngineHost.crossfadeController.config.value.gaplessEnabled
        audioEngineHost.crossfadeController.updateSettings(clamped, gapless)
        playbackController.refreshPreparedNextTrack()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(crossfadeSeconds = clamped) }
        }
    }

    fun setAccountSecurityNotifications(enabled: Boolean) {
        updateNotificationGroup(accountSecurity = enabled, labelRes = R.string.settings_notif_account_title)
    }

    fun setNewReleaseNotifications(enabled: Boolean) {
        updateNotificationGroup(newReleases = enabled, labelRes = R.string.settings_notif_releases_title)
    }

    fun setPremiumNotifications(enabled: Boolean) {
        updateNotificationGroup(premiumUpdates = enabled, labelRes = R.string.settings_notif_premium_title)
    }

    fun setSystemNotifications(enabled: Boolean) {
        updateNotificationGroup(systemAnnouncements = enabled, labelRes = R.string.settings_notif_system_title)
    }

    private fun updateNotificationGroup(
        accountSecurity: Boolean? = null,
        newReleases: Boolean? = null,
        premiumUpdates: Boolean? = null,
        systemAnnouncements: Boolean? = null,
        labelRes: Int
    ) {
        viewModelScope.launch {
            settingsRepository.updateNotificationPreferences(
                accountSecurityEnabled = accountSecurity,
                newReleasesEnabled = newReleases,
                premiumUpdatesEnabled = premiumUpdates,
                systemAnnouncementsEnabled = systemAnnouncements
            )
            val enabledNow = accountSecurity ?: newReleases ?: premiumUpdates ?: systemAnnouncements ?: true
            val label = appLocaleManager.getString(labelRes)
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    appLocaleManager.getString(
                        if (enabledNow) R.string.settings_notif_enabled_msg else R.string.settings_notif_disabled_msg,
                        label
                    )
                )
            )
        }
    }

    fun signOut() = authRepository.signOut()

    fun setQualityDialogVisible(visible: Boolean) {
        showQualityDialog.value = visible
    }

    fun setDownloadQualityDialogVisible(visible: Boolean) {
        showDownloadQualityDialog.value = visible
    }

    fun setEqPresetDialogVisible(visible: Boolean) {
        showEqPresetDialog.value = visible
    }

    companion object {
        val EQ_PRESETS = EqualizerController.STANDARD_PRESETS
    }
}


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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.EqualizerController
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.database.NotificationPreferences
import ntu.ntth.grandsoniq.core.model.PlayerPreferences
import ntu.ntth.grandsoniq.core.notifications.FcmTokenManager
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
    private val fcmTokenManager: FcmTokenManager
) : ViewModel() {

    private data class NetworkPrefsBundle(
        val streamQuality: AudioQuality = AudioQuality.HIGH,
        val downloadQuality: AudioQuality = AudioQuality.HIGH,
        val dataSaver: Boolean = false,
        val wifiOnly: Boolean = true
    )

    private data class DialogVisibilityBundle(
        val streamQualityDialog: Boolean = false,
        val downloadQualityDialog: Boolean = false,
        val eqDialog: Boolean = false
    )

    private val showQualityDialog = MutableStateFlow(false)
    private val showDownloadQualityDialog = MutableStateFlow(false)
    private val showEqPresetDialog = MutableStateFlow(false)

    private val _events = MutableSharedFlow<SettingsUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            settingsRepository.syncFromCloud()
        }
    }

    private val networkPrefsFlow = combine(
        settingsRepository.audioQuality,
        settingsRepository.downloadAudioQuality,
        settingsRepository.dataSaver,
        settingsRepository.wifiOnlyDownload
    ) { streamQuality, downloadQuality, dataSaver, wifiOnly ->
        NetworkPrefsBundle(
            streamQuality = streamQuality,
            downloadQuality = downloadQuality,
            dataSaver = dataSaver,
            wifiOnly = wifiOnly
        )
    }

    private val dialogsFlow = combine(
        showQualityDialog,
        showDownloadQualityDialog,
        showEqPresetDialog
    ) { qDialog, dqDialog, eqDialog ->
        DialogVisibilityBundle(qDialog, dqDialog, eqDialog)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        networkPrefsFlow,
        settingsRepository.observePlayerPreferences(),
        authRepository.observeCurrentUser(),
        dialogsFlow,
        settingsRepository.notificationPreferences
    ) { netPrefs, playerPrefs: PlayerPreferences, user, dialogs, notifPrefs: NotificationPreferences ->
        SettingsUiState(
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
            userName = user?.displayName.orEmpty(),
            userEmail = user?.email.orEmpty(),
            showQualityDialog = dialogs.streamQualityDialog,
            showDownloadQualityDialog = dialogs.downloadQualityDialog,
            showEqPresetDialog = dialogs.eqDialog
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun setAudioQuality(quality: AudioQuality) {
        val permission = accessControlManager.checkAudioQuality(quality, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            showQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage(permission.message))
            return
        }
        viewModelScope.launch {
            settingsRepository.setAudioQuality(quality)
            playbackController.setAudioQuality(quality)
            showQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage("Chất lượng phát trực tuyến: ${quality.label}"))
        }
    }

    fun setDownloadAudioQuality(quality: AudioQuality) {
        val permission = accessControlManager.checkAudioQuality(quality, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            showDownloadQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage(permission.message))
            return
        }
        viewModelScope.launch {
            settingsRepository.setDownloadAudioQuality(quality)
            showDownloadQualityDialog.value = false
            _events.tryEmit(SettingsUiEvent.ShowMessage("Chất lượng tải về: ${quality.label}"))
        }
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDataSaver(enabled)
            playbackController.setDataSaverEnabled(enabled)
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    if (enabled) "Đã bật Tiết kiệm dữ liệu (phát trực tuyến 128 kbps)"
                    else "Đã tắt chế độ Tiết kiệm dữ liệu"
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
            _events.tryEmit(SettingsUiEvent.ShowMessage("Đã lưu Equalizer: $preset"))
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
        updateNotificationGroup(accountSecurity = enabled, label = "Tài khoản & Bảo mật")
    }

    fun setNewReleaseNotifications(enabled: Boolean) {
        updateNotificationGroup(newReleases = enabled, label = "Bài hát & Album mới")
    }

    fun setPremiumNotifications(enabled: Boolean) {
        updateNotificationGroup(premiumUpdates = enabled, label = "Gói Premium & Thanh toán")
    }

    fun setSystemNotifications(enabled: Boolean) {
        updateNotificationGroup(systemAnnouncements = enabled, label = "Thông báo hệ thống")
    }

    private fun updateNotificationGroup(
        accountSecurity: Boolean? = null,
        newReleases: Boolean? = null,
        premiumUpdates: Boolean? = null,
        systemAnnouncements: Boolean? = null,
        label: String
    ) {
        viewModelScope.launch {
            settingsRepository.updateNotificationPreferences(
                accountSecurityEnabled = accountSecurity,
                newReleasesEnabled = newReleases,
                premiumUpdatesEnabled = premiumUpdates,
                systemAnnouncementsEnabled = systemAnnouncements
            )
            val updated = settingsRepository.notificationPreferences.first()
            fcmTokenManager.syncNotificationPreferences(updated)
            val enabledNow = accountSecurity ?: newReleases ?: premiumUpdates ?: systemAnnouncements ?: true
            _events.tryEmit(
                SettingsUiEvent.ShowMessage(
                    if (enabledNow) "Đã bật thông báo: $label" else "Đã tắt thông báo: $label"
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


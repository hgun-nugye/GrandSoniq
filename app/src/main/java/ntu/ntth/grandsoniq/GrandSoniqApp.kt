package ntu.ntth.grandsoniq

import android.app.Application
import com.facebook.FacebookSdk
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.audio.SleepTimerManager
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.notifications.FollowedArtistReleaseMonitor
import ntu.ntth.grandsoniq.core.notifications.GrandSoniqNotificationManager
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepository
import ntu.ntth.grandsoniq.feature.player.service.AudioEngineHost
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import ntu.ntth.grandsoniq.integration.widget.WidgetSyncManager
import javax.inject.Inject

@HiltAndroidApp
class GrandSoniqApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Inject
    lateinit var widgetSyncManager: WidgetSyncManager

    @Inject
    lateinit var accessControlManager: AccessControlManager

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var playerRepository: PlayerRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var audioEngineHost: AudioEngineHost

    @Inject
    lateinit var sleepTimerManager: SleepTimerManager

    @Inject
    lateinit var notificationManager: GrandSoniqNotificationManager

    @Inject
    lateinit var followedArtistReleaseMonitor: FollowedArtistReleaseMonitor

    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        notificationManager.ensureNotificationChannels()
        val appId = getString(R.string.facebook_app_id).trim()
        val clientToken = getString(R.string.facebook_client_token).trim()
        if (
            appId.isNotBlank() &&
            appId != "YOUR_FACEBOOK_APP_ID" &&
            clientToken.isNotBlank() &&
            clientToken != "YOUR_FACEBOOK_CLIENT_TOKEN" &&
            !FacebookSdk.isInitialized()
        ) {
            runCatching {
                FacebookSdk.setApplicationId(appId)
                FacebookSdk.setClientToken(clientToken)
                FacebookSdk.sdkInitialize(applicationContext)
            }
        }
        playbackController.songPermissionGate = accessControlManager::checkCanPlaySong
        playbackController.skipPermissionGate = accessControlManager::tryConsumeSkip
        playbackController.previewLimitMsProvider = accessControlManager::currentPreviewLimitMs
        playbackController.onPreviewLimitReached = { limitMs ->
            val secs = (limitMs / 1_000L).coerceAtLeast(1L)
            accessControlManager.reportDenial(
                PermissionCheckResult.Denied(
                    reason = PermissionDenialReason.PREVIEW_LIMIT_REACHED,
                    message = "Bạn đã nghe hết ${secs} giây nghe thử ở chế độ Khách. Đăng nhập tài khoản Free hoặc Premium để nghe trọn bài."
                )
            )
        }
        playbackController.autoplayResolver = { seedSong, excludeIds ->
            playerRepository.findSimilarSongs(seedSong = seedSong, excludeIds = excludeIds)
        }
        playbackController.onPlaybackModesChanged = { repeatMode, isShuffle ->
            appScope.launch {
                settingsRepository.updatePlaybackModes(repeatMode.key, isShuffle)
            }
        }
        playbackController.onAutoplayChanged = { enabled ->
            appScope.launch {
                settingsRepository.updatePlayerPreferences { it.copy(autoplayEnabled = enabled) }
            }
        }
        appScope.launch(Dispatchers.IO) {
            val prefs = runCatching { settingsRepository.observePlayerPreferences().first() }.getOrNull()
            val quality = runCatching { settingsRepository.audioQuality.first() }.getOrNull()
            val dataSaver = runCatching { settingsRepository.dataSaver.first() }.getOrDefault(false)
            if (prefs != null || quality != null) {
                playbackController.restorePlaybackPreferences(
                    repeatModeKey = prefs?.repeatMode ?: "off",
                    isShuffle = prefs?.isShuffle ?: false,
                    autoplayEnabled = prefs?.autoplayEnabled ?: true,
                    audioQuality = quality ?: ntu.ntth.grandsoniq.core.audio.AudioQuality.HIGH,
                    dataSaverEnabled = dataSaver
                )
            }
            settingsRepository.syncFromCloud()
            runCatching { settingsRepository.audioQuality.first() }.getOrNull()?.let { syncedQuality ->
                if (syncedQuality != quality) {
                    playbackController.setAudioQuality(syncedQuality)
                }
            }
            val syncedDataSaver = runCatching { settingsRepository.dataSaver.first() }.getOrDefault(dataSaver)
            if (syncedDataSaver != dataSaver) {
                playbackController.setDataSaverEnabled(syncedDataSaver)
            }
            if (prefs != null) {
                audioEngineHost.equalizerController.restorePreferences(
                    enabled = prefs.equalizerEnabled,
                    presetName = prefs.eqPreset,
                    bandsJson = prefs.eqBandsJson
                )
                audioEngineHost.crossfadeController.updateSettings(
                    crossfadeSeconds = prefs.crossfadeSeconds,
                    gaplessEnabled = prefs.gaplessEnabled
                )
                audioEngineHost.replayGainController.setEnabled(prefs.replayGainEnabled)
                val endMs = prefs.sleepTimerEndMs
                if (endMs != null && endMs <= System.currentTimeMillis()) {
                    settingsRepository.updatePlayerPreferences { it.copy(sleepTimerEndMs = null) }
                }
            }
        }
        appScope.launch {
            settingsRepository.dataSaver
                .distinctUntilChanged()
                .collect { enabled ->
                    playbackController.setDataSaverEnabled(enabled)
                }
        }
        appScope.launch {
            sleepTimerManager.timerElapsed.collect {
                settingsRepository.updatePlayerPreferences { it.copy(sleepTimerEndMs = null) }
            }
        }
        widgetSyncManager.startObserving()
        followedArtistReleaseMonitor.startObserving()
    }
}

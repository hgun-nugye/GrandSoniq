package ntu.ntth.grandsoniq.feature.settings.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.database.NotificationPreferences
import ntu.ntth.grandsoniq.core.database.UserPreferences
import ntu.ntth.grandsoniq.core.database.dao.PlaybackCacheDao
import ntu.ntth.grandsoniq.core.database.dao.PlayerPreferencesDao
import ntu.ntth.grandsoniq.core.database.mapper.toDomain
import ntu.ntth.grandsoniq.core.database.mapper.toEntity
import ntu.ntth.grandsoniq.core.model.PlayerPreferences
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.UserSettingsFields
import ntu.ntth.grandsoniq.core.network.toUserSettingsSafe
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsRepository {
    val audioQuality: Flow<AudioQuality>
    val downloadAudioQuality: Flow<AudioQuality>
    val wifiOnlyDownload: Flow<Boolean>
    val dataSaver: Flow<Boolean>
    val darkModeEnabled: Flow<Boolean>
    val privateListeningEnabled: Flow<Boolean>
    val hideFriendsWidgetOnLockScreen: Flow<Boolean>
    val notificationPreferences: Flow<NotificationPreferences>

    fun observePlayerPreferences(): Flow<PlayerPreferences>
    fun observeHasPlaybackCache(): Flow<Boolean>
    suspend fun setAudioQuality(quality: AudioQuality)
    suspend fun setDownloadAudioQuality(quality: AudioQuality)
    suspend fun setWifiOnlyDownload(enabled: Boolean)
    suspend fun setDataSaver(enabled: Boolean)
    suspend fun setDarkMode(enabled: Boolean)
    suspend fun setPrivateListening(enabled: Boolean)
    suspend fun setHideFriendsWidgetOnLockScreen(enabled: Boolean)
    suspend fun updateNotificationPreferences(
        accountSecurityEnabled: Boolean? = null,
        newReleasesEnabled: Boolean? = null,
        premiumUpdatesEnabled: Boolean? = null,
        systemAnnouncementsEnabled: Boolean? = null
    )
    suspend fun savePlayerPreferences(preferences: PlayerPreferences)
    suspend fun updatePlayerPreferences(transform: (PlayerPreferences) -> PlayerPreferences)
    suspend fun updatePlaybackModes(repeatMode: String, isShuffle: Boolean)
    suspend fun clearPlaybackCache()
    suspend fun syncFromCloud()
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val userPreferences: UserPreferences,
    private val playerPreferencesDao: PlayerPreferencesDao,
    private val playbackCacheDao: PlaybackCacheDao,
    private val firestore: FirebaseFirestore,
    private val firebaseAuth: FirebaseAuth
) : SettingsRepository {

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudSyncMutex = Mutex()
    @Volatile
    private var lastSyncedUid: String? = null

    init {
        firebaseAuth.addAuthStateListener { auth ->
            val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            if (uid == null) {
                lastSyncedUid = null
            } else if (uid != lastSyncedUid) {
                syncScope.launch {
                    syncFromCloudInternal(uid)
                }
            }
        }
    }

    override val audioQuality: Flow<AudioQuality> =
        userPreferences.audioQualityKey.map { AudioQuality.fromKey(it) }

    override val downloadAudioQuality: Flow<AudioQuality> =
        userPreferences.downloadAudioQualityKey.map { AudioQuality.fromKey(it) }

    override val wifiOnlyDownload: Flow<Boolean> = userPreferences.wifiOnlyDownload
    override val dataSaver: Flow<Boolean> = userPreferences.dataSaver
    override val darkModeEnabled: Flow<Boolean> = userPreferences.darkModeEnabled
    override val privateListeningEnabled: Flow<Boolean> = userPreferences.privateListeningEnabled
    override val hideFriendsWidgetOnLockScreen: Flow<Boolean> = userPreferences.hideFriendsWidgetOnLockScreen
    override val notificationPreferences: Flow<NotificationPreferences> = userPreferences.notificationPreferences

    override fun observePlayerPreferences(): Flow<PlayerPreferences> =
        playerPreferencesDao.observePreferences().map { it?.toDomain() ?: PlayerPreferences() }

    override fun observeHasPlaybackCache(): Flow<Boolean> =
        playbackCacheDao.observeCache().map { cache -> cache != null && cache.lastSongId.isNotBlank() }

    override suspend fun setAudioQuality(quality: AudioQuality) {
        userPreferences.updatePlaybackSettings(audioQuality = quality.key)
        pushLocalCloudSettings()
    }

    override suspend fun setDownloadAudioQuality(quality: AudioQuality) {
        userPreferences.updatePlaybackSettings(downloadAudioQuality = quality.key)
    }

    override suspend fun setWifiOnlyDownload(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(wifiOnlyDownload = enabled)
        pushLocalCloudSettings()
    }

    override suspend fun setDataSaver(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(dataSaver = enabled)
        pushLocalCloudSettings()
    }

    override suspend fun setDarkMode(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(darkMode = enabled)
    }

    override suspend fun setPrivateListening(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(privateListening = enabled)
    }

    override suspend fun setHideFriendsWidgetOnLockScreen(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(hideFriendsWidgetOnLockScreen = enabled)
    }

    override suspend fun updateNotificationPreferences(
        accountSecurityEnabled: Boolean?,
        newReleasesEnabled: Boolean?,
        premiumUpdatesEnabled: Boolean?,
        systemAnnouncementsEnabled: Boolean?
    ) {
        userPreferences.updateNotificationSettings(
            accountSecurityEnabled = accountSecurityEnabled,
            newReleasesEnabled = newReleasesEnabled,
            premiumUpdatesEnabled = premiumUpdatesEnabled,
            systemAnnouncementsEnabled = systemAnnouncementsEnabled
        )
        pushLocalCloudSettings()
    }

    override suspend fun savePlayerPreferences(preferences: PlayerPreferences) {
        withContext(Dispatchers.IO) {
            playerPreferencesDao.savePreferences(preferences.toEntity())
        }
    }

    override suspend fun updatePlayerPreferences(transform: (PlayerPreferences) -> PlayerPreferences) {
        withContext(Dispatchers.IO) {
            val current = playerPreferencesDao.getPreferences()?.toDomain() ?: PlayerPreferences()
            playerPreferencesDao.savePreferences(transform(current).toEntity())
        }
    }

    override suspend fun updatePlaybackModes(repeatMode: String, isShuffle: Boolean) {
        updatePlayerPreferences { current ->
            current.copy(repeatMode = repeatMode, isShuffle = isShuffle)
        }
    }

    override suspend fun clearPlaybackCache() {
        withContext(Dispatchers.IO) {
            playbackCacheDao.clear()
        }
    }

    override suspend fun syncFromCloud() {
        val uid = firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return
        syncFromCloudInternal(uid)
    }

    private suspend fun syncFromCloudInternal(uid: String) {
        runCatching {
            cloudSyncMutex.withLock {
                val docRef = firestore.collection(Collections.USER_SETTINGS).document(uid)
                val snapshot = docRef.get().await()
                if (snapshot.exists()) {
                    val cloud = snapshot.toUserSettingsSafe() ?: return@withLock
                    userPreferences.applyCloudUserSettings(
                        audioQuality = AudioQuality.fromKey(cloud.audioQuality).key,
                        wifiOnlyDownload = cloud.wifiOnlyDownload,
                        dataSaver = cloud.dataSaver,
                        notifAccountSecurity = cloud.notifAccountSecurity,
                        notifNewReleases = cloud.notifNewReleases,
                        notifPremiumUpdates = cloud.notifPremiumUpdates,
                        notifSystemAnnouncements = cloud.notifSystemAnnouncements
                    )
                } else {
                    docRef.set(buildCurrentCloudPayload(uid), SetOptions.merge()).await()
                }
                lastSyncedUid = uid
            }
        }
    }

    private suspend fun pushLocalCloudSettings() {
        val uid = firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            cloudSyncMutex.withLock {
                firestore.collection(Collections.USER_SETTINGS)
                    .document(uid)
                    .set(buildCurrentCloudPayload(uid), SetOptions.merge())
                    .await()
                lastSyncedUid = uid
            }
        }
    }

    private suspend fun buildCurrentCloudPayload(uid: String): Map<String, Any> {
        val quality = AudioQuality.fromKey(userPreferences.audioQualityKey.first())
        val wifiOnly = userPreferences.wifiOnlyDownload.first()
        val dataSaver = userPreferences.dataSaver.first()
        val notifications = userPreferences.notificationPreferences.first()
        return buildUserSettingsCloudMap(
            uid = uid,
            audioQuality = quality,
            wifiOnlyDownload = wifiOnly,
            dataSaver = dataSaver,
            notifications = notifications,
            updatedAtValue = FieldValue.serverTimestamp()
        )
    }
}

internal fun buildUserSettingsCloudMap(
    uid: String,
    audioQuality: AudioQuality,
    wifiOnlyDownload: Boolean,
    dataSaver: Boolean,
    notifications: NotificationPreferences,
    updatedAtValue: Any
): Map<String, Any> = mapOf(
    UserSettingsFields.USER_ID to uid,
    UserSettingsFields.AUDIO_QUALITY to audioQuality.key,
    UserSettingsFields.WIFI_ONLY_DOWNLOAD to wifiOnlyDownload,
    UserSettingsFields.DATA_SAVER to dataSaver,
    UserSettingsFields.NOTIF_ACCOUNT_SECURITY to notifications.accountSecurityEnabled,
    UserSettingsFields.NOTIF_NEW_RELEASES to notifications.newReleasesEnabled,
    UserSettingsFields.NOTIF_PREMIUM_UPDATES to notifications.premiumUpdatesEnabled,
    UserSettingsFields.NOTIF_SYSTEM_ANNOUNCEMENTS to notifications.systemAnnouncementsEnabled,
    UserSettingsFields.UPDATED_AT to updatedAtValue
)

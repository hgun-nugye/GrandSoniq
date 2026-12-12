package ntu.ntth.grandsoniq.feature.settings.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.database.NotificationPreferences
import ntu.ntth.grandsoniq.core.database.UserPreferences
import ntu.ntth.grandsoniq.core.database.dao.PlaybackCacheDao
import ntu.ntth.grandsoniq.core.database.dao.PlayerPreferencesDao
import ntu.ntth.grandsoniq.core.database.mapper.toDomain
import ntu.ntth.grandsoniq.core.database.mapper.toEntity
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.PlayerPreferences
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsRepository {
    val language: StateFlow<AppLanguage>
    val audioQuality: Flow<AudioQuality>
    val downloadAudioQuality: Flow<AudioQuality>
    val wifiOnlyDownload: Flow<Boolean>
    val dataSaver: Flow<Boolean>
    val darkModeEnabled: Flow<Boolean>
    val privateListeningEnabled: Flow<Boolean>
    val hideFriendsWidgetOnLockScreen: Flow<Boolean>
    val notificationPreferences: Flow<NotificationPreferences>

    suspend fun initializeLanguage(): AppLanguage
    suspend fun setLanguage(language: AppLanguage)
    suspend fun syncLanguageForSignedInUser(uid: String)
    fun stopRemoteLanguageSync()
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
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val userPreferences: UserPreferences,
    private val playerPreferencesDao: PlayerPreferencesDao,
    private val playbackCacheDao: PlaybackCacheDao,
    private val firebaseAuth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val appLocaleManager: AppLocaleManager
) : SettingsRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var remoteSettingsListener: ListenerRegistration? = null
    private var syncedUid: String? = null

    override val language: StateFlow<AppLanguage> = appLocaleManager.currentLanguage

    override suspend fun initializeLanguage(): AppLanguage =
        appLocaleManager.initializeFromStorage()

    override suspend fun setLanguage(language: AppLanguage) {
        appLocaleManager.setLanguage(language)
        val uid = firebaseAuth.currentUser?.uid?.trim().orEmpty()
        if (uid.isNotBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    firestore.collection(COLLECTION_USER_SETTINGS)
                        .document(uid)
                        .set(
                            mapOf(
                                "user_id" to uid,
                                "language_code" to language.code,
                                "updated_at" to FieldValue.serverTimestamp()
                            ),
                            SetOptions.merge()
                        )
                        .await()
                }
            }
        }
    }

    override suspend fun syncLanguageForSignedInUser(uid: String) {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) {
            stopRemoteLanguageSync()
            return
        }
        appLocaleManager.initializeFromStorage()
        withContext(Dispatchers.IO) {
            val docRef = firestore.collection(COLLECTION_USER_SETTINGS).document(cleanUid)
            val snapshot = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                ?: runCatching { docRef.get(Source.DEFAULT).await() }.getOrNull()
            val remoteCode = snapshot?.getString("language_code")
                ?: snapshot?.getString("languageCode")
            val remoteLanguage = AppLanguage.fromCodeOrNull(remoteCode)

            if (remoteLanguage != null) {
                // Tài khoản đã có ngôn ngữ lưu trên Firebase -> ưu tiên đồng bộ về thiết bị này.
                if (remoteLanguage != appLocaleManager.currentLanguageValue()) {
                    appLocaleManager.setLanguage(remoteLanguage)
                }
            } else {
                // Tài khoản mới hoặc tài khoản cũ chưa có language_code -> bổ sung mặc định mà không ghi đè cài đặt cũ.
                val localLanguage = appLocaleManager.currentLanguageValue()
                runCatching {
                    docRef.set(
                        mapOf(
                            "user_id" to cleanUid,
                            "language_code" to localLanguage.code,
                            "updated_at" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }
            }

            if (syncedUid != cleanUid || remoteSettingsListener == null) {
                remoteSettingsListener?.remove()
                syncedUid = cleanUid
                remoteSettingsListener = docRef.addSnapshotListener { snap, _ ->
                    if (snap == null || !snap.exists() || snap.metadata.hasPendingWrites()) {
                        return@addSnapshotListener
                    }
                    val code = snap.getString("language_code") ?: snap.getString("languageCode")
                    val latestRemote = AppLanguage.fromCodeOrNull(code) ?: return@addSnapshotListener
                    if (latestRemote != appLocaleManager.currentLanguageValue()) {
                        appLocaleManager.applyInMemory(latestRemote)
                        repoScope.launch {
                            userPreferences.setLanguageCode(latestRemote.code)
                        }
                    }
                }
            }
        }
    }

    override fun stopRemoteLanguageSync() {
        remoteSettingsListener?.remove()
        remoteSettingsListener = null
        syncedUid = null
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
    }

    override suspend fun setDownloadAudioQuality(quality: AudioQuality) {
        userPreferences.updatePlaybackSettings(downloadAudioQuality = quality.key)
    }

    override suspend fun setWifiOnlyDownload(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(wifiOnlyDownload = enabled)
    }

    override suspend fun setDataSaver(enabled: Boolean) {
        userPreferences.updatePlaybackSettings(dataSaver = enabled)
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

    private companion object {
        const val COLLECTION_USER_SETTINGS = "user_settings"
    }
}

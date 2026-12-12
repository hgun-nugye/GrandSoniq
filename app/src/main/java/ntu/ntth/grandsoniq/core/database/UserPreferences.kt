package ntu.ntth.grandsoniq.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import javax.inject.Inject
import javax.inject.Singleton

internal val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "grandsoniq_user_preferences"
)

@Singleton
class UserPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val dataStore = context.userPrefsDataStore

    val localMusicPermissionDenied: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_LOCAL_MUSIC_PERMISSION_DENIED] ?: false
    }

    val localMusicPromptAsked: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_LOCAL_MUSIC_PROMPT_ASKED] ?: false
    }

    val audioQualityKey: Flow<String> = dataStore.data.map { prefs ->
        prefs[KEY_AUDIO_QUALITY] ?: "high"
    }

    val downloadAudioQualityKey: Flow<String> = dataStore.data.map { prefs ->
        prefs[KEY_DOWNLOAD_AUDIO_QUALITY] ?: prefs[KEY_AUDIO_QUALITY] ?: "high"
    }

    val wifiOnlyDownload: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_WIFI_ONLY_DOWNLOAD] ?: true
    }

    val dataSaver: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_DATA_SAVER] ?: false
    }

    val darkModeEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_DARK_MODE] ?: true
    }

    val privateListeningEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_PRIVATE_LISTENING] ?: false
    }

    val hideFriendsWidgetOnLockScreen: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_HIDE_FRIENDS_LOCK_SCREEN] ?: true
    }

    val notificationPreferences: Flow<NotificationPreferences> = dataStore.data.map { prefs ->
        NotificationPreferences(
            accountSecurityEnabled = prefs[KEY_NOTIF_ACCOUNT_SECURITY] ?: true,
            newReleasesEnabled = prefs[KEY_NOTIF_NEW_RELEASES] ?: true,
            premiumUpdatesEnabled = prefs[KEY_NOTIF_PREMIUM] ?: true,
            systemAnnouncementsEnabled = prefs[KEY_NOTIF_SYSTEM] ?: true
        )
    }

    val languageCode: Flow<String?> = dataStore.data.map { prefs ->
        prefs[KEY_LANGUAGE_CODE]
    }

    suspend fun getOrInitializeLanguageCode(detectedDefault: String): String {
        var resolved = AppLanguage.fromCode(detectedDefault).code
        dataStore.edit { prefs ->
            val existing = AppLanguage.fromCodeOrNull(prefs[KEY_LANGUAGE_CODE])
            if (existing != null) {
                resolved = existing.code
            } else {
                prefs[KEY_LANGUAGE_CODE] = resolved
            }
        }
        return resolved
    }

    suspend fun setLanguageCode(code: String) {
        val normalized = AppLanguage.fromCode(code).code
        dataStore.edit { prefs ->
            prefs[KEY_LANGUAGE_CODE] = normalized
        }
    }

    suspend fun updateNotificationSettings(
        accountSecurityEnabled: Boolean? = null,
        newReleasesEnabled: Boolean? = null,
        premiumUpdatesEnabled: Boolean? = null,
        systemAnnouncementsEnabled: Boolean? = null
    ) {
        dataStore.edit { prefs ->
            accountSecurityEnabled?.let { prefs[KEY_NOTIF_ACCOUNT_SECURITY] = it }
            newReleasesEnabled?.let { prefs[KEY_NOTIF_NEW_RELEASES] = it }
            premiumUpdatesEnabled?.let { prefs[KEY_NOTIF_PREMIUM] = it }
            systemAnnouncementsEnabled?.let { prefs[KEY_NOTIF_SYSTEM] = it }
        }
    }

    suspend fun setLocalMusicPermissionDenied(denied: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOCAL_MUSIC_PERMISSION_DENIED] = denied
            prefs[KEY_LOCAL_MUSIC_PROMPT_ASKED] = true
        }
    }

    suspend fun markLocalMusicPromptAsked() {
        dataStore.edit { prefs ->
            prefs[KEY_LOCAL_MUSIC_PROMPT_ASKED] = true
        }
    }

    suspend fun updatePlaybackSettings(
        audioQuality: String? = null,
        downloadAudioQuality: String? = null,
        wifiOnlyDownload: Boolean? = null,
        dataSaver: Boolean? = null,
        darkMode: Boolean? = null,
        privateListening: Boolean? = null,
        hideFriendsWidgetOnLockScreen: Boolean? = null
    ) {
        dataStore.edit { prefs ->
            audioQuality?.let { prefs[KEY_AUDIO_QUALITY] = it }
            downloadAudioQuality?.let { prefs[KEY_DOWNLOAD_AUDIO_QUALITY] = it }
            wifiOnlyDownload?.let { prefs[KEY_WIFI_ONLY_DOWNLOAD] = it }
            dataSaver?.let { prefs[KEY_DATA_SAVER] = it }
            darkMode?.let { prefs[KEY_DARK_MODE] = it }
            privateListening?.let { prefs[KEY_PRIVATE_LISTENING] = it }
            hideFriendsWidgetOnLockScreen?.let { prefs[KEY_HIDE_FRIENDS_LOCK_SCREEN] = it }
        }
    }

    companion object {
        private val KEY_LOCAL_MUSIC_PERMISSION_DENIED =
            booleanPreferencesKey("local_music_permission_denied")
        private val KEY_LOCAL_MUSIC_PROMPT_ASKED =
            booleanPreferencesKey("local_music_prompt_asked")
        private val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_DOWNLOAD_AUDIO_QUALITY = stringPreferencesKey("download_audio_quality")
        private val KEY_WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("wifi_only_download")
        private val KEY_DATA_SAVER = booleanPreferencesKey("data_saver")
        private val KEY_DARK_MODE = booleanPreferencesKey("dark_mode")
        private val KEY_PRIVATE_LISTENING = booleanPreferencesKey("private_listening")
        private val KEY_HIDE_FRIENDS_LOCK_SCREEN =
            booleanPreferencesKey("hide_friends_widget_on_lock_screen")
        private val KEY_NOTIF_ACCOUNT_SECURITY =
            booleanPreferencesKey("notif_account_security_enabled")
        private val KEY_NOTIF_NEW_RELEASES =
            booleanPreferencesKey("notif_new_releases_enabled")
        private val KEY_NOTIF_PREMIUM =
            booleanPreferencesKey("notif_premium_enabled")
        private val KEY_NOTIF_SYSTEM =
            booleanPreferencesKey("notif_system_enabled")
        private val KEY_LANGUAGE_CODE =
            stringPreferencesKey("language_code")
    }
}

data class NotificationPreferences(
    val accountSecurityEnabled: Boolean = true,
    val newReleasesEnabled: Boolean = true,
    val premiumUpdatesEnabled: Boolean = true,
    val systemAnnouncementsEnabled: Boolean = true
)

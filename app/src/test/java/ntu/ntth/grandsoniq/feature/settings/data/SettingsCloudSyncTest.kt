package ntu.ntth.grandsoniq.feature.settings.data

import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.database.NotificationPreferences
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.UserSettingsFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsCloudSyncTest {

    @Test
    fun `buildUserSettingsCloudMap produces exact 9 snake_case fields for table 03`() {
        val payload = buildUserSettingsCloudMap(
            uid = "user_01",
            audioQuality = AudioQuality.LOSSLESS,
            wifiOnlyDownload = false,
            dataSaver = true,
            notifications = NotificationPreferences(
                accountSecurityEnabled = true,
                newReleasesEnabled = false,
                premiumUpdatesEnabled = true,
                systemAnnouncementsEnabled = false
            ),
            updatedAtValue = 1_700_000_000_000L
        )

        assertEquals(9, payload.size)
        assertEquals("user_01", payload[UserSettingsFields.USER_ID])
        assertEquals("lossless", payload[UserSettingsFields.AUDIO_QUALITY])
        assertEquals(false, payload[UserSettingsFields.WIFI_ONLY_DOWNLOAD])
        assertEquals(true, payload[UserSettingsFields.DATA_SAVER])
        assertEquals(true, payload[UserSettingsFields.NOTIF_ACCOUNT_SECURITY])
        assertEquals(false, payload[UserSettingsFields.NOTIF_NEW_RELEASES])
        assertEquals(true, payload[UserSettingsFields.NOTIF_PREMIUM_UPDATES])
        assertEquals(false, payload[UserSettingsFields.NOTIF_SYSTEM_ANNOUNCEMENTS])
        assertEquals(1_700_000_000_000L, payload[UserSettingsFields.UPDATED_AT])

        // Local-only device settings must stay out of Firestore table 03.
        assertFalse(payload.containsKey("dark_mode"))
        assertFalse(payload.containsKey("download_audio_quality"))
        assertFalse(payload.containsKey("private_listening"))
        assertFalse(payload.containsKey("hide_friends_widget_on_lock_screen"))
    }
}

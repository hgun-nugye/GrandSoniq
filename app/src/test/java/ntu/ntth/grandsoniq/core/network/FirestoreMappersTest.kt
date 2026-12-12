package ntu.ntth.grandsoniq.core.network

import com.google.firebase.Timestamp
import ntu.ntth.grandsoniq.core.auth.AdminRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class FirestoreMappersTest {

    @Test
    fun `toEpochMillis handles Timestamp Date Long and null safely`() {
        val ts = Timestamp(1_700_000_000L, 500_000_000)
        assertEquals(1_700_000_000_500L, ts.toEpochMillis())

        val date = Date(1_700_000_123_000L)
        assertEquals(1_700_000_123_000L, date.toEpochMillis())

        assertEquals(123456L, 123456L.toEpochMillis())
        assertEquals(0L, null.toEpochMillis())
        assertNull(null.toEpochMillisOrNull())
    }

    @Test
    fun `mapToSong converts Firestore Timestamp and nested audioUrls without crashing`() {
        val ts = Timestamp(1_732_600_000L, 0)
        val raw = mapOf(
            "title" to "Bài Hát Mẫu",
            "artistName" to "Nghệ sĩ Mẫu",
            "audioUrl" to "https://example.com/song.mp3",
            "audioUrls" to mapOf(
                "normal" to "https://example.com/normal.mp3",
                "high" to "https://example.com/high.mp3",
                "lossless" to ""
            ),
            "duration" to 210_000L,
            "createdAt" to ts
        )

        val song = mapToSong(docId = "song_001", data = raw)

        assertEquals("song_001", song.id)
        assertEquals("Bài Hát Mẫu", song.title)
        assertEquals("https://example.com/high.mp3", song.audioUrls.high)
        assertEquals(210_000L, song.duration)
        assertEquals(1_732_600_000_000L, song.createdAt)
    }

    @Test
    fun `mapToSong supports multiple artistIds artistNames and playlistIds`() {
        val raw = mapOf(
            "title" to "Bản Song Ca",
            "artistIds" to listOf("art_001", "art_002"),
            "artistNames" to listOf("An Nhiên", "Hải Nam"),
            "playlistIds" to listOf("pl_001", "pl_002")
        )

        val song = mapToSong(docId = "song_collab", data = raw)

        assertEquals("art_001", song.artistId)
        assertEquals(listOf("art_001", "art_002"), song.artistIds)
        assertEquals("An Nhiên, Hải Nam", song.artistName)
        assertEquals(listOf("An Nhiên", "Hải Nam"), song.artistNames)
        assertEquals(listOf("pl_001", "pl_002"), song.playlistIds)
    }

    @Test
    fun `mapToUser converts Timestamp and nested settings with safe defaults`() {
        val created = Timestamp(1_732_600_000L, 250_000_000)
        val raw = mapOf(
            "displayName" to "Nguyễn Văn A",
            "email" to "demo@grandsoniq.app",
            "favoriteSongIds" to listOf("song_001"),
            "premiumUntil" to null,
            "settings" to mapOf(
                "audioQuality" to "lossless",
                "wifiOnlyDownload" to false
            ),
            "createdAt" to created
        )

        val user = mapToUser(docId = "user_demo_01", data = raw)

        assertEquals("user_demo_01", user.uid)
        assertNull(user.premiumUntil)
        assertEquals("lossless", user.settings.audioQuality)
        assertEquals(false, user.settings.wifiOnlyDownload)
        assertEquals(false, user.settings.dataSaver)
        assertEquals(1_732_600_000_250L, user.createdAt)
    }

    @Test
    fun `mapToUser parses listeningTier, valid user_roles keys, and accountStatus ignoring invalid artist role`() {
        val raw = mapOf(
            "display_name" to "Publisher Demo",
            "listening_tier" to "premium",
            "roles" to listOf("artist", "publisher", "editor", "user"),
            "account_status" to "locked",
            "lock_reason" to "Vi phạm"
        )

        val user = mapToUser(docId = "u_role_01", data = raw)

        assertEquals("premium", user.listeningTier)
        assertEquals(listOf(AdminRole.PUBLISHER, AdminRole.EDITOR), user.adminRoles)
        assertEquals("locked", user.accountStatus)
        assertEquals("Vi phạm", user.lockReason)
    }

    @Test
    fun `mapToPublisher and mapToSong map publisher_id and moderation_status safely`() {
        val pub = mapToPublisher(
            docId = "pub_grandsoniq",
            data = mapOf(
                "name" to "GrandSoniq Music",
                "representative_uid" to "uid_rep_01",
                "is_verified" to true,
                "status" to "active"
            )
        )
        assertEquals("pub_grandsoniq", pub.id)
        assertEquals("uid_rep_01", pub.representativeUid)
        assertEquals(true, pub.isActive)

        val pendingSong = mapToSong(
            docId = "song_pending_01",
            data = mapOf(
                "title" to "Bài Chờ Duyệt",
                "publisher_id" to "pub_grandsoniq",
                "moderation_status" to "pending",
                "submitted_by_uid" to "uid_rep_01"
            )
        )
        assertEquals("pub_grandsoniq", pendingSong.publisherId)
        assertEquals(ntu.ntth.grandsoniq.core.model.ModerationStatus.PENDING, pendingSong.moderationStatus)
        assertEquals("uid_rep_01", pendingSong.submittedByUid)
        assertEquals(false, pendingSong.isPubliclyApproved)
    }

    @Test
    fun `normalized user fields supersede stale legacy Premium values`() {
        val user = mapToUser("uid", mapOf(
            "display_name" to "Tên mới",
            "displayName" to "Tên cũ",
            "listening_tier" to "free",
            "listeningTier" to "premium",
            "isPremium" to true,
            "premium_until" to null,
            "premiumUntil" to 2_000L,
            "account_status" to "locked"
        ))
        assertEquals("Tên mới", user.displayName)
        assertEquals(false, user.isPremium)
        assertEquals("free", user.listeningTier)
        assertNull(user.premiumUntil)
        assertEquals("locked", user.accountStatus)

        val renewed = mapToUser("uid", mapOf(
            "listening_tier" to "premium",
            "premium_until" to Timestamp(3_000L, 0)
        ))
        assertEquals(true, renewed.isPremium)
        assertEquals(3_000_000L, renewed.premiumUntil)
    }

    @Test
    fun `maps normalized subscription and its originating order`() {
        val subscription = mapToSubscription("sub-id", mapOf(
            "user_id" to "uid",
            "order_id" to "order-id",
            "amount" to 29_000L,
            "status" to "cancelled",
            "start_date" to Timestamp(1_000L, 0),
            "end_date" to Timestamp(3_000L, 0),
            "cancelled_at" to Timestamp(2_000L, 0),
            "cancellation_reason" to "admin"
        ))
        assertEquals("sub-id", subscription.id)
        assertEquals("uid", subscription.userId)
        assertEquals("order-id", subscription.orderId)
        assertEquals(1_000_000L, subscription.startDate)
        assertEquals(3_000_000L, subscription.endDate)
        assertEquals(2_000_000L, subscription.cancelledAt)
        assertEquals("admin", subscription.cancellationReason)
    }

    @Test
    fun `mapToPlaylist parses memberRoles version updatedAt and lastEditedBy safely`() {
        val updatedTs = Timestamp(1_732_700_000L, 0)
        val raw = mapOf(
            "name" to "Nhạc cùng bạn bè",
            "ownerId" to "owner_1",
            "ownerName" to "Minh Anh",
            "songIds" to listOf("s1", "s2"),
            "isPublic" to false,
            "isCollaborative" to true,
            "collaboratorIds" to listOf("editor_1", "viewer_1"),
            "memberRoles" to mapOf(
                "editor_1" to "editor",
                "viewer_1" to "viewer"
            ),
            "version" to 4L,
            "updatedAt" to updatedTs,
            "lastEditedBy" to "editor_1"
        )

        val playlist = mapToPlaylist(docId = "pl_collab", data = raw)

        assertEquals("pl_collab", playlist.id)
        assertEquals(mapOf("editor_1" to "editor", "viewer_1" to "viewer"), playlist.memberRoles)
        assertEquals(4L, playlist.version)
        assertEquals(1_732_700_000_000L, playlist.updatedAt)
        assertEquals("editor_1", playlist.lastEditedBy)
        assertEquals(listOf("s1", "s2"), playlist.songIds)
    }

    @Test
    fun `mapToUserSettings parses language_code while preserving legacy fields`() {
        val enSettings = mapToUserSettings(
            mapOf(
                "language_code" to "en",
                "audio_quality" to "lossless",
                "wifi_only_download" to false,
                "data_saver" to true,
                "notif_new_releases" to false
            )
        )
        assertEquals("en", enSettings.languageCode)
        assertEquals("lossless", enSettings.audioQuality)
        assertEquals(false, enSettings.wifiOnlyDownload)
        assertEquals(true, enSettings.dataSaver)
        assertEquals(false, enSettings.notifNewReleases)

        val fallbackSettings = mapToUserSettings(
            mapOf(
                "audio_quality" to "high"
            )
        )
        assertEquals("vi", fallbackSettings.languageCode)
        assertEquals("high", fallbackSettings.audioQuality)
    }
}

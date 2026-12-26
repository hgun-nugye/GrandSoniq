package ntu.ntth.grandsoniq.core.auth

import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessControlTest {

    private val nowMs = 1_800_000_000_000L
    private val customConfig = TierQuotaConfig(
        guestPreviewSeconds = 30,
        freePreviewSeconds = 30,
        premiumPreviewSeconds = 0,
        freeDailySkipLimit = 6,
        freeDailyAiPlaylistLimit = 2,
        premiumDailyAiPlaylistLimit = 50,
        freeCanJoinLiveJam = true,
        freeCanCreateLiveJam = false,
        freeCanUseMusicDna = false,
        freeCanMultiDeviceSync = false
    )

    private fun activePublisher(id: String = "pub_001", repUid: String = "u_pub_01") = Publisher(
        id = id,
        name = "GrandSoniq Music",
        representativeUid = repUid,
        isVerified = true,
        status = PublisherStatus.ACTIVE
    )

    private fun suspendedPublisher(id: String = "pub_susp", repUid: String = "u_pub_01") = Publisher(
        id = id,
        name = "Suspended Records",
        representativeUid = repUid,
        isVerified = false,
        status = PublisherStatus.SUSPENDED
    )

    @Test
    fun `guest can browse catalog and preview 30s only without library, download, or social`() {
        assertEquals(ListeningTier.GUEST, PermissionChecker.resolveEffectiveTier(null, nowMs))
        assertEquals(30_000L, PermissionChecker.resolvePreviewLimitMs(null, customConfig, nowMs))
        assertTrue(PermissionChecker.check(null, AppPermission.BROWSE_CATALOG, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(null, AppPermission.STREAM_PREVIEW_30S, config = customConfig, nowMs = nowMs).isAllowed)

        val fullTrack = PermissionChecker.check(null, AppPermission.STREAM_FULL_TRACK, config = customConfig, nowMs = nowMs)
        assertTrue(fullTrack is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.PREVIEW_LIMIT_REACHED, (fullTrack as PermissionCheckResult.Denied).reason)

        listOf(
            AppPermission.DOWNLOAD_OFFLINE,
            AppPermission.MANAGE_PERSONAL_LIBRARY,
            AppPermission.SOCIAL_INTERACT,
            AppPermission.USE_BLEND,
            AppPermission.JOIN_LIVE_JAM,
            AppPermission.CREATE_LIVE_JAM,
            AppPermission.GENERATE_AI_PLAYLIST,
            AppPermission.SUBMIT_FEEDBACK_REPORT,
            AppPermission.EXPORT_PERSONAL_DATA
        ).forEach { deniedPerm ->
            val res = PermissionChecker.check(null, deniedPerm, config = customConfig, nowMs = nowMs)
            assertTrue("$deniedPerm should be denied for guest", res is PermissionCheckResult.Denied)
            assertEquals(PermissionDenialReason.UNAUTHENTICATED_GUEST, (res as PermissionCheckResult.Denied).reason)
        }
    }

    @Test
    fun `normal free user follows tier_policies flags and has no elevated role`() {
        val freeUser = User(uid = "u_free", listeningTier = "free")

        assertEquals(emptySet<AdminRole>(), PermissionChecker.resolveAdminRoles(freeUser))
        assertNull(PermissionChecker.resolvePreviewLimitMs(freeUser, customConfig, nowMs))
        assertTrue(PermissionChecker.checkAudioQuality(freeUser, AudioQuality.NORMAL, customConfig, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkAudioQuality(freeUser, AudioQuality.HIGH, customConfig, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkAudioQuality(freeUser, AudioQuality.LOSSLESS, customConfig, nowMs).isAllowed)

        assertTrue(PermissionChecker.check(freeUser, AppPermission.MANAGE_PERSONAL_LIBRARY, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.IMPORT_PLAYLIST, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.SOCIAL_INTERACT, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.USE_BLEND, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.JOIN_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.SUBMIT_FEEDBACK_REPORT, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.EXPORT_PERSONAL_DATA, config = customConfig, nowMs = nowMs).isAllowed)

        // Chính sách tier_policies/free mặc định tắt CREATE_LIVE_JAM, USE_MUSIC_DNA, MULTI_DEVICE_SYNC
        assertFalse(PermissionChecker.check(freeUser, AppPermission.CREATE_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(freeUser, AppPermission.USE_MUSIC_DNA, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(freeUser, AppPermission.MULTI_DEVICE_SYNC, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(freeUser, AppPermission.DOWNLOAD_OFFLINE, config = customConfig, nowMs = nowMs).isAllowed)

        val freeReorder = PermissionChecker.check(freeUser, AppPermission.REORDER_QUEUE, config = customConfig, nowMs = nowMs)
        assertTrue(freeReorder is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.PREMIUM_REQUIRED, (freeReorder as PermissionCheckResult.Denied).reason)

        // Nếu admin mở flag trong tier_policies/free -> permission tự động cho phép mà không hardcode
        val relaxedConfig = customConfig.copy(freeCanUseMusicDna = true, freeCanMultiDeviceSync = true)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.USE_MUSIC_DNA, config = relaxedConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.MULTI_DEVICE_SYNC, config = relaxedConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `free account respects daily skip limit and daily AI playlist limit from tier_policies`() {
        val freeUser = User(uid = "u_free_quota", listeningTier = "free")
        val today = DailyQuotaUsage.currentUtcDateKey(nowMs)

        val underLimitUsage = DailyQuotaUsage(dateKey = today, skipsUsed = 5, aiPlaylistsUsed = 1)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.SKIP_SONG, config = customConfig, usage = underLimitUsage, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.GENERATE_AI_PLAYLIST, config = customConfig, usage = underLimitUsage, nowMs = nowMs).isAllowed)

        val exhaustedUsage = DailyQuotaUsage(dateKey = today, skipsUsed = 6, aiPlaylistsUsed = 2)
        val skipDenied = PermissionChecker.check(freeUser, AppPermission.SKIP_SONG, config = customConfig, usage = exhaustedUsage, nowMs = nowMs)
        assertTrue(skipDenied is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.DAILY_QUOTA_EXCEEDED, (skipDenied as PermissionCheckResult.Denied).reason)

        val aiDenied = PermissionChecker.check(freeUser, AppPermission.GENERATE_AI_PLAYLIST, config = customConfig, usage = exhaustedUsage, nowMs = nowMs)
        assertTrue(aiDenied is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.DAILY_QUOTA_EXCEEDED, (aiDenied as PermissionCheckResult.Denied).reason)

        val staleYesterdayUsage = DailyQuotaUsage(dateKey = "2020-01-01", skipsUsed = 99, aiPlaylistsUsed = 99)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.SKIP_SONG, config = customConfig, usage = staleYesterdayUsage, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(freeUser, AppPermission.GENERATE_AI_PLAYLIST, config = customConfig, usage = staleYesterdayUsage, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `ai playlist requires premium upgrade when free daily limit is zero`() {
        val defaultConfig = TierQuotaConfig()
        assertEquals(0, defaultConfig.freeDailyAiPlaylistLimit)

        val guestDenied = PermissionChecker.check(
            user = null,
            permission = AppPermission.GENERATE_AI_PLAYLIST,
            config = defaultConfig,
            nowMs = nowMs
        ) as PermissionCheckResult.Denied
        assertEquals(PermissionDenialReason.UNAUTHENTICATED_GUEST, guestDenied.reason)
        assertEquals(ntu.ntth.grandsoniq.R.string.denial_msg_premium_guest, guestDenied.messageRes)

        val freeUser = User(uid = "u_free_only", listeningTier = "free")
        val freeDenied = PermissionChecker.check(
            user = freeUser,
            permission = AppPermission.GENERATE_AI_PLAYLIST,
            config = defaultConfig,
            nowMs = nowMs
        ) as PermissionCheckResult.Denied
        assertEquals(PermissionDenialReason.PREMIUM_REQUIRED, freeDenied.reason)
        assertEquals(0, freeDenied.quotaStatus?.dailyLimit)

        val expiredPremium = User(
            uid = "u_expired_ai",
            listeningTier = "premium",
            isPremium = true,
            premiumUntil = nowMs - 1_000L
        )
        val expiredDenied = PermissionChecker.check(
            user = expiredPremium,
            permission = AppPermission.GENERATE_AI_PLAYLIST,
            config = defaultConfig,
            nowMs = nowMs
        ) as PermissionCheckResult.Denied
        assertEquals(PermissionDenialReason.PREMIUM_EXPIRED, expiredDenied.reason)

        val activePremium = User(
            uid = "u_prem_ai",
            listeningTier = "premium",
            isPremium = true,
            premiumUntil = nowMs + 86_400_000L
        )
        assertTrue(
            PermissionChecker.check(
                user = activePremium,
                permission = AppPermission.GENERATE_AI_PLAYLIST,
                config = defaultConfig,
                nowMs = nowMs
            ).isAllowed
        )
    }

    @Test
    fun `active publisher with premium unlocks premium playback and publisher catalog rights only for own active publisher`() {
        val pubRep = User(
            uid = "u_pub_01",
            listeningTier = "premium",
            isPremium = true,
            premiumUntil = nowMs + 86_400_000L,
            adminRoles = listOf(AdminRole.PUBLISHER),
            representedPublishers = listOf(activePublisher("pub_001", "u_pub_01"))
        )
        val today = DailyQuotaUsage.currentUtcDateKey(nowMs)
        val heavyUsage = DailyQuotaUsage(dateKey = today, skipsUsed = 500, aiPlaylistsUsed = 10)

        assertEquals(ListeningTier.PREMIUM, PermissionChecker.resolveEffectiveTier(pubRep, nowMs))
        assertTrue(PermissionChecker.checkAudioQuality(pubRep, AudioQuality.HIGH, customConfig, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkAudioQuality(pubRep, AudioQuality.LOSSLESS, customConfig, nowMs).isAllowed)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.SKIP_SONG, config = customConfig, usage = heavyUsage, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.DOWNLOAD_OFFLINE, config = customConfig, usage = heavyUsage, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.REORDER_QUEUE, config = customConfig, usage = heavyUsage, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.CREATE_LIVE_JAM, config = customConfig, usage = heavyUsage, nowMs = nowMs).isAllowed)
        val pubMusicDnaDenied = PermissionChecker.check(pubRep, AppPermission.USE_MUSIC_DNA, config = customConfig, usage = heavyUsage, nowMs = nowMs)
        assertTrue(pubMusicDnaDenied is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.INSUFFICIENT_ROLE, (pubMusicDnaDenied as PermissionCheckResult.Denied).reason)
        assertFalse(pubMusicDnaDenied.allowUpgradeAction)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.MULTI_DEVICE_SYNC, config = customConfig, usage = heavyUsage, nowMs = nowMs).isAllowed)
        val pubAiDenied = PermissionChecker.check(pubRep, AppPermission.GENERATE_AI_PLAYLIST, config = customConfig, usage = heavyUsage, nowMs = nowMs)
        assertTrue(pubAiDenied is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.INSUFFICIENT_ROLE, (pubAiDenied as PermissionCheckResult.Denied).reason)
        assertFalse(pubAiDenied.allowUpgradeAction)

        // Quyền Publisher hợp lệ cho pub_001
        assertTrue(PermissionChecker.check(pubRep, AppPermission.SUBMIT_PUBLISHER_CONTENT, "pub_001", customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(pubRep, AppPermission.MANAGE_PUBLISHER_CONTENT, "pub_001", customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.checkPublisherCanSubmitContent(pubRep, activePublisher("pub_001", "u_pub_01"), nowMs).isAllowed)

        // Publisher KHÔNG được thao tác trên Publisher khác, KHÔNG được duyệt nội dung, KHÔNG được quản trị User
        assertFalse(PermissionChecker.check(pubRep, AppPermission.SUBMIT_PUBLISHER_CONTENT, "pub_other", customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(pubRep, AppPermission.REVIEW_SUBMISSIONS, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(pubRep, AppPermission.MANAGE_USERS_AND_ROLES, config = customConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `suspended publisher cannot submit or edit catalog content`() {
        val pubRep = User(
            uid = "u_pub_01",
            listeningTier = "free",
            adminRoles = listOf(AdminRole.PUBLISHER),
            representedPublishers = listOf(suspendedPublisher("pub_susp", "u_pub_01"))
        )
        assertFalse(PermissionChecker.check(pubRep, AppPermission.SUBMIT_PUBLISHER_CONTENT, "pub_susp", customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(pubRep, AppPermission.MANAGE_OWN_PUBLISHER_PROFILE, "pub_susp", customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.checkPublisherCanSubmitContent(pubRep, suspendedPublisher("pub_susp", "u_pub_01"), nowMs).isAllowed)
        // Vẫn được xem thống kê / lý do từ chối
        assertTrue(PermissionChecker.check(pubRep, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS, "pub_susp", customConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `expired premium downgrades normal listener to free while publisher, editor, and admin never require premium`() {
        val expiredUser = User(
            uid = "u_expired_user",
            listeningTier = "premium",
            isPremium = true,
            premiumUntil = nowMs - 1_000L
        )
        val today = DailyQuotaUsage.currentUtcDateKey(nowMs)
        val freeExhaustedUsage = DailyQuotaUsage(dateKey = today, skipsUsed = 6, aiPlaylistsUsed = 2)

        val expiredSummary = PermissionChecker.summarize(expiredUser, nowMs)
        assertTrue(expiredSummary.isPremiumExpired)
        assertFalse(expiredSummary.isPremiumRoleExempt)
        assertTrue(expiredSummary.requiresPremiumUpgrade)
        assertEquals(ListeningTier.FREE, expiredSummary.effectiveTier)

        assertFalse(PermissionChecker.checkAudioQuality(expiredUser, AudioQuality.HIGH, customConfig, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkAudioQuality(expiredUser, AudioQuality.LOSSLESS, customConfig, nowMs).isAllowed)
        assertFalse(PermissionChecker.check(expiredUser, AppPermission.CREATE_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)

        val download = PermissionChecker.check(expiredUser, AppPermission.DOWNLOAD_OFFLINE, config = customConfig, nowMs = nowMs)
        assertTrue(download is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.PREMIUM_EXPIRED, (download as PermissionCheckResult.Denied).reason)

        val reorderExpired = PermissionChecker.check(expiredUser, AppPermission.REORDER_QUEUE, config = customConfig, nowMs = nowMs)
        assertTrue(reorderExpired is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.PREMIUM_EXPIRED, (reorderExpired as PermissionCheckResult.Denied).reason)

        val skipAfterDowngrade = PermissionChecker.check(
            expiredUser, AppPermission.SKIP_SONG, config = customConfig, usage = freeExhaustedUsage, nowMs = nowMs
        )
        assertTrue(skipAfterDowngrade is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.DAILY_QUOTA_EXCEEDED, (skipAfterDowngrade as PermissionCheckResult.Denied).reason)

        val premiumSongPlay = PermissionChecker.checkCanPlaySong(
            expiredUser,
            Song(id = "s_vip", title = "VIP", isPremium = true, moderationStatus = ModerationStatus.APPROVED),
            customConfig,
            nowMs
        )
        assertTrue(premiumSongPlay is PermissionCheckResult.Denied)
        assertEquals(PermissionDenialReason.PREMIUM_EXPIRED, (premiumSongPlay as PermissionCheckResult.Denied).reason)

        // Artist, Publisher, Editor, Admin không cần nâng cấp Premium dù listeningTier = free hoặc premiumUntil đã qua
        listOf(
            User(
                uid = "u_free_artist",
                listeningTier = "free",
                premiumUntil = nowMs - 1_000L,
                adminRoles = listOf(AdminRole.ARTIST),
                managedArtistIds = listOf("art_own")
            ),
            User(
                uid = "u_free_pub",
                listeningTier = "free",
                adminRoles = listOf(AdminRole.PUBLISHER),
                representedPublishers = listOf(activePublisher("pub_001", "u_free_pub"))
            ),
            User(
                uid = "u_free_editor",
                listeningTier = "free",
                premiumUntil = nowMs - 1_000L,
                adminRoles = listOf(AdminRole.EDITOR)
            ),
            User(
                uid = "u_free_admin",
                listeningTier = "free",
                adminRoles = listOf(AdminRole.ADMIN)
            )
        ).forEach { staffUser ->
            val staffSummary = PermissionChecker.summarize(staffUser, nowMs)
            assertFalse(staffSummary.isPremiumExpired)
            assertTrue(staffSummary.isPremiumRoleExempt)
            assertTrue(staffSummary.hasEffectivePremium)
            assertFalse(staffSummary.requiresPremiumUpgrade)
            assertEquals(ListeningTier.PREMIUM, staffSummary.effectiveTier)

            assertTrue(PermissionChecker.checkAudioQuality(staffUser, AudioQuality.HIGH, customConfig, nowMs).isAllowed)
            assertTrue(PermissionChecker.checkAudioQuality(staffUser, AudioQuality.LOSSLESS, customConfig, nowMs).isAllowed)
            assertTrue(PermissionChecker.check(staffUser, AppPermission.DOWNLOAD_OFFLINE, config = customConfig, nowMs = nowMs).isAllowed)
            assertTrue(PermissionChecker.check(staffUser, AppPermission.REORDER_QUEUE, config = customConfig, nowMs = nowMs).isAllowed)
            if (AdminRole.PUBLISHER in staffUser.adminRoles) {
                assertTrue(PermissionChecker.check(staffUser, AppPermission.CREATE_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
            } else {
                assertFalse(PermissionChecker.check(staffUser, AppPermission.CREATE_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
            }
            assertTrue(PermissionChecker.check(staffUser, AppPermission.SKIP_SONG, config = customConfig, usage = freeExhaustedUsage, nowMs = nowMs).isAllowed)
            assertTrue(
                PermissionChecker.checkCanPlaySong(
                    staffUser,
                    Song(id = "s_vip", title = "VIP", isPremium = true, moderationStatus = ModerationStatus.APPROVED),
                    customConfig,
                    nowMs
                ).isAllowed
            )
        }

        val editor = User(uid = "u_free_editor_cat", listeningTier = "free", adminRoles = listOf(AdminRole.EDITOR))
        assertTrue(PermissionChecker.check(editor, AppPermission.EDIT_PLATFORM_CATALOG, config = customConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `locked account is denied for all permissions including admin and publisher`() {
        val lockedAdmin = User(
            uid = "u_locked",
            listeningTier = "premium",
            isPremium = true,
            adminRoles = listOf(AdminRole.ADMIN, AdminRole.EDITOR, AdminRole.PUBLISHER),
            representedPublishers = listOf(activePublisher("pub_001", "u_locked")),
            accountStatus = "locked",
            lockReason = "Vi phạm bản quyền"
        )

        AppPermission.entries.forEach { permission ->
            val result = PermissionChecker.check(lockedAdmin, permission, "pub_001", customConfig, nowMs = nowMs)
            assertTrue("Expected $permission to be denied for locked account", result is PermissionCheckResult.Denied)
            assertEquals(PermissionDenialReason.ACCOUNT_LOCKED, (result as PermissionCheckResult.Denied).reason)
        }
    }

    @Test
    fun `moderation workflow enforces non-approved visibility, mandatory reject note, no self-approval, and admin privilege separation`() {
        val pendingSong = Song(
            id = "s_pending",
            title = "Pending Track",
            publisherId = "pub_001",
            moderationStatus = ModerationStatus.PENDING
        )
        val listener = User(uid = "u_listener", listeningTier = "premium", isPremium = true)
        val editor = User(uid = "u_editor", listeningTier = "free", adminRoles = listOf(AdminRole.EDITOR))
        val dualRoleUser = User(
            uid = "u_dual",
            listeningTier = "free",
            adminRoles = listOf(AdminRole.PUBLISHER, AdminRole.EDITOR),
            representedPublishers = listOf(activePublisher("pub_001", "u_dual"))
        )

        // Người nghe thường bị chặn phát nhạc chưa approved; Editor/Admin/Publisher sở hữu xem được
        assertFalse(PermissionChecker.checkCanPlaySong(null, pendingSong, customConfig, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkCanPlaySong(listener, pendingSong, customConfig, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanPlaySong(editor, pendingSong, customConfig, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanPlaySong(dualRoleUser, pendingSong, customConfig, nowMs).isAllowed)

        // Editor được duyệt bài người khác, từ chối BẮT BUỘC phải có review_note
        assertTrue(
            PermissionChecker.checkCanReviewSubmission(editor, "u_dual", "pub_001", ModerationStatus.APPROVED, "", nowMs).isAllowed
        )
        assertFalse(
            PermissionChecker.checkCanReviewSubmission(editor, "u_dual", "pub_001", ModerationStatus.REJECTED, "  ", nowMs).isAllowed
        )
        assertTrue(
            PermissionChecker.checkCanReviewSubmission(editor, "u_dual", "pub_001", ModerationStatus.REJECTED, "Thiếu thông tin bản quyền", nowMs).isAllowed
        )

        // Publisher/Editor KHÔNG được tự duyệt bài của chính mình hoặc publisher mình đại diện
        assertFalse(
            PermissionChecker.checkCanReviewSubmission(dualRoleUser, "u_dual", "pub_001", ModerationStatus.APPROVED, "", nowMs).isAllowed
        )

        // Editor KHÔNG được cấp Role Admin, khóa tài khoản, quản lý Publisher hay xem Audit Log
        listOf(
            AppPermission.LOCK_UNLOCK_ACCOUNTS,
            AppPermission.ASSIGN_REVOKE_ROLES,
            AppPermission.MANAGE_PUBLISHERS,
            AppPermission.VIEW_SUBSCRIPTIONS_AND_ORDERS,
            AppPermission.MANAGE_USERS_AND_ROLES,
            AppPermission.VIEW_AUDIT_LOGS
        ).forEach { adminPerm ->
            val denied = PermissionChecker.check(editor, adminPerm, config = customConfig, nowMs = nowMs)
            assertTrue("Editor must be denied for $adminPerm", denied is PermissionCheckResult.Denied)
            assertEquals(PermissionDenialReason.INSUFFICIENT_ROLE, (denied as PermissionCheckResult.Denied).reason)
        }

        // Editor bị cấm quản lý Tier Policies & Genres CRUD; chỉ được biên tập nghệ sĩ, kiểm duyệt, playlist biên tập, banner, gỡ vi phạm, báo cáo, BXH
        assertFalse(PermissionChecker.check(editor, AppPermission.CONFIGURE_TIER_QUOTAS, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(editor, AppPermission.MANAGE_GENRES, config = customConfig, nowMs = nowMs).isAllowed)
        listOf(
            AppPermission.EDIT_ARTIST_PROFILES,
            AppPermission.REVIEW_SUBMISSIONS,
            AppPermission.MANAGE_EDITORIAL_PLAYLISTS,
            AppPermission.MANAGE_HOME_BANNERS,
            AppPermission.REMOVE_VIOLATING_CONTENT,
            AppPermission.HANDLE_FEEDBACK_REPORTS,
            AppPermission.MANAGE_CHARTS
        ).forEach { editorPerm ->
            assertTrue("Editor should be allowed for $editorPerm", PermissionChecker.check(editor, editorPerm, config = customConfig, nowMs = nowMs).isAllowed)
        }

        // Admin hoạt động đầy đủ toàn bộ quyền quản trị hệ thống (isAdminScoped)
        val admin = User(
            uid = "u_admin",
            listeningTier = "premium",
            adminRoles = listOf(AdminRole.ADMIN),
            representedPublishers = listOf(activePublisher("pub_001", "u_admin"))
        )
        AppPermission.entries.filter { it.isAdminScoped }.forEach { perm ->
            assertTrue("Admin should be allowed for $perm", PermissionChecker.check(admin, perm, "pub_001", customConfig, nowMs = nowMs).isAllowed)
        }

        // Admin đồng thời giữ role Publisher nhưng chưa gắn Publisher đại diện vẫn thao tác được quyền Publisher
        val adminAlsoPublisher = User(
            uid = "u_admin_pub",
            listeningTier = "premium",
            adminRoles = listOf(AdminRole.ADMIN, AdminRole.PUBLISHER),
            representedPublishers = emptyList()
        )
        assertTrue(PermissionChecker.check(adminAlsoPublisher, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS, "pub_other", customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(adminAlsoPublisher, AppPermission.MANAGE_PUBLISHER_CONTENT, "pub_other", customConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `AdminRole parses artist, publisher, editor, admin and rejects user`() {
        assertEquals(AdminRole.ARTIST, AdminRole.fromKey("artist"))
        assertEquals(AdminRole.PUBLISHER, AdminRole.fromKey("publisher"))
        assertEquals(AdminRole.EDITOR, AdminRole.fromKey("editor"))
        assertEquals(AdminRole.ADMIN, AdminRole.fromKey("admin"))
        assertEquals(listOf(AdminRole.ARTIST, AdminRole.EDITOR, AdminRole.ADMIN), AdminRole.governanceRoles)
        assertNull(AdminRole.fromKey("user"))
        assertNull(AdminRole.fromKey(""))
    }

    @Test
    fun `artist can manage only own profile, songs, albums, and view own analytics with least privilege`() {
        val artistUser = User(
            uid = "u_artist_01",
            listeningTier = "free",
            adminRoles = listOf(AdminRole.ARTIST),
            managedArtistIds = listOf("art_own")
        )
        val ownArtist = Artist(id = "art_own", name = "My Artist", ownerUid = "u_artist_01")
        val otherArtist = Artist(id = "art_other", name = "Other Artist", ownerUid = "u_other")

        // Quyền trên tài nguyên thuộc sở hữu của mình
        assertTrue(PermissionChecker.check(artistUser, AppPermission.VIEW_OWN_ARTIST_ANALYTICS, targetArtistId = "art_own", config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.checkArtistCanEditProfile(artistUser, ownArtist, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkArtistCanSubmitOrEditContent(artistUser, "art_own", isEdit = false, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.checkArtistCanSubmitOrEditContent(artistUser, "art_own", submittedByUid = "u_artist_01", isEdit = true, nowMs = nowMs).isAllowed)

        val ownPendingSong = Song(
            id = "s_own",
            title = "Own Pending",
            artistId = "art_own",
            submittedByUid = "u_artist_01",
            moderationStatus = ModerationStatus.PENDING
        )
        assertTrue(PermissionChecker.checkCanPlaySong(artistUser, ownPendingSong, customConfig, nowMs).isAllowed)

        // Chặn tuyệt đối thao tác lên nghệ sĩ khác hoặc quyền Editor/Admin
        assertFalse(PermissionChecker.checkArtistCanEditProfile(artistUser, otherArtist, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkArtistCanSubmitOrEditContent(artistUser, "art_other", isEdit = false, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.checkArtistCanSubmitOrEditContent(artistUser, "art_other", submittedByUid = "u_other", isEdit = true, nowMs = nowMs).isAllowed)
        listOf(
            AppPermission.REVIEW_SUBMISSIONS,
            AppPermission.MANAGE_EDITORIAL_PLAYLISTS,
            AppPermission.MANAGE_HOME_BANNERS,
            AppPermission.REMOVE_VIOLATING_CONTENT,
            AppPermission.HANDLE_FEEDBACK_REPORTS,
            AppPermission.ASSIGN_REVOKE_ROLES,
            AppPermission.LOCK_UNLOCK_ACCOUNTS,
            AppPermission.CONFIGURE_TIER_QUOTAS,
            AppPermission.VIEW_AUDIT_LOGS
        ).forEach { forbidden ->
            assertFalse("Artist must be denied for $forbidden", PermissionChecker.check(artistUser, forbidden, config = customConfig, nowMs = nowMs).isAllowed)
        }
    }

    @Test
    fun `exhausted daily quota hides premium upgrade for active premium user and keeps it for free user`() {
        val today = DailyQuotaUsage.currentUtcDateKey(nowMs)
        val cappedConfig = customConfig.copy(
            freeDailySkipLimit = 6,
            premiumDailyAiPlaylistLimit = 3
        )
        val freeUser = User(uid = "u_free_skip", listeningTier = "free")
        val freeSkipDenied = PermissionChecker.check(
            user = freeUser,
            permission = AppPermission.SKIP_SONG,
            config = cappedConfig,
            usage = DailyQuotaUsage(dateKey = today, skipsUsed = 6),
            nowMs = nowMs
        ) as PermissionCheckResult.Denied
        assertEquals(PermissionDenialReason.DAILY_QUOTA_EXCEEDED, freeSkipDenied.reason)
        assertTrue(freeSkipDenied.allowUpgradeAction)

        val premiumUser = User(uid = "u_prem_ai", listeningTier = "premium", isPremium = true)
        val premiumAiDenied = PermissionChecker.check(
            user = premiumUser,
            permission = AppPermission.GENERATE_AI_PLAYLIST,
            config = cappedConfig,
            usage = DailyQuotaUsage(dateKey = today, aiPlaylistsUsed = 5),
            nowMs = nowMs
        ) as PermissionCheckResult.Denied
        assertEquals(PermissionDenialReason.DAILY_QUOTA_EXCEEDED, premiumAiDenied.reason)
        assertFalse(premiumAiDenied.allowUpgradeAction)
        assertEquals(ntu.ntth.grandsoniq.R.string.denial_msg_quota_reached, premiumAiDenied.messageRes)
    }

    @Test
    fun strictGovernanceRolesBlockAdminListenerFeaturesWhilePublisherEditorArtistAndUserKeepAccess() {
        val listener = User(uid = "u_user", listeningTier = "free")
        val artistOnly = User(uid = "u_artist", adminRoles = listOf(AdminRole.ARTIST), managedArtistIds = listOf("a1"))
        val publisher = User(uid = "u_pub", adminRoles = listOf(AdminRole.PUBLISHER))
        val editor = User(uid = "u_editor", adminRoles = listOf(AdminRole.EDITOR))
        val admin = User(uid = "u_admin", adminRoles = listOf(AdminRole.ADMIN))

        assertEquals(AppWorkspaceMode.LISTENER, PermissionChecker.summarize(listener, nowMs).workspaceMode)
        assertEquals(AppWorkspaceMode.LISTENER, PermissionChecker.summarize(artistOnly, nowMs).workspaceMode)
        assertEquals(AppWorkspaceMode.PUBLISHER, PermissionChecker.summarize(publisher, nowMs).workspaceMode)
        assertEquals(AppWorkspaceMode.EDITOR, PermissionChecker.summarize(editor, nowMs).workspaceMode)
        assertEquals(AppWorkspaceMode.ADMIN, PermissionChecker.summarize(admin, nowMs).workspaceMode)

        assertFalse(PermissionChecker.summarize(editor, nowMs).isStrictGovernanceWorkspace)
        assertTrue(PermissionChecker.summarize(publisher, nowMs).isStrictGovernanceWorkspace)
        assertTrue(PermissionChecker.summarize(admin, nowMs).isStrictGovernanceWorkspace)

        assertTrue(PermissionChecker.checkCanAccessListenerFeatures(null, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanAccessListenerFeatures(listener, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanAccessListenerFeatures(artistOnly, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanAccessListenerFeatures(editor, nowMs).isAllowed)
        assertTrue(PermissionChecker.checkCanAccessListenerFeatures(publisher, nowMs).isAllowed)
        assertFalse(PermissionChecker.checkCanAccessListenerFeatures(admin, nowMs).isAllowed)

        // Publisher được xem/follow nghệ sĩ và phát nhạc; Editor/Admin bị chặn tương tác follow cá nhân
        assertTrue(PermissionChecker.check(publisher, AppPermission.SOCIAL_INTERACT, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(editor, AppPermission.SOCIAL_INTERACT, config = customConfig, nowMs = nowMs).isAllowed)
        assertFalse(PermissionChecker.check(admin, AppPermission.SOCIAL_INTERACT, config = customConfig, nowMs = nowMs).isAllowed)

        // Tất cả tài khoản phân quyền (Admin, Editor, Publisher, Artist) bị chặn AI Playlist và Music DNA
        listOf(admin, editor, publisher, artistOnly).forEach { roleUser ->
            assertEquals(0, PermissionChecker.resolveDailyLimit(roleUser, QuotaType.AI_PLAYLIST, customConfig, nowMs))
            listOf(AppPermission.GENERATE_AI_PLAYLIST, AppPermission.USE_MUSIC_DNA).forEach { perm ->
                val denied = PermissionChecker.check(
                    user = roleUser,
                    permission = perm,
                    config = customConfig.copy(freeDailyAiPlaylistLimit = 5, premiumDailyAiPlaylistLimit = 50, freeCanUseMusicDna = true),
                    nowMs = nowMs
                )
                assertTrue("Expected $perm denied for ${roleUser.uid}", denied is PermissionCheckResult.Denied)
                val result = denied as PermissionCheckResult.Denied
                assertEquals(PermissionDenialReason.INSUFFICIENT_ROLE, result.reason)
                assertFalse(result.allowUpgradeAction)
            }
        }
    }

    @Test
    fun demoRoleAccountsIncludeArtistPresetForHuongHuong() {
        val artistPreset = DemoRoleAccounts.presets.firstOrNull { it.id == "artist" }
        assertTrue(artistPreset != null)
        assertEquals("huonghuong1250@gmail.com", artistPreset!!.email)
        assertEquals(DemoRoleAccounts.DEMO_PASSWORD, artistPreset.password)
        assertEquals(ntu.ntth.grandsoniq.R.string.demo_role_artist, artistPreset.roleBadgeRes)
        assertFalse(artistPreset.isGuestMode)

        val denPreset = DemoRoleAccounts.presets.firstOrNull { it.id == "artist_den_vau" }
        assertTrue(denPreset != null)
        assertEquals("denvau@grandsoniq.demo", denPreset!!.email)
        assertEquals(DemoRoleAccounts.DEMO_PASSWORD, denPreset.password)
        assertEquals(ntu.ntth.grandsoniq.R.string.demo_role_artist, denPreset.roleBadgeRes)
        assertFalse(denPreset.isGuestMode)
    }

    @Test
    fun `artist is exempt from premium keeps listening and follow but cannot use friends blend or live jam`() {
        val artistFree = User(
            uid = "u_artist_only",
            listeningTier = "free",
            isPremium = false,
            adminRoles = listOf(AdminRole.ARTIST),
            managedArtistIds = listOf("art_own")
        )
        val summary = PermissionChecker.summarize(artistFree, nowMs)

        // Nghệ sĩ không cần nâng cấp Premium vẫn mở khóa toàn bộ quyền nghe nhạc chuẩn Premium
        assertTrue(AdminRole.ARTIST.isExemptFromPremium)
        assertTrue(summary.isPremiumRoleExempt)
        assertEquals(ListeningTier.PREMIUM, summary.effectiveTier)
        assertTrue(summary.hasEffectivePremium)
        assertFalse(summary.requiresPremiumUpgrade)
        assertTrue(summary.isArtistRestrictedFromFriendsAndLiveJam)
        assertFalse(summary.isStrictGovernanceWorkspace)

        // Nghe nhạc & tương tác Follow vẫn hoạt động bình thường
        listOf(
            AppPermission.STREAM_FULL_TRACK,
            AppPermission.PLAY_PREMIUM_SONGS,
            AppPermission.STREAM_HIGH_QUALITY,
            AppPermission.STREAM_LOSSLESS,
            AppPermission.DOWNLOAD_OFFLINE,
            AppPermission.REORDER_QUEUE,
            AppPermission.UNLIMITED_SKIPS,
            AppPermission.MANAGE_PERSONAL_LIBRARY,
            AppPermission.SOCIAL_INTERACT
        ).forEach { allowedPerm ->
            assertTrue(
                "Artist should retain listening/follow permission $allowedPerm without Premium",
                PermissionChecker.check(artistFree, allowedPerm, config = customConfig, nowMs = nowMs).isAllowed
            )
        }

        // Bị chặn Live Jam, Blend, Music DNA và AI Playlist (không hiện nút nâng cấp Premium)
        listOf(
            AppPermission.USE_BLEND,
            AppPermission.JOIN_LIVE_JAM,
            AppPermission.CREATE_LIVE_JAM,
            AppPermission.USE_MUSIC_DNA,
            AppPermission.GENERATE_AI_PLAYLIST
        ).forEach { blockedPerm ->
            val denied = PermissionChecker.check(artistFree, blockedPerm, config = customConfig, nowMs = nowMs)
            assertTrue("Artist must be blocked from $blockedPerm", denied is PermissionCheckResult.Denied)
            val result = denied as PermissionCheckResult.Denied
            assertEquals(PermissionDenialReason.INSUFFICIENT_ROLE, result.reason)
            assertFalse(result.allowUpgradeAction)
        }

        // Admin kiêm Artist: không còn nhãn isArtistRestricted riêng, nhưng vẫn bị ẩn Friends/Live Jam cá nhân theo chính sách Admin Profile và có quyền giám sát Live Jam
        val adminAlsoArtist = User(
            uid = "u_admin_artist",
            adminRoles = listOf(AdminRole.ADMIN, AdminRole.ARTIST)
        )
        val adminSummary = PermissionChecker.summarize(adminAlsoArtist, nowMs)
        assertFalse(adminSummary.isArtistRestrictedFromFriendsAndLiveJam)
        assertTrue(adminSummary.isRestrictedFromPersonalSocial)
        assertFalse(PermissionChecker.check(adminAlsoArtist, AppPermission.CREATE_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(adminAlsoArtist, AppPermission.MONITOR_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
    }

    @Test
    fun `rbac separation blocks editor from tier policies genres crud monitoring and personal live jam while enforcing highest role and guards`() {
        val editor = User(uid = "u_editor_sep", adminRoles = listOf(AdminRole.EDITOR))
        val admin = User(uid = "u_admin_sep", adminRoles = listOf(AdminRole.ADMIN, AdminRole.EDITOR, AdminRole.ARTIST))
        val publisher = User(
            uid = "u_pub_sep",
            adminRoles = listOf(AdminRole.PUBLISHER),
            representedPublishers = listOf(activePublisher("pub_001", "u_pub_sep"))
        )

        // Vai trò đơn cao nhất: admin > editor > publisher > artist > user
        assertEquals(AdminRole.ADMIN, PermissionChecker.summarize(admin, nowMs).highestPriorityRole)
        assertEquals(AdminRole.EDITOR, PermissionChecker.summarize(editor, nowMs).highestPriorityRole)
        assertEquals(AdminRole.PUBLISHER, PermissionChecker.summarize(publisher, nowMs).highestPriorityRole)
        assertNull(PermissionChecker.summarize(User(uid = "u_norm"), nowMs).highestPriorityRole)

        // Editor bị cấm Tier Policies, Genres CRUD, Live Jam monitor, Data export logs, và Live Jam / Blend cá nhân
        listOf(
            AppPermission.CONFIGURE_TIER_QUOTAS,
            AppPermission.MANAGE_GENRES,
            AppPermission.MONITOR_LIVE_JAM,
            AppPermission.VIEW_DATA_EXPORT_LOGS,
            AppPermission.MANAGE_PUBLISHERS,
            AppPermission.MANAGE_USERS_AND_ROLES,
            AppPermission.VIEW_AUDIT_LOGS,
            AppPermission.USE_BLEND,
            AppPermission.JOIN_LIVE_JAM,
            AppPermission.CREATE_LIVE_JAM
        ).forEach { forbiddenForEditor ->
            assertFalse(
                "Editor must be denied $forbiddenForEditor",
                PermissionChecker.check(editor, forbiddenForEditor, config = customConfig, nowMs = nowMs).isAllowed
            )
        }
        assertTrue(PermissionChecker.check(editor, AppPermission.MANAGE_CHARTS, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(admin, AppPermission.CONFIGURE_TIER_QUOTAS, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(admin, AppPermission.MANAGE_GENRES, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(admin, AppPermission.MONITOR_LIVE_JAM, config = customConfig, nowMs = nowMs).isAllowed)
        assertTrue(PermissionChecker.check(admin, AppPermission.VIEW_DATA_EXPORT_LOGS, config = customConfig, nowMs = nowMs).isAllowed)

        // Centralized guard requireRoles / requireOwnership
        assertTrue(PermissionChecker.requireRoles(editor, setOf(AdminRole.EDITOR, AdminRole.ADMIN)).isAllowed)
        assertFalse(PermissionChecker.requireRoles(editor, setOf(AdminRole.ADMIN)).isAllowed)
        assertTrue(PermissionChecker.requireOwnership(publisher, publisherId = "pub_001").isAllowed)
        assertFalse(PermissionChecker.requireOwnership(publisher, publisherId = "pub_other").isAllowed)
        assertTrue(PermissionChecker.requireOwnership(admin, publisherId = "pub_other").isAllowed)
    }
}

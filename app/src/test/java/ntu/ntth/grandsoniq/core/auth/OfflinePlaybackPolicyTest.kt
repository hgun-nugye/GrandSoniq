package ntu.ntth.grandsoniq.core.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflinePlaybackPolicyTest {
    private val now = 1_800_000_000_000L
    private val grace = 7L * 24 * 60 * 60 * 1000
    private val tolerance = 5L * 60 * 1000

    private fun cache(
        uid: String = "user-a",
        premiumUntil: Long = now + 60_000L,
        lastVerifiedAt: Long = now - 1_000L,
        lastSeenTime: Long = now - 500L
    ) = PremiumCache(uid, premiumUntil, lastVerifiedAt, lastSeenTime)

    @Test
    fun `active premium within grace is allowed`() {
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now, "user-a", cache(), grace, tolerance))
    }

    @Test
    fun `missing uid is not signed in`() {
        assertEquals(OfflinePlaybackResult.NotSignedIn, checkOfflinePlayback(now, null, cache(), grace, tolerance))
    }

    @Test
    fun `cache from another account is rejected`() {
        assertEquals(OfflinePlaybackResult.NoCache, checkOfflinePlayback(now, "user-b", cache(), grace, tolerance))
    }

    @Test
    fun `clock moved back beyond tolerance`() {
        val value = cache(lastSeenTime = now)
        assertEquals(OfflinePlaybackResult.ClockTampered, checkOfflinePlayback(now - tolerance - 1, "user-a", value, grace, tolerance))
    }

    @Test
    fun `clock moved back within tolerance remains valid`() {
        val value = cache(lastSeenTime = now)
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now - 1, "user-a", value, grace, tolerance))
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now - tolerance, "user-a", value, grace, tolerance))
    }

    @Test
    fun `expired grace period blocks a still active subscription`() {
        val value = cache(lastVerifiedAt = now - grace - 1, lastSeenTime = now)
        assertEquals(OfflinePlaybackResult.GracePeriodExpired, checkOfflinePlayback(now, "user-a", value, grace, tolerance))
    }

    @Test
    fun `expired premium blocks within grace period`() {
        val value = cache(premiumUntil = now - 1, lastSeenTime = now)
        assertEquals(OfflinePlaybackResult.PremiumExpired, checkOfflinePlayback(now, "user-a", value, grace, tolerance))
    }

    @Test
    fun `download guard wakes at the earliest premium or grace deadline`() {
        val byPremium = cache(premiumUntil = now + 5L)
        assertEquals(now + 5L, byPremium.offlinePlaybackDeadline())
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now + 4L, "user-a", byPremium))
        assertEquals(OfflinePlaybackResult.PremiumExpired, checkOfflinePlayback(now + 5L, "user-a", byPremium))

        val byGrace = cache(premiumUntil = now + 60_000L, lastVerifiedAt = now - grace + 5L)
        assertEquals(now + 6L, byGrace.offlinePlaybackDeadline())
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now + 5L, "user-a", byGrace))
        assertEquals(OfflinePlaybackResult.GracePeriodExpired, checkOfflinePlayback(now + 6L, "user-a", byGrace))
    }

    @Test
    fun `premium expires at its exact boundary`() {
        assertEquals(OfflinePlaybackResult.Allowed, checkOfflinePlayback(now, "user-a", cache(premiumUntil = now + 1), grace, tolerance))
        assertEquals(OfflinePlaybackResult.PremiumExpired, checkOfflinePlayback(now, "user-a", cache(premiumUntil = now), grace, tolerance))
    }

    @Test
    fun `verified free account sentinel is premium expired`() {
        assertEquals(OfflinePlaybackResult.PremiumExpired, checkOfflinePlayback(now, "user-a", cache(premiumUntil = 0), grace, tolerance))
    }

    @Test
    fun `expired premium uses soft notice offline and confirmed notice online`() {
        val expired = checkOfflinePlayback(now, "user-a", cache(premiumUntil = now), grace, tolerance)
        assertEquals(
            OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED,
            offlinePlaybackNotice(OfflinePlaybackAccess(expired, isOnline = false, serverVerified = false))
        )
        assertEquals(
            OfflinePlaybackNotice.PREMIUM_EXPIRED,
            offlinePlaybackNotice(OfflinePlaybackAccess(expired, isOnline = true, serverVerified = true))
        )
    }

    @Test
    fun `non-allowed offline file is blocked but online playback routes to stream`() {
        val expired = checkOfflinePlayback(now, "user-a", cache(premiumUntil = now), grace, tolerance)
        assertEquals(OfflinePlaybackRoute.BLOCK, chooseOfflinePlaybackRoute(expired, isOnline = false))
        assertEquals(OfflinePlaybackRoute.STREAM, chooseOfflinePlaybackRoute(expired, isOnline = true))
        assertEquals(
            OfflinePlaybackRoute.LOCAL_FILE,
            chooseOfflinePlaybackRoute(OfflinePlaybackResult.Allowed, isOnline = false)
        )
    }

    @Test
    fun `empty or invalid cache timestamps and negative expiry are rejected`() {
        assertEquals(OfflinePlaybackResult.NoCache, checkOfflinePlayback(now, "user-a", null, grace, tolerance))
        assertEquals(OfflinePlaybackResult.NoCache, checkOfflinePlayback(now, "user-a", cache(lastVerifiedAt = 0), grace, tolerance))
        assertEquals(OfflinePlaybackResult.NoCache, checkOfflinePlayback(now, "user-a", cache(lastSeenTime = 0), grace, tolerance))
        assertEquals(OfflinePlaybackResult.NoCache, checkOfflinePlayback(now, "user-a", cache(premiumUntil = -1), grace, tolerance))
    }
}

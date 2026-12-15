package ntu.ntth.grandsoniq.core.auth

data class PremiumCache(
    val uid: String,
    val premiumUntil: Long,
    val lastVerifiedAt: Long,
    val lastSeenTime: Long
)

sealed interface OfflinePlaybackResult {
    data object Allowed : OfflinePlaybackResult
    data object NotSignedIn : OfflinePlaybackResult
    data object NoCache : OfflinePlaybackResult
    data object ClockTampered : OfflinePlaybackResult
    data object GracePeriodExpired : OfflinePlaybackResult
    data object PremiumExpired : OfflinePlaybackResult
}

enum class OfflinePlaybackRoute { LOCAL_FILE, STREAM, BLOCK }

enum class OfflinePlaybackNotice {
    NOT_SIGNED_IN,
    REAUTHENTICATE,
    PREMIUM_MAY_HAVE_EXPIRED,
    PREMIUM_EXPIRED,
    NETWORK_REQUIRED,
    STREAM_UNAVAILABLE
}

data class OfflinePlaybackAccess(
    val result: OfflinePlaybackResult,
    val isOnline: Boolean,
    val serverVerified: Boolean,
    val validUntilMillis: Long? = null
)

fun chooseOfflinePlaybackRoute(
    result: OfflinePlaybackResult,
    isOnline: Boolean
): OfflinePlaybackRoute = when {
    result == OfflinePlaybackResult.Allowed -> OfflinePlaybackRoute.LOCAL_FILE
    isOnline -> OfflinePlaybackRoute.STREAM
    else -> OfflinePlaybackRoute.BLOCK
}

fun offlinePlaybackNotice(access: OfflinePlaybackAccess): OfflinePlaybackNotice? = when (access.result) {
    OfflinePlaybackResult.Allowed -> null
    OfflinePlaybackResult.NotSignedIn -> OfflinePlaybackNotice.NOT_SIGNED_IN
    OfflinePlaybackResult.NoCache,
    OfflinePlaybackResult.ClockTampered,
    OfflinePlaybackResult.GracePeriodExpired -> OfflinePlaybackNotice.REAUTHENTICATE
    OfflinePlaybackResult.PremiumExpired -> when {
        !access.isOnline -> OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED
        access.serverVerified -> OfflinePlaybackNotice.PREMIUM_EXPIRED
        else -> OfflinePlaybackNotice.REAUTHENTICATE
    }
}

internal const val GRACE_PERIOD_MILLIS = 7L * 24 * 60 * 60 * 1000
internal const val CLOCK_TOLERANCE_MILLIS = 5L * 60 * 1000
internal const val LAST_SEEN_UPDATE_INTERVAL_MILLIS = 90L * 1000

internal fun PremiumCache.offlinePlaybackDeadline(): Long =
    minOf(premiumUntil, lastVerifiedAt + GRACE_PERIOD_MILLIS + 1L)

fun checkOfflinePlayback(
    now: Long,
    currentUid: String?,
    cache: PremiumCache?,
    gracePeriodMillis: Long = GRACE_PERIOD_MILLIS,
    clockToleranceMillis: Long = CLOCK_TOLERANCE_MILLIS
): OfflinePlaybackResult {
    if (currentUid == null) return OfflinePlaybackResult.NotSignedIn
    if (cache == null ||
        cache.uid != currentUid ||
        cache.premiumUntil < 0L ||
        cache.lastVerifiedAt <= 0L ||
        cache.lastSeenTime <= 0L
    ) return OfflinePlaybackResult.NoCache

    if (now < cache.lastSeenTime - clockToleranceMillis) {
        return OfflinePlaybackResult.ClockTampered
    }
    if (now - cache.lastVerifiedAt > gracePeriodMillis) {
        return OfflinePlaybackResult.GracePeriodExpired
    }
    // premiumUntil == 0 is the explicit, verified Free-account sentinel written by saveVerified.
    if (now >= cache.premiumUntil) return OfflinePlaybackResult.PremiumExpired
    return OfflinePlaybackResult.Allowed
}

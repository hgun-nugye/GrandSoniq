package ntu.ntth.grandsoniq.feature.auth.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ntu.ntth.grandsoniq.core.auth.AccountAccessSummary
import ntu.ntth.grandsoniq.core.auth.AccountStatus
import ntu.ntth.grandsoniq.core.auth.ListeningTier
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackAccess
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackResult
import ntu.ntth.grandsoniq.core.auth.PremiumCache
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.checkOfflinePlayback
import ntu.ntth.grandsoniq.core.auth.offlinePlaybackDeadline
import ntu.ntth.grandsoniq.core.database.PremiumCacheRepository
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.core.network.toUserSafe
import javax.inject.Inject
import javax.inject.Singleton

internal data class PremiumAccount(val uid: String, val isPremium: Boolean, val offlineUntil: Long)

@Singleton
class BillingRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val premiumCache: PremiumCacheRepository,
    private val networkMonitor: NetworkMonitor,
    private val authRepository: AuthRepository
) {
    private val _premiumAccount = MutableStateFlow<PremiumAccount?>(null)
    internal val premiumAccount = _premiumAccount.asStateFlow()

    private val _accessSummary = MutableStateFlow(PermissionChecker.summarize(null))
    val accessSummary = _accessSummary.asStateFlow()

    private val _offlinePlaybackAccess = MutableStateFlow<OfflinePlaybackAccess?>(null)
    val offlinePlaybackAccess = _offlinePlaybackAccess.asStateFlow()

    @Volatile
    private var cachedOfflinePlayback: PremiumCache? = null
    @Volatile
    private var lastServerVerifiedMs: Long = 0L
    private var observedUid: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()

    val isPremium: Boolean
        get() {
            val uid = auth.currentUser?.uid ?: return false
            val tracked = _premiumAccount.value
            val summary = _accessSummary.value
            return tracked?.uid == uid &&
                tracked.isPremium &&
                summary.accountStatus == AccountStatus.ACTIVE &&
                summary.effectiveTier == ListeningTier.PREMIUM &&
                !summary.isPremiumExpired
        }

    init {
        auth.addAuthStateListener { session ->
            val uid = session.currentUser?.uid
            if (uid != observedUid) {
                observedUid = uid
                cachedOfflinePlayback = null
                lastServerVerifiedMs = 0L
                _premiumAccount.value = null
                _accessSummary.value = PermissionChecker.summarize(null)
                scope.launch { refreshOfflinePlaybackAccess() }
            }
        }

        scope.launch {
            authRepository.observeCurrentUser().collect { }
        }
        scope.launch {
            authRepository.observeUserSnapshotSync().collect { event ->
                val uid = event?.uid ?: return@collect
                if (uid != auth.currentUser?.uid) return@collect
                if (event.hasError) {
                    _premiumAccount.value = null
                    _accessSummary.value = PermissionChecker.summarize(null)
                } else if (!event.hasPendingWrites) {
                    val summary = updatePremiumAccount(uid, event.user)
                    if (!event.isFromCache) {
                        lastServerVerifiedMs = event.snapshotAtMs
                    }
                    if (uid == auth.currentUser?.uid) {
                        premiumCache.saveVerifiedSnapshot(
                            uid = uid,
                            premiumUntil = summary.offlinePremiumUntil(),
                            now = event.snapshotAtMs,
                            isFromCache = event.isFromCache,
                            hasPendingWrites = event.hasPendingWrites
                        )
                    }
                }
            }
        }

        scope.launch {
            while (true) {
                delay(PREMIUM_CACHE_REFRESH_INTERVAL_MILLIS)
                refreshOfflinePlaybackAccess()
            }
        }
        scope.launch {
            networkMonitor.status.map { it.isOnline }.distinctUntilChanged().collect {
                refreshOfflinePlaybackAccess()
            }
        }
    }

    internal suspend fun refreshPremiumFlag(uid: String): Boolean {
        return refreshPremiumStatus(uid, force = true) == true
    }

    internal suspend fun refreshPremiumStatus(uid: String, force: Boolean = false): Boolean? {
        return refreshMutex.withLock {
            if (uid != auth.currentUser?.uid || !networkMonitor.currentStatus().isOnline) {
                return@withLock null
            }
            val now = System.currentTimeMillis()
            if (!force && shouldSkipServerVerify(cachedOfflinePlayback?.uid, uid, lastServerVerifiedMs, now)) {
                return@withLock isPremium
            }
            val snapshot = try {
                withTimeoutOrNull(SERVER_VERIFY_TIMEOUT_MILLIS) {
                    firestore.collection("users").document(uid).get(Source.SERVER).await()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } ?: return@withLock null
            if (uid != auth.currentUser?.uid || snapshot.metadata.isFromCache ||
                snapshot.metadata.hasPendingWrites()
            ) return@withLock null

            val serverUser = snapshot.toUserSafe()
            val existingSummary = _accessSummary.value
            val mergedUser = if (serverUser != null && uid == observedUid &&
                serverUser.adminRoles.isEmpty() && existingSummary.adminRoles.isNotEmpty()
            ) {
                serverUser.copy(
                    adminRoles = existingSummary.adminRoles.toList(),
                    managedArtistIds = serverUser.managedArtistIds.ifEmpty { existingSummary.managedArtistIds.toList() },
                    representedPublishers = serverUser.representedPublishers.ifEmpty { existingSummary.representedPublishers }
                )
            } else {
                serverUser
            }
            val summary = updatePremiumAccount(uid, mergedUser)
            lastServerVerifiedMs = System.currentTimeMillis()
            try {
                premiumCache.saveVerifiedSnapshot(
                    uid = uid,
                    premiumUntil = summary.offlinePremiumUntil(),
                    now = lastServerVerifiedMs,
                    isFromCache = snapshot.metadata.isFromCache,
                    hasPendingWrites = snapshot.metadata.hasPendingWrites()
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Premium state is still refreshed; a local cache write can be retried later.
            }
            summary.hasEffectivePremium
        }
    }

    suspend fun refreshOfflinePlaybackAccess(now: Long = System.currentTimeMillis()): OfflinePlaybackAccess {
        val uid = auth.currentUser?.uid
        val online = networkMonitor.currentStatus().isOnline
        val serverResult = if (uid != null && online) refreshPremiumStatus(uid) else null
        val serverVerified = uid != null && online &&
            (serverResult != null || (lastServerVerifiedMs > 0L && (now - lastServerVerifiedMs) < SERVER_VERIFY_MIN_INTERVAL_MILLIS))
        val cache = uid?.let { currentUid ->
            runCatching { premiumCache.updateLastSeenTime(currentUid, now) ?: premiumCache.read(currentUid) }
                .getOrNull() ?: runCatching { premiumCache.read(currentUid) }.getOrNull()
        }
        if (uid == auth.currentUser?.uid) cachedOfflinePlayback = cache
        return currentOfflinePlaybackAccess(now, serverVerified).also { _offlinePlaybackAccess.value = it }
    }

    internal fun currentOfflinePlaybackAccess(
        now: Long = System.currentTimeMillis(),
        serverVerified: Boolean = false
    ): OfflinePlaybackAccess {
        val uid = auth.currentUser?.uid
        val account = _premiumAccount.value
        val cache = cachedOfflinePlayback?.let {
            if (account?.uid == it.uid && account.offlineUntil < it.premiumUntil) {
                it.copy(premiumUntil = account.offlineUntil)
            } else it
        }
        val result = checkOfflinePlayback(now, uid, cache)
        return OfflinePlaybackAccess(
            result = result,
            isOnline = networkMonitor.currentStatus().isOnline,
            serverVerified = serverVerified,
            validUntilMillis = cache?.offlinePlaybackDeadline().takeIf { result == OfflinePlaybackResult.Allowed }
        )
    }

    fun onAppForegrounded() {
        scope.launch { refreshOfflinePlaybackAccess() }
    }

    private fun updatePremiumAccount(uid: String, user: User?): AccountAccessSummary {
        val summary = PermissionChecker.summarize(user)
        _accessSummary.value = summary
        _premiumAccount.value = PremiumAccount(uid, summary.hasEffectivePremium, summary.offlinePremiumUntil() ?: 0L)
        _offlinePlaybackAccess.value = currentOfflinePlaybackAccess()
        return summary
    }

    internal companion object {
        const val PREMIUM_CACHE_REFRESH_INTERVAL_MILLIS = 60L * 60L * 1000L
        const val SERVER_VERIFY_MIN_INTERVAL_MILLIS = 10L * 60L * 1000L
        const val SERVER_VERIFY_TIMEOUT_MILLIS = 5_000L

        internal fun shouldSkipServerVerify(
            cachedUid: String?,
            uid: String,
            lastVerifiedAtMs: Long,
            nowMs: Long,
            minIntervalMs: Long = SERVER_VERIFY_MIN_INTERVAL_MILLIS
        ): Boolean = cachedUid == uid &&
            lastVerifiedAtMs > 0L &&
            (nowMs - lastVerifiedAtMs) < minIntervalMs
    }
}

internal fun AccountAccessSummary.offlinePremiumUntil(): Long? = when {
    accountStatus != AccountStatus.ACTIVE -> null
    isPremiumRoleExempt -> Long.MAX_VALUE
    rawTier == ListeningTier.PREMIUM -> premiumUntil
    else -> null
}

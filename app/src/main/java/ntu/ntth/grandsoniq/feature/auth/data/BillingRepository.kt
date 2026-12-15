package ntu.ntth.grandsoniq.feature.auth.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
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
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.core.network.toUserSafe
import javax.inject.Inject
import javax.inject.Singleton

internal data class PremiumAccount(val uid: String, val isPremium: Boolean)

@Singleton
class BillingRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val premiumCache: PremiumCacheRepository,
    private val networkMonitor: NetworkMonitor
) {
    private val _premiumAccount = MutableStateFlow<PremiumAccount?>(null)
    internal val premiumAccount = _premiumAccount.asStateFlow()

    private val _accessSummary = MutableStateFlow(PermissionChecker.summarize(null))
    val accessSummary = _accessSummary.asStateFlow()

    private val _offlinePlaybackAccess = MutableStateFlow<OfflinePlaybackAccess?>(null)
    val offlinePlaybackAccess = _offlinePlaybackAccess.asStateFlow()

    @Volatile
    private var cachedOfflinePlayback: PremiumCache? = null
    private var observedUid: String? = null
    private var registration: ListenerRegistration? = null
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
                registration?.remove()
                observedUid = uid
                cachedOfflinePlayback = null
                _premiumAccount.value = null
                _accessSummary.value = PermissionChecker.summarize(null)
                registration = uid?.let {
                    firestore.collection("users").document(it)
                        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                            if (uid != auth.currentUser?.uid) return@addSnapshotListener
                            if (error != null) {
                                _premiumAccount.value = null
                                _accessSummary.value = PermissionChecker.summarize(null)
                            } else if (snapshot != null && !snapshot.metadata.hasPendingWrites()) {
                                val summary = updatePremiumAccount(uid, snapshot)
                                scope.launch {
                                    if (uid == auth.currentUser?.uid) {
                                        premiumCache.saveVerifiedSnapshot(
                                            uid = uid,
                                            premiumUntil = summary.offlinePremiumUntil(),
                                            now = System.currentTimeMillis(),
                                            isFromCache = snapshot.metadata.isFromCache,
                                            hasPendingWrites = snapshot.metadata.hasPendingWrites()
                                        )
                                    }
                                }
                            }
                        }
                }
                scope.launch { refreshOfflinePlaybackAccess() }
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
        return refreshPremiumStatus(uid) == true
    }

    internal suspend fun refreshPremiumStatus(uid: String): Boolean? {
        return refreshMutex.withLock {
            if (uid != auth.currentUser?.uid || !networkMonitor.currentStatus().isOnline) {
                return@withLock null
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

            val summary = updatePremiumAccount(uid, snapshot)
            try {
                premiumCache.saveVerifiedSnapshot(
                    uid = uid,
                    premiumUntil = summary.offlinePremiumUntil(),
                    now = System.currentTimeMillis(),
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
        val serverVerified = uid != null && online && refreshPremiumStatus(uid) != null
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
        val cache = cachedOfflinePlayback
        val result = checkOfflinePlayback(now, auth.currentUser?.uid, cache)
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

    private fun updatePremiumAccount(uid: String, snapshot: DocumentSnapshot): AccountAccessSummary {
        val summary = PermissionChecker.summarize(snapshot.toUserSafe())
        _accessSummary.value = summary
        _premiumAccount.value = PremiumAccount(uid, summary.hasEffectivePremium)
        return summary
    }

    private companion object {
        const val PREMIUM_CACHE_REFRESH_INTERVAL_MILLIS = 60L * 60L * 1000L
        const val SERVER_VERIFY_TIMEOUT_MILLIS = 5_000L
    }
}

internal fun AccountAccessSummary.offlinePremiumUntil(): Long? =
    premiumUntil?.takeIf { accountStatus == AccountStatus.ACTIVE && rawTier == ListeningTier.PREMIUM }

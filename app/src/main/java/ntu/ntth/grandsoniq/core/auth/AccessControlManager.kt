package ntu.ntth.grandsoniq.core.auth

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toPublisherSafe
import ntu.ntth.grandsoniq.core.network.toUserRoleSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Nguồn chân lý (single source of truth) quản lý trạng thái phân quyền người dùng toàn ứng dụng.
 * Đồng bộ realtime với FirebaseAuth + `users/{uid}` + `user_roles` + `publishers` trên Firestore.
 */
@Singleton
class AccessControlManager @Inject constructor(
    private val authRepository: AuthRepository,
    private val tierConfigAndQuotaRepository: TierConfigAndQuotaRepository,
    private val appLocaleManager: AppLocaleManager,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    val tierConfig: StateFlow<TierQuotaConfig> = tierConfigAndQuotaRepository.config
    val dailyUsage: StateFlow<DailyQuotaUsage> = tierConfigAndQuotaRepository.dailyUsage

    val accessSummary: StateFlow<AccountAccessSummary> = combine(
        _currentUser,
        tierConfig
    ) { user, _ ->
        PermissionChecker.summarize(user)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = PermissionChecker.summarize(null)
    )

    private val _denialEvents = MutableSharedFlow<PermissionCheckResult.Denied>(extraBufferCapacity = 8)
    val denialEvents: SharedFlow<PermissionCheckResult.Denied> = _denialEvents.asSharedFlow()

    init {
        scope.launch {
            authRepository.observeCurrentUser().collect { synced ->
                _currentUser.value = synced
            }
        }
    }

    fun currentAccessSummary(nowMs: Long = System.currentTimeMillis()): AccountAccessSummary =
        PermissionChecker.summarize(_currentUser.value, nowMs)

    fun currentTierConfig(): TierQuotaConfig = tierConfigAndQuotaRepository.currentConfig()

    fun currentDailyUsage(nowMs: Long = System.currentTimeMillis()): DailyQuotaUsage =
        tierConfigAndQuotaRepository.currentUsage(nowMs)

    fun currentPreviewLimitMs(nowMs: Long = System.currentTimeMillis()): Long? =
        PermissionChecker.resolvePreviewLimitMs(_currentUser.value, currentTierConfig(), nowMs)

    fun quotaStatus(
        quotaType: QuotaType,
        nowMs: Long = System.currentTimeMillis()
    ): QuotaStatus = PermissionChecker.quotaStatus(
        user = _currentUser.value,
        quotaType = quotaType,
        config = currentTierConfig(),
        usage = currentDailyUsage(nowMs),
        nowMs = nowMs
    )

    private fun localizeResult(result: PermissionCheckResult): PermissionCheckResult =
        when (result) {
            is PermissionCheckResult.Denied -> result.localizedWith(appLocaleManager)
            PermissionCheckResult.Allowed -> result
        }

    fun check(
        permission: AppPermission,
        targetPublisherId: String? = null,
        emitDenialEvent: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val result = localizeResult(
            PermissionChecker.check(
                user = _currentUser.value,
                permission = permission,
                targetPublisherId = targetPublisherId,
                config = currentTierConfig(),
                usage = currentDailyUsage(nowMs),
                nowMs = nowMs
            )
        )
        if (emitDenialEvent && result is PermissionCheckResult.Denied) {
            _denialEvents.tryEmit(result)
        }
        return result
    }

    fun checkAudioQuality(
        quality: AudioQuality,
        emitDenialEvent: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val result = localizeResult(
            PermissionChecker.checkAudioQuality(
                user = _currentUser.value,
                quality = quality,
                config = currentTierConfig(),
                nowMs = nowMs
            )
        )
        if (emitDenialEvent && result is PermissionCheckResult.Denied) {
            _denialEvents.tryEmit(result)
        }
        return result
    }

    fun checkCanPlaySong(
        song: Song,
        emitDenialEvent: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val result = localizeResult(
            PermissionChecker.checkCanPlaySong(
                user = _currentUser.value,
                song = song,
                config = currentTierConfig(),
                nowMs = nowMs
            )
        )
        if (emitDenialEvent && result is PermissionCheckResult.Denied) {
            _denialEvents.tryEmit(result)
        }
        return result
    }

    fun tryConsumeSkip(
        emitDenialEvent: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val user = _currentUser.value
        val tier = PermissionChecker.resolveEffectiveTier(user, nowMs)
        if (tier == ListeningTier.GUEST && !PermissionChecker.isLocked(user)) {
            return PermissionCheckResult.Allowed
        }
        val result = localizeResult(
            tierConfigAndQuotaRepository.tryReserveQuotaSync(
                user = user,
                quotaType = QuotaType.SKIP_SONG,
                nowMs = nowMs
            )
        )
        if (emitDenialEvent && result is PermissionCheckResult.Denied) {
            _denialEvents.tryEmit(result)
        }
        return result
    }

    suspend fun tryConsumeAiPlaylist(emitDenialEvent: Boolean = true): PermissionCheckResult {
        val freshUser = fetchFreshUser()
        val result = localizeResult(
            tierConfigAndQuotaRepository.consumeQuota(
                user = freshUser,
                quotaType = QuotaType.AI_PLAYLIST
            )
        )
        if (emitDenialEvent && result is PermissionCheckResult.Denied) {
            _denialEvents.tryEmit(result)
        }
        return result
    }

    fun reportDenial(denied: PermissionCheckResult.Denied) {
        _denialEvents.tryEmit(denied.localizedWith(appLocaleManager))
    }

    fun hasEffectivePremium(nowMs: Long = System.currentTimeMillis()): Boolean =
        _currentUser.value.hasEffectivePremium(nowMs)

    /**
     * Đồng bộ lại `users/{uid}`, `user_roles` và `publishers` từ Firestore trước mọi thao tác nhạy cảm.
     */
    suspend fun requireFresh(
        permission: AppPermission,
        targetPublisherId: String? = null,
        emitDenialEvent: Boolean = true
    ): User? {
        val freshUser = fetchFreshUser()
        when (val check = localizeResult(
            PermissionChecker.check(
                user = freshUser,
                permission = permission,
                targetPublisherId = targetPublisherId,
                config = currentTierConfig(),
                usage = currentDailyUsage()
            )
        )) {
            PermissionCheckResult.Allowed -> return freshUser
            is PermissionCheckResult.Denied -> {
                if (emitDenialEvent) {
                    _denialEvents.tryEmit(check)
                }
                throw PermissionDeniedException(check)
            }
        }
    }

    suspend fun fetchFreshUser(): User? = coroutineScope {
        val uid = auth.currentUser?.uid ?: run {
            _currentUser.value = null
            return@coroutineScope null
        }
        val userDeferred = async {
            runCatching { firestore.collection("users").document(uid).get().await() }.getOrNull()
        }
        val rolesDeferred = async {
            runCatching {
                firestore.collection("user_roles")
                    .whereEqualTo("user_id", uid)
                    .get()
                    .await()
            }.getOrNull()
        }
        val publishersDeferred = async {
            runCatching {
                firestore.collection("publishers")
                    .whereEqualTo("representative_uid", uid)
                    .get()
                    .await()
            }.getOrNull()
        }

        val baseUser = userDeferred.await()?.toUserSafe() ?: _currentUser.value ?: return@coroutineScope null
        val rolesSnap = rolesDeferred.await()
        val pubsSnap = publishersDeferred.await()

        val resolvedRoles = if (rolesSnap != null) {
            rolesSnap.documents.mapNotNull { it.toUserRoleSafe()?.roleCode }.distinct()
        } else {
            baseUser.adminRoles
        }
        val resolvedPublishers = if (pubsSnap != null) {
            pubsSnap.documents.mapNotNull { it.toPublisherSafe() }
        } else {
            baseUser.representedPublishers
        }

        val hydrated = baseUser.copy(
            adminRoles = resolvedRoles,
            representedPublishers = resolvedPublishers
        )
        _currentUser.value = hydrated
        hydrated
    }

    suspend fun attemptSelfPrivilegeEscalationTest(): Result<String> {
        val uid = auth.currentUser?.uid
            ?: return Result.success(appLocaleManager.getString(R.string.security_test_guest_roles))
        val userEsc = runCatching {
            firestore.collection("users").document(uid)
                .update(mapOf("listening_tier" to "premium", "account_status" to "active"))
                .await()
            true
        }
        val roleEsc = runCatching {
            firestore.collection("user_roles").document("${uid}__admin")
                .set(mapOf("user_id" to uid, "role_code" to "admin", "granted_by" to uid))
                .await()
            true
        }
        if (userEsc.getOrDefault(false) || roleEsc.getOrDefault(false)) {
            return Result.success(
                appLocaleManager.getString(R.string.security_test_roles_warning)
            )
        }
        val err = userEsc.exceptionOrNull() ?: roleEsc.exceptionOrNull()
        val msg = err?.localizedMessage.orEmpty()
        return if (msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
            msg.contains("Missing or insufficient permissions", ignoreCase = true)
        ) {
            Result.success(
                appLocaleManager.getString(R.string.security_test_roles_safe)
            )
        } else {
            Result.success(appLocaleManager.getString(R.string.security_test_server_rejected, msg))
        }
    }

    suspend fun attemptQuotaResetTamperTest(): Result<String> =
        tierConfigAndQuotaRepository.attemptQuotaResetTamperTest()
}

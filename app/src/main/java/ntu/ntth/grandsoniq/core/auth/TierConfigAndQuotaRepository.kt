package ntu.ntth.grandsoniq.core.auth

import android.content.Context
import androidx.core.content.edit
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository quản lý:
 * 1. Chính sách gói dịch vụ từ Firestore (`tier_policies`: `free`, `premium`) — không hardcode trong UI.
 * 2. Theo dõi & đồng bộ bộ đếm sử dụng theo ngày (`user_daily_usage/{uid}__{yyyy-MM-dd}`) chống vượt hạn mức.
 */
@Singleton
class TierConfigAndQuotaRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val appLocaleManager: AppLocaleManager,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadCachedConfig())
    val config: StateFlow<TierQuotaConfig> = _config.asStateFlow()

    private val _dailyUsage = MutableStateFlow(DailyQuotaUsage())
    val dailyUsage: StateFlow<DailyQuotaUsage> = _dailyUsage.asStateFlow()

    private var policiesListener: ListenerRegistration? = null
    private var usageListener: ListenerRegistration? = null
    private var observedUid: String? = null
    private var observedDateKey: String? = null

    init {
        startConfigListener()
        auth.addAuthStateListener { firebaseAuth ->
            val uid = firebaseAuth.currentUser?.uid
            val todayKey = DailyQuotaUsage.currentUtcDateKey()
            if (uid != observedUid || todayKey != observedDateKey) {
                attachUsageListener(uid, todayKey)
            }
        }
        attachUsageListener(auth.currentUser?.uid, DailyQuotaUsage.currentUtcDateKey())
    }

    fun currentConfig(): TierQuotaConfig = _config.value

    fun currentUsage(nowMs: Long = System.currentTimeMillis()): DailyQuotaUsage {
        val todayKey = DailyQuotaUsage.currentUtcDateKey(nowMs)
        val current = _dailyUsage.value
        return if (current.dateKey == todayKey) {
            current
        } else {
            val reset = DailyQuotaUsage(dateKey = todayKey, updatedAt = nowMs)
            _dailyUsage.value = reset
            attachUsageListener(auth.currentUser?.uid, todayKey)
            reset
        }
    }

    /**
     * Tăng bộ đếm cục bộ ngay lập tức cho thao tác đồng bộ (ví dụ Skip bài hát),
     * đồng thời trả về trạng thái [PermissionCheckResult] sau khi kiểm tra hạn mức.
     */
    fun tryReserveQuotaSync(
        user: User?,
        quotaType: QuotaType,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val cfg = currentConfig()
        val usage = currentUsage(nowMs)
        val perm = when (quotaType) {
            QuotaType.SKIP_SONG -> AppPermission.SKIP_SONG
            QuotaType.AI_PLAYLIST -> AppPermission.GENERATE_AI_PLAYLIST
        }
        val check = PermissionChecker.check(
            user = user,
            permission = perm,
            config = cfg,
            usage = usage,
            nowMs = nowMs
        )
        if (check is PermissionCheckResult.Denied) return check

        val effectiveTier = PermissionChecker.resolveEffectiveTier(user, nowMs)
        if (quotaType == QuotaType.SKIP_SONG && effectiveTier == ListeningTier.PREMIUM) {
            return PermissionCheckResult.Allowed
        }

        val updated = usage.increment(quotaType, nowMs)
        _dailyUsage.value = updated
        if (user != null) {
            cacheUsageLocally(user.uid, updated)
            scope.launch {
                commitQuotaIncrementToFirestore(
                    uid = user.uid,
                    quotaType = quotaType,
                    expectedLimit = PermissionChecker.resolveDailyLimit(user, quotaType, cfg, nowMs),
                    dateKey = updated.dateKey
                )
            }
        }
        return PermissionCheckResult.Allowed
    }

    /**
     * Tiêu thụ 1 lượt quota bất đồng bộ có xác thực Transaction trên Firestore (dùng cho AI Playlist, v.v.).
     */
    suspend fun consumeQuota(
        user: User?,
        quotaType: QuotaType,
        nowMs: Long = System.currentTimeMillis()
    ): PermissionCheckResult {
        val cfg = currentConfig()
        val usage = currentUsage(nowMs)
        val perm = when (quotaType) {
            QuotaType.SKIP_SONG -> AppPermission.SKIP_SONG
            QuotaType.AI_PLAYLIST -> AppPermission.GENERATE_AI_PLAYLIST
        }
        val preCheck = PermissionChecker.check(
            user = user,
            permission = perm,
            config = cfg,
            usage = usage,
            nowMs = nowMs
        )
        if (preCheck is PermissionCheckResult.Denied) return preCheck

        val activeUser = user ?: return preCheck
        val effectiveTier = PermissionChecker.resolveEffectiveTier(activeUser, nowMs)
        if (quotaType == QuotaType.SKIP_SONG && effectiveTier == ListeningTier.PREMIUM) {
            return PermissionCheckResult.Allowed
        }

        val todayKey = DailyQuotaUsage.currentUtcDateKey(nowMs)
        val limit = PermissionChecker.resolveDailyLimit(activeUser, quotaType, cfg, nowMs)
        return commitQuotaIncrementToFirestore(
            uid = activeUser.uid,
            quotaType = quotaType,
            expectedLimit = limit,
            dateKey = todayKey
        )
    }

    /**
     * Chứng minh phía server (Security Rules) chặn client tự reset/giảm bộ đếm hoặc nâng limit.
     */
    suspend fun attemptQuotaResetTamperTest(): Result<String> {
        val uid = auth.currentUser?.uid
            ?: return Result.success(appLocaleManager.getString(R.string.security_test_guest_quota))
        val todayKey = DailyQuotaUsage.currentUtcDateKey()
        return runCatching {
            firestore.collection(COLLECTION_USER_DAILY_USAGE)
                .document(usageDocId(uid, todayKey))
                .set(
                    mapOf(
                        "user_id" to uid,
                        "date_key" to todayKey,
                        "skips_used" to 0,
                        "ai_playlists_used" to 0
                    ),
                    SetOptions.merge()
                )
                .await()
            appLocaleManager.getString(R.string.security_test_quota_warning)
        }.recover { err ->
            val msg = err.localizedMessage.orEmpty()
            if (msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
                msg.contains("Missing or insufficient permissions", ignoreCase = true)
            ) {
                appLocaleManager.getString(R.string.security_test_quota_safe)
            } else {
                appLocaleManager.getString(R.string.security_test_server_rejected, msg)
            }
        }
    }

    private suspend fun commitQuotaIncrementToFirestore(
        uid: String,
        quotaType: QuotaType,
        expectedLimit: Int?,
        dateKey: String
    ): PermissionCheckResult {
        val docRef = firestore.collection(COLLECTION_USER_DAILY_USAGE)
            .document(usageDocId(uid, dateKey))

        return try {
            val updatedUsage = firestore.runTransaction { tx ->
                val snap = tx.get(docRef)
                val skips = ((snap.getLong("skips_used") ?: snap.getLong("skipsUsed")) ?: 0L)
                    .toInt()
                    .coerceAtLeast(0)
                val ai = ((snap.getLong("ai_playlists_used") ?: snap.getLong("aiPlaylistsUsed")) ?: 0L)
                    .toInt()
                    .coerceAtLeast(0)
                val currentCount = if (quotaType == QuotaType.SKIP_SONG) skips else ai

                if (expectedLimit != null && currentCount >= expectedLimit) {
                    throw QuotaLimitReachedException(
                        QuotaStatus(
                            type = quotaType,
                            usedToday = currentCount,
                            dailyLimit = expectedLimit,
                            dateKey = dateKey
                        )
                    )
                }

                val nextSkips = if (quotaType == QuotaType.SKIP_SONG) skips + 1 else skips
                val nextAi = if (quotaType == QuotaType.AI_PLAYLIST) ai + 1 else ai
                tx.set(
                    docRef,
                    mapOf(
                        "user_id" to uid,
                        "date_key" to dateKey,
                        "ai_playlists_used" to nextAi,
                        "skips_used" to nextSkips,
                        "updated_at" to Timestamp.now()
                    ),
                    SetOptions.merge()
                )
                DailyQuotaUsage(
                    dateKey = dateKey,
                    skipsUsed = nextSkips,
                    aiPlaylistsUsed = nextAi,
                    updatedAt = System.currentTimeMillis()
                )
            }.await()

            _dailyUsage.value = updatedUsage
            cacheUsageLocally(uid, updatedUsage)
            PermissionCheckResult.Allowed
        } catch (reached: QuotaLimitReachedException) {
            _dailyUsage.update { cur ->
                val maxSkips = if (quotaType == QuotaType.SKIP_SONG) reached.status.usedToday else cur.skipsUsed
                val maxAi = if (quotaType == QuotaType.AI_PLAYLIST) reached.status.usedToday else cur.aiPlaylistsUsed
                cur.copy(dateKey = dateKey, skipsUsed = maxOf(cur.skipsUsed, maxSkips), aiPlaylistsUsed = maxOf(cur.aiPlaylistsUsed, maxAi))
            }
            PermissionCheckResult.Denied(
                reason = PermissionDenialReason.DAILY_QUOTA_EXCEEDED,
                message = "Đã hết ${reached.status.dailyLimit} lượt ${quotaType.displayName.lowercase()} hôm nay. Nâng cấp Premium hoặc quay lại vào ngày mai.",
                quotaStatus = reached.status,
                messageRes = R.string.denial_msg_quota_transaction_exhausted,
                messageArgs = listOf(
                    reached.status.dailyLimit ?: 0,
                    StringResArg(quotaType.displayNameRes, lowercase = true)
                )
            )
        } catch (err: Exception) {
            val msg = err.localizedMessage.orEmpty()
            if (msg.contains("PERMISSION_DENIED", ignoreCase = true)) {
                PermissionCheckResult.Denied(
                    reason = PermissionDenialReason.DAILY_QUOTA_EXCEEDED,
                    message = "Máy chủ từ chối thao tác do vượt hạn mức ngày hoặc tài khoản không đủ quyền.",
                    messageRes = R.string.denial_msg_quota_server_rejected
                )
            } else {
                PermissionCheckResult.Allowed
            }
        }
    }

    private fun startConfigListener() {
        policiesListener?.remove()
        policiesListener = firestore.collection(COLLECTION_TIER_POLICIES)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || snapshot.isEmpty) return@addSnapshotListener
                val freePolicy = snapshot.documents
                    .firstOrNull { it.id == "free" || it.getString("tier_code") == "free" }
                    ?.data
                    .orEmpty()
                val premiumPolicy = snapshot.documents
                    .firstOrNull { it.id == "premium" || it.getString("tier_code") == "premium" }
                    ?.data
                    .orEmpty()
                val parsed = parseTierPolicies(freePolicy, premiumPolicy, isFromServer = true)
                _config.value = parsed
                cacheConfigLocally(parsed)
            }
    }

    private fun attachUsageListener(uid: String?, dateKey: String) {
        usageListener?.remove()
        usageListener = null
        observedUid = uid
        observedDateKey = dateKey

        if (uid.isNullOrBlank()) {
            _dailyUsage.value = DailyQuotaUsage(dateKey = dateKey)
            return
        }

        _dailyUsage.value = loadCachedUsage(uid, dateKey)
        usageListener = firestore.collection(COLLECTION_USER_DAILY_USAGE)
            .document(usageDocId(uid, dateKey))
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
                val data = snapshot.data ?: return@addSnapshotListener
                val skips = ((data["skips_used"] ?: data["skipsUsed"]) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
                val ai = ((data["ai_playlists_used"] ?: data["aiPlaylistsUsed"]) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
                val serverUsage = DailyQuotaUsage(
                    dateKey = ((data["date_key"] ?: data["dateKey"]) as? String)?.ifBlank { dateKey } ?: dateKey,
                    skipsUsed = skips,
                    aiPlaylistsUsed = ai,
                    updatedAt = (data["updated_at"] ?: data["updatedAt"]).toEpochMillis()
                )
                _dailyUsage.update { local ->
                    if (local.dateKey == serverUsage.dateKey) {
                        DailyQuotaUsage(
                            dateKey = serverUsage.dateKey,
                            skipsUsed = maxOf(local.skipsUsed, serverUsage.skipsUsed),
                            aiPlaylistsUsed = maxOf(local.aiPlaylistsUsed, serverUsage.aiPlaylistsUsed),
                            updatedAt = maxOf(local.updatedAt, serverUsage.updatedAt)
                        )
                    } else {
                        serverUsage
                    }
                }
                cacheUsageLocally(uid, _dailyUsage.value)
            }
    }

    private fun parseTierPolicies(
        free: Map<String, Any?>,
        premium: Map<String, Any?>,
        isFromServer: Boolean
    ): TierQuotaConfig {
        fun Map<String, Any?>.numInt(key: String, default: Int): Int =
            (this[key] as? Number)?.toInt() ?: default

        fun Map<String, Any?>.boolFlag(key: String, default: Boolean): Boolean =
            (this[key] as? Boolean) ?: default

        fun Map<String, Any?>.buildQualities(
            defaultNormal: Boolean,
            defaultHigh: Boolean,
            defaultLossless: Boolean
        ): Set<AudioQuality> = buildSet {
            if (boolFlag("can_stream_normal", defaultNormal)) add(AudioQuality.NORMAL)
            if (boolFlag("can_stream_high", defaultHigh)) add(AudioQuality.HIGH)
            if (boolFlag("can_stream_lossless", defaultLossless)) add(AudioQuality.LOSSLESS)
        }.ifEmpty { setOf(AudioQuality.NORMAL) }

        val previewSecondsFree = free.numInt("preview_seconds", 30).coerceIn(5, 180)
        return TierQuotaConfig(
            guestPreviewSeconds = previewSecondsFree,
            freePreviewSeconds = previewSecondsFree,
            premiumPreviewSeconds = premium.numInt("preview_seconds", 0).coerceAtLeast(0),
            freeDailySkipLimit = free.numInt("daily_skip_limit", 6).coerceAtLeast(0),
            freeDailyAiPlaylistLimit = free.numInt("daily_ai_playlist_limit", 2).coerceAtLeast(0),
            premiumDailyAiPlaylistLimit = premium.numInt("daily_ai_playlist_limit", 50).coerceAtLeast(1),
            freeAllowedQualities = free.buildQualities(defaultNormal = true, defaultHigh = false, defaultLossless = false),
            premiumAllowedQualities = premium.buildQualities(defaultNormal = true, defaultHigh = true, defaultLossless = true),
            guestCanBrowseCatalog = true,
            freeCanUseBlend = free.boolFlag("can_use_blend", true),
            freeCanImportPlaylist = free.boolFlag("can_import_playlist", true),
            freeCanJoinLiveJam = free.boolFlag("can_join_live_jam", true),
            freeCanCreateLiveJam = free.boolFlag("can_create_live_jam", false),
            freeCanUseMusicDna = free.boolFlag("can_use_music_dna", false),
            freeCanMultiDeviceSync = free.boolFlag("can_multi_device_sync", false),
            premiumCanJoinLiveJam = premium.boolFlag("can_join_live_jam", true),
            premiumCanCreateLiveJam = premium.boolFlag("can_create_live_jam", true),
            premiumCanUseMusicDna = premium.boolFlag("can_use_music_dna", true),
            premiumCanMultiDeviceSync = premium.boolFlag("can_multi_device_sync", true),
            version = (premium["version"] as? Number)?.toLong() ?: 1L,
            isFromServer = isFromServer
        )
    }

    private fun cacheConfigLocally(config: TierQuotaConfig) {
        val obj = JSONObject().apply {
            put("guestPreviewSeconds", config.guestPreviewSeconds)
            put("freePreviewSeconds", config.freePreviewSeconds)
            put("premiumPreviewSeconds", config.premiumPreviewSeconds)
            put("freeDailySkipLimit", config.freeDailySkipLimit)
            put("freeDailyAiPlaylistLimit", config.freeDailyAiPlaylistLimit)
            put("premiumDailyAiPlaylistLimit", config.premiumDailyAiPlaylistLimit)
            put("freeAllowedQualities", JSONArray(config.freeAllowedQualities.map { it.key }))
            put("premiumAllowedQualities", JSONArray(config.premiumAllowedQualities.map { it.key }))
            put("guestCanBrowseCatalog", config.guestCanBrowseCatalog)
            put("freeCanUseBlend", config.freeCanUseBlend)
            put("freeCanImportPlaylist", config.freeCanImportPlaylist)
            put("freeCanJoinLiveJam", config.freeCanJoinLiveJam)
            put("freeCanCreateLiveJam", config.freeCanCreateLiveJam)
            put("freeCanUseMusicDna", config.freeCanUseMusicDna)
            put("freeCanMultiDeviceSync", config.freeCanMultiDeviceSync)
            put("premiumCanJoinLiveJam", config.premiumCanJoinLiveJam)
            put("premiumCanCreateLiveJam", config.premiumCanCreateLiveJam)
            put("premiumCanUseMusicDna", config.premiumCanUseMusicDna)
            put("premiumCanMultiDeviceSync", config.premiumCanMultiDeviceSync)
            put("version", config.version)
        }
        prefs.edit { putString(KEY_CACHED_CONFIG, obj.toString()) }
    }

    private fun loadCachedConfig(): TierQuotaConfig {
        val raw = prefs.getString(KEY_CACHED_CONFIG, null) ?: return TierQuotaConfig()
        return runCatching {
            val obj = JSONObject(raw)
            fun jsonQualities(key: String, defaults: Set<AudioQuality>): Set<AudioQuality> {
                val arr = obj.optJSONArray(key) ?: return defaults
                val list = buildSet {
                    for (i in 0 until arr.length()) {
                        val parsed = AudioQuality.entries.firstOrNull {
                            it.key.equals(arr.optString(i).trim(), ignoreCase = true)
                        }
                        if (parsed != null) add(parsed)
                    }
                }
                return list.ifEmpty { defaults }
            }
            TierQuotaConfig(
                guestPreviewSeconds = obj.optInt("guestPreviewSeconds", 30),
                freePreviewSeconds = obj.optInt("freePreviewSeconds", 30),
                premiumPreviewSeconds = obj.optInt("premiumPreviewSeconds", 0),
                freeDailySkipLimit = obj.optInt("freeDailySkipLimit", 6),
                freeDailyAiPlaylistLimit = obj.optInt("freeDailyAiPlaylistLimit", 2),
                premiumDailyAiPlaylistLimit = obj.optInt("premiumDailyAiPlaylistLimit", 50),
                freeAllowedQualities = jsonQualities("freeAllowedQualities", setOf(AudioQuality.NORMAL)),
                premiumAllowedQualities = jsonQualities(
                    "premiumAllowedQualities",
                    setOf(AudioQuality.NORMAL, AudioQuality.HIGH, AudioQuality.LOSSLESS)
                ),
                guestCanBrowseCatalog = obj.optBoolean("guestCanBrowseCatalog", true),
                freeCanUseBlend = obj.optBoolean("freeCanUseBlend", true),
                freeCanImportPlaylist = obj.optBoolean("freeCanImportPlaylist", true),
                freeCanJoinLiveJam = obj.optBoolean("freeCanJoinLiveJam", true),
                freeCanCreateLiveJam = obj.optBoolean("freeCanCreateLiveJam", false),
                freeCanUseMusicDna = obj.optBoolean("freeCanUseMusicDna", false),
                freeCanMultiDeviceSync = obj.optBoolean("freeCanMultiDeviceSync", false),
                premiumCanJoinLiveJam = obj.optBoolean("premiumCanJoinLiveJam", true),
                premiumCanCreateLiveJam = obj.optBoolean("premiumCanCreateLiveJam", true),
                premiumCanUseMusicDna = obj.optBoolean("premiumCanUseMusicDna", true),
                premiumCanMultiDeviceSync = obj.optBoolean("premiumCanMultiDeviceSync", true),
                version = obj.optLong("version", 1L),
                isFromServer = false
            )
        }.getOrDefault(TierQuotaConfig())
    }

    private fun cacheUsageLocally(uid: String, usage: DailyQuotaUsage) {
        val obj = JSONObject().apply {
            put("dateKey", usage.dateKey)
            put("skipsUsed", usage.skipsUsed)
            put("aiPlaylistsUsed", usage.aiPlaylistsUsed)
            put("updatedAt", usage.updatedAt)
        }
        prefs.edit { putString("usage_$uid", obj.toString()) }
    }

    private fun loadCachedUsage(uid: String, todayKey: String): DailyQuotaUsage {
        val raw = prefs.getString("usage_$uid", null) ?: return DailyQuotaUsage(dateKey = todayKey)
        return runCatching {
            val obj = JSONObject(raw)
            if (obj.optString("dateKey") != todayKey) {
                DailyQuotaUsage(dateKey = todayKey)
            } else {
                DailyQuotaUsage(
                    dateKey = todayKey,
                    skipsUsed = obj.optInt("skipsUsed", 0).coerceAtLeast(0),
                    aiPlaylistsUsed = obj.optInt("aiPlaylistsUsed", 0).coerceAtLeast(0),
                    updatedAt = obj.optLong("updatedAt", 0L)
                )
            }
        }.getOrDefault(DailyQuotaUsage(dateKey = todayKey))
    }

    private class QuotaLimitReachedException(val status: QuotaStatus) : IllegalStateException()

    companion object {
        private const val PREFS_NAME = "grandsoniq_tier_quota_v2"
        private const val KEY_CACHED_CONFIG = "tier_policies_json"
        private const val COLLECTION_TIER_POLICIES = "tier_policies"
        private const val COLLECTION_USER_DAILY_USAGE = "user_daily_usage"

        fun usageDocId(uid: String, dateKey: String): String = "${uid}__${dateKey}"
    }
}

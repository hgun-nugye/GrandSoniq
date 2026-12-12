package ntu.ntth.grandsoniq.core.auth

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Cấu hình chính sách & hạn mức gói nghe được đồng bộ trực tiếp từ collection `tier_policies` (`free`, `premium`).
 * Không hardcode chính sách rải rác trong UI/Service; các giá trị mặc định chỉ làm fallback khi offline lần đầu.
 */
data class TierQuotaConfig(
    val guestPreviewSeconds: Int = 30,
    val freePreviewSeconds: Int = 30,
    val premiumPreviewSeconds: Int = 0,
    val freeDailySkipLimit: Int = 6,
    val freeDailyAiPlaylistLimit: Int = 2,
    val premiumDailyAiPlaylistLimit: Int = 50,
    val freeAllowedQualities: Set<AudioQuality> = setOf(AudioQuality.NORMAL),
    val premiumAllowedQualities: Set<AudioQuality> = setOf(
        AudioQuality.NORMAL,
        AudioQuality.HIGH,
        AudioQuality.LOSSLESS
    ),
    val guestCanBrowseCatalog: Boolean = true,
    val freeCanUseBlend: Boolean = true,
    val freeCanImportPlaylist: Boolean = true,
    val freeCanJoinLiveJam: Boolean = true,
    val freeCanCreateLiveJam: Boolean = false,
    val freeCanUseMusicDna: Boolean = false,
    val freeCanMultiDeviceSync: Boolean = false,
    val premiumCanJoinLiveJam: Boolean = true,
    val premiumCanCreateLiveJam: Boolean = true,
    val premiumCanUseMusicDna: Boolean = true,
    val premiumCanMultiDeviceSync: Boolean = true,
    val version: Long = 1L,
    val isFromServer: Boolean = false
) {
    val guestPreviewLimitMs: Long
        get() = guestPreviewSeconds.coerceAtLeast(1) * 1_000L

    fun previewSecondsFor(tier: ListeningTier): Int = when (tier) {
        ListeningTier.GUEST -> guestPreviewSeconds
        ListeningTier.FREE -> freePreviewSeconds
        ListeningTier.PREMIUM -> premiumPreviewSeconds
    }

    fun allowedQualitiesFor(tier: ListeningTier): Set<AudioQuality> = when (tier) {
        ListeningTier.GUEST -> setOf(AudioQuality.NORMAL)
        ListeningTier.FREE -> freeAllowedQualities.ifEmpty { setOf(AudioQuality.NORMAL) }
        ListeningTier.PREMIUM -> premiumAllowedQualities.ifEmpty { AudioQuality.entries.toSet() }
    }
}

enum class QuotaType(
    val fieldKey: String,
    val displayName: String,
    @param:StringRes val displayNameRes: Int
) {
    SKIP_SONG("skips_used", "Bỏ qua bài hát", R.string.quota_skip_song),
    AI_PLAYLIST("ai_playlists_used", "Tạo AI Playlist", R.string.quota_ai_playlist)
}

/**
 * Bộ đếm sử dụng theo ngày (`user_daily_usage/{uid}__{dateKey}` theo UTC yyyy-MM-dd).
 */
data class DailyQuotaUsage(
    val dateKey: String = currentUtcDateKey(),
    val skipsUsed: Int = 0,
    val aiPlaylistsUsed: Int = 0,
    val updatedAt: Long = 0L
) {
    fun usedCount(type: QuotaType): Int = when (type) {
        QuotaType.SKIP_SONG -> skipsUsed.coerceAtLeast(0)
        QuotaType.AI_PLAYLIST -> aiPlaylistsUsed.coerceAtLeast(0)
    }

    fun increment(type: QuotaType, nowMs: Long = System.currentTimeMillis()): DailyQuotaUsage {
        val today = currentUtcDateKey(nowMs)
        val base = if (dateKey == today) this else DailyQuotaUsage(dateKey = today)
        return when (type) {
            QuotaType.SKIP_SONG -> base.copy(skipsUsed = base.skipsUsed + 1, updatedAt = nowMs)
            QuotaType.AI_PLAYLIST -> base.copy(aiPlaylistsUsed = base.aiPlaylistsUsed + 1, updatedAt = nowMs)
        }
    }

    companion object {
        fun currentUtcDateKey(nowMs: Long = System.currentTimeMillis()): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return fmt.format(Date(nowMs))
        }
    }
}

/**
 * Kết quả tính hạn mức còn lại của một thao tác theo gói hiện tại.
 */
data class QuotaStatus(
    val type: QuotaType,
    val usedToday: Int,
    val dailyLimit: Int?, // null = không giới hạn (Premium skip)
    val dateKey: String
) {
    val isUnlimited: Boolean get() = dailyLimit == null
    val remaining: Int? get() = dailyLimit?.let { (it - usedToday).coerceAtLeast(0) }
    val isExhausted: Boolean get() = dailyLimit != null && usedToday >= dailyLimit
}

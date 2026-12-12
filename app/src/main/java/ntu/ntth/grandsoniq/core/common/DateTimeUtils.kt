package ntu.ntth.grandsoniq.core.common

import android.content.Context
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Định dạng thời lượng (ms) sang mm:ss, tổng phút hoặc đếm ngược hẹn giờ.
 */
object DateTimeUtils {
    fun formatTrackDuration(durationMs: Long): String {
        val totalSeconds = max(0L, durationMs / 1000L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = max(0L, (remainingMs + 999L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatTotalMinutes(totalDurationMs: Long): Long =
        max(0L, totalDurationMs / 60_000L)

    fun formatYear(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(epochMs))
    }

    fun formatFollowerCount(count: Long): String = when {
        count >= 1_000_000L -> String.format(Locale.US, "%.1f Tr", count / 1_000_000f)
        count >= 1_000L -> String.format(Locale.US, "%.1f N", count / 1_000f)
        else -> count.toString()
    }

    fun formatFollowerCount(context: Context, count: Long): String {
        val isEnglish = context.resources.configuration.locales[0].language == "en"
        return when {
            count >= 1_000_000L -> String.format(Locale.US, if (isEnglish) "%.1fM" else "%.1f Tr", count / 1_000_000f)
            count >= 1_000L -> String.format(Locale.US, if (isEnglish) "%.1fK" else "%.1f N", count / 1_000f)
            else -> count.toString()
        }
    }

    fun formatRelativeTime(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return ""
        val diffMs = max(0L, nowMs - epochMs)
        val minutes = diffMs / 60_000L
        val hours = diffMs / 3_600_000L
        return when {
            minutes < 1L -> "Vừa xong"
            minutes < 60L -> "$minutes phút trước"
            hours < 24L -> "$hours giờ trước"
            else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(epochMs))
        }
    }

    fun formatRelativeTime(
        context: Context,
        epochMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (epochMs <= 0L) return ""
        val diffMs = max(0L, nowMs - epochMs)
        val minutes = diffMs / 60_000L
        val hours = diffMs / 3_600_000L
        return when {
            minutes < 1L -> context.getString(R.string.time_just_now)
            minutes < 60L -> context.getString(R.string.time_minutes_ago, minutes)
            hours < 24L -> context.getString(R.string.time_hours_ago, hours)
            else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(epochMs))
        }
    }

    fun formatRelativeTime(
        localeManager: AppLocaleManager,
        epochMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (epochMs <= 0L) return ""
        val diffMs = max(0L, nowMs - epochMs)
        val minutes = diffMs / 60_000L
        val hours = diffMs / 3_600_000L
        return when {
            minutes < 1L -> localeManager.getString(R.string.time_just_now)
            minutes < 60L -> localeManager.getString(R.string.time_minutes_ago, minutes)
            hours < 24L -> localeManager.getString(R.string.time_hours_ago, hours)
            else -> SimpleDateFormat("dd/MM", localeManager.currentLanguageValue().locale).format(Date(epochMs))
        }
    }
}

package ntu.ntth.grandsoniq.core.audio

import ntu.ntth.grandsoniq.core.model.Song

/**
 * Các mức chất lượng âm thanh tương ứng với bảng `song_audio_tiers` (`normal | high | lossless`) trên Firestore,
 * được `CatalogHydrator` tổng hợp vào [Song.audioUrls].
 */
enum class AudioQuality(
    val key: String,
    val label: String,
    val description: String
) {
    NORMAL("normal", "Thường", "128 kbps · Tiết kiệm dữ liệu"),
    HIGH("high", "Cao", "320 kbps · Cân bằng độ chi tiết"),
    LOSSLESS("lossless", "Lossless", "Chất lượng gốc phòng thu");

    companion object {
        fun fromKey(key: String?): AudioQuality =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: HIGH

        fun effectiveStreamQuality(preferred: AudioQuality, dataSaverEnabled: Boolean): AudioQuality =
            if (dataSaverEnabled) NORMAL else preferred
    }
}

/**
 * Chọn mức chất lượng thực tế sẽ phát/tải cho [Song] dựa trên mức ưu tiên [preferred]
 * và chế độ [dataSaverEnabled]. Nếu bài hát không có mức mục tiêu, hạ xuống mức khả dụng
 * cao nhất không vượt quá mục tiêu (hoặc mức thấp nhất hiện có nếu bài chỉ có mức cao hơn).
 */
fun Song.resolveEffectiveQuality(
    preferred: AudioQuality = AudioQuality.HIGH,
    dataSaverEnabled: Boolean = false
): AudioQuality {
    val target = AudioQuality.effectiveStreamQuality(preferred, dataSaverEnabled)
    val available = availableAudioQualities()
    if (target in available) return target
    return available.lastOrNull { it.ordinal <= target.ordinal } ?: available.first()
}

/**
 * Chọn URL stream hợp lệ nhất từ [Song] theo mức chất lượng thực tế giải quyết được.
 * Khi bài hát có ít nhất một link trong [Song.audioUrls], chỉ dùng các mức có thật đó;
 * chỉ fallback sang [Song.audioUrl] cũ khi cả 3 khóa đều trống.
 */
fun Song.resolveAudioUrl(preferred: AudioQuality = AudioQuality.HIGH): String {
    val effective = resolveEffectiveQuality(preferred)
    val scopedUrl = when (effective) {
        AudioQuality.NORMAL -> audioUrls.normal
        AudioQuality.HIGH -> audioUrls.high
        AudioQuality.LOSSLESS -> audioUrls.lossless
    }
    val candidates = listOf(
        scopedUrl,
        audioUrls.high,
        audioUrls.normal,
        audioUrls.lossless,
        audioUrl
    )
    return candidates.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}

fun Song.availableAudioQualities(): List<AudioQuality> = buildList {
    val hasScopedUrls = audioUrls.normal.isNotBlank() ||
        audioUrls.high.isNotBlank() ||
        audioUrls.lossless.isNotBlank()
    if (hasScopedUrls) {
        if (audioUrls.normal.isNotBlank()) add(AudioQuality.NORMAL)
        if (audioUrls.high.isNotBlank()) add(AudioQuality.HIGH)
        if (audioUrls.lossless.isNotBlank()) add(AudioQuality.LOSSLESS)
    } else if (audioUrl.isNotBlank()) {
        val normalized = audioUrl.trim().substringBefore('?').substringBefore('#').lowercase()
        if (normalized.endsWith(".flac") || normalized.endsWith(".wav")) {
            add(AudioQuality.LOSSLESS)
        } else {
            add(AudioQuality.HIGH)
        }
    } else {
        add(AudioQuality.HIGH)
    }
}

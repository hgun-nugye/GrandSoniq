package ntu.ntth.grandsoniq.feature.social.data

/** Việc trình phát trên máy này cần làm để khớp với phòng Live Jam. */
internal sealed interface JamSyncAction {
    /** Đã khớp, không cần làm gì. */
    object None : JamSyncAction

    /** Đang phát sai bài (hoặc chưa phát bài nào): nạp bài của phòng rồi tua tới [positionMs]. */
    data class LoadTrack(val trackId: String, val positionMs: Long, val play: Boolean) : JamSyncAction

    data class SeekTo(val positionMs: Long) : JamSyncAction
    data class Play(val positionMs: Long) : JamSyncAction
    data class Pause(val positionMs: Long) : JamSyncAction
}

/**
 * Quyết định cách đồng bộ trình phát cục bộ với [LiveJamRoom]. Thuần logic (không phụ thuộc
 * ExoPlayer/MediaController) nên dễ viết unit test; lớp giữ trình phát chỉ cần gọi [decide]
 * mỗi khi nhận snapshot phòng mới và mỗi ~1 giây khi đang phát, rồi thực thi action trả về.
 *
 * Ngưỡng lệch 1,5 giây lấy từ [LiveJamRoom.needsResync].
 */
internal object LiveJamPlaybackSync {
    fun decide(
        room: LiveJamRoom,
        localTrackId: String?,
        localPositionMs: Long,
        localIsPlaying: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): JamSyncAction {
        if (room.trackId.isBlank()) return JamSyncAction.None
        val expected = room.expectedPositionMs(nowMs)

        if (localTrackId != room.trackId) {
            return JamSyncAction.LoadTrack(room.trackId, expected, room.isPlaying)
        }
        if (room.isPlaying != localIsPlaying) {
            return if (room.isPlaying) JamSyncAction.Play(expected) else JamSyncAction.Pause(room.positionMs)
        }
        // Đang tạm dừng cả hai bên thì chỉ cần cùng một vị trí.
        val drifted = if (room.isPlaying) room.needsResync(localPositionMs, nowMs)
        else kotlin.math.abs(localPositionMs - room.positionMs) > 1_500L
        return if (drifted) JamSyncAction.SeekTo(expected) else JamSyncAction.None
    }
}

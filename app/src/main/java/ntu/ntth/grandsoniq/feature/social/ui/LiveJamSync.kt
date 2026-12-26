package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.social.data.LIVE_JAM_HOST_DRIFT_MS
import ntu.ntth.grandsoniq.feature.social.data.LIVE_JAM_MAX_DRIFT_MS
import ntu.ntth.grandsoniq.feature.social.viewmodel.SocialViewModel

/**
 * Đồng bộ trình phát với phòng Live Jam. Gọi đúng MỘT lần ở gốc app (ngoài NavHost)
 * để việc đồng bộ không dừng khi rời màn Bạn bè.
 */
@Composable
internal fun LiveJamSync(
    viewModel: SocialViewModel,
    currentPlaybackSong: Song?,
    isPlaybackPlaying: Boolean,
    playbackPositionMs: Long,
    playbackDurationMs: Long,
    onPlaySongById: (String, String, Long, Boolean) -> Unit,
    onTogglePlayback: () -> Unit
) {
    val liveJamRoom by viewModel.activeLiveJamRoom.collectAsStateWithLifecycle()
    val jamMemory = viewModel.liveJamPlayback
    val syncRoom by rememberUpdatedState(liveJamRoom)
    val playerSong by rememberUpdatedState(currentPlaybackSong)
    val playerPlaying by rememberUpdatedState(isPlaybackPlaying)
    val playerPosition by rememberUpdatedState(playbackPositionMs)
    val isJamHost = liveJamRoom != null && liveJamRoom?.hostId == viewModel.myUid

    // Thành viên: phát theo bài, trạng thái và vị trí của chủ phòng
    LaunchedEffect(liveJamRoom?.roomId, liveJamRoom?.trackId, liveJamRoom?.isPlaying, liveJamRoom?.updatedAtMs, isJamHost, viewModel.liveJamResyncTick) {
        val room = syncRoom ?: return@LaunchedEffect
        if (isJamHost || room.trackId.isBlank()) return@LaunchedEffect
        val sameSong = playerSong?.id == room.trackId
        if (room.isPlaying) {
            val expected = room.expectedPositionMs()
            if (!sameSong || room.needsResync(playerPosition)) {
                onPlaySongById(room.trackId, room.title, expected, true)
            } else if (!playerPlaying) {
                onTogglePlayback()
            }
        } else if (sameSong && playerPlaying) {
            onTogglePlayback()
        }
    }

    // Chủ phòng: đổi bài hoặc tạm dừng ở trình phát thì phòng đổi theo
    var lastPlayerSongId by remember(liveJamRoom?.roomId) {
        mutableStateOf(jamMemory.lastPlayerSongId ?: currentPlaybackSong?.id)
    }
    LaunchedEffect(currentPlaybackSong?.id, isPlaybackPlaying, isJamHost) {
        kotlinx.coroutines.delay(1_500L) // chờ trình phát ổn định
        val room = syncRoom ?: return@LaunchedEffect
        val song = playerSong ?: return@LaunchedEffect
        if (isJamHost && room.trackId.isNotBlank()) {
            val movedOn = song.id != room.trackId && lastPlayerSongId == room.trackId
            val toggled = song.id == room.trackId && playerPlaying != room.isPlaying
            if (movedOn || toggled) viewModel.syncLiveJamTrack(song, playerPlaying, playerPosition)
        }
        lastPlayerSongId = song.id
        jamMemory.lastPlayerSongId = song.id
    }

    // Sửa lệch định kỳ (tua bài, mạng chậm)
    LaunchedEffect(liveJamRoom?.roomId, isJamHost) {
        while (syncRoom != null) {
            kotlinx.coroutines.delay(3_000L)
            val room = syncRoom ?: break
            val song = playerSong ?: continue
            if (song.id != room.trackId || !room.isPlaying || !playerPlaying) continue
            val expected = room.expectedPositionMs()
            val drift = kotlin.math.abs(playerPosition - expected)
            if (isJamHost) {
                if (drift > LIVE_JAM_HOST_DRIFT_MS) viewModel.syncLiveJamTrack(song, true, playerPosition)
            } else if (drift > LIVE_JAM_MAX_DRIFT_MS) {
                onPlaySongById(room.trackId, room.title, expected, true)
            }
        }
    }

    // Chủ phòng phát theo khi bài của phòng đổi từ hàng chờ (kể cả do thành viên bấm bỏ qua)
    var hostTrackId by remember(liveJamRoom?.roomId) {
        mutableStateOf(jamMemory.hostTrackId)
    }
    LaunchedEffect(liveJamRoom?.trackId, isJamHost) {
        val room = syncRoom ?: return@LaunchedEffect
        if (isJamHost && room.trackId.isNotBlank() && room.trackId != hostTrackId && playerSong?.id != room.trackId) {
            onPlaySongById(room.trackId, room.title, room.expectedPositionMs(), room.isPlaying)
        }
        hostTrackId = room.trackId
        jamMemory.hostTrackId = room.trackId
    }

    // Sắp hết bài thì lấy bài tiếp trong hàng chờ
    val nearEnd = isJamHost && currentPlaybackSong?.id == liveJamRoom?.trackId &&
        playbackDurationMs > 0L && playbackPositionMs >= playbackDurationMs - 1_500L
    LaunchedEffect(liveJamRoom?.trackId, nearEnd) {
        val room = syncRoom ?: return@LaunchedEffect
        if (nearEnd && room.queue.isNotEmpty()) viewModel.playNextInLiveJam(room.trackId)
    }

    // Phòng đóng hoặc mình rời phòng: thành viên dừng phát
    LaunchedEffect(liveJamRoom?.roomId, liveJamRoom?.trackId) {
        val room = syncRoom
        if (room != null) {
            jamMemory.followedTrackId = room.trackId.takeIf { !isJamHost }
        } else {
            val followed = jamMemory.followedTrackId
            if (followed != null && playerSong?.id == followed && playerPlaying) onTogglePlayback()
            jamMemory.followedTrackId = null
        }
    }
}

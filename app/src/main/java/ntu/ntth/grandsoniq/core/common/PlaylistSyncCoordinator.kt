package ntu.ntth.grandsoniq.core.common

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Điều phối sự kiện thay đổi Playlist trên toàn ứng dụng để mọi màn hình (Khám phá, Tìm kiếm,
 * Trang chủ, Thư viện) loại bỏ ngay lập tức dữ liệu cũ sau khi xóa hoặc cập nhật trên Firestore.
 */
@Singleton
class PlaylistSyncCoordinator @Inject constructor() {

    private val _deletedPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val deletedPlaylistIds: StateFlow<Set<String>> = _deletedPlaylistIds.asStateFlow()

    private val _deletedPlaylistEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val deletedPlaylistEvents: SharedFlow<String> = _deletedPlaylistEvents.asSharedFlow()

    fun notifyPlaylistDeleted(playlistId: String) {
        val cleanId = playlistId.trim()
        if (cleanId.isBlank()) return
        _deletedPlaylistIds.update { it + cleanId }
        _deletedPlaylistEvents.tryEmit(cleanId)
    }

    fun isDeleted(playlistId: String): Boolean = playlistId in _deletedPlaylistIds.value
}

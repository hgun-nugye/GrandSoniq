package ntu.ntth.grandsoniq.feature.library.viewmodel

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CloudinaryImageUploader
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.library.data.DownloadResult
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.library.data.OfflineMusicRepository
import ntu.ntth.grandsoniq.feature.library.data.PlaylistRepository
import ntu.ntth.grandsoniq.feature.library.data.feedbackMessage
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import javax.inject.Inject

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val playbackController: PlaybackController,
    private val offlineMusic: OfflineMusicRepository,
    private val cloudinaryImageUploader: CloudinaryImageUploader,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val playlistId: String = savedStateHandle.get<String>("playlistId").orEmpty()
    private val isCollabInvite: Boolean = savedStateHandle.get<Boolean>("collab") ?: false

    private val _uiState = MutableStateFlow(PlaylistDetailUiState())
    val uiState: StateFlow<PlaylistDetailUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null
    private var joinHandled = false
    private val inFlightAddSongIds = mutableSetOf<String>()
    private var preDragSongsSnapshot: List<Song>? = null
    private var preDragExpectedVersion: Long = 0L

    init {
        viewModelScope.launch {
            offlineMusic.refresh()
            offlineMusic.downloadedSongIds.collect { ids ->
                _uiState.update { it.copy(downloadedSongIds = ids) }
            }
        }
        if (playlistId.isNotBlank()) {
            load(playlistId)
        }
    }

    fun load(id: String = playlistId) {
        if (id.isBlank()) return
        observeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        observeJob = viewModelScope.launch {
            if (isCollabInvite && !joinHandled) {
                joinHandled = true
                val joined = runCatching { playlistRepository.joinCollaborativePlaylistIfEligible(id) }
                    .getOrDefault(false)
                if (joined) {
                    _uiState.update {
                        it.copy(feedbackMessage = "Bạn đã tham gia cộng tác playlist")
                    }
                }
            }
            playlistRepository.observePlaylistDetail(id)
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Không thể tải playlist"
                        )
                    }
                }
                .collect { data ->
                    val uid = playlistRepository.currentUid()
                    val role = PlaylistPermissionChecker.resolveRole(data.playlist, uid)
                    val isOwner = role == PlaylistRole.OWNER
                    val canEditSongs = PlaylistPermissionChecker.canPerform(
                        data.playlist,
                        uid,
                        PlaylistAction.EDIT_SONGS
                    )
                    val canEditMeta = PlaylistPermissionChecker.canPerform(
                        data.playlist,
                        uid,
                        PlaylistAction.EDIT_METADATA
                    )
                    val canManageMembers = PlaylistPermissionChecker.canPerform(
                        data.playlist,
                        uid,
                        PlaylistAction.MANAGE_MEMBERS
                    )
                    val canDelete = PlaylistPermissionChecker.canPerform(
                        data.playlist,
                        uid,
                        PlaylistAction.DELETE_PLAYLIST
                    )
                    val canShare = PlaylistPermissionChecker.canPerform(
                        data.playlist,
                        uid,
                        PlaylistAction.SHARE_PLAYLIST
                    )
                    val distinctServerSongs = data.songs.distinctBy { it.id }
                    val serverIds = distinctServerSongs.map { it.id }.toSet()

                    _uiState.update { state ->
                        val pendingSongs = state.songs.filter {
                            it.id in inFlightAddSongIds && it.id !in serverIds
                        }
                        val mergedSongs = (distinctServerSongs + pendingSongs).distinctBy { it.id }
                        val existingIds = mergedSongs.map { it.id }.toSet() +
                            data.playlist.songIds.toSet() +
                            inFlightAddSongIds
                        state.copy(
                            isLoading = false,
                            errorMessage = null,
                            playlist = data.playlist,
                            ownerAvatarUrl = data.ownerAvatarUrl,
                            songs = if (preDragSongsSnapshot != null) state.songs else mergedSongs,
                            availableSongsToAdd = data.availableSongs.filterNot { s -> s.id in existingIds },
                            favoriteSongIds = data.favoriteSongIds,
                            members = data.members,
                            currentUserUid = uid,
                            currentUserRole = role,
                            isSaved = data.isSaved,
                            isOwner = isOwner,
                            canEdit = canEditSongs,
                            canEditMetadata = canEditMeta,
                            canManageMembers = canManageMembers,
                            canDelete = canDelete,
                            canShare = canShare,
                            showShareSheet = state.showShareSheet && canShare,
                            isReorderingSongs = state.isReorderingSongs && canEditSongs && mergedSongs.size > 1
                        )
                    }
                }
        }
    }

    fun playAll(shuffle: Boolean = false) {
        val songs = _uiState.value.songs
        if (songs.isEmpty()) return
        playbackController.playList(songs, shuffle = shuffle)
        viewModelScope.launch { repository.recordSongPlayed(songs.first().id) }
    }

    fun playSong(song: Song) {
        val songs = _uiState.value.songs
        playbackController.playSong(song, songs)
        viewModelScope.launch { repository.recordSongPlayed(song.id) }
    }

    fun toggleShuffle() {
        val songs = _uiState.value.songs
        playbackController.toggleShuffle()
        if (playbackController.snapshot.value.currentSong == null && songs.isNotEmpty()) {
            playAll(shuffle = true)
        }
    }

    fun toggleSavePlaylist() {
        val current = _uiState.value
        if (current.playlist.id.isBlank()) return
        viewModelScope.launch {
            runCatching { repository.toggleSavePlaylist(current.playlist.id, current.isSaved) }
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isSaved = saved,
                            feedbackMessage = if (saved) "Đã lưu playlist vào thư viện" else "Đã bỏ lưu playlist"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Không thể lưu playlist") }
                }
        }
    }

    fun toggleDownloadPlaylist(onPremiumRequired: () -> Unit) =
        toggleDownloads(_uiState.value.songs, onPremiumRequired)

    fun toggleDownloadSong(song: Song, onPremiumRequired: () -> Unit) =
        toggleDownloads(listOf(song), onPremiumRequired)

    private fun toggleDownloads(songs: List<Song>, onPremiumRequired: () -> Unit) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val result = offlineMusic.toggle(songs)
            if (result == DownloadResult.PremiumRequired) {
                onPremiumRequired()
            } else {
                _uiState.update { it.copy(feedbackMessage = result.feedbackMessage()) }
            }
        }
    }

    fun toggleFavoriteSong(song: Song) {
        val isFav = song.id in _uiState.value.favoriteSongIds
        viewModelScope.launch {
            runCatching { repository.toggleFavoriteSong(song.id, isFav) }
                .onSuccess { nowFav ->
                    _uiState.update { state ->
                        val next = if (nowFav) state.favoriteSongIds + song.id else state.favoriteSongIds - song.id
                        state.copy(
                            favoriteSongIds = next,
                            feedbackMessage = if (nowFav) "Đã thêm vào Yêu thích" else "Đã bỏ khỏi Yêu thích"
                        )
                    }
                }
        }
    }

    fun openInviteCollaboratorSheet() {
        val state = _uiState.value
        if (!state.canManageMembers) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền mời cộng sự")
            }
            return
        }
        if (!state.playlist.isPublic) {
            _uiState.update {
                it.copy(
                    showShareSheet = false,
                    feedbackMessage = "Playlist đang ở chế độ riêng tư nên không thể chia sẻ liên kết mời. Hãy chuyển sang Công khai để chia sẻ."
                )
            }
            return
        }
        if (!state.playlist.isCollaborative && state.canEditMetadata) {
            _uiState.update { it.copy(showShareSheet = true) }
            setCollaborativeEnabled(true)
        } else {
            _uiState.update { it.copy(showShareSheet = true) }
        }
    }

    fun setMembersSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showMembersSheet = visible) }
    }

    fun toggleReorderingMode() {
        val state = _uiState.value
        if (!state.canEdit) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ Chủ playlist hoặc Biên tập mới có thể sắp xếp bài hát")
            }
            return
        }
        _uiState.update { it.copy(isReorderingSongs = !it.isReorderingSongs) }
    }

    fun changeMemberRole(memberUid: String, newRole: PlaylistRole) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        val uid = state.currentUserUid.ifBlank { playlistRepository.currentUid() }
        if (!PlaylistPermissionChecker.canChangeMemberRole(state.playlist, uid, memberUid, newRole)) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền thay đổi vai trò thành viên")
            }
            return
        }
        viewModelScope.launch {
            runCatching { playlistRepository.updateMemberRole(id, memberUid, newRole) }
                .onSuccess {
                    _uiState.update {
                        it.copy(feedbackMessage = "Đã cập nhật vai trò thành ${newRole.displayNameVi}")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(feedbackMessage = err.localizedMessage ?: "Không thể thay đổi vai trò")
                    }
                }
        }
    }

    fun removeMember(memberUid: String) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        val uid = state.currentUserUid.ifBlank { playlistRepository.currentUid() }
        if (!PlaylistPermissionChecker.canRemoveMember(state.playlist, uid, memberUid)) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền xóa thành viên")
            }
            return
        }
        viewModelScope.launch {
            runCatching { playlistRepository.removeMember(id, memberUid) }
                .onSuccess {
                    _uiState.update {
                        it.copy(feedbackMessage = "Đã xóa thành viên khỏi playlist")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(feedbackMessage = err.localizedMessage ?: "Không thể xóa thành viên")
                    }
                }
        }
    }

    fun setEditDialogVisible(visible: Boolean) {
        if (!visible && _uiState.value.isUpdatingPlaylist) return
        if (visible && !_uiState.value.canEditMetadata) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền chỉnh sửa thông tin playlist")
            }
            return
        }
        _uiState.update {
            it.copy(
                showEditDialog = visible,
                editErrorMessage = if (visible) null else it.editErrorMessage
            )
        }
    }

    fun setMenuSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showMenuSheet = visible) }
    }

    fun setShareSheetVisible(visible: Boolean) {
        if (visible) {
            val state = _uiState.value
            if (!PlaylistPermissionChecker.canSharePlaylist(state.playlist)) {
                _uiState.update {
                    it.copy(
                        showShareSheet = false,
                        feedbackMessage = if (state.canEditMetadata) {
                            "Playlist đang ở chế độ riêng tư nên không thể chia sẻ. Hãy chuyển sang Công khai để chia sẻ."
                        } else {
                            "Playlist riêng tư không hỗ trợ chia sẻ."
                        }
                    )
                }
                return
            }
        }
        _uiState.update { it.copy(showShareSheet = visible) }
    }

    fun setDeleteConfirmVisible(visible: Boolean) {
        if (visible && !_uiState.value.canDelete) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền xóa playlist")
            }
            return
        }
        _uiState.update { it.copy(showDeleteConfirmDialog = visible) }
    }

    fun togglePlaylistPublic() {
        val state = _uiState.value
        val pl = state.playlist
        if (pl.id.isBlank()) return
        if (!state.canEditMetadata) {
            _uiState.update { it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền thay đổi chế độ hiển thị") }
            return
        }
        val nextPublic = !pl.isPublic
        viewModelScope.launch {
            runCatching {
                playlistRepository.updatePlaylist(
                    playlistId = pl.id,
                    name = pl.name,
                    description = pl.description,
                    isPublic = nextPublic,
                    isCollaborative = pl.isCollaborative
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        canShare = nextPublic,
                        showShareSheet = it.showShareSheet && nextPublic,
                        feedbackMessage = if (nextPublic) "Đã đặt thành danh sách phát công khai" else "Đã đặt thành riêng tư"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Không thể cập nhật trạng thái") }
            }
        }
    }

    fun setCollaborativeEnabled(enabled: Boolean) {
        val state = _uiState.value
        val pl = state.playlist
        if (pl.id.isBlank()) return
        if (!state.canEditMetadata) {
            _uiState.update { it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền bật/tắt cộng tác") }
            return
        }
        if (pl.isCollaborative == enabled) return
        val previousValue = pl.isCollaborative
        _uiState.update { it.copy(playlist = it.playlist.copy(isCollaborative = enabled)) }
        viewModelScope.launch {
            runCatching {
                playlistRepository.updatePlaylist(
                    playlistId = pl.id,
                    name = pl.name,
                    description = pl.description,
                    isPublic = pl.isPublic,
                    isCollaborative = enabled
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        feedbackMessage = if (enabled) {
                            "Đã bật chế độ mời cộng sự"
                        } else {
                            "Đã tắt chế độ mời cộng sự"
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        playlist = it.playlist.copy(isCollaborative = previousValue),
                        feedbackMessage = err.localizedMessage ?: "Không thể cập nhật"
                    )
                }
            }
        }
    }

    fun notifyMessage(message: String) {
        _uiState.update { it.copy(feedbackMessage = message) }
    }

    fun updatePlaylist(
        name: String,
        description: String,
        isPublic: Boolean,
        isCollaborative: Boolean,
        newCoverUri: Uri? = null
    ) {
        val state = _uiState.value
        if (state.isUpdatingPlaylist) return
        val id = state.playlist.id
        val trimmedName = name.trim()
        if (id.isBlank() || trimmedName.isBlank()) return
        if (!state.canEditMetadata) {
            _uiState.update { it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền chỉnh sửa playlist") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingPlaylist = true, editErrorMessage = null) }
            try {
                var uploadedCoverUrl: String? = null
                if (newCoverUri != null) {
                    if (!networkMonitor.currentStatus().isOnline) {
                        _uiState.update {
                            it.copy(
                                isUpdatingPlaylist = false,
                                editErrorMessage = "Mất kết nối mạng. Vui lòng bật Internet để tải ảnh bìa mới."
                            )
                        }
                        return@launch
                    }
                    val uploadResult = cloudinaryImageUploader.uploadPlaylistCover(newCoverUri, id)
                    uploadedCoverUrl = uploadResult.getOrElse { err ->
                        _uiState.update {
                            it.copy(
                                isUpdatingPlaylist = false,
                                editErrorMessage = err.localizedMessage ?: "Không thể tải ảnh bìa lên. Ảnh cũ vẫn được giữ nguyên."
                            )
                        }
                        return@launch
                    }
                }

                runCatching {
                    playlistRepository.updatePlaylist(
                        playlistId = id,
                        name = trimmedName,
                        description = description,
                        isPublic = isPublic,
                        isCollaborative = isCollaborative,
                        coverUrl = uploadedCoverUrl
                    )
                }.onSuccess {
                    _uiState.update { current ->
                        current.copy(
                            playlist = current.playlist.copy(
                                name = trimmedName,
                                description = description.trim(),
                                isPublic = isPublic,
                                isCollaborative = isCollaborative,
                                coverUrl = uploadedCoverUrl ?: current.playlist.coverUrl
                            ),
                            canShare = isPublic,
                            showShareSheet = current.showShareSheet && isPublic,
                            isUpdatingPlaylist = false,
                            showEditDialog = false,
                            editErrorMessage = null,
                            feedbackMessage = if (uploadedCoverUrl != null) {
                                "Đã cập nhật ảnh bìa và thông tin playlist"
                            } else {
                                "Đã cập nhật playlist"
                            }
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isUpdatingPlaylist = false,
                            editErrorMessage = err.localizedMessage ?: "Không thể lưu thay đổi lên Firestore"
                        )
                    }
                }
            } finally {
                if (_uiState.value.isUpdatingPlaylist) {
                    _uiState.update { it.copy(isUpdatingPlaylist = false) }
                }
            }
        }
    }

    fun setAddSongsSheetVisible(visible: Boolean) {
        if (visible && !_uiState.value.canEdit) {
            _uiState.update {
                it.copy(feedbackMessage = "Bạn đang ở chế độ Chỉ xem, không thể thêm bài hát")
            }
            return
        }
        _uiState.update { it.copy(showAddSongsSheet = visible) }
    }

    fun addSongToPlaylist(song: Song) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank() || song.id.isBlank()) return
        if (!state.canEdit) {
            _uiState.update {
                it.copy(feedbackMessage = "Bạn không có quyền thêm bài hát vào playlist này")
            }
            return
        }
        if (song.id in inFlightAddSongIds ||
            song.id in state.playlist.songIds ||
            state.songs.any { it.id == song.id }
        ) {
            return
        }

        inFlightAddSongIds.add(song.id)
        _uiState.update { current ->
            current.copy(
                addingSongIds = current.addingSongIds + song.id,
                songs = (current.songs + song).distinctBy { it.id },
                availableSongsToAdd = current.availableSongsToAdd.filterNot { it.id == song.id },
                playlist = current.playlist.copy(songIds = (current.playlist.songIds + song.id).distinct())
            )
        }

        viewModelScope.launch {
            try {
                runCatching { playlistRepository.addSongToPlaylist(id, song) }
                    .onSuccess {
                        _uiState.update { current ->
                            current.copy(feedbackMessage = "Đã thêm \"${song.title}\" vào playlist")
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { current ->
                            current.copy(
                                songs = current.songs.filterNot { it.id == song.id },
                                availableSongsToAdd = (listOf(song) + current.availableSongsToAdd).distinctBy { it.id },
                                playlist = current.playlist.copy(
                                    songIds = current.playlist.songIds.filterNot { it == song.id }
                                ),
                                feedbackMessage = err.localizedMessage ?: "Không thể thêm bài hát"
                            )
                        }
                    }
            } finally {
                inFlightAddSongIds.remove(song.id)
                _uiState.update { current ->
                    current.copy(addingSongIds = current.addingSongIds - song.id)
                }
            }
        }
    }

    fun removeSongFromPlaylist(song: Song) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        if (!state.canEdit) {
            _uiState.update {
                it.copy(feedbackMessage = "Bạn không có quyền xóa bài hát khỏi playlist này")
            }
            return
        }
        viewModelScope.launch {
            runCatching { playlistRepository.removeSongFromPlaylist(id, song.id) }
                .onSuccess {
                    _uiState.update { current ->
                        current.copy(feedbackMessage = "Đã xóa \"${song.title}\" khỏi playlist")
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(feedbackMessage = err.localizedMessage ?: "Không thể xóa bài hát")
                    }
                }
        }
    }

    fun beginSongReorder() {
        val state = _uiState.value
        if (!state.canEdit || state.songs.size <= 1) return
        if (preDragSongsSnapshot == null) {
            preDragSongsSnapshot = state.songs
            preDragExpectedVersion = state.playlist.version
        }
    }

    fun moveSongPreview(fromIndex: Int, toIndex: Int) {
        val state = _uiState.value
        if (!state.canEdit) return
        val currentSongs = state.songs
        if (fromIndex !in currentSongs.indices || toIndex !in currentSongs.indices || fromIndex == toIndex) return
        if (preDragSongsSnapshot == null) {
            preDragSongsSnapshot = currentSongs
            preDragExpectedVersion = state.playlist.version
        }
        val reordered = currentSongs.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        _uiState.update { it.copy(songs = reordered) }
    }

    fun commitSongReorder() {
        val originalSongs = preDragSongsSnapshot ?: return
        val expectedVersion = preDragExpectedVersion
        preDragSongsSnapshot = null
        val state = _uiState.value
        if (!state.canEdit) {
            _uiState.update { it.copy(songs = originalSongs) }
            return
        }
        val newOrderIds = state.songs.map { it.id }
        val originalIds = originalSongs.map { it.id }
        if (newOrderIds == originalIds) return

        _uiState.update {
            it.copy(playlist = it.playlist.copy(songIds = newOrderIds))
        }
        viewModelScope.launch {
            runCatching {
                playlistRepository.reorderSongsInPlaylist(
                    playlistId = state.playlist.id,
                    reorderedSongIds = newOrderIds,
                    expectedVersion = expectedVersion
                )
            }.onSuccess {
                _uiState.update { it.copy(feedbackMessage = "Đã lưu thứ tự bài hát") }
            }.onFailure { err ->
                // Revert to previous server order on failure/conflict; real-time listener also refreshes latest snapshot
                _uiState.update {
                    it.copy(
                        songs = originalSongs,
                        playlist = it.playlist.copy(songIds = originalIds),
                        feedbackMessage = err.localizedMessage ?: "Không thể cập nhật thứ tự bài hát"
                    )
                }
            }
        }
    }

    fun cancelSongReorder() {
        val originalSongs = preDragSongsSnapshot ?: return
        preDragSongsSnapshot = null
        _uiState.update {
            it.copy(
                songs = originalSongs,
                playlist = it.playlist.copy(songIds = originalSongs.map { s -> s.id })
            )
        }
    }

    fun deletePlaylist() {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        if (!state.canDelete) {
            _uiState.update {
                it.copy(feedbackMessage = "Chỉ chủ playlist mới có quyền xóa playlist")
            }
            return
        }
        viewModelScope.launch {
            runCatching { playlistRepository.deletePlaylist(id) }
                .onSuccess {
                    _uiState.update { it.copy(showDeleteConfirmDialog = false, isDeleted = true) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(feedbackMessage = err.localizedMessage ?: "Không thể xóa playlist") }
                }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    fun enqueueSong(song: Song): QueueAddResult = playbackController.enqueueSong(song)

    fun undoEnqueueSong(songId: String) = playbackController.removeLastFromQueueIfMatches(songId)

    override fun onCleared() {
        observeJob?.cancel()
    }
}

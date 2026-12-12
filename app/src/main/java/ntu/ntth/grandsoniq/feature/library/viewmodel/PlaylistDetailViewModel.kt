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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.PlaylistAction
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.PlaylistRole
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CloudinaryImageUploader
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.library.data.OfflineMusicRepository
import ntu.ntth.grandsoniq.feature.offline.data.BatchDownloadOutcome
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import javax.inject.Inject

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val offlineRepository: OfflineRepository,
    private val offlineMusic: OfflineMusicRepository,
    private val cloudinaryImageUploader: CloudinaryImageUploader,
    private val networkMonitor: NetworkMonitor,
    private val appLocaleManager: AppLocaleManager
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
            combine(
                offlineRepository.observeDownloadedSongIds().catch { emit(emptySet()) },
                offlineMusic.downloadedSongIds
            ) { roomIds, legacyIds -> roomIds + legacyIds }
                .collect { ids ->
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
                val joined = runCatching { repository.joinCollaborativePlaylistIfEligible(id) }
                    .getOrDefault(false)
                if (joined) {
                    _uiState.update {
                        it.copy(
                            feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_joined_collab)
                        )
                    }
                }
            }
            repository.observePlaylistDetail(id)
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_load)
                        )
                    }
                }
                .collect { data ->
                    val uid = repository.currentUid()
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
                            feedbackMessage = if (saved) {
                                appLocaleManager.getString(R.string.playlist_msg_saved)
                            } else {
                                appLocaleManager.getString(R.string.playlist_msg_unsaved)
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_save)
                        )
                    }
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
            val unique = songs.filter { it.id.isNotBlank() }.distinctBy { it.id }
            val legacyToRemove = unique.filter {
                it.id in offlineMusic.downloadedSongIds.value &&
                    offlineRepository.getLocalAudioPathIfDownloaded(it.id) == null
            }
            if (legacyToRemove.size == unique.size && unique.isNotEmpty()) {
                offlineMusic.toggle(legacyToRemove)
                _uiState.update {
                    it.copy(feedbackMessage = appLocaleManager.getString(R.string.download_removed_msg))
                }
                return@launch
            }
            when (val outcome = offlineRepository.toggleDownloads(unique)) {
                is BatchDownloadOutcome.PremiumRequired -> onPremiumRequired()
                BatchDownloadOutcome.Removed -> {
                    if (legacyToRemove.isNotEmpty()) offlineMusic.toggle(legacyToRemove)
                    _uiState.update {
                        it.copy(feedbackMessage = outcome.feedbackMessage(appLocaleManager))
                    }
                }
                else -> _uiState.update {
                    it.copy(feedbackMessage = outcome.feedbackMessage(appLocaleManager))
                }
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
                            feedbackMessage = if (nowFav) {
                                appLocaleManager.getString(R.string.song_favorite_added)
                            } else {
                                appLocaleManager.getString(R.string.song_favorite_removed)
                            }
                        )
                    }
                }
        }
    }

    fun openInviteCollaboratorSheet() {
        val state = _uiState.value
        if (!state.canManageMembers) {
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_invite))
            }
            return
        }
        if (!state.playlist.isPublic) {
            _uiState.update {
                it.copy(
                    showShareSheet = false,
                    feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_make_public_collab)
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_reorder_permission))
            }
            return
        }
        _uiState.update { it.copy(isReorderingSongs = !it.isReorderingSongs) }
    }

    fun changeMemberRole(memberUid: String, newRole: PlaylistRole) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        val uid = state.currentUserUid.ifBlank { repository.currentUid() }
        if (!PlaylistPermissionChecker.canChangeMemberRole(state.playlist, uid, memberUid, newRole)) {
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_role))
            }
            return
        }
        viewModelScope.launch {
            runCatching { repository.updateMemberRole(id, memberUid, newRole) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            feedbackMessage = appLocaleManager.getString(
                                R.string.playlist_msg_role_updated,
                                appLocaleManager.getString(newRole.displayNameRes)
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_change_role)
                        )
                    }
                }
        }
    }

    fun removeMember(memberUid: String) {
        val state = _uiState.value
        val id = state.playlist.id
        if (id.isBlank()) return
        val uid = state.currentUserUid.ifBlank { repository.currentUid() }
        if (!PlaylistPermissionChecker.canRemoveMember(state.playlist, uid, memberUid)) {
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_remove_member))
            }
            return
        }
        viewModelScope.launch {
            runCatching { repository.removeMember(id, memberUid) }
                .onSuccess {
                    _uiState.update {
                        it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_member_removed))
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_remove_member)
                        )
                    }
                }
        }
    }

    fun setEditDialogVisible(visible: Boolean) {
        if (!visible && _uiState.value.isUpdatingPlaylist) return
        if (visible && !_uiState.value.canEditMetadata) {
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_edit_info))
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
                            appLocaleManager.getString(R.string.playlist_msg_make_public_share)
                        } else {
                            appLocaleManager.getString(R.string.playlist_msg_private_no_share)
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_delete))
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
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_visibility))
            }
            return
        }
        val nextPublic = !pl.isPublic
        viewModelScope.launch {
            runCatching {
                repository.updatePlaylist(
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
                        feedbackMessage = if (nextPublic) {
                            appLocaleManager.getString(R.string.playlist_msg_set_public)
                        } else {
                            appLocaleManager.getString(R.string.playlist_msg_set_private)
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        feedbackMessage = err.localizedMessage
                            ?: appLocaleManager.getString(R.string.playlist_err_update_status)
                    )
                }
            }
        }
    }

    fun setCollaborativeEnabled(enabled: Boolean) {
        val state = _uiState.value
        val pl = state.playlist
        if (pl.id.isBlank()) return
        if (!state.canEditMetadata) {
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_collab))
            }
            return
        }
        if (pl.isCollaborative == enabled) return
        val previousValue = pl.isCollaborative
        _uiState.update { it.copy(playlist = it.playlist.copy(isCollaborative = enabled)) }
        viewModelScope.launch {
            runCatching {
                repository.updatePlaylist(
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
                            appLocaleManager.getString(R.string.playlist_msg_collab_enabled)
                        } else {
                            appLocaleManager.getString(R.string.playlist_msg_collab_disabled)
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        playlist = it.playlist.copy(isCollaborative = previousValue),
                        feedbackMessage = err.localizedMessage
                            ?: appLocaleManager.getString(R.string.playlist_err_update)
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
            _uiState.update {
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_edit))
            }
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
                                editErrorMessage = appLocaleManager.getString(R.string.download_err_no_network)
                            )
                        }
                        return@launch
                    }
                    val uploadResult = cloudinaryImageUploader.uploadPlaylistCover(newCoverUri, id)
                    uploadedCoverUrl = uploadResult.getOrElse { err ->
                        _uiState.update {
                            it.copy(
                                isUpdatingPlaylist = false,
                                editErrorMessage = err.localizedMessage
                                    ?: appLocaleManager.getString(R.string.playlist_err_upload_cover)
                            )
                        }
                        return@launch
                    }
                }

                runCatching {
                    repository.updatePlaylist(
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
                                appLocaleManager.getString(R.string.playlist_msg_updated_with_cover)
                            } else {
                                appLocaleManager.getString(R.string.playlist_msg_updated)
                            }
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isUpdatingPlaylist = false,
                            editErrorMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_save_changes)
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_view_only))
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_no_add_perm))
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
                runCatching { repository.addSongToPlaylist(id, song) }
                    .onSuccess {
                        _uiState.update { current ->
                            current.copy(
                                feedbackMessage = appLocaleManager.getString(
                                    R.string.playlist_msg_song_added,
                                    song.title
                                )
                            )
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
                                feedbackMessage = err.localizedMessage
                                    ?: appLocaleManager.getString(R.string.playlist_err_add_song)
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_no_remove_perm))
            }
            return
        }
        viewModelScope.launch {
            runCatching { repository.removeSongFromPlaylist(id, song.id) }
                .onSuccess {
                    _uiState.update { current ->
                        current.copy(
                            feedbackMessage = appLocaleManager.getString(
                                R.string.playlist_msg_song_removed,
                                song.title
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_remove_song)
                        )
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
                repository.reorderSongsInPlaylist(
                    playlistId = state.playlist.id,
                    reorderedSongIds = newOrderIds,
                    expectedVersion = expectedVersion
                )
            }.onSuccess {
                _uiState.update {
                    it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_order_saved))
                }
            }.onFailure { err ->
                // Revert to previous server order on failure/conflict; real-time listener also refreshes latest snapshot
                _uiState.update {
                    it.copy(
                        songs = originalSongs,
                        playlist = it.playlist.copy(songIds = originalIds),
                        feedbackMessage = err.localizedMessage
                            ?: appLocaleManager.getString(R.string.playlist_err_update_order)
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
                it.copy(feedbackMessage = appLocaleManager.getString(R.string.playlist_msg_owner_only_delete))
            }
            return
        }
        viewModelScope.launch {
            runCatching { repository.deletePlaylist(id) }
                .onSuccess {
                    _uiState.update { it.copy(showDeleteConfirmDialog = false, isDeleted = true) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.playlist_err_delete)
                        )
                    }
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

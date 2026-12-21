package ntu.ntth.grandsoniq.feature.social.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.library.data.ProfileOverviewData
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.social.data.LocalizedSocialException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.feature.social.data.BlendLibraryRepository
import ntu.ntth.grandsoniq.feature.social.data.BlendSession
import ntu.ntth.grandsoniq.feature.social.data.BlendSong
import ntu.ntth.grandsoniq.feature.social.data.CollaborativePlaylist
import ntu.ntth.grandsoniq.feature.social.data.CollaboratorRole
import ntu.ntth.grandsoniq.feature.social.data.FriendConnections
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
import ntu.ntth.grandsoniq.feature.social.data.LiveJamInvite
import ntu.ntth.grandsoniq.feature.social.data.LiveJamQueueTrack
import ntu.ntth.grandsoniq.feature.social.data.SocialCollabRepository
import ntu.ntth.grandsoniq.feature.social.data.MusicDnaRepository
import ntu.ntth.grandsoniq.feature.social.data.WeeklyMusicDna
import ntu.ntth.grandsoniq.feature.social.data.SocialRepository

internal data class ViewedFriendProfile(
    val uid: String,
    val privacy: ProfilePrivacy? = null,
    val overview: ProfileOverviewData? = null,
    val failed: Boolean = false,
    val person: FriendProfile? = null
)

internal data class ViewedFollowList(val ownerName: String, val followers: Boolean)

internal data class FollowListsUiState(
    val ownerUid: String = "",
    val viewerUid: String = "",
    val followers: List<User> = emptyList(),
    val following: List<User> = emptyList(),
    val viewerFollowing: Set<String> = emptySet(),
    val pending: Map<String, Boolean> = emptyMap(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val hidden: Boolean = false
) {
    fun isFollowing(uid: String): Boolean = pending[uid] ?: (uid in viewerFollowing)

    val followingCount: Int
        get() = if (ownerUid != viewerUid) following.size else {
            viewerFollowing.size + pending.count { (uid, desired) -> desired && uid !in viewerFollowing } -
                pending.count { (uid, desired) -> !desired && uid in viewerFollowing }
        }
}

@HiltViewModel
internal class SocialViewModel @Inject constructor(
    private val repository: SocialRepository,
    private val collabRepository: SocialCollabRepository,
    private val dnaRepository: MusicDnaRepository,
    private val blendRepository: BlendLibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository
) : ViewModel() {
    private val _viewedProfile = MutableStateFlow<ViewedFriendProfile?>(null)
    val viewedProfile = _viewedProfile.asStateFlow()
    private val _viewedFollowList = MutableStateFlow<ViewedFollowList?>(null)
    val viewedFollowList = _viewedFollowList.asStateFlow()
    private var profileJob: Job? = null
    private var followJob: Job? = null

    fun loadViewedProfile(uid: String, resolvePerson: Boolean = false) {
        profileJob?.cancel()
        closeViewedFollowList()
        _viewedProfile.value = ViewedFriendProfile(uid)
        profileJob = viewModelScope.launch {
            val person = if (resolvePerson) {
                try {
                    repository.loadPerson(uid)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            } else null
            _viewedProfile.value = ViewedFriendProfile(uid, person = person)
            try {
                val privacy = settingsRepository.loadPrivacy(uid)
                val visibility = ProfileVisibility.from(privacy, isOwner = false)
                val overview = if (visibility.playlists || visibility.recent) {
                    libraryRepository.loadProfileOverview(visibility, ownerUid = uid)
                } else null
                currentCoroutineContext().ensureActive()
                _viewedProfile.value = ViewedFriendProfile(uid, privacy, overview, person = person)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _viewedProfile.value = ViewedFriendProfile(uid, failed = true, person = person)
            }
        }
    }

    fun closeViewedProfile() {
        profileJob?.cancel()
        _viewedProfile.value = null
        closeViewedFollowList()
    }

    fun showHiddenFollowList(name: String, followers: Boolean) {
        _viewedFollowList.value = ViewedFollowList(name, followers)
    }

    fun closeViewedFollowList() {
        _viewedFollowList.value = null
    }

    private val _followLists = MutableStateFlow(FollowListsUiState())
    val followLists = _followLists.asStateFlow()
    private val _followFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val followFailed = _followFailed.asSharedFlow()

    fun loadFollowLists(ownerUid: String, retry: Boolean = false) {
        val viewerUid = libraryRepository.currentUid()
        val current = _followLists.value
        if (!retry && current.ownerUid == ownerUid && current.viewerUid == viewerUid) return
        followJob?.cancel()
        _followLists.value = FollowListsUiState(ownerUid, viewerUid)
        followJob = viewModelScope.launch {
            try {
                check(viewerUid.isNotBlank())
                if (ownerUid != viewerUid && !settingsRepository.loadPrivacy(ownerUid).showFollowLists) {
                    _followLists.update { it.copy(loading = false, hidden = true) }
                    return@launch
                }
                coroutineScope {
                    val followers = async { libraryRepository.loadProfileFollowUsers(ownerUid, followers = true) }
                    val following = async { libraryRepository.loadProfileFollowUsers(ownerUid, followers = false) }
                    val viewerFollowing = if (ownerUid != viewerUid) async {
                        libraryRepository.loadProfileFollowIds(viewerUid, followers = false)
                    } else null
                    val peopleFollowing = following.await()
                    val peopleFollowers = followers.await()
                    val followedIds = (viewerFollowing?.await() ?: peopleFollowing.map(User::uid)).toSet()
                    _followLists.update {
                        it.copy(
                            followers = peopleFollowers,
                            following = peopleFollowing,
                            viewerFollowing = followedIds,
                            loading = false
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _followLists.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    fun toggleFollowFromList(user: User) {
        val state = _followLists.value
        val uid = user.uid
        if (uid == state.viewerUid || uid in state.pending || state.viewerUid != libraryRepository.currentUid()) return
        val desired = !state.isFollowing(uid)
        _followLists.update { it.copy(pending = it.pending + (uid to desired)) }
        viewModelScope.launch {
            val result = repository.toggleFollow(uid)
            currentCoroutineContext().ensureActive()
            _followLists.update { current ->
                if (result.isFailure) current.copy(pending = current.pending - uid)
                else current.copy(
                    pending = current.pending - uid,
                    viewerFollowing = if (desired) current.viewerFollowing + uid else current.viewerFollowing - uid
                )
            }
            if (result.isFailure) _followFailed.tryEmit(Unit)
        }
    }

    init {
        refreshWeeklyDna()
    }

    private val _weeklyDna = MutableStateFlow(WeeklyMusicDna(weekKey = ""))
    val weeklyDna: StateFlow<WeeklyMusicDna> = _weeklyDna.asStateFlow()

    val profileAvatar = repository.profileAvatar
    val myDisplayName: String get() = repository.myDisplayName

    val people: StateFlow<List<FriendProfile>> = repository.people
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Lời mời Live Jam gửi tới mình. */
    val liveJamInvites: StateFlow<List<LiveJamInvite>> = collabRepository.observeLiveJamInvites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val connections: StateFlow<FriendConnections> = repository.connections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FriendConnections())

    val isPrivateListening: StateFlow<Boolean> = repository.observeMyPrivateListening()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _listenTogetherEvents = MutableSharedFlow<FriendProfile>()
    val listenTogetherEvents = _listenTogetherEvents.asSharedFlow()

    // --- STATE CHO BLEND ---
    private val _blendTargetFriend = MutableStateFlow<FriendProfile?>(null)
    val blendTargetFriend: StateFlow<FriendProfile?> = _blendTargetFriend.asStateFlow()

    private val _blendSession = MutableStateFlow<BlendSession?>(null)
    val blendSession: StateFlow<BlendSession?> = _blendSession.asStateFlow()

    private val _blendError = MutableStateFlow<String?>(null)
    val blendError: StateFlow<String?> = _blendError.asStateFlow()

    // Số bài đã nghe của mình (chỉ lấy khi tạo Blend thất bại, để hiện trạng thái dữ liệu)
    private val _blendMyListenedCount = MutableStateFlow<Int?>(null)
    val blendMyListenedCount: StateFlow<Int?> = _blendMyListenedCount.asStateFlow()

    // Thông tin bài hát thật (tên, nghệ sĩ, ảnh bìa) của Blend đang mở.
    private val _blendSongs = MutableStateFlow<List<BlendSong>>(emptyList())
    val blendSongs: StateFlow<List<BlendSong>> = _blendSongs.asStateFlow()

    // Yêu cầu phát Blend: lớp giữ trình phát nhạc cần collect luồng này.
    private val _playBlendEvents = MutableSharedFlow<List<BlendSong>>(extraBufferCapacity = 1)
    val playBlendEvents = _playBlendEvents.asSharedFlow()

    // --- STATE CHO LIVE JAM ---
    private val _activeLiveJamRoom = MutableStateFlow<LiveJamRoom?>(null)
    val activeLiveJamRoom: StateFlow<LiveJamRoom?> = _activeLiveJamRoom.asStateFlow()
    private var liveJamObserveJob: Job? = null

    // Thông báo ngắn (toast) cho thao tác Live Jam
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    fun refreshWeeklyDna() {
        viewModelScope.launch {
            val dna = dnaRepository.getWeeklyMusicDna().getOrNull() ?: return@launch
            _weeklyDna.value = dna
            if (dna.topArtists.isEmpty()) return@launch
            // Tìm người bạn hợp gu nhất để điền ô "Hợp gu với ..."
            val friendIds = withTimeoutOrNull(1_000L) {
                repository.connections.first().friends
            }.orEmpty()
            dnaRepository.bestFriendMatch(dna.topArtists, friendIds).getOrNull()?.let { match ->
                _weeklyDna.value = dna.copy(
                    friendCompatibilityPercent = match.percent,
                    compatFriendName = match.name
                )
            }
        }
    }
    fun toggleFollow(personId: String) {
        viewModelScope.launch {
            repository.toggleFollow(personId)
                .onFailure {
                    android.util.Log.e("SocialViewModel", "Toggle follow failed", it)
                    _messages.tryEmit("Không thể cập nhật theo dõi: ${it.message ?: "lỗi không xác định"}")
                }
        }
    }

    fun sendReaction(personId: String, emoji: String) {
        viewModelScope.launch { repository.sendOneTapReaction(personId, emoji) }
    }

    fun togglePrivateListening(enabled: Boolean) {
        viewModelScope.launch { repository.setPrivateListening(enabled) }
    }

    fun listenTogether(person: FriendProfile) {
        viewModelScope.launch { _listenTogetherEvents.emit(person) }
    }

    // --- HÀM MỞ & ĐÓNG BLEND ---
    fun openBlendWith(friend: FriendProfile, context: Context? = null) {
        _blendTargetFriend.value = friend
        _blendSession.value = null
        _blendError.value = null
        _blendMyListenedCount.value = null
        _blendSongs.value = emptyList()
        viewModelScope.launch {
            collabRepository.getOrCreateDailyBlend(friend)
                .onSuccess { session ->
                    _blendSession.value = session
                    loadBlendSongs(session.blendedSongIds)
                }
                .onFailure { error ->
                    collabRepository.getMyListenedTrackCount()
                        .onSuccess { _blendMyListenedCount.value = it }
                    _blendError.value = when {
                        context != null && error is LocalizedSocialException ->
                            context.getString(error.messageRes, *error.formatArgs.toTypedArray())
                        else -> error.message
                            ?: context?.getString(R.string.social_err_blend_failed)
                            ?: "Không thể tạo Blend lúc này"
                    }
                }
        }
    }

    private fun loadBlendSongs(ids: List<String>) {
        viewModelScope.launch {
            blendRepository.lookupSongs(ids).onSuccess { _blendSongs.value = it }
        }
    }

    fun playBlend() {
        val songs = _blendSongs.value
        if (songs.isEmpty()) _messages.tryEmit("Blend chưa có bài hát để phát")
        else _playBlendEvents.tryEmit(songs)
    }

    fun saveBlendAsPlaylist(title: String) {
        val ids = _blendSession.value?.blendedSongIds.orEmpty()
        viewModelScope.launch {
            blendRepository.saveSongsAsPlaylist(title, ids)
                .onSuccess { _messages.tryEmit("Đã lưu playlist \"$title\"") }
                .onFailure { reportFailure(it, "Không thể lưu playlist") }
        }
    }

    fun closeBlend() {
        _blendSongs.value = emptyList()
        _blendTargetFriend.value = null
        _blendSession.value = null
        _blendError.value = null
        _blendMyListenedCount.value = null
    }

    // --- HÀM TẠO, QUẢN LÝ & ĐÓNG LIVE JAM ---
    val myUid: String? get() = collabRepository.myUid

    /** Tạo phòng mới: người tạo vào phòng một mình, sau đó chia sẻ mã phòng cho bạn bè. */
    fun createLiveJam() {
        viewModelScope.launch {
            collabRepository.createLiveJamRoom()
                .onSuccess { room -> observeRoom(room.roomId) }
                .onFailure {
                    android.util.Log.e("SocialViewModel", "Create live jam failed", it)
                    _messages.tryEmit("Không thể tạo phòng: ${it.message ?: "lỗi không xác định"}")
                }
        }
    }

    fun createLiveJamWithOptions(
        title: String,
        maxMembers: Int,
        accessMode: String,
        hostOnlyControl: Boolean
    ) {
        viewModelScope.launch {
            collabRepository.createLiveJamRoomWithOptions(
                title = title,
                maxMembers = maxMembers,
                accessMode = accessMode,
                guestCanControl = !hostOnlyControl
            ).onSuccess { room -> observeRoom(room.roomId) }
                .onFailure {
                    _messages.tryEmit("Không thể tạo phòng: ${it.message ?: "lỗi không xác định"}")
                }
        }
    }

    /** Mời một người bạn vào phòng đang tham gia. */
    fun inviteToLiveJam(friendUid: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.inviteToLiveJam(roomId, friendUid)
                .onSuccess { _messages.tryEmit("Đã gửi lời mời") }
                .onFailure {
                    android.util.Log.e("SocialViewModel", "Invite live jam failed", it)
                    _messages.tryEmit("Không thể gửi lời mời: ${it.message ?: "lỗi không xác định"}")
                }
        }
    }

    fun acceptLiveJamInvite(roomId: String, context: Context? = null) {
        viewModelScope.launch {
            joinAndObserve(roomId, context)
            collabRepository.dismissLiveJamInvite(roomId)
        }
    }

    fun declineLiveJamInvite(roomId: String) {
        viewModelScope.launch { collabRepository.dismissLiveJamInvite(roomId) }
    }

    fun startLiveJamWith(friend: FriendProfile) {
        viewModelScope.launch {
            collabRepository.createLiveJamRoom(
                initialTrackId = friend.currentSongId.orEmpty(),
                initialTrackTitle = friend.currentSongTitle.orEmpty(),
                initialTrackArtist = friend.currentSongArtist.orEmpty()
            ).onSuccess { room ->
                observeRoom(room.roomId)
            }
        }
    }

    /** Vào một phòng bất kỳ còn chỗ trống. */
    fun joinRandomLiveJam(context: Context? = null) {
        viewModelScope.launch {
            val roomId = collabRepository.findRandomOpenLiveJamRoomId().getOrElse {
                _messages.tryEmit(errorText(it, context))
                return@launch
            }
            if (roomId == null) {
                _messages.tryEmit("Hiện chưa có phòng nào còn chỗ trống")
                return@launch
            }
            joinAndObserve(roomId, context)
        }
    }

    /** Vào phòng bằng mã phòng hoặc liên kết mời (grandsoniq://livejam/<mã>). */
    fun joinLiveJamByCode(rawCode: String, context: Context? = null) {
        val roomId = rawCode.trim().substringAfterLast('/').trim()
        if (roomId.isBlank()) {
            _messages.tryEmit("Vui lòng nhập mã phòng")
            return
        }
        viewModelScope.launch { joinAndObserve(roomId, context) }
    }

    private suspend fun joinAndObserve(roomId: String, context: Context? = null) {
        collabRepository.joinLiveJamRoom(roomId)
            .onSuccess { observeRoom(roomId) }
            .onFailure { _messages.tryEmit(errorText(it, context)) }
    }

    private fun errorText(error: Throwable, context: Context? = null): String {
        val localized = error as? LocalizedSocialException ?: error.cause as? LocalizedSocialException
        return when {
            context != null && localized != null -> context.getString(localized.messageRes, *localized.formatArgs.toTypedArray())
            localized != null -> localized.message ?: "Thao tác thất bại"
            else -> error.cause?.message?.takeIf { !error.message.isNullOrBlank() }
                ?: error.message
                ?: "Không thể thực hiện lúc này"
        }
    }

    private fun observeRoom(roomId: String) {
        liveJamObserveJob?.cancel()
        liveJamObserveJob = viewModelScope.launch {
            collabRepository.observeLiveJamRoom(roomId).collect { room ->
                val me = collabRepository.myUid
                when {
                    room == null -> {
                        _activeLiveJamRoom.value = null
                        _messages.tryEmit("Phòng Live Jam đã kết thúc")
                        liveJamObserveJob?.cancel()
                    }
                    me != null && me !in room.memberIds -> {
                        _activeLiveJamRoom.value = null
                        _messages.tryEmit("Bạn không còn ở trong phòng này")
                        liveJamObserveJob?.cancel()
                    }
                    else -> _activeLiveJamRoom.value = room
                }
            }
        }
    }

    fun sendLiveJamEmoji(emoji: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch { collabRepository.sendLiveJamReaction(roomId, emoji, myDisplayName) }
    }

    /** Lấy thông điệp lỗi do mình tự đặt (check/IllegalStateException); lỗi khác dùng câu mặc định. */
    private fun failureText(error: Throwable, fallback: String): String =
        generateSequence(error) { it.cause }
            .firstOrNull { it is IllegalStateException }
            ?.message?.takeIf { it.isNotBlank() }
            ?: fallback

    private fun reportFailure(error: Throwable, fallback: String) {
        android.util.Log.e("SocialViewModel", fallback, error)
        _messages.tryEmit(failureText(error, fallback))
    }

    fun toggleGuestControl(canControl: Boolean) {
        val room = _activeLiveJamRoom.value ?: return
        viewModelScope.launch {
            collabRepository.updateGuestPermissions(room.roomId, canControl, room.guestCanInvite)
                .onFailure { reportFailure(it, "Không thể đổi quyền điều khiển") }
        }
    }

    fun toggleGuestInvite(canInvite: Boolean) {
        val room = _activeLiveJamRoom.value ?: return
        viewModelScope.launch {
            collabRepository.updateGuestPermissions(room.roomId, room.guestCanControl, canInvite)
                .onFailure { reportFailure(it, "Không thể đổi quyền mời người") }
        }
    }

    fun kickMemberFromJam(targetUid: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.kickMember(roomId, targetUid)
                .onSuccess { _messages.tryEmit("Đã xóa người dùng khỏi phòng") }
                .onFailure { reportFailure(it, "Không thể xóa người dùng") }
        }
    }

    fun transferHostJam(newHostUid: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.transferHost(roomId, newHostUid)
                .onSuccess { _messages.tryEmit("Đã chuyển quyền Host") }
                .onFailure { reportFailure(it, "Không thể chuyển quyền Host") }
        }
    }

    fun endLiveJamForEveryone() {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        liveJamObserveJob?.cancel()
        _activeLiveJamRoom.value = null
        viewModelScope.launch {
            collabRepository.endLiveJamForEveryone(roomId)
                .onSuccess { _messages.tryEmit("Jam đã kết thúc") }
                .onFailure { reportFailure(it, "Không thể kết thúc Jam") }
        }
    }

    fun addToJamQueue(track: LiveJamQueueTrack) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.addToJamQueue(roomId, track)
                .onSuccess { _messages.tryEmit("Đã thêm vào hàng đợi") }
                .onFailure { reportFailure(it, "Không thể thêm vào hàng đợi") }
        }
    }

    fun removeFromJamQueue(trackId: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.removeFromJamQueue(roomId, trackId)
                .onFailure { reportFailure(it, "Không thể xóa khỏi hàng đợi") }
        }
    }

    fun skipJamToNext() {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.skipJamToNext(roomId)
                .onFailure { reportFailure(it, "Không thể chuyển bài") }
        }
    }

    /** Phát / tạm dừng cho cả phòng (nối vào onTogglePlay của LiveJamPanel). */
    fun toggleJamPlayback() {
        val room = _activeLiveJamRoom.value ?: return
        viewModelScope.launch {
            collabRepository.setLiveJamPlaying(room.roomId, !room.isPlaying)
                .onFailure { reportFailure(it, "Không thể điều khiển phát nhạc") }
        }
    }

    /** Tua cho cả phòng. */
    fun seekJam(positionMs: Long) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch {
            collabRepository.seekLiveJam(roomId, positionMs)
                .onFailure { reportFailure(it, "Không thể tua bài") }
        }
    }

    fun leaveLiveJam() {
        val roomId = _activeLiveJamRoom.value?.roomId
        liveJamObserveJob?.cancel()
        _activeLiveJamRoom.value = null
        if (roomId != null) {
            viewModelScope.launch { collabRepository.leaveLiveJamRoom(roomId) }
        }
    }

    // --- PLAYLIST CỘNG TÁC ---
    val collabPlaylists: StateFlow<List<CollaborativePlaylist>> = collabRepository.observeCollaborativePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun inviteCollaborator(playlistId: String, friendUid: String) {
        viewModelScope.launch {
            collabRepository.setCollaboratorRole(playlistId, friendUid, CollaboratorRole.EDITOR)
                .onSuccess { _messages.tryEmit("Đã mời cộng tác") }
                .onFailure { reportFailure(it, "Không thể mời cộng tác") }
        }
    }

    fun setCollaboratorRole(playlistId: String, uid: String, role: CollaboratorRole) {
        viewModelScope.launch {
            collabRepository.setCollaboratorRole(playlistId, uid, role)
                .onSuccess { _messages.tryEmit("Đã đổi quyền thành \"${role.label}\"") }
                .onFailure { reportFailure(it, "Không thể đổi quyền") }
        }
    }

    fun removeCollaborator(playlistId: String, uid: String) {
        viewModelScope.launch {
            collabRepository.removeCollaborator(playlistId, uid)
                .onFailure { reportFailure(it, "Không thể xóa cộng tác viên") }
        }
    }

    fun addTrackToCollabPlaylist(playlistId: String, songId: String) {
        viewModelScope.launch {
            collabRepository.addTrackToCollaborativePlaylist(playlistId, songId)
                .onSuccess { _messages.tryEmit("Đã thêm vào playlist chung") }
                .onFailure { reportFailure(it, "Không thể thêm bài hát") }
        }
    }

    fun removeTrackFromCollabPlaylist(playlistId: String, songId: String) {
        viewModelScope.launch {
            collabRepository.removeTrackFromCollaborativePlaylist(playlistId, songId)
                .onFailure { reportFailure(it, "Không thể xóa bài hát") }
        }
    }
}

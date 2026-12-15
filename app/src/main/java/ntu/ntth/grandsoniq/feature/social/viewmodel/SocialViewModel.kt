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
import kotlinx.coroutines.flow.update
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
import ntu.ntth.grandsoniq.feature.social.data.BlendSession
import ntu.ntth.grandsoniq.feature.social.data.FriendConnections
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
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
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository
) : ViewModel() {
    private val repository = SocialRepository()
    private val collabRepository = SocialCollabRepository()
    private val dnaRepository = MusicDnaRepository()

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
                    viewerFollowing = if (desired) current.viewerFollowing + uid else current.viewerFollowing - uid,
                    following = if (desired && current.ownerUid == current.viewerUid && current.following.none { it.uid == uid }) {
                        current.following + user
                    } else current.following
                )
            }
            if (result.isFailure) _followFailed.tryEmit(Unit)
        }
    }

    private val _weeklyDna = MutableStateFlow(WeeklyMusicDna(weekKey = ""))
    val weeklyDna: StateFlow<WeeklyMusicDna> by lazy {
        refreshWeeklyDna()
        _weeklyDna.asStateFlow()
    }

    val profileAvatar = repository.profileAvatar

    val people: StateFlow<List<FriendProfile>> = repository.people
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

    // --- STATE CHO LIVE JAM ---
    private val _activeLiveJamRoom = MutableStateFlow<LiveJamRoom?>(null)
    val activeLiveJamRoom: StateFlow<LiveJamRoom?> = _activeLiveJamRoom.asStateFlow()
    private var liveJamObserveJob: Job? = null

    // Thông báo ngắn (toast) cho thao tác Live Jam
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    fun refreshWeeklyDna() {
        viewModelScope.launch {
            dnaRepository.getWeeklyMusicDna()
                .onSuccess { _weeklyDna.value = it }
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
        viewModelScope.launch {
            collabRepository.getOrCreateDailyBlend(friend)
                .onSuccess { _blendSession.value = it }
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

    fun closeBlend() {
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
    fun joinRandomLiveJam(context: Context) {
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
    fun joinLiveJamByCode(rawCode: String, context: Context) {
        val roomId = rawCode.trim().substringAfterLast('/').trim()
        if (roomId.isBlank()) {
            _messages.tryEmit("Vui lòng nhập mã phòng")
            return
        }
        viewModelScope.launch { joinAndObserve(roomId, context) }
    }

    private suspend fun joinAndObserve(roomId: String, context: Context) {
        collabRepository.joinLiveJamRoom(roomId)
            .onSuccess { observeRoom(roomId) }
            .onFailure { _messages.tryEmit(errorText(it, context)) }
    }

    private fun errorText(error: Throwable, context: Context): String {
        val localized = error as? LocalizedSocialException ?: error.cause as? LocalizedSocialException
        return when {
            localized != null -> context.getString(localized.messageRes, *localized.formatArgs.toTypedArray())
            else -> error.cause?.message?.takeIf { error.message.isNullOrBlank() }
                ?: error.message
                ?: "Không thể thực hiện lúc này"
        }
    }

    private fun observeRoom(roomId: String) {
        liveJamObserveJob?.cancel()
        liveJamObserveJob = viewModelScope.launch {
            collabRepository.observeLiveJamRoom(roomId).collect { room ->
                _activeLiveJamRoom.value = room
            }
        }
    }

    fun sendLiveJamEmoji(emoji: String) {
        val roomId = _activeLiveJamRoom.value?.roomId ?: return
        viewModelScope.launch { collabRepository.sendLiveJamReaction(roomId, emoji) }
    }

    fun leaveLiveJam() {
        val roomId = _activeLiveJamRoom.value?.roomId
        liveJamObserveJob?.cancel()
        _activeLiveJamRoom.value = null
        if (roomId != null) {
            viewModelScope.launch { collabRepository.leaveLiveJamRoom(roomId) }
        }
    }
}

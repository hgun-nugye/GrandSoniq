package ntu.ntth.grandsoniq.feature.social.ui

import androidx.activity.compose.BackHandler
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.auth.ui.profileRecentSection
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileRecentTab
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileUiState
import ntu.ntth.grandsoniq.feature.social.viewmodel.ViewedFriendProfile
import coil.compose.AsyncImage
import java.text.Normalizer
import java.util.Locale
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.ui.BrowseEmptyState
import ntu.ntth.grandsoniq.core.ui.BrowseSearchField
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomBar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqTabLayout
import ntu.ntth.grandsoniq.core.ui.MainTab
import ntu.ntth.grandsoniq.core.ui.PlayerDockLayout
import ntu.ntth.grandsoniq.core.ui.browseBackdrop
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.feature.social.data.DEFAULT_MEMBER_AVATAR_URI
import ntu.ntth.grandsoniq.feature.social.data.FriendConnections
import ntu.ntth.grandsoniq.feature.social.data.FriendPlaylist
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.viewmodel.SocialViewModel
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons

private val Background = BrowseDesign.Background
private val Panel = BrowseDesign.Surface1
private val Border = BrowseDesign.Border
private val Accent = BrowseDesign.Lime
private val Foreground = Color.White
private val Muted = BrowseDesign.Muted
private val SidePadding = 20.dp
private val Diacritics = Regex("\\p{M}+")

private enum class FriendsPage { Overview, Add, Profile, Privacy }
private enum class RelationshipFilter { Friends, Following, Followers }

@Composable
internal fun FriendsScreen(
    viewModel: SocialViewModel = hiltViewModel(),
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    onArtistClick: (String) -> Unit = {},
    onPublisherClick: (String) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onPlayRecentSong: (Song, List<Song>) -> Unit = { _, _ -> },
    profileUid: String? = null,
    onProfileBack: () -> Unit = {},
    onOpenFollowList: (String, String, Boolean) -> Unit = { _, _, _ -> },
    showCollabActions: Boolean = true,
    pendingLiveJamRoomId: String? = null,
    onPendingLiveJamHandled: () -> Unit = {},
    currentPlaybackSong: Song? = null,
    isPlaybackPlaying: Boolean = false,
    playbackPositionMs: Long = 0L,
    playbackDurationMs: Long = 0L,
    playbackQueue: List<Song> = emptyList(),
    unreadNotificationCount: Int = 0,
    myUsername: String = "",
    onPlaySongById: (String, String, Long, Boolean) -> Unit = { _, _, _, _ -> },
    onPlaySongIds: (List<String>, String) -> Unit = { _, _ -> },
    onTogglePlayback: () -> Unit = {},
    onSaveBlendPlaylist: (String, String, List<String>) -> Unit = { _, _, _ -> },
    onResolveSongsByIds: suspend (List<String>) -> List<Song> = { emptyList() },
    onOpenOwnProfile: (() -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    onOpenCollabPlaylists: (() -> Unit)? = null
) {
    val connections by viewModel.connections.collectAsStateWithLifecycle()
    val people by viewModel.people.collectAsStateWithLifecycle()
    val isPrivateListening by viewModel.isPrivateListening.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (profileUid == null) FriendsPage.Overview else FriendsPage.Profile) }
    var friendId by rememberSaveable { mutableStateOf(profileUid) }
    var listQuery by rememberSaveable { mutableStateOf("") }
    var peopleQuery by rememberSaveable { mutableStateOf("") }
    var showFollowBacks by rememberSaveable { mutableStateOf(false) }
    val overviewScroll = rememberLazyListState()
    val blendTarget by viewModel.blendTargetFriend.collectAsStateWithLifecycle()
    val blendSession by viewModel.blendSession.collectAsStateWithLifecycle()
    val blendError by viewModel.blendError.collectAsStateWithLifecycle()
    val blendMyListenedCount by viewModel.blendMyListenedCount.collectAsStateWithLifecycle()
    val liveJamRoom by viewModel.activeLiveJamRoom.collectAsStateWithLifecycle()
    var minimizedRoomId by viewModel::minimizedLiveJamId
    var showSampleJam by rememberSaveable { mutableStateOf(false) }
    var sampleJamPlaying by rememberSaveable { mutableStateOf(true) }
    var resolvedBlendSongs by remember(blendSession?.id, blendSession?.blendedSongIds) {
        mutableStateOf<List<Song>>(emptyList())
    }
    val weeklyDna by viewModel.weeklyDna.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.listenTogetherEvents.collect { person ->
            val songId = person.currentSongId?.trim().orEmpty()
            val title = person.currentSongTitle?.trim().orEmpty()
            if (songId.isNotEmpty()) {
                onPlaySongById(songId, "Nghe cùng ${person.name}", 0L, true)
                android.widget.Toast.makeText(
                    context,
                    "Đang nghe \"$title\" cùng ${person.name}",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            } else {
                android.widget.Toast.makeText(
                    context,
                    if (title.isNotEmpty()) "Bài \"$title\" hiện chưa sẵn sàng để phát trực tiếp."
                    else "${person.name} hiện chưa phát bài nào.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    LaunchedEffect(liveJamRoom?.roomId) {
        if (liveJamRoom == null) {
            minimizedRoomId = null
        } else {
            showSampleJam = false
        }
    }

    LaunchedEffect(blendSession?.id, blendSession?.blendedSongIds) {
        val ids = blendSession?.blendedSongIds.orEmpty()
        resolvedBlendSongs = if (ids.isEmpty()) emptyList() else onResolveSongsByIds(ids)
    }

    LaunchedEffect(pendingLiveJamRoomId) {
        val roomId = pendingLiveJamRoomId?.trim().orEmpty()
        if (roomId.isNotEmpty()) {
            minimizedRoomId = null
            viewModel.joinLiveJamByCode(roomId, context)
            onPendingLiveJamHandled()
        }
    }

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            page = FriendsPage.Overview
            showFollowBacks = false
            overviewScroll.animateScrollToItem(0)
        }
    }

    val viewedProfile by viewModel.viewedProfile.collectAsStateWithLifecycle()
    val viewedId = friendId.takeIf { page == FriendsPage.Profile }
    LaunchedEffect(viewedId) {
        if (viewedId == null) viewModel.closeViewedProfile()
        else viewModel.loadViewedProfile(viewedId)
    }
    DisposableEffect(viewModel) {
        onDispose { viewModel.closeViewedProfile() }
    }

    val back = { if (profileUid == null) page = FriendsPage.Overview else onProfileBack() }
    val navigation = updateTransition(page to friendId.takeIf { page == FriendsPage.Profile }, label = "Friends navigation")
    BackHandler(enabled = page != FriendsPage.Overview, onBack = back)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        navigation.AnimatedContent(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxSize().clipToBounds(),
            transitionSpec = {
                if (initialState.first == FriendsPage.Add || targetState.first == FriendsPage.Add) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val direction = if (targetState.first > initialState.first) {
                        AnimatedContentTransitionScope.SlideDirection.Left
                    } else {
                        AnimatedContentTransitionScope.SlideDirection.Right
                    }
                    val slide = tween<IntOffset>(durationMillis = 260)
                    (slideIntoContainer(direction, slide) togetherWith slideOutOfContainer(direction, slide))
                        .using(null)
                }
            }
        ) { (visiblePage, id) ->
            val onBack = { if (visiblePage == page) back() }
            Column(
                Modifier.fillMaxSize().then(
                    if (visiblePage == FriendsPage.Overview) Modifier
                    else Modifier.background(HomeDesign.Background).padding(bottom = HomeDesign.DockContentPadding)
                )
            ) {
                when (visiblePage) {
                    FriendsPage.Overview -> FriendsOverview(
                        people = people,
                        profileAvatar = viewModel.profileAvatar,
                        connections = connections,
                        onSendReaction = viewModel::sendReaction,
                        onListenTogether = viewModel::listenTogether,
                        userAvatarUrl = userAvatarUrl,
                        onAvatarClick = onAvatarClick,
                        onOpenOwnProfile = onOpenOwnProfile,
                        onOpenNotifications = onOpenNotifications,
                        unreadNotificationCount = unreadNotificationCount,
                        weeklyDna = weeklyDna,
                        scrollState = overviewScroll,
                        query = listQuery,
                        onQuery = { listQuery = it },
                        myName = com.google.firebase.auth.FirebaseAuth.getInstance()
                            .currentUser?.displayName.orEmpty(),
                        myUsername = myUsername,
                        myId = viewModel.myUid.orEmpty(),
                        onAdd = { keywordToFind ->
                            if (page == FriendsPage.Overview) {
                                peopleQuery = keywordToFind
                                showFollowBacks = false
                                page = FriendsPage.Add
                            }
                        },
                        onProfile = { selectedId ->
                            if (page == FriendsPage.Overview) {
                                friendId = selectedId
                                page = FriendsPage.Profile
                            }
                        },
                        onToggleFollow = viewModel::toggleFollow,
                        onOpenPrivacy = {
                            if (page == FriendsPage.Overview) page = FriendsPage.Privacy
                        },
                        onCreateLiveJam = { name ->
                            minimizedRoomId = null
                            showSampleJam = false
                            viewModel.createLiveJam(
                                title = name,
                                initialTrackId = currentPlaybackSong?.id.orEmpty(),
                                initialTrackTitle = currentPlaybackSong?.title.orEmpty(),
                                initialTrackArtist = currentPlaybackSong?.artistName.orEmpty(),
                                initialIsPlaying = isPlaybackPlaying,
                                initialPositionMs = playbackPositionMs
                            )
                        },
                        onFindLiveJam = viewModel::findOpenLiveJamResult,
                        onJoinLiveJamByCode = { code ->
                            minimizedRoomId = null
                            showSampleJam = false
                            viewModel.joinLiveJamByCode(code, context)
                        },
                        inLiveJam = liveJamRoom != null,
                        onReturnToLiveJam = { minimizedRoomId = null },
                        onOpenBlend = {
                            val target = people.firstOrNull { it.id in connections.friends }
                                ?: people.firstOrNull()
                            if (target != null) {
                                viewModel.openBlendWith(target, context)
                            } else {
                                android.widget.Toast.makeText(
                                    context, "Chưa có ai để tạo Blend", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onTrySampleSession = {
                            minimizedRoomId = null
                            sampleJamPlaying = isPlaybackPlaying || currentPlaybackSong != null
                            showSampleJam = true
                        },
                        onOpenCollabPlaylists = onOpenCollabPlaylists
                    )
                    FriendsPage.Privacy -> PrivateListeningScreen(
                        isPrivate = isPrivateListening,
                        onToggle = viewModel::togglePrivateListening,
                        onBack = onBack
                    )
                    FriendsPage.Add -> AddFriends(
                        viewModel = viewModel,
                        connections = connections,
                        showFollowBacks = showFollowBacks,
                        onTabSelected = { showFollowBacks = it },
                        query = peopleQuery,
                        onQuery = { peopleQuery = it },
                        onBack = onBack,
                        onProfile = { selectedId ->
                            friendId = selectedId
                            page = FriendsPage.Profile
                        },
                        people = people
                    )
                    FriendsPage.Profile -> {
                        val details = viewedProfile?.takeIf { it.uid == id }
                        val livePerson = people.firstOrNull { it.id == id }
                        val countedPerson = details?.person
                        val selectedPerson = if (livePerson != null && countedPerson != null) {
                            livePerson.copy(
                                followerCount = countedPerson.followerCount,
                                followingCount = countedPerson.followingCount
                            )
                        } else livePerson ?: countedPerson
                        FriendProfileContent(
                            person = selectedPerson,
                            connections = connections,
                            onBack = onBack,
                            onToggleFollow = { id?.let(viewModel::toggleFollow) },
                            viewed = details,
                            isPreview = false,
                            onRetry = { id?.let { viewModel.loadViewedProfile(it) } },
                            onOpenFollowList = { followers ->
                                if (selectedPerson != null && details?.privacy != null) {
                                    if (details.privacy.showFollowLists) {
                                        onOpenFollowList(selectedPerson.id, selectedPerson.name, followers)
                                    } else {
                                        viewModel.showHiddenFollowList(selectedPerson.name, followers)
                                    }
                                }
                            },
                            onArtistClick = onArtistClick,
                            onPublisherClick = onPublisherClick,
                            onAlbumClick = onAlbumClick,
                            onPlaylistClick = onPlaylistClick,
                            onPlayRecentSong = { song ->
                                val pool = viewedProfile?.overview?.publishedSongs.orEmpty()
                                    .ifEmpty { viewedProfile?.overview?.recentSongs.orEmpty() }
                                onPlayRecentSong(song, pool)
                            },
                            onStartBlend = { selectedPerson?.let { viewModel.openBlendWith(it, context) } },
                            onStartLiveJam = {
                                minimizedRoomId = null
                                showSampleJam = false
                                selectedPerson?.let(viewModel::startLiveJamWith)
                            },
                            showCollabActions = showCollabActions
                        )
                    }
                }
            }
        }
    }
    // Hiển thị màn Blend khi người dùng bấm "Tạo Blend"
    blendTarget?.let { target ->
        val hydratedTracks = if (resolvedBlendSongs.isNotEmpty()) {
            resolvedBlendSongs.map { song ->
                BlendTrack(
                    id = song.id,
                    title = song.title,
                    artist = song.artistName,
                    coverUrl = song.coverUrl
                )
            }
        } else {
            blendSession?.toTracks(people).orEmpty()
        }
        val blendIds = blendSession?.blendedSongIds.orEmpty()
        BlendPanel(
            friend = target,
            myAvatarUrl = userAvatarUrl.ifBlank { viewModel.profileAvatar },
            blend = blendSession,
            tracks = hydratedTracks,
            errorMessage = blendError,
            myListenedCount = blendMyListenedCount,
            onPlay = {
                if (blendIds.isNotEmpty()) {
                    onPlaySongIds(blendIds, "Blend · ${target.name}")
                    android.widget.Toast.makeText(
                        context,
                        resources.getString(R.string.social_blend_playing_toast, blendIds.size, target.name),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    android.widget.Toast.makeText(
                        context,
                        "Chưa có đủ bài hát chung để phát.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                viewModel.closeBlend()
            },
            onSavePlaylist = {
                if (blendIds.isNotEmpty()) {
                    onSaveBlendPlaylist(
                        "Blend · ${target.name}",
                        "Playlist pha trộn gu nhạc cùng ${target.name}",
                        blendIds
                    )
                } else {
                    android.widget.Toast.makeText(
                        context,
                        "Chưa có bài hát chung để lưu thành playlist.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onPickAnother = viewModel::closeBlend,
            onDismiss = viewModel::closeBlend
        )
    }

    // ---- Đồng bộ phát nhạc trong phòng Live Jam ----
    val syncRoom by rememberUpdatedState(liveJamRoom)

    // Đồng hồ cho thanh tiến trình khi máy này không phát đúng bài của phòng
    var jamNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(liveJamRoom?.isPlaying, liveJamRoom?.updatedAtMs) {
        while (syncRoom?.isPlaying == true) {
            jamNowMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }

    // Tìm bài để thêm vào hàng chờ
    var songIndex by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    val searchJamSongs: suspend (String) -> List<Song> = { query ->
        val index = songIndex ?: viewModel.loadSongSearchIndex().getOrThrow().also { songIndex = it }
        val key = searchKey(query)
        val ids = index.filter { searchKey(it.second).contains(key) }.take(15).map { it.first }
        if (ids.isEmpty()) emptyList() else onResolveSongsByIds(ids)
    }

    val pendingSwitch by viewModel.pendingRoomSwitch.collectAsStateWithLifecycle()

    // Hiển thị phòng Live Jam khi đang ở trong phòng
    val activeRoom = liveJamRoom?.takeIf { it.roomId != minimizedRoomId }
    if (activeRoom != null) {
        val room = activeRoom
        val baseSession = room.toSession(
            myUid = viewModel.myUid,
            myAvatarUrl = userAvatarUrl.ifBlank { viewModel.profileAvatar },
            people = people
        )
        val matchedSong = currentPlaybackSong?.takeIf { it.id == room.trackId }
            ?: playbackQueue.firstOrNull { it.id == room.trackId }
        val durationSec = when {
            currentPlaybackSong?.id == room.trackId && playbackDurationMs > 0L -> (playbackDurationMs / 1_000L).toInt()
            matchedSong != null && matchedSong.duration > 0L -> (matchedSong.duration / 1_000L).toInt()
            else -> baseSession.durationSeconds
        }
        val session = baseSession.copy(
            durationSeconds = durationSec,
            coverUrl = baseSession.coverUrl.ifBlank { matchedSong?.coverUrl.orEmpty() },
            positionSeconds = if (currentPlaybackSong?.id == room.trackId && playbackPositionMs > 0L) {
                (playbackPositionMs / 1_000L).toInt()
            } else {
                (room.expectedPositionMs(maxOf(jamNowMs, room.updatedAtMs)) / 1_000L).toInt()
                    .coerceAtMost(if (durationSec > 0) durationSec else Int.MAX_VALUE)
            }
        )
        val isHost = room.hostId == viewModel.myUid
        val roomQueueCandidates = (listOfNotNull(currentPlaybackSong) + playbackQueue)
            .distinctBy { it.id }
            .filter { it.id.isNotBlank() && it.id != room.trackId }
        val friendList = people.filter { it.id in connections.friends }
        val share = {
            val text = "Vào Live Jam \"${session.title}\" cùng mình nhé!\n" +
                "Mã phòng: ${formatLiveJamRoomCode(session.roomId)}\n${session.inviteLink}"
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, text)
            }
            context.startActivity(
                android.content.Intent.createChooser(send, null)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        LiveJamPanel(
            session = session,
            friends = friendList,
            onInviteFriend = { personId ->
                val targetName = friendList.firstOrNull { it.id == personId }?.name.orEmpty()
                viewModel.inviteFriendToLiveJam(personId, targetName, context)
            },
            onShare = { share() },
            onSendEmoji = viewModel::sendLiveJamEmoji,
            onTogglePlay = {
                if (isHost) {
                    if (room.trackId.isBlank() && currentPlaybackSong != null) {
                        viewModel.syncLiveJamTrack(currentPlaybackSong, isPlaying = true, positionMs = playbackPositionMs)
                        if (!isPlaybackPlaying) onTogglePlayback()
                    } else if (room.trackId.isNotBlank()) {
                        val nextPlay = !room.isPlaying
                        if (currentPlaybackSong?.id == room.trackId) {
                            if (isPlaybackPlaying != nextPlay) onTogglePlayback()
                        } else if (nextPlay) {
                            onPlaySongById(room.trackId, session.title, room.expectedPositionMs(), true)
                        }
                        viewModel.toggleLiveJamPlayPause(currentPlaybackSong, playbackPositionMs)
                    }
                }
            },
            onNextTrack = { viewModel.playNextInLiveJam(room.trackId) },
            canNextTrack = isHost && room.queue.isNotEmpty(),
            queueContent = {
                LiveJamSharedQueue(
                    room = room,
                    myUid = viewModel.myUid.orEmpty(),
                    playerSongs = (listOfNotNull(currentPlaybackSong) + playbackQueue).distinctBy { it.id },
                    onSearch = searchJamSongs,
                    onAdd = viewModel::addToLiveJamQueue,
                    onVote = viewModel::voteLiveJamTrack,
                    onMove = viewModel::moveLiveJamTrack,
                    onRemove = viewModel::removeLiveJamTrack,
                    onPlay = { viewModel.playNextInLiveJam(room.trackId, it) },
                    onSkip = { viewModel.playNextInLiveJam(room.trackId) },
                    onPermission = viewModel::setLiveJamPermission
                )
            },
            canTogglePlay = isHost && (room.trackId.isNotBlank() || currentPlaybackSong != null),
            onTransferHost = { viewModel.leaveLiveJam(it) },
            onResync = viewModel::resyncLiveJam,
            onLeave = { viewModel.leaveLiveJam() },
            onMinimize = { minimizedRoomId = room.roomId },
            onCloseRoom = viewModel::closeLiveJam
        )
    } else if (showSampleJam) {
        val sampleFriendSong = people.firstOrNull { !it.currentSongTitle.isNullOrBlank() }
        val sampleTitle = currentPlaybackSong?.title
            ?: sampleFriendSong?.currentSongTitle
            ?: "Phiên nghe cùng mẫu"
        val sampleArtist = currentPlaybackSong?.artistName
            ?: sampleFriendSong?.currentSongArtist
            ?: "GrandSoniq Live Jam"
        val sampleCover = currentPlaybackSong?.coverUrl
            ?: sampleFriendSong?.currentSongCover.orEmpty()
        val sampleDuration = when {
            currentPlaybackSong != null && playbackDurationMs > 0L -> (playbackDurationMs / 1_000L).toInt()
            currentPlaybackSong != null && currentPlaybackSong.duration > 0L -> (currentPlaybackSong.duration / 1_000L).toInt()
            else -> 210
        }
        val sampleSession = LiveJamSession(
            roomId = "sample-jam",
            title = "Phiên Nghe cùng mẫu",
            songTitle = sampleTitle,
            songArtist = sampleArtist,
            coverUrl = sampleCover,
            positionSeconds = if (currentPlaybackSong != null) (playbackPositionMs / 1_000L).toInt() else 12,
            durationSeconds = sampleDuration,
            isPlaying = if (currentPlaybackSong != null) isPlaybackPlaying else sampleJamPlaying,
            capacity = 6,
            members = listOf(
                LiveJamMember(
                    id = viewModel.myUid ?: "me",
                    name = "Bạn",
                    avatarUrl = userAvatarUrl.ifBlank { viewModel.profileAvatar },
                    isHost = true,
                    isMe = true
                ),
                LiveJamMember(
                    id = "sample_friend",
                    name = sampleFriendSong?.name ?: "Bạn mẫu",
                    avatarUrl = sampleFriendSong?.avatarUrl.orEmpty(),
                    isHost = false,
                    isMe = false
                )
            )
        )
        val queueCandidates = (listOfNotNull(currentPlaybackSong) + playbackQueue).distinctBy { it.id }
        LiveJamPanel(
            session = sampleSession,
            friends = people.filter { it.id in connections.friends },
            onInviteFriend = {
                android.widget.Toast.makeText(
                    context,
                    "Hãy tạo phòng Live Jam thật để mời bạn bè tham gia.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            },
            onSendEmoji = { emoji ->
                android.widget.Toast.makeText(context, "Đã thả cảm xúc $emoji", android.widget.Toast.LENGTH_SHORT).show()
            },
            onTogglePlay = {
                if (currentPlaybackSong != null) {
                    onTogglePlayback()
                } else {
                    val songId = sampleFriendSong?.currentSongId?.trim().orEmpty()
                    if (songId.isNotEmpty()) {
                        onPlaySongById(songId, "Phiên Nghe cùng mẫu", 0L, true)
                    } else {
                        sampleJamPlaying = !sampleJamPlaying
                    }
                }
            },
            canTogglePlay = true,
            canNextTrack = queueCandidates.size > 1,
            onNextTrack = {
                val next = queueCandidates.firstOrNull { it.id != currentPlaybackSong?.id }
                if (next != null) onPlaySongById(next.id, "Phiên Nghe cùng mẫu", 0L, true)
            },
            queueSongs = queueCandidates,
            currentPlaybackSong = currentPlaybackSong,
            onSelectQueueSong = { song -> onPlaySongById(song.id, "Phiên Nghe cùng mẫu", 0L, true) },
            isSampleMode = true,
            onLeave = { showSampleJam = false },
            onMinimize = { showSampleJam = false },
            onCloseRoom = { showSampleJam = false }
        )
    }

    if (pendingSwitch != null) {
        SocialDialog("Chuyển phòng?", viewModel::cancelRoomSwitch) {
            Text("Bạn sẽ rời phòng Live Jam hiện tại. Nếu đang là chủ phòng, quyền chủ sẽ chuyển cho người khác.", color = Color.White, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.TextButton(onClick = viewModel::cancelRoomSwitch) { Text("Ở lại") }
                androidx.compose.material3.TextButton(onClick = viewModel::confirmRoomSwitch) { Text("Chuyển phòng") }
            }
        }
    }
}

@Composable
private fun FriendsOverview(
    people: List<FriendProfile>,
    profileAvatar: String,
    connections: FriendConnections,
    onSendReaction: (String, String) -> Unit = { _, _ -> },
    onListenTogether: (FriendProfile) -> Unit = {},
    weeklyDna: ntu.ntth.grandsoniq.feature.social.data.WeeklyMusicDna = ntu.ntth.grandsoniq.feature.social.data.WeeklyMusicDna(""),
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    onOpenOwnProfile: (() -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    unreadNotificationCount: Int = 0,
    scrollState: LazyListState = rememberLazyListState(),
    query: String,
    onQuery: (String) -> Unit,
    onAdd: (String) -> Unit,
    onProfile: (String) -> Unit,
    onToggleFollow: (String) -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onCreateLiveJam: (String) -> Unit = {},
    onFindLiveJam: suspend () -> Result<LiveJamRoom?> = { Result.success(null) },
    inLiveJam: Boolean = false,
    onReturnToLiveJam: () -> Unit = {},
    onJoinLiveJamByCode: (String) -> Unit = {},
    onOpenBlend: () -> Unit = {},
    onTrySampleSession: (() -> Unit)? = null,
    onOpenCollabPlaylists: (() -> Unit)? = null,
    myName: String = "",
    myUsername: String = "",
    myId: String = ""
) {
    var selectedFilter by rememberSaveable { mutableStateOf(RelationshipFilter.Friends) }

    val tabs = listOf(
        Triple(RelationshipFilter.Friends, stringResource(R.string.social_tab_friends), connections.friends.size),
        Triple(RelationshipFilter.Following, stringResource(R.string.social_tab_following), connections.following.size),
        Triple(RelationshipFilter.Followers, stringResource(R.string.social_tab_followers), connections.followers.size)
    )
    val keyword = searchKey(query)
    val idKeyword = keyword.removePrefix("@")
    val targetIds = when (selectedFilter) {
        RelationshipFilter.Friends -> connections.friends
        RelationshipFilter.Following -> connections.following
        RelationshipFilter.Followers -> connections.followers
    }
    val filteredList = people.filter { person ->
        person.id in targetIds && (
            keyword.isEmpty() ||
                searchKey(person.name).contains(keyword) ||
                (idKeyword.isNotEmpty() && (
                    searchKey(person.username).contains(idKeyword) ||
                        person.id.contains(idKeyword, ignoreCase = true)
                    ))
            )
    }
    val isFriendsHome = selectedFilter == RelationshipFilter.Friends && keyword.isEmpty()
    val displayList = if (isFriendsHome) filteredList.filter { it.isNowPlaying } else filteredList
    val trendingSuggestions = people
        .filter { it.id !in connections.following && it.id !in connections.friends }
        .sortedByDescending { it.trendingScore }
    var showDna by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    var showAccount by rememberSaveable { mutableStateOf(false) }
    var showInvite by rememberSaveable { mutableStateOf(false) }
    if (showAccount) {
        AccountDialog(
            name = myName.ifBlank { "Tài khoản của bạn" },
            handle = myUsername.takeIf { it.isNotBlank() } ?: myId,
            avatarUrl = userAvatarUrl.ifBlank { profileAvatar },
            onOpenProfile = (onOpenOwnProfile ?: onAvatarClick)?.let { open -> { showAccount = false; open() } },
            onOpenDrawer = onAvatarClick?.takeIf { onOpenOwnProfile != null }?.let { open -> { showAccount = false; open() } },
            onOpenPrivacy = { showAccount = false; onOpenPrivacy() },
            onDismiss = { showAccount = false }
        )
    }
    var showCreateRoom by rememberSaveable { mutableStateOf(false) }
    var showExplore by rememberSaveable { mutableStateOf(false) }
    if (showCreateRoom) {
        CreateRoomDialog(
            onCreate = { name -> showCreateRoom = false; onCreateLiveJam(name) },
            onDismiss = { showCreateRoom = false }
        )
    }
    if (showExplore) {
        ExploreRoomDialog(
            onFind = onFindLiveJam,
            onJoin = { roomId -> showExplore = false; onJoinLiveJamByCode(roomId) },
            onDismiss = { showExplore = false }
        )
    }
    if (showInvite) {
        InviteDialog(
            myId = myId,
            onSearch = { keywordToFind -> showInvite = false; onAdd(keywordToFind) },
            onDismiss = { showInvite = false }
        )
    }
    val newFollowers = people.filter { it.id in connections.followBackSuggestions }
    if (showNotifications) {
        NotificationsDialog(
            followers = newFollowers,
            unreadNotificationCount = unreadNotificationCount,
            onFollowBack = onToggleFollow,
            onProfile = { id ->
                showNotifications = false
                onProfile(id)
            },
            onOpenAllNotifications = onOpenNotifications?.let { open -> { showNotifications = false; open() } },
            onDismiss = { showNotifications = false }
        )
    }

    GrandSoniqTabLayout(
        header = {
            FriendsTopBar(
                avatarUrl = userAvatarUrl.ifBlank { profileAvatar },
                onAvatarClick = { showAccount = true },
                onNotificationsClick = { showNotifications = true },
                hasUnread = unreadNotificationCount > 0 || newFollowers.isNotEmpty()
            )
        }
    ) { headerHeight ->
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize().homeScrollBlur(),
            contentPadding = PaddingValues(top = headerHeight, bottom = HomeDesign.DockContentPadding)
        ) {
            item {
                FriendsHero({ showInvite = true }, Modifier.padding(horizontal = SidePadding).padding(top = 12.dp))
            }
            item {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, bottom = 10.dp),
                    contentPadding = PaddingValues(horizontal = SidePadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tabs, key = { it.first.name }) { (filter, label, count) ->
                        FriendsTabChip(label, count, selectedFilter == filter) { selectedFilter = filter }
                    }
                }
            }
            item {
                FriendsSearch(
                    query, onQuery, "Tìm bạn bè...",
                    Modifier.padding(horizontal = SidePadding)
                )
            }
            item {
                if (isFriendsHome) {
                    NowListeningCard(
                        listening = displayList,
                        onProfile = onProfile,
                        onReaction = onSendReaction,
                        onListenTogether = onListenTogether,
                        onTrySample = onTrySampleSession,
                        onOpenPrivacy = onOpenPrivacy,
                        modifier = Modifier.padding(horizontal = SidePadding).padding(top = 16.dp)
                    )
                } else {
                    val sectionTitle = stringResource(
                        when (selectedFilter) {
                            RelationshipFilter.Friends -> R.string.social_section_active_friends
                            RelationshipFilter.Following -> R.string.social_section_following
                            RelationshipFilter.Followers -> R.string.social_section_followers
                        }
                    )
                    FriendSectionTitle(
                        sectionTitle,
                        Modifier.padding(start = SidePadding, top = 24.dp, bottom = 10.dp).heightIn(min = 44.dp)
                    )
                }
            }
            if (!isFriendsHome && displayList.isEmpty()) {
                item {
                    BrowseEmptyState(
                        stringResource(R.string.social_empty_section), GrandSoniqIcons.PersonOutline,
                        Modifier.padding(horizontal = SidePadding)
                    )
                }
            }
            itemsIndexed(if (isFriendsHome) emptyList() else displayList, key = { _, person -> person.id }) { index, person ->
                val isFriend = person.id in connections.friends
                Column(Modifier.padding(horizontal = SidePadding)) {
                    if (selectedFilter == RelationshipFilter.Friends) {
                        ActiveFriendCard(
                            person = person,
                            isFriend = isFriend,
                            onOpenProfile = { onProfile(person.id) },
                            onReaction = { emoji -> onSendReaction(person.id, emoji) },
                            onListenTogether = { onListenTogether(person) }
                        )
                    } else {
                        val subtitle = stringResource(
                            R.string.social_followers_compact,
                            formatCompact(person.followerCount.toLong())
                        )
                        FriendRow(
                            person,
                            modifier = Modifier.clickable(role = Role.Button) { onProfile(person.id) },
                            subtitle = subtitle
                        ) {
                            if (selectedFilter == RelationshipFilter.Followers && !isFriend) {
                                FollowActionButton(person.id, connections, onToggleFollow)
                            } else {
                                Icon(
                                    imageVector = GrandSoniqIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = Muted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (index < displayList.lastIndex) FriendDivider()
                    }
                }
            }
            if (isFriendsHome) {
                item {
                    LiveJamPromoCard(
                        inRoom = inLiveJam,
                        onReturn = onReturnToLiveJam,
                        onCreate = { showCreateRoom = true },
                        onJoinRandom = { showExplore = true },
                        onJoinByCode = onJoinLiveJamByCode,
                        modifier = Modifier.padding(horizontal = SidePadding).padding(top = 14.dp)
                    )
                }
                val followerPeople = people.filter { it.id in connections.followers }
                if (followerPeople.isNotEmpty()) {
                    item {
                        PeopleSection(
                            title = "Người theo dõi",
                            subtitle = "Những người đang theo dõi bạn.",
                            people = followerPeople.take(3),
                            onProfile = onProfile,
                            onSeeAll = {
                                selectedFilter = RelationshipFilter.Followers
                                scope.launch { scrollState.animateScrollToItem(0) }
                            }
                        ) { person ->
                            if (person.id in connections.friends) FriendBadge()
                            else FollowPill("Theo dõi lại") { onToggleFollow(person.id) }
                        }
                    }
                }
                if (trendingSuggestions.isNotEmpty()) {
                    item {
                        PeopleSection(
                            title = "Gợi ý kết nối",
                            subtitle = "Tìm thêm người để chia sẻ âm nhạc.",
                            people = trendingSuggestions.take(2),
                            onProfile = onProfile,
                            followerIds = connections.followers
                        ) { person ->
                            FollowPill(if (person.id in connections.followers) "Theo dõi lại" else "Theo dõi") {
                                onToggleFollow(person.id)
                            }
                        }
                    }
                }
                val offlineFriends = filteredList.filter { !it.isNowPlaying }
                if (offlineFriends.isNotEmpty()) {
                    item {
                        SectionHeaderRow(
                            title = "Tất cả bạn bè",
                            action = "${offlineFriends.size} bạn",
                            onAction = null,
                            modifier = Modifier.padding(horizontal = SidePadding).padding(top = 22.dp, bottom = 4.dp)
                        )
                    }
                    itemsIndexed(offlineFriends, key = { _, person -> "offline-${person.id}" }) { index, person ->
                        Column(Modifier.padding(horizontal = SidePadding)) {
                            val minutes = person.lastListenedMinutesAgo
                            val subtitle = if (minutes != null) {
                                stringResource(R.string.social_card_active_minutes_ago, minutes)
                            } else {
                                stringResource(
                                    R.string.social_followers_compact,
                                    formatCompact(person.followerCount.toLong())
                                )
                            }
                            FriendRow(
                                person,
                                modifier = Modifier.clickable(role = Role.Button) { onProfile(person.id) },
                                subtitle = subtitle
                            ) {
                                Icon(
                                    imageVector = GrandSoniqIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = Muted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (index < offlineFriends.lastIndex) FriendDivider()
                        }
                    }
                }
                item {
                    ConnectMusicSection(
                        onBlend = onOpenBlend,
                        onMusicDna = { showDna = !showDna },
                        onCollabPlaylists = onOpenCollabPlaylists
                    )
                }
                if (showDna) {
                    item {
                        MusicDnaCard(
                            dna = weeklyDna,
                            modifier = Modifier.padding(horizontal = SidePadding, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendsTopBar(
    avatarUrl: String,
    onAvatarClick: (() -> Unit)?,
    onNotificationsClick: () -> Unit,
    hasUnread: Boolean
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Background)
            .statusBarsPadding()
            .padding(horizontal = SidePadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Accent),
            contentAlignment = Alignment.Center
        ) {
            WaveformBars(color = Background)
        }
        Text(
            "GrandSoniq",
            modifier = Modifier.weight(1f),
            color = Foreground,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .clickable(role = Role.Button, onClick = onNotificationsClick)
                .semantics { contentDescription = "Thông báo" },
            contentAlignment = Alignment.Center
        ) {
            BellIcon(hasUnread)
        }
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(50))
                .clickable(enabled = onAvatarClick != null, role = Role.Button) { onAvatarClick?.invoke() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FriendAvatar(avatarUrl, 40.dp)
            Icon(
                GrandSoniqIcons.ChevronRight,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(18.dp).rotate(90f)
            )
        }
    }
}

@Composable
internal fun SocialDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xFF17171F))
                .border(1.dp, Border, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    color = Foreground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NowRow)
                        .border(1.dp, Border, RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .semantics { contentDescription = "Đóng" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(GrandSoniqIcons.Close, contentDescription = null, tint = Foreground, modifier = Modifier.size(18.dp))
                }
            }
            content()
        }
    }
}

@Composable
private fun DialogWideButton(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2A2438))
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        icon()
        Text(label, color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AccountDialog(
    name: String,
    handle: String,
    avatarUrl: String,
    onOpenProfile: (() -> Unit)?,
    onOpenDrawer: (() -> Unit)?,
    onOpenPrivacy: () -> Unit,
    onDismiss: () -> Unit
) {
    SocialDialog(name, onDismiss) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(NowRow)
                .clickable(enabled = onOpenProfile != null, role = Role.Button) { onOpenProfile?.invoke() }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FriendAvatar(avatarUrl, 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (handle.isNotBlank()) {
                    Text(
                        "@$handle",
                        color = Foreground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text("Xem hồ sơ", color = Muted, fontSize = 12.sp)
            }
        }
        if (onOpenDrawer != null) {
            DialogWideButton("Menu & Cài đặt", onOpenDrawer) {
                Icon(GrandSoniqIcons.Settings, contentDescription = null, tint = Foreground, modifier = Modifier.size(16.dp))
            }
        }
        DialogWideButton("Quyền riêng tư", onOpenPrivacy) { NowIcon(NowGlyph.Lock, Foreground, 16.dp) }
    }
}

@Composable
private fun InviteDialog(myId: String, onSearch: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    SocialDialog("Tìm và mời bạn", onDismiss) {
        Text(
            "Tìm bằng tên hoặc ID. Hai người trở thành bạn bè khi theo dõi nhau.",
            color = Muted,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = Foreground, fontSize = 14.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(text.trim()) }),
                decorationBox = { field ->
                    Box(
                        Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F0F15))
                            .border(1.dp, Border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) Text("Tên hoặc @ID", color = Muted, fontSize = 14.sp)
                        field()
                    }
                }
            )
            Box(
                Modifier
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Accent)
                    .clickable(role = Role.Button) { onSearch(text.trim()) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Tìm người", color = Background, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (myId.isNotBlank()) {
            DialogWideButton("Sao chép ID của bạn", {
                val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                manager?.setPrimaryClip(android.content.ClipData.newPlainText("GrandSoniq User ID", myId))
                android.widget.Toast.makeText(context, "Đã sao chép ID", android.widget.Toast.LENGTH_SHORT).show()
            }) {
                Icon(GrandSoniqIcons.Link, contentDescription = null, tint = Foreground, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CreateRoomDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    SocialDialog("Tạo phòng Live Jam", onDismiss) {
        Text("Tạo phòng nghe chung cho tối đa 6 người.", color = Muted, fontSize = 13.sp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = Foreground, fontSize = 14.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onCreate(name.trim()) }),
                decorationBox = { field ->
                    Box(
                        Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F0F15))
                            .border(1.dp, Border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (name.isEmpty()) Text("Tên phòng (không bắt buộc)", color = Muted, fontSize = 13.sp, maxLines = 1)
                        field()
                    }
                }
            )
            Box(
                Modifier
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Accent)
                    .clickable(role = Role.Button) { onCreate(name.trim()) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Tạo phòng", color = Background, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ExploreRoomDialog(
    onFind: suspend () -> Result<LiveJamRoom?>,
    onJoin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    var room by remember { mutableStateOf<LiveJamRoom?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        onFind()
            .onSuccess {
                room = it
                errorMessage = null
            }
            .onFailure {
                room = null
                errorMessage = it.localizedMessage ?: "Không thể tải danh sách phòng lúc này."
            }
        loading = false
    }
    SocialDialog("Khám phá phòng Jam", onDismiss) {
        val found = room
        Text(
            when {
                loading -> "Đang tìm phòng…"
                errorMessage != null -> errorMessage.orEmpty()
                found == null -> "Hiện chưa có phòng nào còn chỗ trống."
                else -> "Một phòng đang mở để bạn tham gia."
            },
            color = Muted,
            fontSize = 13.sp
        )
        if (found != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(NowRow).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A2438)),
                    contentAlignment = Alignment.Center
                ) { WaveformBars(color = JamLilac) }
                Column(Modifier.weight(1f)) {
                    Text(
                        found.title.ifBlank { "Phòng Live Jam" },
                        color = Foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text("${found.memberIds.size}/${found.maxMembers} người", color = Muted, fontSize = 12.sp)
                }
                Box(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent)
                        .clickable(role = Role.Button) { onJoin(found.roomId) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Tham gia", color = Background, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun NotificationsDialog(
    followers: List<FriendProfile>,
    unreadNotificationCount: Int,
    onFollowBack: (String) -> Unit,
    onProfile: (String) -> Unit,
    onOpenAllNotifications: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    SocialDialog("Thông báo", onDismiss) {
        if (followers.isEmpty()) {
            val emptyMsg = if (unreadNotificationCount > 0) {
                "Bạn có $unreadNotificationCount thông báo mới trong hộp thông báo."
            } else {
                "Chưa có thông báo mới"
            }
            FriendsMessage(emptyMsg, Modifier.padding(vertical = 8.dp))
        }
        LazyColumn(
            Modifier.heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(followers, key = { it.id }) { person ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NowRow)
                        .clickable(role = Role.Button) { onProfile(person.id) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FriendAvatar(person.avatarUrl, 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        FriendName(person.name)
                        Text("đã theo dõi bạn.", color = Muted, fontSize = 12.sp)
                    }
                    FollowPill("Theo dõi lại") { onFollowBack(person.id) }
                }
            }
        }
        if (onOpenAllNotifications != null) {
            val label = if (unreadNotificationCount > 0) {
                "Xem tất cả thông báo ($unreadNotificationCount)"
            } else {
                "Xem tất cả thông báo"
            }
            DialogWideButton(label, onOpenAllNotifications) {
                BellIcon(unreadNotificationCount > 0)
            }
        }
    }
}

@Composable
private fun BellIcon(hasUnread: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bell = Path().apply {
            moveTo(4f * u, 17f * u)
            cubicTo(6f * u, 15f * u, 6f * u, 13f * u, 6f * u, 9.5f * u)
            cubicTo(6f * u, 1.5f * u, 18f * u, 1.5f * u, 18f * u, 9.5f * u)
            cubicTo(18f * u, 13f * u, 18f * u, 15f * u, 20f * u, 17f * u)
            close()
        }
        drawPath(bell, Foreground, style = stroke)
        drawLine(Foreground, Offset(10f * u, 21f * u), Offset(14f * u, 21f * u), 1.8f * u, StrokeCap.Round)
        if (hasUnread) drawCircle(Accent, radius = 3.5f * u, center = Offset(19f * u, 4f * u))
    }
}

@Composable
private fun FriendsHero(onInvite: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(GrandSoniqIcons.Group, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
            Text(
                "KHÔNG GIAN XÃ HỘI",
                color = Accent,
                fontSize = 12.sp,
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            buildAnnotatedString {
                append(stringResource(R.string.nav_friends))
                withStyle(SpanStyle(color = Accent)) { append(".") }
            },
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
            color = Foreground,
            fontSize = 40.sp,
            lineHeight = 46.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Kết nối và chia sẻ âm nhạc với bạn bè.",
                modifier = Modifier.weight(1f),
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Accent)
                    .clickable(role = Role.Button, onClick = onInvite)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("+  Mời bạn bè", color = Background, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun FriendsTabChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Panel)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = if (selected) Background else Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier
                .widthIn(min = 20.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selected) Background.copy(alpha = 0.14f) else Color(0x1FFFFFFF))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("$count", color = if (selected) Background else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private val NowCard = Color(0xFF17171F)
private val NowRow = Color(0xFF20202A)
private val NowTint = Accent.copy(alpha = 0.12f)

private enum class NowGlyph { Heart, Headphones, Play, Lock }

@Composable
private fun NowIcon(glyph: NowGlyph, tint: Color, size: Dp, filled: Boolean = false) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val line = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            NowGlyph.Heart -> {
                val heart = Path().apply {
                    moveTo(12f * u, 20f * u)
                    cubicTo(-4f * u, 10f * u, 6f * u, -1f * u, 12f * u, 7f * u)
                    cubicTo(18f * u, -1f * u, 28f * u, 10f * u, 12f * u, 20f * u)
                    close()
                }
                if (filled) drawPath(heart, tint)
                drawPath(heart, tint, style = line)
            }
            NowGlyph.Headphones -> {
                val band = Path().apply {
                    moveTo(4f * u, 18f * u)
                    lineTo(4f * u, 12f * u)
                    cubicTo(4f * u, 1.5f * u, 20f * u, 1.5f * u, 20f * u, 12f * u)
                    lineTo(20f * u, 18f * u)
                }
                drawPath(band, tint, style = line)
                listOf(5.5f, 18.5f).forEach { x ->
                    drawLine(tint, Offset(x * u, 15f * u), Offset(x * u, 19f * u), 4f * u, StrokeCap.Round)
                }
            }
            NowGlyph.Play -> {
                val triangle = Path().apply {
                    moveTo(7f * u, 4f * u)
                    lineTo(19f * u, 12f * u)
                    lineTo(7f * u, 20f * u)
                    close()
                }
                drawPath(triangle, tint, style = line)
            }
            NowGlyph.Lock -> {
                val body = Path().apply {
                    moveTo(5f * u, 11f * u)
                    lineTo(19f * u, 11f * u)
                    lineTo(19f * u, 21f * u)
                    lineTo(5f * u, 21f * u)
                    close()
                    moveTo(8f * u, 11f * u)
                    lineTo(8f * u, 8f * u)
                    cubicTo(8f * u, 2f * u, 16f * u, 2f * u, 16f * u, 8f * u)
                    lineTo(16f * u, 11f * u)
                }
                drawPath(body, tint, style = line)
            }
        }
    }
}

@Composable
private fun NowListeningCard(
    listening: List<FriendProfile>,
    onProfile: (String) -> Unit,
    onReaction: (String, String) -> Unit,
    onListenTogether: (FriendProfile) -> Unit,
    onTrySample: (() -> Unit)?,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NowCard)
            .border(1.dp, Border, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(NowTint),
                contentAlignment = Alignment.Center
            ) { WaveformBars(color = Accent) }
            Column(Modifier.weight(1f)) {
                Text(
                    "Đang nghe",
                    modifier = Modifier.semantics { heading() },
                    color = Foreground,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text("Hoạt động nghe của bạn bè", color = Muted, fontSize = 12.sp)
            }
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(NowTint).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Accent))
                Text("${listening.size} đang nghe", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (listening.isEmpty()) {
            FriendsMessage("Chưa có bạn bè nào đang nghe", Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
        listening.forEach { person ->
            NowListeningRow(
                person = person,
                onOpenProfile = { onProfile(person.id) },
                onReaction = { emoji -> onReaction(person.id, emoji) },
                onListenTogether = { onListenTogether(person) }
            )
        }

        // Phiên nghe mẫu, viền nét đứt
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRoundRect(
                        color = Muted.copy(alpha = 0.4f),
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        )
                    )
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Thử phiên mẫu, không cần bạn bè online.",
                modifier = Modifier.weight(1f),
                color = Muted,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            NowPillButton("Thử Nghe cùng", NowGlyph.Play, enabled = onTrySample != null) { onTrySample?.invoke() }
        }

        HorizontalDivider(color = Border)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NowIcon(NowGlyph.Lock, Muted, 14.dp)
            Text(
                "Chỉ bạn bè mới thấy hoạt động nghe của bạn.",
                modifier = Modifier.weight(1f),
                color = Muted,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Row(
                Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpenPrivacy),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Quyền riêng tư", color = Foreground, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Icon(GrandSoniqIcons.ChevronRight, contentDescription = null, tint = Foreground, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun NowListeningRow(
    person: FriendProfile,
    onOpenProfile: () -> Unit,
    onReaction: (String) -> Unit,
    onListenTogether: () -> Unit
) {
    var liked by remember(person.id, person.recentReactionEmoji) {
        mutableStateOf(person.recentReactionEmoji == "💚")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NowRow)
            .clickable(onClick = onOpenProfile)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box {
            FriendAvatar(person.avatarUrl, 42.dp)
            Box(
                Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape)
                    .background(Accent).border(2.dp, NowRow, CircleShape)
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FriendName(person.name)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WaveformBars(color = Accent.copy(alpha = 0.7f))
                Text(
                    listOfNotNull(person.currentSongTitle, person.currentSongArtist?.takeIf { it.isNotBlank() })
                        .joinToString(" · "),
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x14FFFFFF))
                .clickable(role = Role.Button) {
                    liked = true
                    onReaction("💚")
                }
                .semantics { contentDescription = "Gửi tim" },
            contentAlignment = Alignment.Center
        ) {
            NowIcon(NowGlyph.Heart, if (liked) Accent else Foreground, 18.dp, filled = liked)
        }
        NowPillButton("Nghe cùng", NowGlyph.Headphones, onClick = onListenTogether)
    }
}

@Composable
private fun NowPillButton(label: String, glyph: NowGlyph, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NowTint)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        NowIcon(glyph, Accent, 16.dp)
        Text(label, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    action: String,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FriendSectionTitle(title)
        Text(
            action,
            modifier = if (onAction != null) Modifier.clickable(role = Role.Button, onClick = onAction) else Modifier,
            color = if (onAction != null) Foreground else Muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun WaveformBars(modifier: Modifier = Modifier, color: Color = Accent) {
    Row(
        modifier.height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf(6, 12, 18, 10, 14, 7).forEach { h ->
            Box(Modifier.width(2.dp).height(h.dp).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}

@Composable
private fun LiveJamPromoCard(
    inRoom: Boolean,
    onReturn: () -> Unit,
    onCreate: () -> Unit,
    onJoinRandom: () -> Unit,
    onJoinByCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCodeDialog by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    if (showCodeDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCodeDialog = false },
            title = { Text("Nhập mã phòng") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (code.isNotBlank()) {
                            onJoinByCode(code)
                            showCodeDialog = false
                            code = ""
                        }
                    }),
                    placeholder = { Text("VD: T482913 hoặc liên kết") }
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = code.isNotBlank(),
                    onClick = {
                        onJoinByCode(code)
                        showCodeDialog = false
                        code = ""
                    }
                ) { Text("Vào phòng") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showCodeDialog = false }) { Text("Hủy") }
            }
        )
    }
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF2A1F47), Color(0xFF1B1728))))
            .border(1.dp, Border, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            JamArtwork(Modifier.align(Alignment.TopEnd).size(140.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FD9CCFF))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WaveformBars(color = JamLilac)
                    Text("PHÒNG NGHE", color = JamLilac, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    stringResource(R.string.social_live_jam),
                    modifier = Modifier.semantics { heading() },
                    color = Foreground,
                    fontSize = 32.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text("Nghe nhạc cùng nhau\ntheo thời gian thực.", color = Color(0xFFCFC8E2), fontSize = 13.sp, lineHeight = 18.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(GrandSoniqIcons.Group, contentDescription = null, tint = Muted, modifier = Modifier.size(14.dp))
                    Text("Tối đa 6 người", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(JamLilac)
                .clickable(role = Role.Button, onClick = if (inRoom) onReturn else onCreate),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(if (inRoom) "Quay lại phòng" else "+   Tạo phòng", color = Color(0xFF1E1A2E), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        if (!inRoom) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JamSecondaryPill("Vào ngẫu nhiên", onJoinRandom, Modifier.weight(1f)) { ShuffleGlyph() }
            JamSecondaryPill("Nhập mã", { showCodeDialog = true }, Modifier.weight(1f)) {
                Icon(GrandSoniqIcons.Link, contentDescription = null, tint = Foreground, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private val JamLilac = Color(0xFFD9CCFF)

@Composable
private fun JamSecondaryPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x1FFFFFFF))
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        icon()
        Text(label, color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ShuffleGlyph() {
    Canvas(Modifier.size(18.dp)) {
        val u = size.width / 24f
        val path = Path().apply {
            moveTo(3f * u, 6f * u)
            lineTo(7f * u, 6f * u)
            lineTo(16f * u, 18f * u)
            lineTo(21f * u, 18f * u)
            moveTo(3f * u, 18f * u)
            lineTo(7f * u, 18f * u)
            lineTo(16f * u, 6f * u)
            lineTo(21f * u, 6f * u)
            moveTo(18f * u, 3f * u)
            lineTo(21f * u, 6f * u)
            lineTo(18f * u, 9f * u)
            moveTo(18f * u, 15f * u)
            lineTo(21f * u, 18f * u)
            lineTo(18f * u, 21f * u)
        }
        drawPath(path, Foreground, style = Stroke(2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Đĩa than và tai nghe vẽ bằng Canvas; thay bằng ảnh drawable khi có file 3D. */
@Composable
internal fun JamArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.width / 100f
        val disc = Offset(48f * u, 55f * u)
        drawCircle(Color(0xFF0E0C14), 33f * u, disc)
        listOf(27f, 21f, 16f).forEach { r ->
            drawCircle(Color(0x22FFFFFF), r * u, disc, style = Stroke(0.8f * u))
        }
        drawCircle(Accent, 10f * u, disc)
        drawCircle(Color(0xFF0E0C14), 2f * u, disc)
        drawArc(
            color = Accent,
            startAngle = 190f,
            sweepAngle = 165f,
            useCenter = false,
            topLeft = Offset(16f * u, 8f * u),
            size = Size(68f * u, 72f * u),
            style = Stroke(6f * u, cap = StrokeCap.Round)
        )
        listOf(10f, 76f).forEach { x ->
            drawRoundRect(Accent, Offset(x * u, 38f * u), Size(15f * u, 30f * u), CornerRadius(7f * u))
        }
    }
}

@Composable
private fun PeopleSection(
    title: String,
    subtitle: String,
    people: List<FriendProfile>,
    onProfile: (String) -> Unit,
    onSeeAll: (() -> Unit)? = null,
    followerIds: Set<String> = emptySet(),
    trailing: @Composable (FriendProfile) -> Unit
) {
    Column(Modifier.padding(horizontal = SidePadding).padding(top = 22.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FriendSectionTitle(title)
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            if (onSeeAll != null) {
                Row(
                    Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onSeeAll),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Xem tất cả", color = Foreground, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Icon(GrandSoniqIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
                }
            }
        }
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xFF17171F))
                .border(1.dp, Border, shape)
                .padding(horizontal = 12.dp)
        ) {
            people.forEachIndexed { index, person ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onProfile(person.id) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FriendAvatar(person.avatarUrl, 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        FriendName(person.name)
                        val line = when {
                            person.id in followerIds -> "Đang theo dõi bạn"
                            person.username != person.id -> "@${person.username}"
                            else -> stringResource(
                                R.string.social_followers_compact,
                                formatCompact(person.followerCount.toLong())
                            )
                        }
                        Text(line, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    trailing(person)
                }
                if (index < people.lastIndex) HorizontalDivider(color = Border)
            }
        }
    }
}

@Composable
private fun FriendBadge() {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Accent.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(GrandSoniqIcons.Check, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
        Text("Bạn bè", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FollowPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2A2A36))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Foreground, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private enum class ConnectGlyph { Blend, Dna, Playlist }

@Composable
private fun ConnectMusicSection(
    onBlend: () -> Unit,
    onMusicDna: () -> Unit,
    onCollabPlaylists: (() -> Unit)?
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = SidePadding).padding(top = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FriendSectionTitle("Âm nhạc kết nối")
            Text("Khám phá thêm cách nghe cùng nhau.", color = Muted, fontSize = 12.sp)
        }
        ConnectRow("Blend", "Playlist pha trộn gu của hai bạn", ConnectGlyph.Blend, Color(0xFFD59CF2), onBlend)
        ConnectRow("Music DNA", "Nhìn lại gu nghe nhạc tuần này", ConnectGlyph.Dna, Accent, onMusicDna)
        ConnectRow("Playlist cộng tác", "Cùng bạn bè xây dựng playlist", ConnectGlyph.Playlist, Color(0xFF9DB4FF), onCollabPlaylists)
    }
}

@Composable
private fun ConnectRow(
    title: String,
    subtitle: String,
    glyph: ConnectGlyph,
    tint: Color,
    onClick: (() -> Unit)?
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF17171F))
            .border(1.dp, Border, shape)
            .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            ConnectIcon(glyph, tint)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Icon(GrandSoniqIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ConnectIcon(glyph: ConnectGlyph, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        val w = 2f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
        when (glyph) {
            ConnectGlyph.Blend -> {
                drawCircle(tint, 6.5f * u, Offset(8.5f * u, 12f * u), style = Stroke(w))
                drawCircle(tint, 6.5f * u, Offset(15.5f * u, 12f * u), style = Stroke(w))
            }
            ConnectGlyph.Dna -> {
                val strands = Path().apply {
                    moveTo(7f * u, 3f * u)
                    cubicTo(7f * u, 11f * u, 17f * u, 13f * u, 17f * u, 21f * u)
                    moveTo(17f * u, 3f * u)
                    cubicTo(17f * u, 11f * u, 7f * u, 13f * u, 7f * u, 21f * u)
                }
                drawPath(strands, tint, style = Stroke(w, cap = StrokeCap.Round))
                line(8.5f, 6f, 15.5f, 6f)
                line(8.5f, 18f, 15.5f, 18f)
            }
            ConnectGlyph.Playlist -> {
                line(3f, 6f, 17f, 6f)
                line(3f, 11f, 17f, 11f)
                line(3f, 16f, 11f, 16f)
                line(18f, 14f, 18f, 21f)
                line(14.5f, 17.5f, 21.5f, 17.5f)
            }
        }
    }
}

@Composable
private fun FollowActionButton(
    personId: String,
    connections: FriendConnections,
    onToggleFollow: (String) -> Unit
) {
    val isFriend = personId in connections.friends
    val isFollowing = personId in connections.following
    val isFollower = personId in connections.followers
    val label = stringResource(
        when {
            isFriend -> R.string.social_status_friend
            isFollowing -> R.string.social_status_following
            isFollower -> R.string.social_status_follow_back
            else -> R.string.social_status_follow
        }
    )
    OutlinedButton(
        onClick = { onToggleFollow(personId) },
        shape = RoundedCornerShape(50),
        border = BorderStroke(
            width = 1.dp,
            color = if (isFriend || isFollowing) Accent else Color(0xFF7B827D)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isFollower && !isFollowing) Accent else if (isFriend) Color(0xFF242B26) else Color.Transparent,
            contentColor = if (isFollower && !isFollowing) Background else if (isFriend || isFollowing) Accent else Foreground
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
    ) {
        if (!isFollowing) {
            Icon(GrandSoniqIcons.PersonAdd, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FriendProfileContent(
    person: FriendProfile?,
    connections: FriendConnections,
    onBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onStartBlend: () -> Unit = {},
    onStartLiveJam: () -> Unit = {},
    showCollabActions: Boolean = true,
    viewed: ViewedFriendProfile? = null,
    isPreview: Boolean = true,
    onRetry: () -> Unit = {},
    onOpenFollowList: (Boolean) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPublisherClick: (String) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onPlayRecentSong: (Song) -> Unit = {}
) {
    if (person == null) {
        FriendSubHeader(stringResource(R.string.friends_profile_title), onBack)
        FriendsMessage(stringResource(R.string.friends_profile_unavailable), Modifier.padding(horizontal = SidePadding))
        return
    }

    val isFriend = person.id in connections.friends
    val privacy = if (isPreview) ProfilePrivacy() else viewed?.privacy
    val visibility = ProfileVisibility.from(privacy, isOwner = false)
    val playlists = if (isPreview) person.publicPlaylists else viewed?.overview?.myPlaylists.orEmpty()
        .map { FriendPlaylist(it.name, it.songIds.size, it.coverUrl) }
    var recentTab by rememberSaveable(person.id) { mutableStateOf(ProfileRecentTab.ARTISTS) }
    var showAllRecent by rememberSaveable(person.id) { mutableStateOf(false) }
    val visibleTab = when {
        !visibility.recentArtists -> ProfileRecentTab.SONGS
        !visibility.recentSongs -> ProfileRecentTab.ARTISTS
        else -> recentTab
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.verticalGradient(
                colors = listOf(Color(0xFF5A4537), Color(0xFF2B211B), Background),
                endY = 290.dp.toPx()
            ))
        },
        contentPadding = PaddingValues(start = SidePadding, top = 12.dp, end = SidePadding, bottom = 28.dp)
    ) {
        item {
            IconButton(onClick = onBack) {
                Icon(GrandSoniqIcons.Back, stringResource(R.string.friends_back), tint = Foreground)
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FriendAvatar(person.avatarUrl, 100.dp, Modifier.border(1.dp, Color(0xFF453B35), CircleShape))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        person.name,
                        Modifier.semantics { heading() },
                        color = Foreground,
                        fontSize = 23.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    val followers = person.followerCount
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(Modifier.clickable(enabled = privacy != null) { onOpenFollowList(true) }) {
                            Text(formatCompact(followers.toLong()), color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.social_followers_dot), color = Muted, fontSize = 13.sp)
                        }
                        Text(formatCompact(person.totalViews), color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.social_plays_label), color = Muted, fontSize = 13.sp)
                    }
                    Row(Modifier.clickable(enabled = privacy != null) { onOpenFollowList(false) }) {
                        Text(formatCompact(person.followingCount.toLong()), color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.profile_following_label), color = Muted, fontSize = 13.sp)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FollowActionButton(
                    personId = person.id,
                    connections = connections,
                    onToggleFollow = { onToggleFollow() }
                )
                val linkedPublisher = viewed?.overview?.user?.representedPublishers?.firstOrNull { it.id.isNotBlank() }
                if (linkedPublisher != null) {
                    OutlinedButton(
                        onClick = { onPublisherClick(linkedPublisher.id) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = Accent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.publisher_open_profile), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (isFriend && showCollabActions) {
                    OutlinedButton(
                        onClick = onStartBlend,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Border),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = Foreground),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.social_create_blend), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onStartLiveJam,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Border),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = Foreground),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.social_live_jam), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (viewed?.failed == true) {
            item {
                FriendsMessage(stringResource(R.string.friends_profile_unavailable))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
            }
        }

        if (visibility.playlists) {
            item {
                Text(
                    stringResource(R.string.friends_public_playlists),
                    Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
                    color = Foreground, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold
                )
            }
            if (playlists.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        FriendsMessage(stringResource(R.string.friends_no_public_playlists))
                    }
                }
            }
            items(playlists) { playlist ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val rawPl = viewed?.overview?.myPlaylists?.firstOrNull { it.name == playlist.title }
                            if (rawPl != null && rawPl.id.isNotBlank()) onPlaylistClick(rawPl.id)
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = playlist.coverUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Panel)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FriendName(playlist.title)
                        FriendsMessage(stringResource(R.string.friends_playlist_song_count, playlist.songCount))
                    }
                }
            }
        }
        val pubAlbums = viewed?.overview?.publishedAlbums.orEmpty()
        val pubSongs = viewed?.overview?.publishedSongs.orEmpty()
        if (!isPreview && pubAlbums.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.publisher_albums_title),
                    Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
                    color = Foreground, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold
                )
            }
            items(pubAlbums, key = { "friend_alb_${it.id}" }) { album ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onAlbumClick(album.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = album.coverUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Panel)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FriendName(album.title)
                        val trackCount = album.songIds.size
                        if (trackCount > 0) {
                            FriendsMessage(stringResource(R.string.gov_editor_album_tracks_count, trackCount))
                        }
                    }
                }
            }
        }
        if (!isPreview && pubSongs.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.publisher_songs_title),
                    Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
                    color = Foreground, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold
                )
            }
            items(pubSongs, key = { "friend_song_${it.id}" }) { song ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onPlayRecentSong(song) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = song.coverUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Panel)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FriendName(song.title)
                        val artistSub = song.artistName.takeIf {
                            it.isNotBlank() && !it.equals(person.name, ignoreCase = true)
                        }.orEmpty()
                        if (artistSub.isNotBlank()) {
                            FriendsMessage(artistSub)
                        }
                    }
                }
            }
        }
        if (!isPreview && visibility.recent) {
            profileRecentSection(
                ProfileUiState(
                    isLoading = false,
                    privacy = privacy,
                    recentArtists = viewed?.overview?.recentArtists.orEmpty(),
                    recentSongs = viewed?.overview?.recentSongs.orEmpty(),
                    selectedRecentTab = visibleTab,
                    showAllRecent = showAllRecent
                ),
                onSelectRecentTab = {
                    recentTab = it
                    showAllRecent = false
                },
                onToggleShowAllRecent = { showAllRecent = !showAllRecent },
                onArtistClick = onArtistClick,
                onPlayRecentSong = onPlayRecentSong
            )
        }
    }
}

@Composable
private fun AddFriends(
    viewModel: SocialViewModel,
    connections: FriendConnections,
    people: List<FriendProfile>,
    showFollowBacks: Boolean,
    onTabSelected: (Boolean) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onProfile: (String) -> Unit = {}
) {
    FriendSubHeader(stringResource(R.string.social_discover_community), onBack)
    Row(Modifier.fillMaxWidth().padding(horizontal = SidePadding).selectableGroup()) {
        val tabs = listOf(
            false to stringResource(R.string.social_tab_search),
            true to stringResource(R.string.social_tab_follow_back_count, connections.followBackSuggestions.size)
        )
        tabs.forEach { (isFollowBackTab, label) ->
            val selected = showFollowBacks == isFollowBackTab
            Box(
                Modifier.weight(1f).height(48.dp)
                    .selectable(selected, role = Role.Tab, onClick = { onTabSelected(isFollowBackTab) }),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (selected) Accent else Muted, fontWeight = FontWeight.Medium)
            }
        }
    }

    val keyword = searchKey(query)
    val idKeyword = keyword.removePrefix("@")
    val filterPeople = people.filter { person ->
        if (showFollowBacks) person.id in connections.followBackSuggestions
        else {
            keyword.isEmpty() ||
                searchKey(person.name).contains(keyword) ||
                (idKeyword.isNotEmpty() && (
                    searchKey(person.username).contains(idKeyword) ||
                        person.id.contains(idKeyword, ignoreCase = true)
                    ))
        }
    }.sortedByDescending { it.trendingScore }
    LazyColumn(contentPadding = PaddingValues(horizontal = SidePadding, vertical = 12.dp)) {
        if (!showFollowBacks) item {
            FriendsSearch(query, onQuery, stringResource(R.string.friends_search_people))
        }
        if (filterPeople.isEmpty()) item {
            FriendsMessage(
                stringResource(if (showFollowBacks) R.string.friends_empty_requests else R.string.friends_empty_people),
                Modifier.padding(vertical = 16.dp)
            )
        }
        items(filterPeople, key = { it.id }) { person ->
            val baseStats = stringResource(
                R.string.social_stats_follow_views,
                formatCompact(person.followerCount.toLong()),
                formatCompact(person.totalViews)
            )
            val subInfo = buildString {
                append(baseStats)
                if (person.mutualFriends > 0) {
                    append(stringResource(R.string.social_mutual_friends_suffix, person.mutualFriends))
                }
            }
            FriendRow(
                person,
                modifier = Modifier.clickable(role = Role.Button) { onProfile(person.id) },
                subtitle = subInfo
            ) {
                FollowActionButton(
                    personId = person.id,
                    connections = connections,
                    onToggleFollow = { viewModel.toggleFollow(it) }
                )
            }
            FriendDivider()
        }
    }
}
@Composable
private fun FriendsSearch(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    BrowseSearchField(
        value = query,
        onValueChange = onQuery,
        hint = hint,
        modifier = modifier,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
    )
}

@Composable
private fun FriendSubHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = SidePadding, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(GrandSoniqIcons.Back, stringResource(R.string.friends_back), tint = Foreground)
        }
        FriendSectionTitle(title)
    }
}

@Composable
internal fun FriendSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title, modifier.semantics { heading() }, color = Foreground, fontSize = 22.sp,
        lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold
    )
}

@Composable
internal fun FriendRow(
    person: FriendProfile,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FriendAvatar(person.avatarUrl, 38.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FriendName(person.name)
            if (subtitle != null) FriendsMessage(subtitle)
        }
        trailing()
    }
}

@Composable
internal fun FriendsMessage(message: String, modifier: Modifier = Modifier) {
    Text(message, modifier, color = Muted, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun FriendName(name: String) {
    Text(name, color = Foreground, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun FriendAvatar(url: String, size: Dp, modifier: Modifier = Modifier) {
    var fallbackToDefault by remember(url) { mutableStateOf(false) }
    val cleanUrl = url.trim()
    val effectiveUrl = if (fallbackToDefault || cleanUrl.isBlank()) {
        DEFAULT_MEMBER_AVATAR_URI
    } else {
        cleanUrl
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Panel),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = GrandSoniqIcons.Person,
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(size * 0.54f)
        )
        AsyncImage(
            model = effectiveUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = {
                if (!fallbackToDefault && effectiveUrl != DEFAULT_MEMBER_AVATAR_URI) {
                    fallbackToDefault = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun FriendDivider() {
    HorizontalDivider(color = Border.copy(alpha = 0.4f))
}

private fun formatCompact(value: Long): String = when {
    value < 1_000L -> value.toString()
    value < 1_000_000L -> String.format(Locale.ROOT, "%.1fk", value / 1000.0).replace(".0k", "k")
    else -> String.format(Locale.ROOT, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
}
internal fun searchKey(value: String): String =
    Normalizer.normalize(value.trim().lowercase(), Normalizer.Form.NFD)
        .replace(Diacritics, "").replace('đ', 'd')


@Preview(showBackground = true, backgroundColor = 0xFF0E0D14, widthDp = 390, heightDp = 760, locale = "vi")
@Composable
private fun FriendsScreenPreview() {
    val samplePeople = listOf(
        FriendProfile("thu-ha", "Thu Hà", "", lastListenedMinutesAgo = 20, followerCount = 320, totalViews = 1450),
        FriendProfile("minh-anh", "Minh Anh", "", followerCount = 10300, totalViews = 85400)
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Box(Modifier.fillMaxSize().browseBackdrop()) {
            PlayerDockLayout(
                overlay = true,
                content = {
                    FriendsOverview(
                        people = samplePeople,
                        profileAvatar = "",
                        connections = FriendConnections(
                            following = setOf("thu-ha"),
                            followers = setOf("thu-ha", "minh-anh")
                        ),
                        query = "",
                        onQuery = {},
                        onAdd = {},
                        onProfile = {}
                    )
                },
                dock = {
                    GrandSoniqBottomBar(
                        MainTab.Friends, MainTab.entries.toSet(), {},
                        selectedColor = BrowseDesign.Lime, unselectedColor = BrowseDesign.Muted
                    )
                }
            )
        }
    }
}


@Preview(showBackground = true, backgroundColor = 0xFF101311, heightDp = 760)
@Composable
private fun FriendProfilePreview() {
    val sampleFriend = FriendProfile(
        id = "minh-anh",
        name = "Minh Anh",
        avatarUrl = "",
        username = "minhanh",
        followerCount = 10_300,
        followingCount = 1326,
        publicPlaylists = listOf(
            FriendPlaylist("List nhạc Chill", 12, ""),
            FriendPlaylist("List nhạc yêu đời", 5, ""),
            FriendPlaylist("Những ngày chậm", 15, "")
        )
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Column(Modifier.fillMaxSize().background(Background)) {
            FriendProfileContent(
                person = sampleFriend,
                connections = FriendConnections(following = setOf("minh-anh"), followers = setOf("minh-anh")),
                onBack = {},
                onToggleFollow = {}
            )
        }
    }
}
@Composable
private fun ActiveFriendCard(
    person: FriendProfile,
    isFriend: Boolean,
    onOpenProfile: () -> Unit,
    onReaction: (String) -> Unit,
    onListenTogether: () -> Unit
) {
    var pickedEmoji by remember(person.id) { mutableStateOf(person.recentReactionEmoji) }
    val canInteract = isFriend && person.isNowPlaying

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Panel)
            .clickable(onClick = onOpenProfile)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FriendAvatar(person.avatarUrl, 46.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FriendName(person.name)
                val statusText = when {
                    person.isPrivateListening -> stringResource(R.string.social_card_private_status)
                    person.isNowPlaying -> "${person.currentSongTitle} · ${person.currentSongArtist.orEmpty()}"
                    person.lastListenedMinutesAgo != null ->
                        stringResource(R.string.social_card_active_minutes_ago, person.lastListenedMinutesAgo)
                    else -> stringResource(
                        R.string.social_card_idle_followers,
                        formatCompact(person.followerCount.toLong())
                    )
                }
                Text(
                    text = statusText,
                    color = Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (person.isNowPlaying) WaveformBars(color = Accent.copy(alpha = 0.8f))
        }

        if (canInteract) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("💚", "🔥").forEach { emoji ->
                    val selected = pickedEmoji == emoji
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (selected) Accent.copy(alpha = 0.25f) else Background.copy(alpha = 0.6f))
                            .clickable {
                                pickedEmoji = emoji
                                onReaction(emoji)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(emoji, fontSize = 16.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Accent)
                        .clickable(role = Role.Button, onClick = onListenTogether),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.social_listen_together),
                        color = Background,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

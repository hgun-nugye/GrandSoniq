package ntu.ntth.grandsoniq.feature.social.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import java.text.Normalizer
import java.util.Locale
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.core.model.ProfileVisibility
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.BrowseChip
import ntu.ntth.grandsoniq.core.ui.BrowseEmptyState
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHeader
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHeaderAction
import ntu.ntth.grandsoniq.core.ui.GrandSoniqTabLayout
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.auth.ui.profileRecentSection
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileRecentTab
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileUiState
import ntu.ntth.grandsoniq.feature.social.data.FriendConnections
import ntu.ntth.grandsoniq.feature.social.data.FriendPlaylist
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.WeeklyMusicDna
import ntu.ntth.grandsoniq.feature.social.viewmodel.SocialViewModel
import ntu.ntth.grandsoniq.feature.social.viewmodel.ViewedFriendProfile
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

private val Diacritics = Regex("\\p{M}+")

private val Background = BrowseDesign.Background
private val Panel = BrowseDesign.Surface1
private val Border = BrowseDesign.Border
private val Accent = BrowseDesign.Lime
private val Foreground = Color.White
private val Muted = BrowseDesign.Muted
private val SidePadding = 20.dp

private enum class FriendsPage { Overview, Search, Notifications, Profile, Privacy, MusicDna }
private enum class RelationshipFilter { Friends, Following, Followers }

@Composable
internal fun FriendsScreen(
    viewModel: SocialViewModel = hiltViewModel(),
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    resetTrigger: Int = 0,
    onArtistClick: (String) -> Unit = {},
    onPlayRecentSong: (Song, List<Song>) -> Unit = { _, _ -> },
    profileUid: String? = null,
    onProfileBack: () -> Unit = {},
    onOpenFollowList: (String, String, Boolean) -> Unit = { _, _, _ -> }
) {
    val connections by viewModel.connections.collectAsStateWithLifecycle()
    val people by viewModel.people.collectAsStateWithLifecycle()
    val isPrivateListening by viewModel.isPrivateListening.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (profileUid == null) FriendsPage.Overview else FriendsPage.Profile) }
    var friendId by rememberSaveable { mutableStateOf(profileUid) }
    var peopleQuery by rememberSaveable { mutableStateOf("") }
    val overviewScroll = rememberLazyListState()
    var showBlendList by rememberSaveable { mutableStateOf(false) }
    var showCollab by rememberSaveable { mutableStateOf(false) }
    var blendPreselect by rememberSaveable { mutableStateOf<String?>(null) }
    val blendTarget by viewModel.blendTargetFriend.collectAsStateWithLifecycle()
    val blendSession by viewModel.blendSession.collectAsStateWithLifecycle()
    val blendSongs by viewModel.blendSongs.collectAsStateWithLifecycle()
    val blendError by viewModel.blendError.collectAsStateWithLifecycle()
    val blendMyListenedCount by viewModel.blendMyListenedCount.collectAsStateWithLifecycle()
    val liveJamRoom by viewModel.activeLiveJamRoom.collectAsStateWithLifecycle()
    val weeklyDna by viewModel.weeklyDna.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    // Quick profile sheet & confirmation dialogs
    var quickProfileFriend by remember { mutableStateOf<FriendProfile?>(null) }
    var confirmListenAlongFriend by remember { mutableStateOf<FriendProfile?>(null) }
    var showCreateJamSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            page = FriendsPage.Overview
            overviewScroll.animateScrollToItem(0)
        }
    }

    val viewedProfile by viewModel.viewedProfile.collectAsStateWithLifecycle()
    val viewedId = friendId.takeIf { page == FriendsPage.Profile }
    LaunchedEffect(viewedId) {
        if (viewedId == null) viewModel.closeViewedProfile()
        else viewModel.loadViewedProfile(viewedId, resolvePerson = profileUid != null)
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
                if (initialState.first == FriendsPage.Search || targetState.first == FriendsPage.Search ||
                    initialState.first == FriendsPage.Notifications || targetState.first == FriendsPage.Notifications) {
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
                        isPrivateListening = isPrivateListening,
                        onTogglePrivateListening = viewModel::togglePrivateListening,
                        onSendReaction = viewModel::sendReaction,
                        onListenTogether = { friend ->
                            if (friend.isJamming && friend.jamRoomId != null) {
                                viewModel.joinLiveJamByCode(friend.jamRoomId, context)
                            } else {
                                confirmListenAlongFriend = friend
                            }
                        },
                        onOpenQuickProfile = { friend -> quickProfileFriend = friend },
                        userAvatarUrl = userAvatarUrl,
                        onAvatarClick = onAvatarClick,
                        weeklyDna = weeklyDna,
                        scrollState = overviewScroll,
                        myName = viewModel.myDisplayName,
                        onSearch = {
                            if (page == FriendsPage.Overview) {
                                peopleQuery = ""
                                page = FriendsPage.Search
                            }
                        },
                        onNotifications = {
                            if (page == FriendsPage.Overview) {
                                page = FriendsPage.Notifications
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
                        onOpenMusicDna = {
                            if (page == FriendsPage.Overview) {
                                viewModel.refreshWeeklyDna()
                                page = FriendsPage.MusicDna
                            }
                        },
                        onCreateLiveJam = { showCreateJamSheet = true },
                        onJoinRandomLiveJam = { viewModel.joinRandomLiveJam(context) },
                        onJoinLiveJamByCode = { code -> viewModel.joinLiveJamByCode(code, context) },
                        onOpenBlend = { blendPreselect = null; showBlendList = true },
                        onOpenCollab = { showCollab = true }
                    )
                    FriendsPage.Privacy -> PrivateListeningScreen(
                        isPrivate = isPrivateListening,
                        onToggle = viewModel::togglePrivateListening,
                        onBack = onBack
                    )
                    FriendsPage.MusicDna -> Column(Modifier.fillMaxSize()) {
                        FriendSubHeader("Music DNA", onBack)
                        MusicDnaScreen(weeklyDna)
                    }
                    FriendsPage.Search -> SearchPeoplePage(
                        viewModel = viewModel,
                        connections = connections,
                        query = peopleQuery,
                        onQuery = { peopleQuery = it },
                        onBack = onBack,
                        onProfile = { selectedId ->
                            friendId = selectedId
                            page = FriendsPage.Profile
                        },
                        people = people
                    )
                    FriendsPage.Notifications -> FollowNotificationsPage(
                        viewModel = viewModel,
                        connections = connections,
                        onBack = onBack,
                        onProfile = { selectedId ->
                            friendId = selectedId
                            page = FriendsPage.Profile
                        },
                        people = people
                    )
                    FriendsPage.Profile -> {
                        val details = viewedProfile?.takeIf { it.uid == id }
                        val selectedPerson = people.firstOrNull { it.id == id } ?: details?.person
                        FriendProfileContent(
                            person = selectedPerson,
                            connections = connections,
                            onBack = onBack,
                            onToggleFollow = { id?.let(viewModel::toggleFollow) },
                            viewed = details,
                            isPreview = false,
                            onRetry = { id?.let { viewModel.loadViewedProfile(it, resolvePerson = profileUid != null) } },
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
                            onPlayRecentSong = { song ->
                                onPlayRecentSong(song, viewedProfile?.overview?.recentSongs.orEmpty())
                            },
                            onStartBlend = {
                                selectedPerson?.let { blendPreselect = it.id; showBlendList = true }
                            },
                            onStartLiveJam = { selectedPerson?.let(viewModel::startLiveJamWith) }
                        )
                    }
                }
            }
        }
    }

    // Modal Hồ sơ nhanh khi chạm vào hàng bạn bè
    quickProfileFriend?.let { friend ->
        FriendQuickProfileSheet(
            friend = friend,
            onDismiss = { quickProfileFriend = null },
            onSendReaction = { emoji ->
                viewModel.sendReaction(friend.id, emoji)
                Toast.makeText(context, "Đã gửi $emoji tới ${friend.name}", Toast.LENGTH_SHORT).show()
            },
            onListenTogether = {
                quickProfileFriend = null
                if (friend.isJamming && friend.jamRoomId != null) {
                    viewModel.joinLiveJamByCode(friend.jamRoomId, context)
                } else {
                    confirmListenAlongFriend = friend
                }
            }
        )
    }

    // Modal xác nhận Gửi lời xin Nghe cùng
    confirmListenAlongFriend?.let { friend ->
        AlertDialog(
            onDismissRequest = { confirmListenAlongFriend = null },
            title = { Text("Xin nghe cùng ${friend.name}?") },
            text = { Text("${friend.name} sẽ nhận được lời mời nghe cùng bài \"${friend.currentSongTitle.orEmpty()}\". Jam sẽ tự động tạo khi bạn ấy đồng ý.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmListenAlongFriend = null
                    viewModel.startLiveJamWith(friend)
                    Toast.makeText(context, "Đã gửi lời xin nghe cùng tới ${friend.name}", Toast.LENGTH_SHORT).show()
                }) { Text("Gửi lời xin", color = Accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmListenAlongFriend = null }) { Text("Hủy", color = Foreground) }
            },
            containerColor = Color(0xFF231C30)
        )
    }

    if (showBlendList) {
        BlendListScreen(
            people = people.filter { it.id in connections.friends || it.id == blendPreselect },
            preselectedId = blendPreselect,
            onDismiss = { showBlendList = false }
        )
    }

    if (showCreateJamSheet) {
        CreateLiveJamSheet(
            onDismiss = { showCreateJamSheet = false },
            onCreateRoom = { title, maxMembers, accessMode, hostOnly ->
                showCreateJamSheet = false
                viewModel.createLiveJamWithOptions(title, maxMembers, accessMode, hostOnly)
            }
        )
    }

    if (showCollab) {
        val collabPlaylists by viewModel.collabPlaylists.collectAsStateWithLifecycle()
        CollabPlaylistScreen(
            playlists = collabPlaylists,
            people = people,
            friendIds = connections.friends,
            myUid = viewModel.myUid,
            onInvite = { id, uid -> viewModel.inviteCollaborator(id, uid) },
            onSetRole = { id, uid, role -> viewModel.setCollaboratorRole(id, uid, role) },
            onRemove = { id, uid -> viewModel.removeCollaborator(id, uid) },
            onDismiss = { showCollab = false }
        )
    }

    // Hiển thị màn Blend khi người dùng bấm "Tạo Blend"
    blendTarget?.let { target ->
        BlendPanel(
            friend = target,
            myAvatarUrl = userAvatarUrl.ifBlank { viewModel.profileAvatar },
            blend = blendSession,
            tracks = blendSongs
                .map { BlendTrack(it.id, it.title, it.artist, it.coverUrl) }
                .ifEmpty { blendSession?.toTracks(people).orEmpty() },
            errorMessage = blendError,
            myListenedCount = blendMyListenedCount,
            onPlay = {
                viewModel.playBlend()
                val songCount = blendSession?.blendedSongIds?.size ?: 0
                Toast.makeText(
                    context,
                    resources.getString(R.string.social_blend_playing_toast, songCount, target.name),
                    Toast.LENGTH_SHORT
                ).show()
                viewModel.closeBlend()
            },
            onSavePlaylist = { viewModel.saveBlendAsPlaylist("Blend với ${target.name}") },
            onPickAnother = viewModel::closeBlend,
            onDismiss = viewModel::closeBlend
        )
    }

    // Lời mời Live Jam từ bạn bè
    val invites by viewModel.liveJamInvites.collectAsStateWithLifecycle()
    val pendingInvite = invites.firstOrNull { invite ->
        liveJamRoom == null &&
            viewModel.myUid !in invite.room.memberIds &&
            invite.room.memberIds.size < invite.room.maxMembers &&
            System.currentTimeMillis() - invite.room.updatedAtMs < 6 * 60 * 60 * 1000L
    }
    pendingInvite?.let { invite ->
        val inviterName = people.firstOrNull { it.id == invite.fromUid }?.name ?: "Một người bạn"
        AlertDialog(
            onDismissRequest = { viewModel.declineLiveJamInvite(invite.room.roomId) },
            title = { Text("Lời mời Live Jam") },
            text = { Text("$inviterName mời bạn vào phòng ${invite.room.roomId}") },
            confirmButton = {
                TextButton(onClick = { viewModel.acceptLiveJamInvite(invite.room.roomId, context) }) {
                    Text("Tham gia", color = Accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.declineLiveJamInvite(invite.room.roomId) }) {
                    Text("Từ chối")
                }
            },
            containerColor = Color(0xFF231C30)
        )
    }

    // Hiển thị phòng Live Jam khi đang ở trong phòng
    liveJamRoom?.let { room ->
        val session = room.toSession(
            myUid = viewModel.myUid,
            myAvatarUrl = userAvatarUrl.ifBlank { viewModel.profileAvatar },
            people = people
        )
        val friendList = people.filter { it.id in connections.friends }
        val share = {
            val text = "Vào Live Jam \"${session.title}\" cùng mình nhé!\n" +
                "Mã phòng: ${session.roomId}\n${session.inviteLink}"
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
            onInviteFriend = viewModel::inviteToLiveJam,
            onShare = { share() },
            onSendEmoji = viewModel::sendLiveJamEmoji,
            onLeave = viewModel::leaveLiveJam,
            onTogglePlay = viewModel::toggleJamPlayback,
            onSkipNext = viewModel::skipJamToNext,
            onToggleGuestControl = viewModel::toggleGuestControl,
            onToggleGuestInvite = viewModel::toggleGuestInvite,
            onKickMember = viewModel::kickMemberFromJam,
            onTransferHost = viewModel::transferHostJam,
            onEndJamForEveryone = viewModel::endLiveJamForEveryone,
            onRemoveFromQueue = viewModel::removeFromJamQueue,
            onAddToQueue = viewModel::addToJamQueue
        )
    }
}

@Composable
private fun FriendsOverview(
    people: List<FriendProfile>,
    profileAvatar: String,
    connections: FriendConnections,
    isPrivateListening: Boolean = false,
    onTogglePrivateListening: (Boolean) -> Unit = {},
    onSendReaction: (String, String) -> Unit = { _, _ -> },
    onListenTogether: (FriendProfile) -> Unit = {},
    onOpenQuickProfile: (FriendProfile) -> Unit = {},
    weeklyDna: WeeklyMusicDna = WeeklyMusicDna(""),
    userAvatarUrl: String = "",
    onAvatarClick: (() -> Unit)? = null,
    scrollState: LazyListState = rememberLazyListState(),
    myName: String = "",
    onSearch: () -> Unit,
    onNotifications: () -> Unit,
    onProfile: (String) -> Unit,
    onToggleFollow: (String) -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenMusicDna: () -> Unit = {},
    onCreateLiveJam: () -> Unit = {},
    onJoinRandomLiveJam: () -> Unit = {},
    onJoinLiveJamByCode: (String) -> Unit = {},
    onOpenBlend: () -> Unit = {},
    onOpenCollab: () -> Unit = {}
) {
    var selectedFilter by rememberSaveable { mutableStateOf(RelationshipFilter.Friends) }
    var showInactiveExpand by rememberSaveable { mutableStateOf(false) }

    val tabs = listOf(
        Triple(RelationshipFilter.Friends, stringResource(R.string.social_tab_friends), connections.friends.size),
        Triple(RelationshipFilter.Following, stringResource(R.string.social_tab_following), connections.following.size),
        Triple(RelationshipFilter.Followers, stringResource(R.string.social_tab_followers), connections.followers.size)
    )
    val targetIds = when (selectedFilter) {
        RelationshipFilter.Friends -> connections.friends
        RelationshipFilter.Following -> connections.following
        RelationshipFilter.Followers -> connections.followers
    }
    val filteredList = people.filter { it.id in targetIds }
    val isFriendsHome = selectedFilter == RelationshipFilter.Friends

    // Phân loại bạn bè đang nghe/hoạt động và bạn bè không hoạt động
    val activeFriends = filteredList.filter { it.isNowPlaying || it.isJamming }
    val inactiveFriends = filteredList.filterNot { it.isNowPlaying || it.isJamming }
    val jammingFriends = filteredList.filter { it.isJamming }

    val notificationCount = connections.followBackSuggestions.size
    val trendingSuggestions = people
        .filter { it.id !in connections.following && it.id !in connections.friends }
        .sortedByDescending { it.trendingScore }

    GrandSoniqTabLayout(
        header = {
            GrandSoniqHeader(
                title = myName.ifBlank { stringResource(R.string.nav_friends) },
                avatarUrl = userAvatarUrl.ifBlank { profileAvatar },
                onAvatarClick = onAvatarClick,
                browseStyle = true,
                isPrivateListening = isPrivateListening,
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = onOpenPrivacy) {
                            Icon(
                                Icons.Outlined.Security,
                                contentDescription = "Cài đặt chia sẻ & Riêng tư",
                                tint = if (isPrivateListening) Accent else HomeDesign.Text,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Box {
                            GrandSoniqHeaderAction(onNotifications, browseStyle = true) {
                                Icon(
                                    Icons.Outlined.NotificationsNone,
                                    contentDescription = "Thông báo",
                                    tint = HomeDesign.Text,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            if (notificationCount > 0) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (notificationCount > 9) "9+" else notificationCount.toString(),
                                        color = Background,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { headerHeight ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier.fillMaxSize().homeScrollBlur(),
                contentPadding = PaddingValues(top = headerHeight, bottom = HomeDesign.DockContentPadding + 40.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .padding(start = 16.dp)
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Panel)
                                .border(1.dp, Border, CircleShape)
                                .clickable(role = Role.Button, onClick = onSearch),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                GrandSoniqIcons.Search,
                                contentDescription = stringResource(R.string.friends_search_people),
                                tint = Foreground,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(tabs, key = { it.first.name }) { (filter, label, _) ->
                                BrowseChip(label, selectedFilter == filter) { selectedFilter = filter }
                            }
                        }
                    }
                }

                // Banner Khuyến khích Bật chia sẻ trạng thái nếu đang ở chế độ Riêng tư
                if (isFriendsHome && isPrivateListening) {
                    item {
                        PrivateListeningBanner(
                            isPrivate = isPrivateListening,
                            onClick = onOpenPrivacy
                        )
                    }
                }

                // Dải Bạn bè đang Jam (Jam Carousel - Mục 4.1 đặc tả)
                if (isFriendsHome && jammingFriends.isNotEmpty()) {
                    item {
                        JamFriendsCarousel(
                            jammingFriends = jammingFriends,
                            onJoinJam = { friend ->
                                friend.jamRoomId?.let { code -> onJoinLiveJamByCode(code) }
                            },
                            modifier = Modifier.padding(horizontal = SidePadding, vertical = 6.dp)
                        )
                    }
                }

                if (isFriendsHome) {
                    item {
                        ListeningNowBox(
                            listeners = activeFriends,
                            connections = connections,
                            onProfile = onOpenQuickProfile,
                            onSendReaction = onSendReaction,
                            onListenTogether = onListenTogether,
                            modifier = Modifier.padding(horizontal = SidePadding).padding(top = 4.dp, bottom = 6.dp)
                        )
                    }
                } else {
                    item {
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
                    if (filteredList.isEmpty()) {
                        item {
                            BrowseEmptyState(
                                stringResource(R.string.social_empty_section), GrandSoniqIcons.PersonOutline,
                                Modifier.padding(horizontal = SidePadding)
                            )
                        }
                    }
                    itemsIndexed(filteredList, key = { _, person -> person.id }) { index, person ->
                        val isFriend = person.id in connections.friends
                        Column(Modifier.padding(horizontal = SidePadding)) {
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
                            if (index < filteredList.lastIndex) FriendDivider()
                        }
                    }
                }

                if (isFriendsHome) {
                    item {
                        LiveJamPromoCard(
                            onCreate = onCreateLiveJam,
                            onJoinRandom = onJoinRandomLiveJam,
                            onJoinByCode = onJoinLiveJamByCode,
                            modifier = Modifier.padding(horizontal = SidePadding, vertical = 6.dp)
                        )
                    }
                    if (trendingSuggestions.isNotEmpty()) {
                        item {
                            SectionHeaderRow(
                                title = "Gợi ý",
                                action = "Xem tất cả",
                                onAction = onSearch,
                                modifier = Modifier.padding(horizontal = SidePadding).padding(top = 22.dp, bottom = 8.dp)
                            )
                        }
                        item {
                            val suggestion = trendingSuggestions.first()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = SidePadding)
                                    .clickable(role = Role.Button) { onProfile(suggestion.id) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FriendAvatar(suggestion.avatarUrl, 44.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    FriendName(suggestion.name)
                                    FriendsMessage(
                                        if (suggestion.mutualFriends > 0) "Có ${suggestion.mutualFriends} bạn chung"
                                        else stringResource(R.string.social_recently_joined)
                                    )
                                }
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Panel)
                                        .clickable(role = Role.Button) { onToggleFollow(suggestion.id) }
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                ) {
                                    Text("Theo dõi", color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = SidePadding).padding(top = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShortcutCard("Blend", "Trộn gu cùng bạn", onOpenBlend, Modifier.weight(1f))
                            ShortcutCard("Music DNA", "Tổng kết tuần", onOpenMusicDna, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = SidePadding).padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShortcutCard("Playlist chung", "Cùng thêm bài", onOpenCollab, Modifier.weight(1f))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** Dải bạn bè đang Jam (Jam Carousel - Mục 4.1). */
@Composable
private fun JamFriendsCarousel(
    jammingFriends: List<FriendProfile>,
    onJoinJam: (FriendProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FriendSectionTitle("Đang Live Jam 🎧")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(jammingFriends, key = { it.id }) { friend ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF3B2A5E), Color(0xFF221A33))))
                        .border(1.dp, Accent, RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FriendAvatar(friend.avatarUrl, 42.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(friend.name, color = Foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(friend.currentSongTitle.orEmpty().ifBlank { "Live Jam" }, color = Color(0xFFD3CBE8), fontSize = 12.sp, maxLines = 1)
                        Text("${friend.jamMemberCount ?: 3}/6 người", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Accent)
                            .clickable { onJoinJam(friend) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Tham gia", color = Background, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Thanh trạng thái ghim dưới cùng của bạn (Mục 4.1). */
@Composable
private fun UserStatusBarPinned(
    isPrivate: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .padding(horizontal = SidePadding)
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF231C30))
            .border(1.dp, Color(0xFF3A304D), RoundedCornerShape(50))
            .clickable(onClick = onOpenSettings)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (isPrivate) Color.Gray else Accent))
                Text(
                    if (isPrivate) "Đang ẩn (Phiên nghe riêng tư)" else "Bạn bè đang thấy bạn trực tuyến",
                    color = Foreground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text("Cài đặt ›", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ListeningNowBox(
    listeners: List<FriendProfile>,
    connections: FriendConnections,
    onProfile: (FriendProfile) -> Unit,
    onSendReaction: (String, String) -> Unit,
    onListenTogether: (FriendProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Panel)
            .border(1.dp, Border, RoundedCornerShape(22.dp))
            .padding(top = 14.dp, bottom = 10.dp, start = 12.dp, end = 12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Accent))
            Text(
                "Đang nghe",
                modifier = Modifier.weight(1f),
                color = Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "${listeners.size} người",
                color = Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(6.dp))
        if (listeners.isEmpty()) {
            FriendsMessage(
                "Chưa có bạn bè nào đang nghe bài hát",
                Modifier.padding(horizontal = 4.dp, vertical = 14.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(listeners, key = { it.id }) { person ->
                    ActiveFriendCard(
                        person = person,
                        isFriend = person.id in connections.friends,
                        onOpenProfile = { onProfile(person) },
                        onReaction = { emoji -> onSendReaction(person.id, emoji) },
                        onListenTogether = { onListenTogether(person) },
                        containerColor = Background.copy(alpha = 0.55f)
                    )
                }
            }
        }
    }
}

/** Thẻ Bạn bè đang hoạt động với Nút Reaction 1-chạm & Nút Nghe cùng (Mục 4.2). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActiveFriendCard(
    person: FriendProfile,
    isFriend: Boolean,
    onOpenProfile: () -> Unit,
    onReaction: (String) -> Unit,
    onListenTogether: () -> Unit,
    containerColor: Color
) {
    val context = LocalContext.current
    var showEmojiTray by remember { mutableStateOf(false) }
    var sentEmoji by remember { mutableStateOf<String?>(null) }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .clickable { onOpenProfile() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Avatar + Chấm Online
        Box(contentAlignment = Alignment.BottomEnd) {
            FriendAvatar(person.avatarUrl, 44.dp)
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (person.isJamming) Accent else Color(0xFF4CAF50))
                    .border(1.5.dp, containerColor, CircleShape)
            )
        }

        // Khối chữ
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(person.name, color = Foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                person.currentSongTitle.orEmpty().ifBlank { "Đang phát nhạc" } +
                    if (!person.currentSongArtist.isNullOrBlank()) " · ${person.currentSongArtist}" else "",
                color = Foreground.copy(alpha = 0.85f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (person.isJamming) "Đang Jam (${person.jamMemberCount ?: 3}/6)" else "Vừa bắt đầu",
                color = if (person.isJamming) Accent else Muted,
                fontSize = 11.sp
            )
        }

        // Ảnh bìa nhỏ kèm sóng âm
        if (!person.currentSongCover.isNullOrBlank()) {
            Box(contentAlignment = Alignment.Center) {
                AsyncImage(
                    model = person.currentSongCover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp))
                )
                WaveformBars(color = Color.White.copy(alpha = 0.8f))
            }
        }

        // Nút Reaction 1-chạm (Chạm nhanh gửi ❤️, Nhấn giữ mở khay 6 emoji)
        Box {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2E263E))
                    .combinedClickable(
                        onClick = {
                            sentEmoji = "❤️"
                            onReaction("❤️")
                            Toast.makeText(context, "Đã gửi ❤️", Toast.LENGTH_SHORT).show()
                        },
                        onLongClick = { showEmojiTray = true }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(sentEmoji ?: "❤️", fontSize = 16.sp)
            }

            DropdownMenu(
                expanded = showEmojiTray,
                onDismissRequest = { showEmojiTray = false },
                modifier = Modifier.background(Color(0xFF282038))
            ) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("❤️", "🔥", "👏", "😂", "😮", "😢").forEach { emoji ->
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF382D4F))
                                .clickable {
                                    sentEmoji = emoji
                                    onReaction(emoji)
                                    showEmojiTray = false
                                    Toast.makeText(context, "Đã gửi $emoji", Toast.LENGTH_SHORT).show()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 16.sp)
                        }
                    }
                }
            }
        }

        // Nút Nghe cùng / Tham gia
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Accent)
                .clickable { onListenTogether() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                if (person.isJamming) "Tham gia" else "Nghe cùng",
                color = Background,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** Hồ sơ nhanh khi chạm vào một hàng bạn bè (Mục 4.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendQuickProfileSheet(
    friend: FriendProfile,
    onDismiss: () -> Unit,
    onSendReaction: (String) -> Unit,
    onListenTogether: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1729)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Ảnh bìa lớn bài đang nghe
            Box(
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF5A3F7A), Color(0xFF2A2038)))),
                contentAlignment = Alignment.Center
            ) {
                if (!friend.currentSongCover.isNullOrBlank()) {
                    AsyncImage(
                        model = friend.currentSongCover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Outlined.Headphones, contentDescription = null, tint = Accent, modifier = Modifier.size(48.dp))
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(friend.name, color = Foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    friend.currentSongTitle.orEmpty().ifBlank { "Chưa phát bài nào" },
                    color = Foreground,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (!friend.currentSongArtist.isNullOrBlank()) {
                    Text(friend.currentSongArtist, color = Muted, fontSize = 13.sp)
                }
            }

            // Dải 6 Emoji phản hồi nhanh
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("❤️", "🔥", "👏", "😂", "😮", "😢").forEach { emoji ->
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2B223A))
                            .clickable { onSendReaction(emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(emoji, fontSize = 20.sp)
                    }
                }
            }

            // Nút Nghe cùng lớn
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Accent)
                    .clickable { onListenTogether() },
                contentAlignment = Alignment.Center
            ) {
                Text("Nghe cùng bài hát này", color = Background, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(10.dp))
        }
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
    onCreate: () -> Unit,
    onJoinRandom: () -> Unit,
    onJoinByCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCodeDialog by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    if (showCodeDialog) {
        AlertDialog(
            onDismissRequest = { showCodeDialog = false },
            title = { Text("Nhập mã phòng", color = Foreground) },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    singleLine = true,
                    placeholder = { Text("Dán mã hoặc liên kết phòng", color = Muted) }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = code.isNotBlank(),
                    onClick = {
                        onJoinByCode(code)
                        showCodeDialog = false
                        code = ""
                    }
                ) { Text("Vào phòng", color = Accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showCodeDialog = false }) { Text("Hủy", color = Foreground) }
            },
            containerColor = Color(0xFF231C30)
        )
    }
    val cardShape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Brush.linearGradient(listOf(Color(0xFF44357A), Color(0xFF241D3D), Color(0xFF17141F))))
            .border(1.dp, Color(0x26FFFFFF), cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color(0x26FFFFFF)),
                contentAlignment = Alignment.Center
            ) {
                WaveformBars(color = Color(0xFFD9CCFF))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.social_live_jam), color = Foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Nghe nhạc cùng bạn bè theo thời gian thực", color = Color(0xFFC9C0E6), fontSize = 13.sp, lineHeight = 17.sp)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x26FFFFFF))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("Tối đa 6", color = Foreground, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFFD9CCFF))
                .clickable(role = Role.Button, onClick = onCreate),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = Color(0xFF1E1A2E), modifier = Modifier.size(20.dp))
                Text("Tạo phòng", color = Color(0xFF1E1A2E), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            JamSecondaryPill("Vào ngẫu nhiên", Icons.Outlined.Shuffle, onJoinRandom, Modifier.weight(1f))
            JamSecondaryPill("Nhập mã", Icons.Outlined.Link, { showCodeDialog = true }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun JamSecondaryPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0x1FFFFFFF))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Foreground, modifier = Modifier.size(18.dp))
            Text(label, color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ShortcutCard(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF2A2438))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Foreground, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(GrandSoniqIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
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
    viewed: ViewedFriendProfile? = null,
    isPreview: Boolean = true,
    onRetry: () -> Unit = {},
    onOpenFollowList: (Boolean) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlayRecentSong: (Song) -> Unit = {}
) {
    if (person == null) {
        FriendSubHeader(stringResource(R.string.friends_profile_title), onBack)
        FriendsMessage(stringResource(R.string.friends_profile_unavailable), Modifier.padding(horizontal = SidePadding))
        return
    }

    val isFollowing = person.id in connections.following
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

                    val followers = maxOf(person.followerCount, if (isFollowing) 1 else 0)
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
                if(isFriend) {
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
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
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
private fun PersonFollowRow(
    person: FriendProfile,
    connections: FriendConnections,
    viewModel: SocialViewModel,
    onProfile: (String) -> Unit
) {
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

/** Trang tìm kiếm: tìm tất cả mọi người, kể cả đã là bạn hay chưa. */
@Composable
private fun SearchPeoplePage(
    viewModel: SocialViewModel,
    connections: FriendConnections,
    people: List<FriendProfile>,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onProfile: (String) -> Unit
) {
    FriendSubHeader(stringResource(R.string.social_tab_search), onBack)
    val keyword = searchKey(query)
    val results = people
        .filter { searchKey(it.name).contains(keyword) }
        .sortedByDescending { it.trendingScore }
    LazyColumn(contentPadding = PaddingValues(horizontal = SidePadding, vertical = 12.dp)) {
        item { FriendsSearch(query, onQuery, stringResource(R.string.friends_search_people)) }
        if (results.isEmpty()) item {
            FriendsMessage(
                stringResource(R.string.friends_empty_people),
                Modifier.padding(vertical = 16.dp)
            )
        }
        items(results, key = { it.id }) { person ->
            PersonFollowRow(person, connections, viewModel, onProfile)
        }
    }
}

@Composable
internal fun FriendRow(
    person: FriendProfile,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailingContent: @Composable () -> Unit
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FriendAvatar(person.avatarUrl, 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FriendName(person.name)
            if (subtitle != null) {
                FriendsMessage(subtitle)
            } else if (person.currentSongTitle != null) {
                FriendsMessage("${person.currentSongTitle} · ${person.currentSongArtist}")
            }
        }
        trailingContent()
    }
}

@Composable
internal fun FriendAvatar(avatarUrl: String, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = avatarUrl,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape).background(Panel)
    )
}

@Composable
internal fun FriendName(name: String, modifier: Modifier = Modifier) {
    Text(
        name,
        modifier = modifier,
        color = Foreground,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun FriendsMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        color = Muted,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun FriendSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.semantics { heading() },
        color = Foreground,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold
    )
}

@Composable
internal fun FriendDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Border))
}

@Composable
internal fun PrivateListeningBanner(isPrivate: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = SidePadding, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF332B45), Color(0xFF201B2E))))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (isPrivate) "Chế độ nghe riêng tư đang bật" else "Chia sẻ những gì bạn đang nghe?",
                    color = Foreground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (isPrivate) "Bạn bè chỉ thấy bạn \"Đang online\"." else "Bật chia sẻ để bạn bè tương tác và nghe cùng.",
                    color = Muted,
                    fontSize = 12.sp
                )
            }
            Text("Cài đặt ›", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FriendsSearch(query: String, onQuery: (String) -> Unit, placeholder: String) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(placeholder, color = Muted) },
        singleLine = true,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            unfocusedBorderColor = Border,
            focusedContainerColor = Panel,
            unfocusedContainerColor = Panel,
            focusedTextColor = Foreground,
            unfocusedTextColor = Foreground
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    )
}

@Composable
private fun FollowNotificationsPage(
    viewModel: SocialViewModel,
    connections: FriendConnections,
    people: List<FriendProfile>,
    onBack: () -> Unit,
    onProfile: (String) -> Unit
) {
    FriendSubHeader("Thông báo theo dõi", onBack)
    val suggestionList = people.filter { it.id in connections.followBackSuggestions }
    LazyColumn(contentPadding = PaddingValues(horizontal = SidePadding, vertical = 12.dp)) {
        if (suggestionList.isEmpty()) {
            item {
                FriendsMessage(
                    "Chưa có thông báo mới",
                    Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(suggestionList, key = { it.id }) { person ->
                PersonFollowRow(person, connections, viewModel, onProfile)
            }
        }
    }
}

@Composable
private fun FriendSubHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconButton(onClick = onBack) {
            Icon(GrandSoniqIcons.Back, contentDescription = "Quay lại", tint = Foreground)
        }
        Text(title, color = Foreground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

internal fun searchKey(s: String): String =
    Diacritics.replace(
        Normalizer.normalize(
            s.lowercase(Locale.getDefault()).replace('đ', 'd').replace('Đ', 'd'),
            Normalizer.Form.NFD
        ),
        ""
    )

private fun formatCompact(count: Long): String {
    if (count < 1000) return count.toString()
    val exp = (Math.log(count.toDouble()) / Math.log(1000.0)).toInt()
    return String.format(Locale.US, "%.1f%c", count / Math.pow(1000.0, exp.toDouble()), "KMGTPE"[exp - 1])
}

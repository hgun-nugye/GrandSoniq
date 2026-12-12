package ntu.ntth.grandsoniq.navigation

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.ShareDeepLinkRequest
import ntu.ntth.grandsoniq.WidgetNavigationRequest
import ntu.ntth.grandsoniq.core.common.ParsedShareLink
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.offlinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.notifications.FcmTokenManager
import ntu.ntth.grandsoniq.core.notifications.GrandSoniqNotificationManager
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.ui.FeedbackType
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomBar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.MainTab
import ntu.ntth.grandsoniq.core.ui.MiniPlayerBar
import ntu.ntth.grandsoniq.core.ui.PlayerDockLayout
import ntu.ntth.grandsoniq.core.ui.homeBackdrop
import ntu.ntth.grandsoniq.core.ui.SpotifyOfflineBanner
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.SongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.SongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.UserSideDrawerSheet
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.showQueueAddedSnackbar
import ntu.ntth.grandsoniq.feature.auth.data.PaymentOrigin
import ntu.ntth.grandsoniq.feature.auth.ui.AuthRoute
import ntu.ntth.grandsoniq.feature.auth.ui.PermissionDeniedDialog
import ntu.ntth.grandsoniq.feature.auth.ui.ProfileRoute
import ntu.ntth.grandsoniq.feature.governance.ui.GovernanceConsoleDialog
import ntu.ntth.grandsoniq.feature.auth.ui.SubscriptionScreen
import ntu.ntth.grandsoniq.feature.auth.ui.PremiumManagementScreen
import ntu.ntth.grandsoniq.feature.auth.ui.premiumManagementBackdrop
import ntu.ntth.grandsoniq.feature.discover.ui.AlbumDetailScreen
import ntu.ntth.grandsoniq.feature.discover.ui.ArtistDetailScreen
import ntu.ntth.grandsoniq.feature.discover.ui.DiscoverScreen
import ntu.ntth.grandsoniq.feature.discover.ui.HomeScreen
import ntu.ntth.grandsoniq.feature.discover.ui.MusicDnaStoryRoute
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverViewModel
import ntu.ntth.grandsoniq.feature.discover.viewmodel.HomeViewModel
import ntu.ntth.grandsoniq.feature.library.ui.LibraryScreen
import ntu.ntth.grandsoniq.feature.library.ui.PlaylistDetailScreen
import ntu.ntth.grandsoniq.feature.media.ui.KaraokeLyricsRoute
import ntu.ntth.grandsoniq.feature.offline.ui.OfflineRoute
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.ui.AddToPlaylistDialog
import ntu.ntth.grandsoniq.feature.player.ui.PlayerRoute
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthViewModel
import ntu.ntth.grandsoniq.feature.player.ui.SongInfoDialog
import ntu.ntth.grandsoniq.feature.player.ui.SongMenuSheet
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiEvent
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerViewModel
import ntu.ntth.grandsoniq.feature.privacy.ui.PersonalDataRoute
import ntu.ntth.grandsoniq.feature.settings.ui.SettingsRoute
import ntu.ntth.grandsoniq.feature.social.ui.FriendsScreen
import ntu.ntth.grandsoniq.integration.widget.WidgetDeepLinks

private val AvailableTabs = MainTab.entries.toSet()

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun GrandSoniqNavHost(
    home: HomeViewModel,
    discover: () -> DiscoverViewModel,
    playbackController: PlaybackController,
    accountUid: String?,
    openPlayerTrigger: Int = 0,
    widgetNavigationRequest: WidgetNavigationRequest? = null,
    shareDeepLinkRequest: ShareDeepLinkRequest? = null,
    pushNavigationRequest: PushNavigationRequest? = null,
    fcmTokenManager: FcmTokenManager? = null,
    notificationManager: GrandSoniqNotificationManager? = null,
    paymentReturnRequest: Long? = null,
    restorePendingPayment: Boolean = false,
    onPaymentReturnHandled: (Long) -> Unit = {},
    pendingPaymentOrigin: (String) -> PaymentOrigin? = { null },
    playerViewModel: PlayerViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val playbackSnapshot by playbackController.snapshot.collectAsStateWithLifecycle()
    val playerUiState by playerViewModel.uiState.collectAsStateWithLifecycle()
    val observedUser by authViewModel.currentUser.collectAsStateWithLifecycle()
    val sessionUser = observedUser?.takeIf { it.uid == accountUid }
    val tierConfig by authViewModel.tierConfig.collectAsStateWithLifecycle()
    val dailyUsage by authViewModel.dailyUsage.collectAsStateWithLifecycle()
    val openPremium = {
        navController.navigate(AppDestination.Premium.route) { launchSingleTop = true }
    }
    val context = LocalContext.current
    val songNeedsNetworkMessage = stringResource(R.string.song_needs_network)
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val openUserDrawer: () -> Unit = {
        coroutineScope.launch { drawerState.open() }
    }

    var selectedHomeSongForSheet by remember { mutableStateOf<Song?>(null) }
    var songForPlaylistDialog by remember { mutableStateOf<Song?>(null) }
    var songForInfoDialog by remember { mutableStateOf<Song?>(null) }
    var pendingAuthMessage by remember { mutableStateOf<String?>(null) }
    var showGovernanceConsole by remember { mutableStateOf(false) }
    var activePermissionDenial by remember { mutableStateOf<PermissionCheckResult.Denied?>(null) }
    var lockedSongNotice by remember { mutableStateOf<OfflinePlaybackNotice?>(null) }

    val askGuestToSignIn: (String) -> Unit = { message ->
        val next = PermissionCheckResult.Denied(
            reason = PermissionDenialReason.UNAUTHENTICATED_GUEST,
            message = message
        )
        if (activePermissionDenial != next) {
            songForPlaylistDialog = null
            songForInfoDialog = null
            showGovernanceConsole = false
            activePermissionDenial = next
        }
    }

    LaunchedEffect(authViewModel) {
        authViewModel.denialEvents.collect { denial ->
            if (activePermissionDenial != denial) {
                songForPlaylistDialog = null
                songForInfoDialog = null
                showGovernanceConsole = false
                activePermissionDenial = denial
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    val isFullScreenPlayerRoute =
        currentRoute == AppDestination.Player.route ||
            currentRoute == AppDestination.Lyrics.route ||
            currentRoute == AppDestination.Auth.route ||
            currentRoute == AppDestination.Settings.route ||
            currentRoute == AppDestination.PersonalData.route ||
            currentRoute == AppDestination.PremiumManagement.route ||
            currentRoute == AppDestination.MusicDna.route

    LaunchedEffect(pendingAuthMessage) {
        val message = pendingAuthMessage ?: return@LaunchedEffect
        snackbarHostState.showFeedback(message)
        pendingAuthMessage = null
    }

    val openPaymentOrigin: (PaymentOrigin) -> Unit = { origin ->
        val route = origin.destinationForPayment().route
        if (navController.currentDestination?.route != route && !navController.popBackStack(route, inclusive = false)) {
            navController.navigate(route) { launchSingleTop = true }
        }
    }
    var shouldRestorePayment by remember { mutableStateOf(restorePendingPayment) }
    val paymentDestination = remember(accountUid, paymentReturnRequest) {
        if (paymentReturnRequest == null) null else accountUid?.let(pendingPaymentOrigin)?.destinationForPayment()
    }
    LaunchedEffect(accountUid, paymentReturnRequest) {
        val uid = accountUid ?: return@LaunchedEffect
        val shouldOpenPayment = shouldRestorePayment || paymentReturnRequest != null
        shouldRestorePayment = false
        val origin = if (shouldOpenPayment) pendingPaymentOrigin(uid) else null
        if (origin == null) paymentReturnRequest?.let(onPaymentReturnHandled)
        else openPaymentOrigin(origin)
    }

    LaunchedEffect(openPlayerTrigger) {
        if (openPlayerTrigger > 0 && currentRoute != AppDestination.Player.route) {
            navController.navigate(AppDestination.Player.route) {
                launchSingleTop = true
            }
        }
    }

    var discoverRecognitionTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(widgetNavigationRequest?.seq) {
        val req = widgetNavigationRequest ?: return@LaunchedEffect
        val targetRoute = when (req.destination) {
            WidgetDeepLinks.DEST_PLAYER -> AppDestination.Player.route
            WidgetDeepLinks.DEST_LYRICS -> AppDestination.Lyrics.route
            WidgetDeepLinks.DEST_DISCOVER -> AppDestination.Discover.route
            WidgetDeepLinks.DEST_RECOGNIZE -> {
                discoverRecognitionTrigger++
                AppDestination.Discover.route
            }
            WidgetDeepLinks.DEST_FRIENDS -> if (accountUid != null) {
                AppDestination.Friends.route
            } else {
                askGuestToSignIn(context.getString(R.string.nav_guest_friends_prompt))
                null
            }
            WidgetDeepLinks.DEST_LIBRARY -> AppDestination.Library.route
            WidgetDeepLinks.DEST_HOME -> AppDestination.Home.route
            WidgetDeepLinks.DEST_MUSIC_DNA -> AppDestination.MusicDna.route
            WidgetDeepLinks.DEST_AUTH -> AppDestination.Auth.route
            WidgetDeepLinks.DEST_PROFILE -> if (accountUid != null) {
                AppDestination.Profile.route
            } else {
                AppDestination.Auth.route
            }
            else -> null
        }
        if (targetRoute != null && currentRoute != targetRoute) {
            val isMainTabRoute = targetRoute in setOf(
                AppDestination.Home.route,
                AppDestination.Discover.route,
                AppDestination.Library.route,
                AppDestination.Friends.route
            )
            if (isMainTabRoute) {
                navigateToMainTab(navController, targetRoute)
            } else {
                navController.navigate(targetRoute) {
                    launchSingleTop = true
                }
            }
        }
        if (!req.noticeMessage.isNullOrBlank()) {
            snackbarHostState.showFeedback(req.noticeMessage)
        }
    }

    val navigateFromPush: (PushNavigationRequest) -> Unit = { req ->
        when {
            req.songId.isNotBlank() -> {
                playerViewModel.playSongById(req.songId)
                navController.navigate(AppDestination.Player.route) {
                    launchSingleTop = true
                }
            }
            req.albumId.isNotBlank() -> {
                navController.navigate(AppDestination.AlbumDetail.createRoute(req.albumId)) {
                    launchSingleTop = true
                }
            }
            req.artistId.isNotBlank() -> {
                navController.navigate(AppDestination.ArtistDetail.createRoute(req.artistId)) {
                    launchSingleTop = true
                }
            }
            req.playlistId.isNotBlank() -> {
                navController.navigate(AppDestination.PlaylistDetail.createRoute(req.playlistId)) {
                    launchSingleTop = true
                }
            }
            req.category == PushNotificationCategory.PREMIUM -> openPremium()
            req.category == PushNotificationCategory.ACCOUNT ||
                req.category == PushNotificationCategory.SECURITY -> {
                val target = if (accountUid != null) AppDestination.Profile.route else AppDestination.Auth.route
                navController.navigate(target) { launchSingleTop = true }
            }
            req.targetRoute.isNotBlank() -> {
                runCatching {
                    navController.navigate(req.targetRoute) { launchSingleTop = true }
                }
            }
            else -> {
                navController.navigate(AppDestination.Home.route) { launchSingleTop = true }
            }
        }
    }

    LaunchedEffect(accountUid, fcmTokenManager) {
        if (accountUid != null) {
            fcmTokenManager?.syncTokenForCurrentUser()
        }
    }

    LaunchedEffect(pushNavigationRequest?.seq) {
        val req = pushNavigationRequest ?: return@LaunchedEffect
        navigateFromPush(req)
    }

    LaunchedEffect(notificationManager) {
        notificationManager?.inAppEvents?.collect { banner ->
            val feedbackType = when (banner.category) {
                PushNotificationCategory.SECURITY -> FeedbackType.WARNING
                PushNotificationCategory.PREMIUM -> FeedbackType.SUCCESS
                else -> FeedbackType.INFO
            }
            val result = snackbarHostState.showFeedback(
                message = if (banner.body.isNotBlank()) "${banner.title}: ${banner.body}" else banner.title,
                type = feedbackType,
                actionLabel = context.getString(R.string.common_view)
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                navigateFromPush(banner)
            }
        }
    }

    LaunchedEffect(shareDeepLinkRequest?.seq) {
        val req = shareDeepLinkRequest ?: return@LaunchedEffect
        when (val link = req.target) {
            is ParsedShareLink.Playlist -> {
                navController.navigate(
                    AppDestination.PlaylistDetail.createRoute(
                        playlistId = link.playlistId,
                        isCollabInvite = link.isCollabInvite
                    )
                ) {
                    launchSingleTop = true
                }
            }
            is ParsedShareLink.Album -> {
                navController.navigate(AppDestination.AlbumDetail.createRoute(link.albumId)) {
                    launchSingleTop = true
                }
            }
            is ParsedShareLink.Artist -> {
                navController.navigate(AppDestination.ArtistDetail.createRoute(link.artistId)) {
                    launchSingleTop = true
                }
            }
            is ParsedShareLink.Song -> {
                playerViewModel.playSongById(link.songId)
                navController.navigate(AppDestination.Player.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(playerViewModel, isFullScreenPlayerRoute) {
        if (!isFullScreenPlayerRoute) {
            playerViewModel.events.collect { event ->
                when (event) {
                    is PlayerUiEvent.ShowMessage -> snackbarHostState.showFeedback(event.message)
                    is PlayerUiEvent.ShareSong -> {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, event.shareText)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_song_chooser)))
                    }
                }
            }
        }
    }

    var homeResetTrigger by remember { mutableIntStateOf(0) }
    var discoverResetTrigger by remember { mutableIntStateOf(0) }
    var libraryResetTrigger by remember { mutableIntStateOf(0) }
    var friendsResetTrigger by remember { mutableIntStateOf(0) }
    val selectedTab = remember(navBackStackEntry, currentRoute) {
        resolveSelectedTab(navController, currentRoute)
    }

    val openOfflineScreen = {
        navController.navigate(AppDestination.Offline.route) {
            launchSingleTop = true
        }
    }
     LaunchedEffect(playbackSnapshot.errorMessage, isFullScreenPlayerRoute) {
        val errorMsg = playbackSnapshot.errorMessage ?: return@LaunchedEffect
        if (!isFullScreenPlayerRoute) {
            snackbarHostState.showFeedback(errorMsg)
            playbackController.clearError()
        }
    }

    LaunchedEffect(playbackSnapshot.offlinePlaybackNotice) {
        if (playbackSnapshot.offlinePlaybackNotice == OfflinePlaybackNotice.NETWORK_REQUIRED) {
            snackbarHostState.showFeedback(songNeedsNetworkMessage)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !isFullScreenPlayerRoute,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxSize().background(Color(0xFF101311)),
        drawerContent = {
            UserSideDrawerSheet(
                user = sessionUser,
                onProfileClick = {
                    coroutineScope.launch { drawerState.close() }
                    if (sessionUser != null) {
                        navController.navigate(AppDestination.Profile.route) {
                            launchSingleTop = true
                        }
                    } else {
                        navController.navigate(AppDestination.Auth.route) {
                            launchSingleTop = true
                        }
                    }
                },
                onUpgradeClick = {
                    coroutineScope.launch { drawerState.close() }
                    navController.navigate(
                        if (sessionUser?.isPremium == true) AppDestination.PremiumManagement.route
                        else AppDestination.Premium.route
                    ) { launchSingleTop = true }
                },
                onSettingsClick = {
                    coroutineScope.launch { drawerState.close() }
                    navController.navigate(AppDestination.Settings.route) {
                        launchSingleTop = true
                    }
                }
            )
        }
    ) {
        val isHome = currentRoute == AppDestination.Home.route
        val backdrop = when {
            isHome -> Modifier.homeBackdrop()
            currentRoute == AppDestination.PremiumManagement.route -> Modifier.premiumManagementBackdrop()
            else -> Modifier.background(Color(0xFF101311))
        }
        SharedTransitionLayout(
            modifier = Modifier
                .fillMaxSize()
                .then(backdrop)
                .safeDrawingPadding()
        ) {
            PlayerDockLayout(overlay = isHome, content = {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
        if (!isFullScreenPlayerRoute) {
            SpotifyOfflineBanner(
                isOnline = playerUiState.isOnline,
                onOpenDownloads = openOfflineScreen
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CompositionLocalProvider(
                LocalSongPlaybackEnvironment provides SongPlaybackEnvironment(
                    isOnline = playerUiState.isOnline,
                    downloadedSongIds = playerUiState.downloadedSongIds,
                    offlinePlaybackAccess = playerUiState.offlinePlaybackAccess
                ),
                LocalSongPlaybackActions provides SongPlaybackActions(
                    onPermissionLocked = {
                        lockedSongNotice = playerUiState.offlinePlaybackAccess?.let(::offlinePlaybackNotice)
                            ?: OfflinePlaybackNotice.REAUTHENTICATE
                    },
                    onNeedsNetwork = {
                        coroutineScope.launch {
                            snackbarHostState.showFeedback(songNeedsNetworkMessage)
                        }
                    }
                )
            ) {
            NavHost(
                navController = navController,
                startDestination = AppDestination.Home.route,
                modifier = Modifier.fillMaxSize()
            ) {
                composable(AppDestination.Home.route) {
                    HomeScreen(
                        state = home.state,
                        onRetry = home::reload,
                        currentSongId = playbackSnapshot.currentSong?.id,
                        isPlaying = playbackSnapshot.isPlaying,
                        userAvatarUrl = sessionUser?.avatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        onPlaySong = { song ->
                            playerViewModel.playQueue(
                                songs = home.state.songs,
                                startSong = song,
                                sourceTitle = context.getString(R.string.nav_home)
                            )
                        },
                        onMoreClick = { song ->
                            selectedHomeSongForSheet = song
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        resetTrigger = homeResetTrigger,
                        onOpenOffline = openOfflineScreen,
                        onOpenMusicDna = {
                            navController.navigate(AppDestination.MusicDna.route) {
                                launchSingleTop = true
                            }
                        },
                        onAddToQueue = { song ->
                            val result = playbackController.enqueueSong(song)
                            coroutineScope.launch {
                                showQueueAddedSnackbar(context, snackbarHostState, song, result) {
                                    playbackController.removeLastFromQueueIfMatches(song.id)
                                }
                            }
                        }
                    )
                }

                composable(AppDestination.Discover.route) {
                    DiscoverScreen(
                        viewModel = discover(),
                        onPlaySong = { song, queue ->
                            playbackController.playSong(song, queue)
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        userAvatarUrl = sessionUser?.avatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        resetTrigger = discoverResetTrigger,
                        onOpenOffline = openOfflineScreen,
                        openRecognitionTrigger = discoverRecognitionTrigger,
                        onOpenPlayer = {
                            navController.navigate(AppDestination.Player.route) {
                                launchSingleTop = true
                            }
                        },
                        onAddToQueue = { song ->
                            val result = playbackController.enqueueSong(song)
                            coroutineScope.launch {
                                showQueueAddedSnackbar(context, snackbarHostState, song, result) {
                                    playbackController.removeLastFromQueueIfMatches(song.id)
                                }
                            }
                        }
                    )
                }

                composable(AppDestination.Library.route) {
                    LibraryScreen(
                        playbackSnapshot = playbackSnapshot,
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId)) {
                                launchSingleTop = true
                            }
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onOpenOffline = {
                            navController.navigate(AppDestination.Offline.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) {
                                launchSingleTop = true
                            }
                        },
                        onAvatarClick = openUserDrawer,
                        resetTrigger = libraryResetTrigger
                    )
                }

                composable(AppDestination.Friends.route) {
                    FriendsScreen(
                        userAvatarUrl = sessionUser?.avatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        resetTrigger = friendsResetTrigger
                    )
                }

                composable(AppDestination.Profile.route) {
                    ProfileRoute(
                        onBack = { navController.popBackStack() },
                        onOpenPlaylist = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onOpenSettings = {
                            navController.navigate(AppDestination.Settings.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenPersonalData = {
                            navController.navigate(AppDestination.PersonalData.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenMusicDna = {
                            navController.navigate(AppDestination.MusicDna.route) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(
                    route = AppDestination.PlaylistDetail.route,
                    arguments = listOf(
                        navArgument("playlistId") { type = NavType.StringType },
                        navArgument("collab") {
                            type = NavType.BoolType
                            defaultValue = false
                        }
                    )
                ) {
                    PlaylistDetailScreen(
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        }
                    )
                }

                composable(
                    route = AppDestination.AlbumDetail.route,
                    arguments = listOf(navArgument("albumId") { type = NavType.StringType })
                ) {
                    AlbumDetailScreen(
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        }
                    )
                }

                composable(
                    route = AppDestination.ArtistDetail.route,
                    arguments = listOf(navArgument("artistId") { type = NavType.StringType })
                ) {
                    ArtistDetailScreen(
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        }
                    )
                }

                composable(AppDestination.Premium.route) {
                    SubscriptionScreen(
                        accountId = accountUid,
                        paymentReturnRequest = paymentReturnRequest.takeIf { paymentDestination == AppDestination.Premium },
                        onPaymentReturnHandled = onPaymentReturnHandled,
                        onOpenOrderOrigin = openPaymentOrigin,
                        onBack = { navController.popBackStack() },
                        onSignIn = {
                            navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                        }
                    )
                }

                composable(AppDestination.PremiumManagement.route) {
                    PremiumManagementScreen(
                        accountId = accountUid,
                        isOnline = playerUiState.isOnline,
                        paymentReturnRequest = paymentReturnRequest.takeIf { paymentDestination == AppDestination.PremiumManagement },
                        onPaymentReturnHandled = onPaymentReturnHandled,
                        onOpenOrderOrigin = openPaymentOrigin,
                        onBack = { navController.popBackStack() },
                        onSignIn = {
                            navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                        }
                    )
                }

                composable(
                    route = AppDestination.Player.route,
                    enterTransition = { fadeIn(tween(320)) },
                    exitTransition = { fadeOut(tween(260)) },
                    popEnterTransition = { fadeIn(tween(320)) },
                    popExitTransition = { fadeOut(tween(260)) }
                ) {
                    PlayerRoute(
                        viewModel = playerViewModel,
                        onCollapse = { navController.popBackStack() },
                        onOpenLyrics = {
                            navController.navigate(AppDestination.Lyrics.route) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onNavigateAlbum = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this
                    )
                }

                composable(AppDestination.Lyrics.route) {
                    KaraokeLyricsRoute(
                        viewModel = playerViewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppDestination.Auth.route) {
                    AuthRoute(
                        onBack = { navController.popBackStack() },
                        onAuthSuccess = { displayName, email ->
                            pendingAuthMessage = if (email.isBlank()) {
                                context.getString(R.string.nav_auth_guest_mode, displayName)
                            } else {
                                context.getString(R.string.nav_auth_signed_in, displayName, email)
                            }
                            if (navController.currentDestination?.route == AppDestination.Auth.route) {
                                navController.popBackStack()
                            }
                        }
                    )
                }

                composable(AppDestination.Offline.route) {
                    OfflineRoute(
                        onBack = { navController.popBackStack() },
                        onOpenPremiumManagement = {
                            navController.navigate(AppDestination.PremiumManagement.route) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(AppDestination.MusicDna.route) {
                    MusicDnaStoryRoute(
                        onBack = { navController.popBackStack() },
                        onOpenArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onPlaySong = { song, queue ->
                            playerViewModel.playQueue(
                                songs = queue,
                                startSong = song,
                                sourceTitle = context.getString(R.string.nav_source_music_dna)
                            )
                        },
                        onExploreMusic = {
                            navController.popBackStack(AppDestination.Home.route, inclusive = false)
                        }
                    )
                }

                composable(AppDestination.Settings.route) {
                    SettingsRoute(
                        onBack = { navController.popBackStack() },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                        },
                        onOpenPersonalData = {
                            if (accountUid == null) {
                                askGuestToSignIn(context.getString(R.string.nav_guest_personal_data_prompt))
                            } else {
                                navController.navigate(AppDestination.PersonalData.route) { launchSingleTop = true }
                            }
                        }
                    )
                }

                composable(AppDestination.PersonalData.route) {
                    PersonalDataRoute(
                        onBack = { navController.popBackStack() },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) {
                                launchSingleTop = true
                            }
                        },
                        onAccountDeletedDone = {
                            navController.navigate(AppDestination.Auth.route) {
                                popUpTo(navController.graph.startDestinationId) {
                                    inclusive = false
                                }
                                launchSingleTop = true
                            }
                        }
                    )
                }
            }
            }

            if (!isFullScreenPlayerRoute) {
                GrandSoniqSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (isHome) {
                            if (playbackSnapshot.currentSong != null) 142.dp else 74.dp
                        } else 8.dp)
                )
            }
        }
                }
            }, dock = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
        var lastMiniPlayerSong by remember { mutableStateOf(playbackSnapshot.currentSong) }
        if (playbackSnapshot.currentSong != null) {
            lastMiniPlayerSong = playbackSnapshot.currentSong
        }

        AnimatedVisibility(
            visible = !isFullScreenPlayerRoute &&
                currentRoute != AppDestination.Premium.route &&
                playbackSnapshot.currentSong != null,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(220))
        ) {
            lastMiniPlayerSong?.let { activeSong ->
                MiniPlayerBar(
                    song = activeSong,
                    homeStyle = isHome,
                    isPlaying = playbackSnapshot.isPlaying,
                    progress = playbackSnapshot.progress,
                    onTogglePlayPause = playbackController::togglePlayPause,
                    onNext = playbackController::skipNext,
                    onPrevious = playbackController::skipPrevious,
                    onDismiss = playbackController::stopPlayback,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this,
                    onClick = {
                        navController.navigate(AppDestination.Player.route) {
                            launchSingleTop = true
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = !isFullScreenPlayerRoute && currentRoute != AppDestination.Premium.route,
            enter = expandVertically(tween(280)) + fadeIn(tween(240)),
            exit = shrinkVertically(tween(240)) + fadeOut(tween(180))
        ) {
            GrandSoniqBottomBar(
                selectedTab = selectedTab,
                enabledTabs = AvailableTabs,
                homeStyle = isHome,
                onTabSelected = { tab ->
                    if (tab == MainTab.Friends && accountUid == null) {
                        askGuestToSignIn(context.getString(R.string.nav_guest_friends_prompt))
                        return@GrandSoniqBottomBar
                    }
                    val targetRoute = tab.route()
                    if (currentRoute == targetRoute) {
                        when (tab) {
                            MainTab.Home -> homeResetTrigger++
                            MainTab.Discover -> discoverResetTrigger++
                            MainTab.Library -> libraryResetTrigger++
                            MainTab.Friends -> friendsResetTrigger++
                        }
                    } else {
                        navigateToMainTab(navController, targetRoute)
                    }
                }
            )
        }
                }
            })
        }
    }

    lockedSongNotice?.let { notice ->
        val messageId = when (notice) {
            OfflinePlaybackNotice.NOT_SIGNED_IN -> R.string.offline_notice_not_signed_in
            OfflinePlaybackNotice.REAUTHENTICATE -> R.string.offline_notice_reauthenticate
            OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED -> R.string.offline_notice_premium_may_expire
            OfflinePlaybackNotice.PREMIUM_EXPIRED -> R.string.offline_notice_premium_expired
            OfflinePlaybackNotice.NETWORK_REQUIRED -> R.string.song_needs_network
            OfflinePlaybackNotice.STREAM_UNAVAILABLE -> R.string.offline_notice_stream_unavailable
        }
        AlertDialog(
            onDismissRequest = { lockedSongNotice = null },
            title = { Text(stringResource(R.string.offline_locked_dialog_title)) },
            text = { Text(stringResource(messageId)) },
            confirmButton = {
                TextButton(onClick = {
                    lockedSongNotice = null
                    if (notice == OfflinePlaybackNotice.PREMIUM_EXPIRED) openPremium()
                }) {
                    Text(
                        stringResource(
                            if (notice == OfflinePlaybackNotice.PREMIUM_EXPIRED) R.string.offline_renew_premium
                            else R.string.common_close
                        )
                    )
                }
            }
        )
    }

    selectedHomeSongForSheet?.let { sheetSong ->
        val isSheetSongDownloaded = sheetSong.id in playerUiState.downloadedSongIds
        val isSheetSongDownloading = sheetSong.id in playerUiState.downloadingSongIds
        SongMenuSheet(
            song = sheetSong,
            isFavorite = sheetSong.id in playerUiState.favoriteSongIds,
            isDownloaded = isSheetSongDownloaded,
            isDownloading = isSheetSongDownloading,
            onDismiss = { selectedHomeSongForSheet = null },
            onToggleFavorite = {
                playerViewModel.toggleFavorite(sheetSong)
                selectedHomeSongForSheet = null
            },
            onAddToPlaylist = {
                selectedHomeSongForSheet = null
                playerViewModel.loadUserPlaylists()
                songForPlaylistDialog = sheetSong
            },
            onPlayNext = {
                playerViewModel.playNextInQueue(sheetSong)
                selectedHomeSongForSheet = null
            },
            onAddToQueue = {
                playerViewModel.addToQueue(sheetSong)
                selectedHomeSongForSheet = null
            },
            onDownloadClick = {
                selectedHomeSongForSheet = null
                if (isSheetSongDownloaded) {
                    playerViewModel.deleteDownloadedSong(sheetSong)
                } else {
                    playerViewModel.downloadSong(sheetSong)
                }
            },
            onOpenArtistById = if (sheetSong.resolvedArtistIds().isNotEmpty()) {
                { artistId ->
                    selectedHomeSongForSheet = null
                    navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                }
            } else {
                null
            },
            onOpenAlbum = if (sheetSong.albumId.isNotBlank()) {
                {
                    selectedHomeSongForSheet = null
                    navController.navigate(AppDestination.AlbumDetail.createRoute(sheetSong.albumId))
                }
            } else {
                null
            },
            onShare = {
                selectedHomeSongForSheet = null
                playerViewModel.shareSong(sheetSong)
            },
            onShowSongInfo = {
                selectedHomeSongForSheet = null
                songForInfoDialog = sheetSong
            }
        )
    }

    songForPlaylistDialog?.let { dialogSong ->
        AddToPlaylistDialog(
            song = dialogSong,
            playlists = playerUiState.userPlaylists,
            isLoading = playerUiState.isLoadingPlaylists,
            onSelectPlaylist = { playlist ->
                playerViewModel.addSongToPlaylist(playlist, dialogSong)
                songForPlaylistDialog = null
            },
            onDismiss = { songForPlaylistDialog = null }
        )
    }

    songForInfoDialog?.let { infoSong ->
        SongInfoDialog(
            song = infoSong,
            currentQuality = playerUiState.audioQuality,
            onDismiss = { songForInfoDialog = null }
        )
    }

    if (showGovernanceConsole) {
        GovernanceConsoleDialog(
            user = sessionUser,
            tierConfig = tierConfig,
            governanceService = authViewModel.governanceService,
            onDismiss = { showGovernanceConsole = false }
        )
    }

    activePermissionDenial?.let { denial ->
        PermissionDeniedDialog(
            denial = denial,
            onDismiss = { activePermissionDenial = null },
            onOpenAuth = {
                navController.navigate(AppDestination.Auth.route) {
                    launchSingleTop = true
                }
            },
            onOpenPremium = openPremium
        )
    }
}

private fun MainTab.route(): String = when (this) {
    MainTab.Home -> AppDestination.Home.route
    MainTab.Discover -> AppDestination.Discover.route
    MainTab.Library -> AppDestination.Library.route
    MainTab.Friends -> AppDestination.Friends.route
}

private fun hasRouteOnBackStack(navController: NavController, route: String): Boolean =
    runCatching {
        navController.getBackStackEntry(route)
        true
    }.getOrDefault(false)

private fun resolveSelectedTab(
    navController: NavController,
    currentRoute: String?
): MainTab = when {
    currentRoute == AppDestination.Home.route -> MainTab.Home
    currentRoute == AppDestination.Discover.route -> MainTab.Discover
    currentRoute == AppDestination.Friends.route -> MainTab.Friends
    currentRoute == AppDestination.Library.route ||
        currentRoute == AppDestination.Offline.route -> MainTab.Library
    hasRouteOnBackStack(navController, AppDestination.Library.route) -> MainTab.Library
    hasRouteOnBackStack(navController, AppDestination.Discover.route) -> MainTab.Discover
    hasRouteOnBackStack(navController, AppDestination.Friends.route) -> MainTab.Friends
    else -> MainTab.Home
}

private fun navigateToMainTab(
    navController: NavController,
    targetRoute: String
) {
    if (navController.currentDestination?.route == targetRoute) return

    // Pop thẳng về startDestination (Home), không dùng saveState/restoreState để tránh
    // NavController lưu PlaylistDetail/AlbumDetail vào backStackMap[Home] rồi restore đè lại.
    if (targetRoute == AppDestination.Home.route) {
        val poppedToHome = navController.popBackStack(AppDestination.Home.route, inclusive = false)
        if (!poppedToHome) {
            navController.navigate(AppDestination.Home.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    inclusive = false
                }
                launchSingleTop = true
            }
        }
        return
    }

    // Nếu tab đích đã nằm sẵn trên back stack (vd: mở detail từ Library/Discover), pop thẳng về tab đó.
    if (navController.popBackStack(targetRoute, inclusive = false)) {
        return
    }

    val hasActiveSecondaryTab =
        hasRouteOnBackStack(navController, AppDestination.Discover.route) ||
            hasRouteOnBackStack(navController, AppDestination.Library.route) ||
            hasRouteOnBackStack(navController, AppDestination.Friends.route)

    navController.navigate(targetRoute) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = hasActiveSecondaryTab
        }
        launchSingleTop = true
        restoreState = true
    }
}

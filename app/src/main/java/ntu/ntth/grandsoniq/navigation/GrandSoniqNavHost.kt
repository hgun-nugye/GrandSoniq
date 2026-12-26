package ntu.ntth.grandsoniq.navigation

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.ShareDeepLinkRequest
import ntu.ntth.grandsoniq.WidgetNavigationRequest
import ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.auth.hasEffectivePremium
import ntu.ntth.grandsoniq.core.auth.offlinePlaybackNotice
import ntu.ntth.grandsoniq.core.common.ParsedShareLink
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.notifications.FcmTokenManager
import ntu.ntth.grandsoniq.core.notifications.GrandSoniqNotificationManager
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.ui.FeedbackType
import ntu.ntth.grandsoniq.core.ui.GrandSoniqBottomBar
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.LocalSongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.MainTab
import ntu.ntth.grandsoniq.core.ui.MiniPlayerBar
import ntu.ntth.grandsoniq.core.ui.PlayerDockLayout
import ntu.ntth.grandsoniq.core.ui.SongPlaybackActions
import ntu.ntth.grandsoniq.core.ui.SongPlaybackEnvironment
import ntu.ntth.grandsoniq.core.ui.SpotifyOfflineBanner
import ntu.ntth.grandsoniq.core.ui.UserSideDrawerSheet
import ntu.ntth.grandsoniq.core.ui.browseBackdrop
import ntu.ntth.grandsoniq.core.ui.homeBackdrop
import ntu.ntth.grandsoniq.core.ui.rememberCoverColor
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.ui.showQueueAddedSnackbar
import ntu.ntth.grandsoniq.core.ui.tabStatusBarBackground
import ntu.ntth.grandsoniq.feature.auth.data.PaymentOrigin
import ntu.ntth.grandsoniq.feature.aiplaylist.ui.AiPlaylistRoute
import ntu.ntth.grandsoniq.feature.auth.ui.AuthRoute
import ntu.ntth.grandsoniq.feature.auth.ui.PermissionDeniedDialog
import ntu.ntth.grandsoniq.feature.auth.ui.ChangeEmailRoute
import ntu.ntth.grandsoniq.feature.auth.ui.PersonalInfoRoute
import ntu.ntth.grandsoniq.feature.auth.ui.PremiumManagementScreen
import ntu.ntth.grandsoniq.feature.auth.ui.ProfileRoute
import ntu.ntth.grandsoniq.feature.auth.ui.ProfileSheetOverlay
import ntu.ntth.grandsoniq.feature.auth.ui.HiddenListNotice
import ntu.ntth.grandsoniq.feature.auth.ui.followListTitle
import ntu.ntth.grandsoniq.feature.social.viewmodel.SocialViewModel
import ntu.ntth.grandsoniq.feature.auth.ui.SubscriptionScreen
import ntu.ntth.grandsoniq.feature.auth.ui.premiumManagementBackdrop
import ntu.ntth.grandsoniq.feature.auth.ui.profileSheetBackdrop
import ntu.ntth.grandsoniq.feature.auth.viewmodel.AuthViewModel
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileViewModel
import ntu.ntth.grandsoniq.feature.discover.ui.AlbumDetailScreen
import ntu.ntth.grandsoniq.feature.discover.ui.BannerDetailRoute
import ntu.ntth.grandsoniq.feature.discover.ui.ArtistDetailScreen
import ntu.ntth.grandsoniq.feature.discover.ui.DiscoverScreen
import ntu.ntth.grandsoniq.feature.discover.ui.HomeScreen
import ntu.ntth.grandsoniq.feature.discover.ui.MusicDnaStoryRoute
import ntu.ntth.grandsoniq.feature.discover.ui.PublisherDetailScreen
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverViewModel
import ntu.ntth.grandsoniq.feature.discover.viewmodel.HomeViewModel
import ntu.ntth.grandsoniq.feature.governance.ui.GovernanceScreen
import ntu.ntth.grandsoniq.feature.library.ui.LibraryScreen
import ntu.ntth.grandsoniq.feature.library.ui.PlaylistDetailScreen
import ntu.ntth.grandsoniq.feature.library.viewmodel.LibraryViewModel
import ntu.ntth.grandsoniq.feature.media.ui.KaraokeLyricsRoute
import ntu.ntth.grandsoniq.feature.notifications.ui.NotificationsRoute
import ntu.ntth.grandsoniq.feature.notifications.viewmodel.NotificationsViewModel
import ntu.ntth.grandsoniq.feature.offline.ui.OfflineRoute
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import ntu.ntth.grandsoniq.feature.player.ui.PlaylistPickerSheet
import ntu.ntth.grandsoniq.feature.player.ui.PlayerRoute
import ntu.ntth.grandsoniq.feature.player.ui.SongArtistsBottomSheet
import ntu.ntth.grandsoniq.feature.player.ui.SongInfoDialog
import ntu.ntth.grandsoniq.feature.player.ui.SongMenuRequest
import ntu.ntth.grandsoniq.feature.player.ui.SongMenuSheet
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerUiEvent
import ntu.ntth.grandsoniq.feature.player.viewmodel.PlayerViewModel
import ntu.ntth.grandsoniq.feature.privacy.ui.PersonalDataRoute
import ntu.ntth.grandsoniq.feature.settings.ui.SettingsRoute
import ntu.ntth.grandsoniq.feature.settings.ui.WidgetManagerRoute
import ntu.ntth.grandsoniq.feature.social.ui.FriendsScreen
import ntu.ntth.grandsoniq.feature.social.ui.FollowListsRoute
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardMode
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardShareRenderer
import ntu.ntth.grandsoniq.feature.social.ui.LyricCardShareSheet
import ntu.ntth.grandsoniq.integration.widget.WidgetDeepLinks
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.CatalogDetailDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

private val AvailableTabs = MainTab.entries.filterNot { it == MainTab.Profile }.toSet()
private const val ProfileOriginTab = "profile_origin_tab"

private val ListenerProtectedRoutes = setOf(
    AppDestination.Home.route,
    AppDestination.Discover.route,
    AppDestination.Library.route,
    AppDestination.Friends.route,
    AppDestination.PlaylistDetail.route,
    AppDestination.AlbumDetail.route,
    AppDestination.ArtistDetail.route,
    AppDestination.PublisherDetail.route,
    AppDestination.Premium.route,
    AppDestination.PremiumManagement.route,
    AppDestination.Player.route,
    AppDestination.Lyrics.route,
    AppDestination.Offline.route,
    AppDestination.MusicDna.route,
    AppDestination.AiPlaylist.route,
    AppDestination.Widgets.route,
    AppDestination.PersonalData.route,
    AppDestination.FollowLists.route,
    AppDestination.UserProfile.route
)

private val AdminBlockedListenerRoutes = ListenerProtectedRoutes - setOf(
    AppDestination.Discover.route,
    AppDestination.ArtistDetail.route,
    AppDestination.AlbumDetail.route,
    AppDestination.PlaylistDetail.route,
    AppDestination.PublisherDetail.route
)

private val PublisherBlockedListenerRoutes = setOf(
    AppDestination.Library.route,
    AppDestination.Friends.route,
    AppDestination.Premium.route,
    AppDestination.PremiumManagement.route,
    AppDestination.Offline.route,
    AppDestination.MusicDna.route,
    AppDestination.AiPlaylist.route,
    AppDestination.Widgets.route,
    AppDestination.PersonalData.route
)

private val EditorBlockedRoutes = setOf(
    AppDestination.Library.route,
    AppDestination.Friends.route,
    AppDestination.FollowLists.route,
    AppDestination.UserProfile.route,
    AppDestination.Premium.route,
    AppDestination.PremiumManagement.route,
    AppDestination.MusicDna.route,
    AppDestination.AiPlaylist.route,
    AppDestination.Widgets.route
)

private val ArtistBlockedRoutes = setOf(
    AppDestination.Library.route,
    AppDestination.Friends.route,
    AppDestination.Premium.route,
    AppDestination.PremiumManagement.route,
    AppDestination.MusicDna.route,
    AppDestination.AiPlaylist.route,
    AppDestination.Widgets.route
)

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
    authViewModel: AuthViewModel = hiltViewModel(),
    notificationsViewModel: NotificationsViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val playbackSnapshot by playbackController.snapshot.collectAsStateWithLifecycle()
    val playerUiState by playerViewModel.uiState.collectAsStateWithLifecycle()
    val inspectedCredits by playerViewModel.inspectedCredits.collectAsStateWithLifecycle()
    val inspectedSongInfo by playerViewModel.inspectedSongInfo.collectAsStateWithLifecycle()
    val observedUser by authViewModel.currentUser.collectAsStateWithLifecycle()
    val sessionUser = observedUser?.takeIf { it.uid == accountUid }
    val accessSummary = remember(sessionUser) { PermissionChecker.summarize(sessionUser) }
    val isAdminWorkspace = accessSummary.workspaceMode == AppWorkspaceMode.ADMIN
    val isPublisherWorkspace = accessSummary.workspaceMode == AppWorkspaceMode.PUBLISHER
    val isEditorWorkspace = accessSummary.workspaceMode == AppWorkspaceMode.EDITOR
    val isStrictGovernanceWorkspace = accessSummary.isStrictGovernanceWorkspace
    val isRestrictedFromPersonalSocial = accessSummary.isRestrictedFromPersonalSocial
    val isArtistRestrictedFromFriendsAndLiveJam = accessSummary.isArtistRestrictedFromFriendsAndLiveJam
    val isRestrictedFromPersonalDiscoveryAndLibrary = accessSummary.isRestrictedFromPersonalDiscoveryAndLibrary
    val isPremiumRoleExempt = accessSummary.isPremiumRoleExempt
    fun openPremiumForAccount() {
        if (!isPremiumRoleExempt) {
            val route = if (sessionUser?.hasEffectivePremium() == true) AppDestination.PremiumManagement.route
            else AppDestination.Premium.route
            navController.navigate(route) { launchSingleTop = true }
        }
    }
    val tierConfig by authViewModel.tierConfig.collectAsStateWithLifecycle()
    val unreadNotificationCount by notificationsViewModel.unreadCount.collectAsStateWithLifecycle()
    val openNotificationsScreen: () -> Unit = {
        navController.navigate(AppDestination.Notifications.route) { launchSingleTop = true }
    }
    val openPremium = {
        if (!isPremiumRoleExempt) {
            navController.navigate(AppDestination.Premium.route) { launchSingleTop = true }
        }
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val songNeedsNetworkMessage = stringResource(R.string.song_needs_network)
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val openUserDrawer: () -> Unit = {
        coroutineScope.launch { drawerState.open() }
    }

    var songMenuRequest by remember { mutableStateOf<SongMenuRequest?>(null) }
    var songForPlaylistDialog by remember { mutableStateOf<Song?>(null) }
    var songForShareSheet by remember { mutableStateOf<Song?>(null) }
    var pendingAuthMessage by remember { mutableStateOf<String?>(null) }
    var activePermissionDenial by remember { mutableStateOf<PermissionCheckResult.Denied?>(null) }
    var lockedSongNotice by remember { mutableStateOf<OfflinePlaybackNotice?>(null) }
    var stopPlaybackOnPlayerBack by remember { mutableStateOf(false) }

    val askGuestToSignIn: (String) -> Unit = { message ->
        val next = PermissionCheckResult.Denied(
            reason = PermissionDenialReason.UNAUTHENTICATED_GUEST,
            message = message
        )
        if (activePermissionDenial != next) {
            songForPlaylistDialog = null
            playerViewModel.closeSongInfo()
            activePermissionDenial = next
        }
    }

    LaunchedEffect(authViewModel) {
        authViewModel.denialEvents.collect { denial ->
            if (activePermissionDenial != denial) {
                songForPlaylistDialog = null
                playerViewModel.closeSongInfo()
                activePermissionDenial = denial
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    val isFullScreenPlayerRoute =
        currentRoute == AppDestination.FollowLists.route ||
            currentRoute == AppDestination.Player.route ||
            currentRoute == AppDestination.Lyrics.route ||
            currentRoute == AppDestination.Auth.route ||
            currentRoute == AppDestination.Settings.route ||
            currentRoute == AppDestination.Widgets.route ||
            currentRoute == AppDestination.Governance.route ||
            currentRoute == AppDestination.Forbidden.route ||
            currentRoute == AppDestination.PersonalData.route ||
            currentRoute == AppDestination.PersonalInfo.route ||
            currentRoute == AppDestination.ChangeEmail.route ||
            currentRoute == AppDestination.PremiumManagement.route ||
            currentRoute == AppDestination.MusicDna.route ||
            currentRoute == AppDestination.AiPlaylist.route ||
            currentRoute == AppDestination.BannerDetail.route ||
            currentRoute == AppDestination.Notifications.route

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

    var previousAccountUid by remember { mutableStateOf(accountUid) }
    LaunchedEffect(accountUid) {
        if (previousAccountUid != null && previousAccountUid != accountUid) {
            playbackController.stopPlayback()
        }
        previousAccountUid = accountUid
    }

    LaunchedEffect(
        isAdminWorkspace,
        isPublisherWorkspace,
        isEditorWorkspace,
        isRestrictedFromPersonalSocial,
        isArtistRestrictedFromFriendsAndLiveJam,
        isRestrictedFromPersonalDiscoveryAndLibrary,
        currentRoute,
        sessionUser?.uid
    ) {
        if (currentRoute == AppDestination.Forbidden.route) return@LaunchedEffect
        if (isAdminWorkspace) {
            playbackController.stopPlayback()
            if (currentRoute == null || currentRoute == AppDestination.Home.route) {
                navController.navigate(AppDestination.Governance.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            } else if (currentRoute in AdminBlockedListenerRoutes) {
                navController.navigate(AppDestination.Forbidden.route) {
                    launchSingleTop = true
                }
            }
        } else if (isPublisherWorkspace) {
            if (currentRoute in PublisherBlockedListenerRoutes) {
                navController.navigate(AppDestination.Forbidden.route) {
                    launchSingleTop = true
                }
            }
        } else if (isEditorWorkspace || isRestrictedFromPersonalSocial) {
            if (currentRoute in EditorBlockedRoutes) {
                navController.navigate(AppDestination.Forbidden.route) {
                    launchSingleTop = true
                }
            }
        } else if (isArtistRestrictedFromFriendsAndLiveJam && currentRoute in ArtistBlockedRoutes) {
            navController.navigate(AppDestination.Forbidden.route) {
                launchSingleTop = true
            }
        } else if (accountUid == null && currentRoute == AppDestination.Governance.route) {
            navController.navigate(AppDestination.Forbidden.route) {
                launchSingleTop = true
            }
        } else if (sessionUser != null && accessSummary.adminRoles.isEmpty() && currentRoute == AppDestination.Governance.route) {
            navController.navigate(AppDestination.Forbidden.route) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(openPlayerTrigger) {
        if (openPlayerTrigger > 0 && !isAdminWorkspace && currentRoute != AppDestination.Player.route) {
            navController.navigate(AppDestination.Player.route) {
                launchSingleTop = true
            }
        }
    }

    var discoverRecognitionTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(widgetNavigationRequest?.seq) {
        val req = widgetNavigationRequest ?: return@LaunchedEffect
        if (isAdminWorkspace) {
            navController.navigate(AppDestination.Governance.route) { launchSingleTop = true }
            return@LaunchedEffect
        }
        val targetRoute = if (isPublisherWorkspace) {
            when (req.destination) {
                WidgetDeepLinks.DEST_PLAYER -> AppDestination.Player.route
                WidgetDeepLinks.DEST_LYRICS -> AppDestination.Lyrics.route
                WidgetDeepLinks.DEST_PROFILE -> if (accountUid != null) AppDestination.Profile.route else AppDestination.Auth.route
                else -> AppDestination.Governance.route
            }
        } else when (req.destination) {
            WidgetDeepLinks.DEST_PLAYER -> AppDestination.Player.route
            WidgetDeepLinks.DEST_LYRICS -> AppDestination.Lyrics.route
            WidgetDeepLinks.DEST_DISCOVER -> AppDestination.Discover.route
            WidgetDeepLinks.DEST_RECOGNIZE -> {
                discoverRecognitionTrigger++
                AppDestination.Discover.route
            }
            WidgetDeepLinks.DEST_FRIENDS -> when {
                isArtistRestrictedFromFriendsAndLiveJam -> {
                    activePermissionDenial = PermissionCheckResult.Denied(
                        reason = PermissionDenialReason.INSUFFICIENT_ROLE,
                        message = resources.getString(R.string.denial_msg_artist_no_friends_livejam),
                        allowUpgradeAction = false
                    )
                    AppDestination.Home.route
                }
                accountUid != null -> AppDestination.Friends.route
                else -> {
                    askGuestToSignIn(resources.getString(R.string.nav_guest_friends_prompt))
                    null
                }
            }
            WidgetDeepLinks.DEST_LIBRARY -> if (isRestrictedFromPersonalDiscoveryAndLibrary) AppDestination.Home.route else AppDestination.Library.route
            WidgetDeepLinks.DEST_HOME -> AppDestination.Home.route
            WidgetDeepLinks.DEST_MUSIC_DNA -> if (isRestrictedFromPersonalDiscoveryAndLibrary) AppDestination.Home.route else AppDestination.MusicDna.route
            WidgetDeepLinks.DEST_WIDGETS -> if (isRestrictedFromPersonalDiscoveryAndLibrary) AppDestination.Home.route else AppDestination.Widgets.route
            WidgetDeepLinks.DEST_AUTH -> AppDestination.Auth.route
            WidgetDeepLinks.DEST_PROFILE -> if (accountUid != null) {
                AppDestination.Profile.route
            } else {
                AppDestination.Auth.route
            }
            else -> null
        }
        if (targetRoute == AppDestination.Profile.route && currentRoute == targetRoute) {
            navController.clearProfileOrigin()
        } else if (targetRoute != null && currentRoute != targetRoute) {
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

    var pendingLiveJamRoomId by remember { mutableStateOf<String?>(null) }

    val navigateFromPush: (PushNavigationRequest) -> Unit = { req ->
        val route = req.targetRoute.trim()
        if (isAdminWorkspace) {
            val governanceAllowedTarget = when {
                route == AppDestination.Governance.route -> AppDestination.Governance.route
                route == AppDestination.Settings.route -> AppDestination.Settings.route
                route == AppDestination.Profile.route -> AppDestination.Profile.route
                else -> AppDestination.Governance.route
            }
            navController.navigate(governanceAllowedTarget) { launchSingleTop = true }
        } else if (isPublisherWorkspace &&
            (route.startsWith("livejam/") || route in PublisherBlockedListenerRoutes) &&
            req.songId.isBlank()
        ) {
            navController.navigate(AppDestination.Governance.route) { launchSingleTop = true }
        } else if ((isEditorWorkspace || isRestrictedFromPersonalSocial) &&
            route in EditorBlockedRoutes &&
            req.songId.isBlank()
        ) {
            navController.navigate(AppDestination.Home.route) { launchSingleTop = true }
        } else if (isArtistRestrictedFromFriendsAndLiveJam &&
            route in ArtistBlockedRoutes &&
            req.songId.isBlank()
        ) {
            navController.navigate(AppDestination.Home.route) { launchSingleTop = true }
        } else when {
            route.startsWith("livejam/") -> {
                if (isArtistRestrictedFromFriendsAndLiveJam) {
                    activePermissionDenial = PermissionCheckResult.Denied(
                        reason = PermissionDenialReason.INSUFFICIENT_ROLE,
                        message = resources.getString(R.string.denial_msg_artist_no_friends_livejam),
                        allowUpgradeAction = false
                    )
                } else {
                    val roomId = route.removePrefix("livejam/").trim()
                    if (roomId.isNotBlank()) {
                        pendingLiveJamRoomId = roomId
                    }
                    if (accountUid != null) {
                        navigateToMainTab(navController, AppDestination.Friends.route)
                    } else {
                        askGuestToSignIn(resources.getString(R.string.nav_guest_friends_prompt))
                    }
                }
            }
            route.startsWith("user-profile/") -> {
                val targetUid = route.removePrefix("user-profile/").trim()
                if (targetUid.isNotBlank()) {
                    val dest = if (targetUid == accountUid) {
                        AppDestination.Profile.route
                    } else {
                        AppDestination.UserProfile.createRoute(targetUid)
                    }
                    navController.navigate(dest) { launchSingleTop = true }
                    if (dest == AppDestination.Profile.route) navController.clearProfileOrigin()
                }
            }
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
            route.isNotBlank() -> {
                runCatching {
                    navController.navigate(route) { launchSingleTop = true }
                    if (route == AppDestination.Profile.route) navController.clearProfileOrigin()
                }
            }
            req.category == PushNotificationCategory.SOCIAL -> {
                if (req.actorUid.isNotBlank()) {
                    val dest = if (req.actorUid == accountUid) {
                        AppDestination.Profile.route
                    } else {
                        AppDestination.UserProfile.createRoute(req.actorUid)
                    }
                    navController.navigate(dest) { launchSingleTop = true }
                    if (dest == AppDestination.Profile.route) navController.clearProfileOrigin()
                } else if (accountUid != null) {
                    navigateToMainTab(navController, AppDestination.Friends.route)
                } else {
                    askGuestToSignIn(resources.getString(R.string.nav_guest_friends_prompt))
                }
            }
            req.category == PushNotificationCategory.PREMIUM -> openPremium()
            req.category == PushNotificationCategory.ACCOUNT ||
                req.category == PushNotificationCategory.SECURITY -> {
                val target = if (accountUid != null) AppDestination.Profile.route else AppDestination.Auth.route
                navController.navigate(target) { launchSingleTop = true }
                if (target == AppDestination.Profile.route) navController.clearProfileOrigin()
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
        if (accountUid != null && req.notificationId.isNotBlank()) {
            notificationsViewModel.markAsReadByDedupKey(req.notificationId)
        }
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
                actionLabel = resources.getString(R.string.common_view)
            )
            if (result == SnackbarResult.ActionPerformed) {
                if (accountUid != null && banner.notificationId.isNotBlank()) {
                    notificationsViewModel.markAsReadByDedupKey(banner.notificationId)
                }
                navigateFromPush(banner)
            }
        }
    }

    LaunchedEffect(shareDeepLinkRequest?.seq) {
        val req = shareDeepLinkRequest ?: return@LaunchedEffect
        if (isAdminWorkspace) {
            navController.navigate(AppDestination.Governance.route) { launchSingleTop = true }
            return@LaunchedEffect
        }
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
                        context.startActivity(Intent.createChooser(shareIntent, resources.getString(R.string.share_song_chooser)))
                    }
                }
            }
        }
    }

    var homeResetTrigger by remember { mutableIntStateOf(0) }
    var discoverResetTrigger by remember { mutableIntStateOf(0) }
    var libraryResetTrigger by remember { mutableIntStateOf(0) }
    var friendsResetTrigger by remember { mutableIntStateOf(0) }
    val selectedTab = if (currentRoute == AppDestination.Profile.route) {
        if (isArtistRestrictedFromFriendsAndLiveJam || isPublisherWorkspace) {
            MainTab.Profile
        } else {
            val origin = navBackStackEntry?.savedStateHandle
                ?.getStateFlow<String?>(ProfileOriginTab, null)?.collectAsStateWithLifecycle()?.value
            AvailableTabs.firstOrNull { it.route() == origin }
        }
    } else {
        remember(navBackStackEntry, currentRoute) { resolveSelectedTab(navController, currentRoute) }
    }

    val openOfflineScreen = {
        if (!isStrictGovernanceWorkspace) {
            navController.navigate(AppDestination.Offline.route) {
                launchSingleTop = true
            }
        }
    }
    val openAiPlaylistScreen = {
        if (!isRestrictedFromPersonalDiscoveryAndLibrary && authViewModel.canOpenAiPlaylist()) {
            navController.navigate(AppDestination.AiPlaylist.route) {
                launchSingleTop = true
            }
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

    val profileEntry = navBackStackEntry?.takeIf { currentRoute == AppDestination.Profile.route }
    val profileViewModel = profileEntry?.let { hiltViewModel<ProfileViewModel>(it) }
    val profileSheet = profileViewModel?.profileSheet?.collectAsStateWithLifecycle()?.value
    val socialViewModel = navBackStackEntry?.takeIf {
        currentRoute == AppDestination.Friends.route || currentRoute == AppDestination.UserProfile.route
    }
        ?.let { hiltViewModel<SocialViewModel>(it) }
    val viewedFollowList = socialViewModel?.viewedFollowList?.collectAsStateWithLifecycle()?.value
    val showsProfileOverlay = profileSheet != null || viewedFollowList != null
    val profileHazeState = rememberHazeState()
    val openFollowLists: (String, String, Boolean) -> Unit = { uid, name, followers ->
        navController.navigate(AppDestination.FollowLists.createRoute(uid, name, followers))
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = (!isFullScreenPlayerRoute && !showsProfileOverlay) || drawerState.isOpen,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxSize().background(Color(0xFF101311)),
        drawerContent = {
            UserSideDrawerSheet(
                user = sessionUser,
                onProfileClick = {
                    coroutineScope.launch { drawerState.close() }
                    if (sessionUser != null) {
                        val fromRoute = navController.currentDestination?.route
                        if (fromRoute != AppDestination.Profile.route) {
                            val origin = mainTabForRoute(fromRoute)
                                ?: mainTabForRoute(navController.previousBackStackEntry?.destination?.route)
                            navController.navigate(AppDestination.Profile.route) { launchSingleTop = true }
                            navController.currentBackStackEntry?.savedStateHandle
                                ?.set(ProfileOriginTab, origin?.route())
                        }
                    } else {
                        navController.navigate(AppDestination.Auth.route) {
                            launchSingleTop = true
                        }
                    }
                },
                onUpgradeClick = {
                    coroutineScope.launch { drawerState.close() }
                    openPremiumForAccount()
                },
                onSettingsClick = {
                    coroutineScope.launch { drawerState.close() }
                    navController.navigate(AppDestination.Settings.route) {
                        launchSingleTop = true
                    }
                },
                onWidgetsClick = {
                    coroutineScope.launch { drawerState.close() }
                    navController.navigate(AppDestination.Widgets.route) {
                        launchSingleTop = true
                    }
                },
                onGovernanceClick = {
                    coroutineScope.launch { drawerState.close() }
                    navController.navigate(AppDestination.Governance.route) {
                        launchSingleTop = true
                    }
                }
            )
        }
    ) {
        val isMainTab = AvailableTabs.any { it.route() == currentRoute }
        val usesBrowsePalette = (isMainTab && currentRoute != AppDestination.Home.route) ||
            currentRoute == AppDestination.Offline.route ||
            currentRoute == AppDestination.AiPlaylist.route
        val isCatalogDetail = currentRoute == AppDestination.AlbumDetail.route ||
            currentRoute == AppDestination.ArtistDetail.route ||
            currentRoute == AppDestination.PublisherDetail.route
        val isPlaylistDetail = currentRoute == AppDestination.PlaylistDetail.route
        val usesOverlayDock = isMainTab || isCatalogDetail || profileEntry != null
        val backdrop = when {
            currentRoute == AppDestination.Home.route -> Modifier.homeBackdrop()
            currentRoute == AppDestination.FollowLists.route -> Modifier.background(HomeDesign.Background)
            usesBrowsePalette -> Modifier.browseBackdrop()
            isCatalogDetail -> Modifier.background(CatalogDetailDesign.Background)
            currentRoute == AppDestination.PremiumManagement.route -> Modifier.premiumManagementBackdrop()
            else -> Modifier.background(Color(0xFF101311))
        }
        SharedTransitionLayout(
            modifier = Modifier
                .fillMaxSize()
                .then(if (showsProfileOverlay) Modifier.profileSheetBackdrop(profileHazeState) else Modifier)
                .then(backdrop)
                .then(if (isMainTab) Modifier.tabStatusBarBackground() else Modifier)
                .then(
                    if (isPlaylistDetail || isCatalogDetail) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                        )
                    } else {
                        Modifier.safeDrawingPadding()
                    }
                )
        ) {
            PlayerDockLayout(overlay = usesOverlayDock, content = {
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
                        userAvatarUrl = sessionUser?.effectiveAvatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        unreadNotificationCount = unreadNotificationCount,
                        onNotificationsClick = openNotificationsScreen,
                        hidePremiumBanners = isPremiumRoleExempt,
                        onPlaySong = { song ->
                            playerViewModel.playSong(song = song)
                        },
                        onMoreClick = { song ->
                            songMenuRequest = SongMenuRequest(song)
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
                        onBannerClick = { banner ->
                            home.onBannerClick(
                                banner = banner,
                                onNavigatePlaylist = { playlistId ->
                                    navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                                },
                                onNavigateAlbum = { albumId ->
                                    navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                                },
                                onNavigateArtist = { artistId ->
                                    navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                                },
                                onPlaySong = { song ->
                                    playerViewModel.playSong(song = song)
                                },
                                onTargetUnavailable = { message ->
                                    coroutineScope.launch {
                                        snackbarHostState.showFeedback(message)
                                    }
                                },
                                onNavigatePremium = ::openPremiumForAccount,
                                onNavigateNews = { newsBanner ->
                                    navController.navigate(AppDestination.BannerDetail.createRoute(newsBanner.id)) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        },
                        onDismissNewsBanner = home::dismissNewsBanner,
                        resetTrigger = homeResetTrigger,
                        onOpenOffline = openOfflineScreen,
                        onOpenMusicDna = if (isRestrictedFromPersonalDiscoveryAndLibrary) {
                            null
                        } else {
                            {
                                navController.navigate(AppDestination.MusicDna.route) {
                                    launchSingleTop = true
                                }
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
                    val discoverVm = discover()
                    LaunchedEffect(
                        playerUiState.favoriteSongIds,
                        playbackSnapshot.currentSong,
                        playbackSnapshot.queue
                    ) {
                        discoverVm.syncFromPlayer(
                            playerFavoriteIds = playerUiState.favoriteSongIds,
                            knownSongs = listOfNotNull(playbackSnapshot.currentSong) + playbackSnapshot.queue
                        )
                    }
                    DiscoverScreen(
                        viewModel = discoverVm,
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
                        onPublisherClick = { publisherId ->
                            navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
                        },
                        userAvatarUrl = sessionUser?.effectiveAvatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        unreadNotificationCount = unreadNotificationCount,
                        onNotificationsClick = openNotificationsScreen,
                        resetTrigger = discoverResetTrigger,
                        onOpenOffline = openOfflineScreen,
                        onOpenAiPlaylist = if (isRestrictedFromPersonalDiscoveryAndLibrary) null else openAiPlaylistScreen,
                        openRecognitionTrigger = discoverRecognitionTrigger,
                        onQueueChart = { songs ->
                            val added = songs.count {
                                playbackController.enqueueSong(it) != QueueAddResult.ALREADY_IN_QUEUE
                            }
                            val message = if (added > 0) resources.getString(R.string.weekly_chart_queued, added)
                                else resources.getString(R.string.weekly_chart_in_queue)
                            coroutineScope.launch { snackbarHostState.showFeedback(message) }
                        },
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
                        },
                        onToggleFavorite = { song ->
                            playerViewModel.toggleFavorite(song)
                        }
                    )
                }

                composable(AppDestination.Library.route) {
                    val libraryViewModel: LibraryViewModel = hiltViewModel()
                    LaunchedEffect(
                        playerUiState.favoriteSongIds,
                        playbackSnapshot.currentSong,
                        playbackSnapshot.queue
                    ) {
                        libraryViewModel.syncFromPlayer(
                            playerFavoriteIds = playerUiState.favoriteSongIds,
                            knownSongs = listOfNotNull(playbackSnapshot.currentSong) + playbackSnapshot.queue
                        )
                    }
                    LibraryScreen(
                        viewModel = libraryViewModel,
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
                        onAddToQueue = { song ->
                            val result = playbackController.enqueueSong(song)
                            coroutineScope.launch {
                                showQueueAddedSnackbar(context, snackbarHostState, song, result) {
                                    playbackController.removeLastFromQueueIfMatches(song.id)
                                }
                            }
                        },
                        onSongMoreClick = { song ->
                            songMenuRequest = SongMenuRequest(song)
                        },
                        resetTrigger = libraryResetTrigger
                    )
                }

                composable(AppDestination.Friends.route) {
                    FriendsScreen(
                        userAvatarUrl = sessionUser?.effectiveAvatarUrl.orEmpty(),
                        onAvatarClick = openUserDrawer,
                        resetTrigger = friendsResetTrigger,
                        onOpenFollowList = openFollowLists,
                        pendingLiveJamRoomId = pendingLiveJamRoomId,
                        onPendingLiveJamHandled = { pendingLiveJamRoomId = null },
                        currentPlaybackSong = playbackSnapshot.currentSong,
                        isPlaybackPlaying = playbackSnapshot.isPlaying,
                        playbackPositionMs = playbackSnapshot.currentPositionMs,
                        playbackDurationMs = playbackSnapshot.durationMs,
                        playbackQueue = playbackSnapshot.queue,
                        unreadNotificationCount = unreadNotificationCount,
                        myUsername = sessionUser?.email?.substringBefore('@').orEmpty(),
                        onPlaySongById = playerViewModel::playSongById,
                        onPlaySongIds = playerViewModel::playSongIds,
                        onTogglePlayback = playerViewModel::togglePlayPause,
                        onSaveBlendPlaylist = playerViewModel::savePlaylistFromSongIds,
                        onResolveSongsByIds = playerViewModel::resolveSongsByIds,
                        onOpenOwnProfile = {
                            if (accountUid != null) {
                                navController.navigate(AppDestination.Profile.route) { launchSingleTop = true }
                            } else {
                                navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                            }
                        },
                        onOpenNotifications = openNotificationsScreen,
                        onOpenCollabPlaylists = {
                            navigateToMainTab(navController, AppDestination.Library.route)
                        },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onPublisherClick = { publisherId ->
                            navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        onPlayRecentSong = { song, songs ->
                            playerViewModel.playQueue(
                                songs = songs.ifEmpty { listOf(song) },
                                startSong = song,
                                sourceTitle = resources.getString(R.string.profile_recent_source)
                            )
                        }
                    )
                }

                composable(
                    route = AppDestination.UserProfile.route,
                    arguments = listOf(navArgument("uid") { type = NavType.StringType })
                ) { entry ->
                    FriendsScreen(
                        profileUid = entry.arguments?.getString("uid").orEmpty(),
                        onProfileBack = { navController.popBackStack() },
                        onOpenFollowList = openFollowLists,
                        showCollabActions = !isArtistRestrictedFromFriendsAndLiveJam,
                        currentPlaybackSong = playbackSnapshot.currentSong,
                        isPlaybackPlaying = playbackSnapshot.isPlaying,
                        playbackPositionMs = playbackSnapshot.currentPositionMs,
                        playbackDurationMs = playbackSnapshot.durationMs,
                        playbackQueue = playbackSnapshot.queue,
                        unreadNotificationCount = unreadNotificationCount,
                        myUsername = sessionUser?.email?.substringBefore('@').orEmpty(),
                        onPlaySongById = playerViewModel::playSongById,
                        onPlaySongIds = playerViewModel::playSongIds,
                        onTogglePlayback = playerViewModel::togglePlayPause,
                        onSaveBlendPlaylist = playerViewModel::savePlaylistFromSongIds,
                        onResolveSongsByIds = playerViewModel::resolveSongsByIds,
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onPublisherClick = { publisherId ->
                            navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
                        },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        onPlayRecentSong = { song, songs ->
                            playerViewModel.playQueue(
                                songs = songs.ifEmpty { listOf(song) },
                                startSong = song,
                                sourceTitle = resources.getString(R.string.profile_recent_source)
                            )
                        }
                    )
                }

                composable(
                    route = AppDestination.FollowLists.route,
                    arguments = listOf(
                        navArgument("uid") { type = NavType.StringType },
                        navArgument("followers") { type = NavType.BoolType },
                        navArgument("name") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) { entry ->
                    FollowListsRoute(
                        ownerUid = entry.arguments?.getString("uid").orEmpty(),
                        ownerName = entry.arguments?.getString("name").orEmpty(),
                        initialFollowers = entry.arguments?.getBoolean("followers") ?: true,
                        onBack = { navController.popBackStack() },
                        onOpenUser = { uid ->
                            val target = if (uid == accountUid) AppDestination.Profile.route
                            else AppDestination.UserProfile.createRoute(uid)
                            navController.navigate(target)
                        },
                        onOpenArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        }
                    )
                }

                composable(AppDestination.Profile.route) {
                    ProfileRoute(
                        onBack = { navController.popBackStack() },
                        onOpenFollowList = { user, followers ->
                            openFollowLists(user.uid, user.displayName, followers)
                        },
                        onOpenPlaylist = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onOpenBanner = { banner ->
                            when {
                                banner.isPremiumBanner -> openPremiumForAccount()
                                banner.isNewsBanner || banner.targetId.isBlank() -> {
                                    navController.navigate(AppDestination.BannerDetail.createRoute(banner.id)) {
                                        launchSingleTop = true
                                    }
                                }
                                banner.normalizedTargetType == ntu.ntth.grandsoniq.core.model.HomeBanner.TARGET_ALBUM -> {
                                    navController.navigate(AppDestination.AlbumDetail.createRoute(banner.targetId)) {
                                        launchSingleTop = true
                                    }
                                }
                                banner.normalizedTargetType == ntu.ntth.grandsoniq.core.model.HomeBanner.TARGET_ARTIST -> {
                                    navController.navigate(AppDestination.ArtistDetail.createRoute(banner.targetId)) {
                                        launchSingleTop = true
                                    }
                                }
                                else -> {
                                    navController.navigate(AppDestination.PlaylistDetail.createRoute(banner.targetId)) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        },
                        onOpenMusicDna = if (isRestrictedFromPersonalDiscoveryAndLibrary) {
                            {}
                        } else {
                            {
                                navController.navigate(AppDestination.MusicDna.route) {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenAppSettings = {
                            navController.navigate(AppDestination.Settings.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenAlbum = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId)) {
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
                        onOpenSongMenu = { songMenuRequest = it },
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onOpenPlaylist = { newPlaylistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(newPlaylistId)) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(
                    route = AppDestination.AlbumDetail.route,
                    arguments = listOf(navArgument("albumId") { type = NavType.StringType })
                ) {
                    AlbumDetailScreen(
                        onOpenSongMenu = { songMenuRequest = it },
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onArtistClick = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        },
                        onNavigatePublisher = { publisherId ->
                            navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
                        }
                    )
                }

                composable(
                    route = AppDestination.ArtistDetail.route,
                    arguments = listOf(navArgument("artistId") { type = NavType.StringType })
                ) {
                    ArtistDetailScreen(
                        onOpenSongMenu = { songMenuRequest = it },
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        allowFollow = !isRestrictedFromPersonalSocial
                    )
                }

                composable(
                    route = AppDestination.PublisherDetail.route,
                    arguments = listOf(navArgument("publisherId") { type = NavType.StringType })
                ) {
                    PublisherDetailScreen(
                        onOpenSongMenu = { songMenuRequest = it },
                        playbackSnapshot = playbackSnapshot,
                        onPremiumRequired = openPremium,
                        onBack = { navController.popBackStack() },
                        onAlbumClick = { albumId ->
                            navController.navigate(AppDestination.AlbumDetail.createRoute(albumId))
                        },
                        onPlaylistClick = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId))
                        },
                        allowFollow = !isRestrictedFromPersonalSocial
                    )
                }

                composable(
                    route = AppDestination.BannerDetail.route,
                    arguments = listOf(navArgument("bannerId") { type = NavType.StringType })
                ) { entry ->
                    val bannerId = entry.arguments?.getString("bannerId").orEmpty()
                    BannerDetailRoute(
                        bannerId = bannerId,
                        cachedBanners = home.state.banners,
                        onBack = { navController.popBackStack() }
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
                    val handlePlayerBack: () -> Unit = {
                        if (stopPlaybackOnPlayerBack) {
                            stopPlaybackOnPlayerBack = false
                            playbackController.stopPlayback()
                        }
                        navController.popBackStack()
                    }
                    BackHandler(onBack = handlePlayerBack)
                    PlayerRoute(
                        viewModel = playerViewModel,
                        onCollapse = handlePlayerBack,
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
                        onNavigatePublisher = { publisherId ->
                            navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
                        },
                        allowFollow = !isRestrictedFromPersonalSocial,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this
                    )
                }

                composable(AppDestination.Lyrics.route) {
                    KaraokeLyricsRoute(
                        viewModel = playerViewModel,
                        onBack = { navController.popBackStack() },
                        onNavigateArtist = { artistId ->
                            navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                        }
                    )
                }

                composable(AppDestination.Auth.route) {
                    AuthRoute(
                        onBack = { navController.popBackStack() },
                        onAuthSuccess = { displayName, email ->
                            pendingAuthMessage = if (email.isBlank()) {
                                resources.getString(R.string.nav_auth_guest_mode, displayName)
                            } else {
                                resources.getString(R.string.nav_auth_signed_in, displayName, email)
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
                            if (!isPremiumRoleExempt) {
                                navController.navigate(AppDestination.PremiumManagement.route) {
                                    launchSingleTop = true
                                }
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
                        onPlaySong = { song, _ ->
                            playerViewModel.playSong(
                                song = song,
                                sourceTitle = resources.getString(R.string.nav_source_music_dna)
                            )
                        },
                        onExploreMusic = {
                            navController.popBackStack(AppDestination.Home.route, inclusive = false)
                        }
                    )
                }

                composable(AppDestination.AiPlaylist.route) {
                    AiPlaylistRoute(
                        onBack = { navController.popBackStack() },
                        onOpenPlaylistDetail = { playlistId ->
                            navController.navigate(AppDestination.PlaylistDetail.createRoute(playlistId)) {
                                launchSingleTop = true
                            }
                        },
                        onPlaylistSavedMessage = { message ->
                            coroutineScope.launch {
                                snackbarHostState.showFeedback(message)
                            }
                        },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) {
                                launchSingleTop = true
                            }
                        },
                        onOpenPremium = openPremium,
                        onPlaySongs = { songs, sourceTitle ->
                            songs.firstOrNull()?.let { firstSong ->
                                playerViewModel.playQueue(
                                    songs = songs,
                                    startSong = firstSong,
                                    sourceTitle = sourceTitle
                                )
                                navController.navigate(AppDestination.Player.route) {
                                    launchSingleTop = true
                                }
                            }
                        },
                        onPlaySingleSong = { song, queue ->
                            playerViewModel.playQueue(
                                songs = queue,
                                startSong = song,
                                sourceTitle = resources.getString(R.string.ai_playlist_title)
                            )
                            navController.navigate(AppDestination.Player.route) {
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable(AppDestination.Notifications.route) {
                    NotificationsRoute(
                        onBack = { navController.popBackStack() },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateToTarget = navigateFromPush
                    )
                }

                composable(AppDestination.Settings.route) {
                    SettingsRoute(
                        onBack = { navController.popBackStack() },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                        },
                        onOpenPersonalInfo = {
                            if (accountUid == null) {
                                navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                            } else {
                                navController.navigate(AppDestination.PersonalInfo.route) { launchSingleTop = true }
                            }
                        },
                        onOpenPersonalData = {
                            if (isStrictGovernanceWorkspace) {
                                navController.navigate(AppDestination.Governance.route) { launchSingleTop = true }
                            } else if (accountUid == null) {
                                askGuestToSignIn(resources.getString(R.string.nav_guest_personal_data_prompt))
                            } else {
                                navController.navigate(AppDestination.PersonalData.route) { launchSingleTop = true }
                            }
                        }
                    )
                }

                composable(AppDestination.PersonalInfo.route) {
                    PersonalInfoRoute(
                        onBack = { navController.popBackStack() },
                        onOpenAuth = {
                            navController.navigate(AppDestination.Auth.route) { launchSingleTop = true }
                        },
                        onOpenChangeEmail = {
                            navController.navigate(AppDestination.ChangeEmail.route) { launchSingleTop = true }
                        }
                    )
                }

                composable(AppDestination.ChangeEmail.route) {
                    ChangeEmailRoute(
                        profileEmail = sessionUser?.email.orEmpty(),
                        onExit = { navController.popBackStack() }
                    )
                }

                composable(AppDestination.Widgets.route) {
                    WidgetManagerRoute(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppDestination.Governance.route) {
                    GovernanceScreen(
                        user = sessionUser,
                        tierConfig = tierConfig,
                        governanceService = authViewModel.governanceService,
                        isDedicatedWorkspace = true,
                        onBack = {
                            if (!isStrictGovernanceWorkspace) {
                                navController.popBackStack()
                            }
                        },
                        onGoHome = {
                            if (!isAdminWorkspace) {
                                navigateToMainTab(navController, AppDestination.Home.route)
                            }
                        },
                        onOpenArtistProfile = { artistId ->
                            if (!isAdminWorkspace) {
                                navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                            }
                        },
                        onPlaySong = { song, queue ->
                            if (!isAdminWorkspace) {
                                val title = if (isPublisherWorkspace) {
                                    resources.getString(R.string.gov_tab_publisher)
                                } else {
                                    resources.getString(R.string.gov_workspace_editor_title)
                                }
                                playbackController.playSong(
                                    song = song,
                                    queue = queue,
                                    sourceTitle = title
                                )
                                if (isPublisherWorkspace) {
                                    stopPlaybackOnPlayerBack = true
                                    navController.navigate(AppDestination.Player.route) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        },
                        onStopSongPlayback = { targetId ->
                            val current = playbackSnapshot.currentSong
                            if (current != null && (current.id == targetId || current.albumId == targetId)) {
                                playbackController.stopPlayback()
                            }
                        },
                        onOpenAccountDrawer = openUserDrawer,
                        onOpenNotifications = openNotificationsScreen,
                        onOpenSettings = {
                            navController.navigate(AppDestination.Settings.route) { launchSingleTop = true }
                        },
                        onOpenProfile = {
                            navController.navigate(AppDestination.Profile.route) { launchSingleTop = true }
                        },
                        onSignOut = {
                            playbackController.stopPlayback()
                            authViewModel.signOut()
                        },
                        unreadNotificationCount = unreadNotificationCount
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

                composable(AppDestination.Forbidden.route) {
                    val safeDest = if (isStrictGovernanceWorkspace) {
                        AppDestination.Governance.route
                    } else {
                        AppDestination.Home.route
                    }
                    ForbiddenScreen(
                        onBackToSafeHome = {
                            navController.navigate(safeDest) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    inclusive = true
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
                        .padding(bottom = if (usesOverlayDock) {
                            if (playbackSnapshot.currentSong != null) 142.dp else 74.dp
                        } else 8.dp)
                )
            }
        }
                }
            }, dock = {
                Column(
                    modifier = if (!usesOverlayDock || currentRoute == AppDestination.Discover.route) {
                        Modifier.background(HomeDesign.Background)
                    } else Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
        var lastMiniPlayerSong by remember(accountUid) { mutableStateOf<Song?>(null) }
        if (playbackSnapshot.currentSong != null) {
            lastMiniPlayerSong = playbackSnapshot.currentSong
        } else {
            lastMiniPlayerSong = null
        }

        AnimatedVisibility(
            visible = !isAdminWorkspace &&
                !isFullScreenPlayerRoute &&
                currentRoute != AppDestination.Premium.route &&
                playbackSnapshot.currentSong != null,
            enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 4 },
            exit = fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 3 }
        ) {
            lastMiniPlayerSong?.let { activeSong ->
                val downloadBlock = playbackSnapshot.downloadPlaybackBlock?.takeUnless { playerUiState.isOnline }
                MiniPlayerBar(
                    song = activeSong,
                    isPlaying = playbackSnapshot.isPlaying,
                    progress = playbackSnapshot.progress,
                    isFavorite = activeSong.id in playerUiState.favoriteSongIds,
                    onToggleFavorite = { playerViewModel.toggleFavorite(activeSong) },
                    isDownloadLocked = downloadBlock != null,
                    onTogglePlayPause = {
                        if (downloadBlock != null) lockedSongNotice = downloadBlock
                        else playbackController.togglePlayPause()
                    },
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
            visible = (!isStrictGovernanceWorkspace || isPublisherWorkspace) &&
                !isFullScreenPlayerRoute &&
                currentRoute != AppDestination.Premium.route,
            enter = expandVertically(tween(280)) + fadeIn(tween(240)),
            exit = shrinkVertically(tween(240)) + fadeOut(tween(180))
        ) {
            GrandSoniqBottomBar(
                selectedTab = selectedTab,
                enabledTabs = when {
                    isAdminWorkspace -> emptySet()
                    isEditorWorkspace -> AvailableTabs - MainTab.Library - MainTab.Friends
                    isArtistRestrictedFromFriendsAndLiveJam || isPublisherWorkspace ->
                        (AvailableTabs - MainTab.Library - MainTab.Friends) + MainTab.Profile
                    else -> AvailableTabs
                },
                selectedColor = if (usesBrowsePalette) BrowseDesign.Lime else HomeDesign.Lime,
                unselectedColor = if (usesBrowsePalette) BrowseDesign.Muted else HomeDesign.Muted,
                onTabSelected = { tab ->
                    if (tab == MainTab.Friends && accountUid == null) {
                        askGuestToSignIn(resources.getString(R.string.nav_guest_friends_prompt))
                        return@GrandSoniqBottomBar
                    }
                    val targetRoute = tab.route()
                    if (currentRoute == targetRoute) {
                        when (tab) {
                            MainTab.Home -> homeResetTrigger++
                            MainTab.Discover -> discoverResetTrigger++
                            MainTab.Library -> libraryResetTrigger++
                            MainTab.Friends -> friendsResetTrigger++
                            MainTab.Profile -> Unit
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
        if (profileSheet != null) {
            ProfileSheetOverlay(profileSheet, profileViewModel, profileHazeState)
        }
        if (viewedFollowList != null) {
            HiddenListNotice(
                title = followListTitle(viewedFollowList.followers),
                profileName = viewedFollowList.ownerName,
                onDismiss = socialViewModel::closeViewedFollowList,
                hazeState = profileHazeState
            )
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

    songMenuRequest?.let { request ->
        val sheetSong = request.song
        val isSheetSongDownloaded = sheetSong.id in playerUiState.downloadedSongIds
        val isSheetSongDownloading = sheetSong.id in playerUiState.downloadingSongIds
        SongMenuSheet(
            song = sheetSong,
            isFavorite = sheetSong.id in playerUiState.favoriteSongIds,
            isDownloaded = isSheetSongDownloaded,
            isDownloading = isSheetSongDownloading,
            onDismiss = { songMenuRequest = null },
            onToggleFavorite = {
                request.onToggleFavorite?.invoke() ?: playerViewModel.toggleFavorite(sheetSong)
                songMenuRequest = null
            },
            onAddToPlaylist = {
                songMenuRequest = null
                playerViewModel.loadUserPlaylists()
                songForPlaylistDialog = sheetSong
            },
            onPlayNext = {
                playerViewModel.playNextInQueue(sheetSong)
                songMenuRequest = null
            },
            onAddToQueue = {
                playerViewModel.addToQueue(sheetSong)
                songMenuRequest = null
            },
            onDownloadClick = {
                songMenuRequest = null
                val toggleDownload = request.onToggleDownload
                if (toggleDownload != null) {
                    toggleDownload()
                } else if (isSheetSongDownloaded) {
                    playerViewModel.deleteDownloadedSong(sheetSong)
                } else {
                    playerViewModel.downloadSong(sheetSong)
                }
            },
            onOpenArtistById = if (sheetSong.resolvedArtistIds().isNotEmpty()) {
                { artistId ->
                    songMenuRequest = null
                    navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
                }
            } else {
                null
            },
            onOpenCredits = {
                songMenuRequest = null
                playerViewModel.openCreditsSheetForSong(sheetSong)
            },
            onOpenAlbum = if (sheetSong.albumId.isNotBlank()) {
                {
                    songMenuRequest = null
                    navController.navigate(AppDestination.AlbumDetail.createRoute(sheetSong.albumId))
                }
            } else {
                null
            },
            onShare = {
                songMenuRequest = null
                songForShareSheet = sheetSong
            },
            onShowSongInfo = {
                songMenuRequest = null
                playerViewModel.openSongInfo(sheetSong)
            },
            onPlay = request.onPlay?.let { play ->
                {
                    songMenuRequest = null
                    play()
                }
            },
            onRemoveFromPlaylist = request.onRemoveFromPlaylist?.let { remove ->
                {
                    songMenuRequest = null
                    remove()
                }
            }
        )
    }

    songForPlaylistDialog?.let { dialogSong ->
        PlaylistPickerSheet(
            title = stringResource(R.string.song_menu_add_to_playlist),
            songId = dialogSong.id,
            playlists = playerUiState.userPlaylists,
            isLoading = playerUiState.isLoadingPlaylists,
            onSelectPlaylist = { playlist ->
                playerViewModel.addSongToPlaylist(playlist, dialogSong)
                songForPlaylistDialog = null
            },
            onDismiss = { songForPlaylistDialog = null }
        )
    }

    inspectedSongInfo.song?.let { infoSong ->
        SongInfoDialog(
            song = infoSong,
            currentQuality = playerUiState.audioQuality,
            resolvedArtists = inspectedSongInfo.artists,
            resolvedCredits = inspectedSongInfo.artistCredits,
            onDismiss = playerViewModel::closeSongInfo
        )
    }

    inspectedCredits.song?.let { creditsSong ->
        SongArtistsBottomSheet(
            song = creditsSong,
            artists = inspectedCredits.artists,
            publisher = inspectedCredits.publisher ?: creditsSong.publisher,
            isLoading = inspectedCredits.isLoading,
            followingArtistIds = playerUiState.followingArtistIds,
            followingPublisherIds = playerUiState.followingPublisherIds,
            onSelectArtist = { artistId ->
                playerViewModel.closeCreditsSheetForSong()
                navController.navigate(AppDestination.ArtistDetail.createRoute(artistId))
            },
            onSelectPublisherProfile = { publisherId ->
                playerViewModel.closeCreditsSheetForSong()
                navController.navigate(AppDestination.PublisherDetail.createRoute(publisherId))
            },
            onToggleFollow = if (!isRestrictedFromPersonalSocial) playerViewModel::toggleFollowArtist else null,
            onToggleFollowPublisher = if (!isRestrictedFromPersonalSocial) playerViewModel::toggleFollowPublisher else null,
            artistCredits = inspectedCredits.artistCredits,
            onDismiss = playerViewModel::closeCreditsSheetForSong
        )
    }

    songForShareSheet?.let { shareSong ->
        val fallbackArtist = stringResource(R.string.common_artist)
        val resolvedArtist = remember(shareSong, fallbackArtist) {
            LyricCardShareRenderer.resolveArtistDisplayName(shareSong, fallbackArtist)
        }
        val lyricLines = remember(shareSong.id, shareSong.lyrics) {
            LyricCardShareRenderer.resolveSongLyricLines(shareSong)
        }
        val cardColor = rememberCoverColor(shareSong, Color(0xFF6B66BA))
        LyricCardShareSheet(
            songId = shareSong.id,
            songTitle = shareSong.title,
            artistName = resolvedArtist,
            coverUrl = shareSong.coverUrl,
            albumPrimaryColor = cardColor,
            allLyricLines = lyricLines,
            initialMode = LyricCardMode.SONG,
            onDismiss = { songForShareSheet = null }
        )
    }

    activePermissionDenial?.let { denial ->
        PermissionDeniedDialog(
            denial = denial,
            isPremiumUser = sessionUser?.hasEffectivePremium() == true,
            isRoleExemptFromPremium = isPremiumRoleExempt,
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
    MainTab.Profile -> AppDestination.Profile.route
}

private fun hasRouteOnBackStack(navController: NavController, route: String): Boolean =
    runCatching {
        navController.getBackStackEntry(route)
        true
    }.getOrDefault(false)

private fun NavController.clearProfileOrigin() {
    currentBackStackEntry?.savedStateHandle?.set<String?>(ProfileOriginTab, null)
}

private fun mainTabForRoute(route: String?): MainTab? =
    if (route == AppDestination.Offline.route) MainTab.Library
    else AvailableTabs.firstOrNull { it.route() == route }

private fun resolveSelectedTab(
    navController: NavController,
    currentRoute: String?
): MainTab = when {
    currentRoute == AppDestination.Home.route -> MainTab.Home
    currentRoute == AppDestination.Discover.route -> MainTab.Discover
    currentRoute == AppDestination.Friends.route -> MainTab.Friends
    currentRoute == AppDestination.Profile.route -> MainTab.Profile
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

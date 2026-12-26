package ntu.ntth.grandsoniq.feature.auth.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppWorkspaceMode
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.feature.governance.ui.UploadedImageDemoCard
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqHomeBannerCard
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar
import ntu.ntth.grandsoniq.core.ui.PublisherAvatar
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.ui.homeEdgeTint
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.core.model.ProfilePrivacy
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileRecentTab
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileUiEvent
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileSheet
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileUiState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.ProfileViewModel
import ntu.ntth.grandsoniq.feature.library.ui.CreatePlaylistDialog
import ntu.ntth.grandsoniq.feature.governance.ui.SubmissionAudioPreviewBar
import ntu.ntth.grandsoniq.feature.governance.ui.rememberGovernanceAudioPreviewState
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import java.text.NumberFormat
import java.util.Locale
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons

private val ProfileGradientTop = Color(0xFF5A4537)
private val ProfileGradientMid = Color(0xFF2B211B)
private val ProfileOutlineColor = Color(0xFF7B827D)

@Composable
fun ProfileRoute(
    onBack: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenMusicDna: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onOpenFollowList: (User, Boolean) -> Unit = { _, _ -> },
    onOpenAlbum: (String) -> Unit = {},
    onOpenBanner: (HomeBanner) -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshIfStale()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ProfileUiEvent.OpenCreatedPlaylist -> onOpenPlaylist(event.playlistId)
                ProfileUiEvent.SignedOut -> onBack()
            }
        }
    }

    LaunchedEffect(state.feedbackMessage) {
        val message = state.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showFeedback(message)
        viewModel.clearFeedback()
    }

    val accessSummary = remember(state.user) { PermissionChecker.summarize(state.user) }
    val isArtistOwner = accessSummary.workspaceMode != AppWorkspaceMode.ADMIN &&
        accessSummary.workspaceMode != AppWorkspaceMode.EDITOR &&
        accessSummary.workspaceMode != AppWorkspaceMode.PUBLISHER &&
        AdminRole.ARTIST in accessSummary.adminRoles &&
        state.linkedArtists.isNotEmpty()
    var showArtistEditDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        if (state.isLoading || state.user == null) {
            Box(modifier = Modifier.fillMaxSize()) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 8.dp, top = 6.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                ) {
                    Icon(
                        imageVector = GrandSoniqIcons.Back,
                        contentDescription = stringResource(R.string.common_back),
                        tint = Color.White
                    )
                }
                CircularProgressIndicator(
                    color = GrandSoniqAccent,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                )
            }
        } else {
            ProfileScreenContent(
                state = state,
                onBack = onBack,
                onEditProfileClick = {
                    if (isArtistOwner) {
                        showArtistEditDialog = true
                    } else {
                        viewModel.setProfileSheet(ProfileSheet.EDIT)
                    }
                },
                onSettingsClick = {
                    if (accessSummary.isStrictGovernanceWorkspace || accessSummary.isRestrictedFromPersonalSettings) {
                        onOpenAppSettings()
                    } else {
                        viewModel.setProfileSheet(ProfileSheet.PRIVACY)
                    }
                },
                onCreatePlaylistClick = { viewModel.setCreatePlaylistDialogVisible(true) },
                onPlaylistClick = onOpenPlaylist,
                onSelectRecentTab = viewModel::selectRecentTab,
                onToggleShowAllRecent = viewModel::toggleShowAllRecent,
                onArtistClick = onOpenArtist,
                onPlayRecentSong = viewModel::playRecentSong,
                onOpenMusicDna = onOpenMusicDna,
                onOpenFollowers = { state.user?.let { onOpenFollowList(it, true) } },
                onOpenFollowing = { state.user?.let { onOpenFollowList(it, false) } },
                onAlbumClick = { albumId ->
                    if (accessSummary.workspaceMode != AppWorkspaceMode.ADMIN) onOpenAlbum(albumId)
                },
                onReportPublisherSong = viewModel::reportPublisherSongRevision,
                onOpenBanner = onOpenBanner,
                canOpenPlaylists = accessSummary.workspaceMode != AppWorkspaceMode.ADMIN,
                modifier = Modifier.homeScrollBlur(blurTop = false),
                contentBottomPadding = HomeDesign.DockContentPadding
            )

            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(HomeDesign.DockFade).homeEdgeTint(top = false)
            )
        }

        GrandSoniqSnackbarHost(
            hostState = snackbarHostState,
            showIcon = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = HomeDesign.DockContentPadding)
        )
    }

    if (state.showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            isSubmitting = state.isSaving,
            onDismiss = { viewModel.setCreatePlaylistDialogVisible(false) },
            onConfirm = viewModel::createPlaylist
        )
    }

    if (showArtistEditDialog) {
        val editingArtist = state.linkedArtists.firstOrNull()
        if (editingArtist != null) {
            ArtistProfileEditDialog(
                artist = editingArtist,
                isSaving = state.isSavingProfile,
                saveError = state.profileSaveError,
                onUploadAvatar = { uri -> viewModel.uploadArtistAvatar(uri, editingArtist.id) },
                onUploadCover = { uri -> viewModel.uploadArtistCover(uri) },
                onDismiss = { showArtistEditDialog = false },
                onSave = { name, bio, avatarUrl, coverUrl ->
                    viewModel.saveArtistProfile(
                        artistId = editingArtist.id,
                        name = name,
                        bio = bio,
                        avatarUrl = avatarUrl,
                        coverUrl = coverUrl,
                        onComplete = { ok -> if (ok) showArtistEditDialog = false }
                    )
                }
            )
        }
    }
}

@Composable
internal fun ProfileScreenContent(
    state: ProfileUiState,
    onBack: () -> Unit,
    onEditProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSelectRecentTab: (ProfileRecentTab) -> Unit,
    onToggleShowAllRecent: () -> Unit,
    onArtistClick: (String) -> Unit,
    onPlayRecentSong: (Song) -> Unit,
    onOpenMusicDna: () -> Unit = {},
    modifier: Modifier = Modifier,
    contentBottomPadding: Dp = 28.dp,
    onOpenFollowers: () -> Unit = {},
    onOpenFollowing: () -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onReportPublisherSong: (Song, String) -> Unit = { _, _ -> },
    onOpenBanner: (HomeBanner) -> Unit = {},
    canOpenPlaylists: Boolean = true
) {
    val user = state.user
    val accessSummary = remember(user) { PermissionChecker.summarize(user) }
    val isAdminOrEditor = accessSummary.workspaceMode == AppWorkspaceMode.ADMIN ||
        accessSummary.workspaceMode == AppWorkspaceMode.EDITOR
    val isPublisherMode = accessSummary.workspaceMode == AppWorkspaceMode.PUBLISHER
    val isArtistMode = !isAdminOrEditor && !isPublisherMode && AdminRole.ARTIST in accessSummary.adminRoles
    val isStrictGovernance = accessSummary.isStrictGovernanceWorkspace
    val primaryPublisher = user?.primaryPublisher
        ?: ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(
            accessSummary.representedPublishers,
            user?.displayName.orEmpty()
        )
    val displayName = when {
        isArtistMode -> state.linkedArtists.firstOrNull()?.name?.ifBlank { user?.displayName.orEmpty() }
            ?: user?.displayName.orEmpty()
        isPublisherMode -> primaryPublisher?.name?.ifBlank { user?.displayName.orEmpty() }
            ?: user?.displayName.orEmpty()
        else -> user?.displayName.orEmpty()
    }.ifBlank { stringResource(R.string.settings_account_fallback) }
    val followerCount = state.followerCount
    val totalFollowingCount = state.followingUserCount + state.followingArtistCount
    val linkedArtistHeader = state.linkedArtists.firstOrNull()
    val useFullArtistHero = isArtistMode && linkedArtistHeader != null
    var isArtistBioExpanded by remember(linkedArtistHeader?.id) { mutableStateOf(false) }
    var showAllProfileSongs by remember(user?.uid) { mutableStateOf(false) }
    var showAllProfileAlbums by remember(user?.uid) { mutableStateOf(false) }
    var showAllProfilePlaylists by remember(user?.uid) { mutableStateOf(false) }
    var showAllProfilePending by remember(user?.uid) { mutableStateOf(false) }
    var showAllProfileRelated by remember(user?.uid) { mutableStateOf(false) }
    var reportingPublisherSong by remember { mutableStateOf<Song?>(null) }
    var reportPublisherReason by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (useFullArtistHero) {
                    Modifier.background(GrandSoniqBackground)
                } else {
                    Modifier.drawBehind {
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(ProfileGradientTop, ProfileGradientMid, GrandSoniqBackground),
                                endY = 290.dp.toPx()
                            )
                        )
                    }
                }
            ),
        contentPadding = if (useFullArtistHero) {
            PaddingValues(bottom = contentBottomPadding)
        } else {
            PaddingValues(
                start = HomeDesign.Gutter,
                top = HomeDesign.ProfileBackTop,
                end = HomeDesign.Gutter,
                bottom = contentBottomPadding
            )
        }
    ) {
        if (useFullArtistHero && linkedArtistHeader != null) {
            val heroCoverUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                linkedArtistHeader.coverUrl
            )
            val heroAvatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                linkedArtistHeader.avatarUrl,
                user?.effectiveAvatarUrl
            )

            item(key = "artist_profile_hero") {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(248.dp)
                    ) {
                        if (heroCoverUrl.isNotBlank()) {
                            GrandSoniqArtwork(
                                url = heroCoverUrl,
                                modifier = Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(0.dp),
                                fallbackIcon = GrandSoniqIcons.Album
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(ProfileGradientTop, ProfileGradientMid)
                                        )
                                    )
                            )
                        }
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.42f),
                                            Color.Black.copy(alpha = 0.16f),
                                            GrandSoniqBackground.copy(alpha = 0.88f),
                                            GrandSoniqBackground
                                        )
                                    )
                                )
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.42f))
                        ) {
                            Icon(
                                imageVector = GrandSoniqIcons.Back,
                                contentDescription = stringResource(R.string.common_back),
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = onSettingsClick,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.42f))
                        ) {
                            Icon(
                                imageVector = GrandSoniqIcons.Settings,
                                contentDescription = stringResource(R.string.profile_privacy_title),
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 188.dp)
                    ) {
                        ArtistInitialAvatar(
                            name = displayName,
                            avatarUrl = heroAvatarUrl,
                            size = 104.dp,
                            modifier = Modifier
                                .padding(start = HomeDesign.Gutter)
                                .border(2.5.dp, GrandSoniqAccent, CircleShape)
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = HomeDesign.Gutter),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = displayName,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .semantics { heading() },
                                    color = Color.White,
                                    fontSize = 28.sp,
                                    lineHeight = 34.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (linkedArtistHeader.isVerified) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.Verified,
                                        contentDescription = stringResource(R.string.album_verified_artist_desc),
                                        tint = GrandSoniqAccent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Box(Modifier.clickable(onClick = onOpenFollowers)) {
                                    ProfileFollowCount(
                                        count = followerCount.toLong(),
                                        label = stringResource(R.string.profile_followers_label)
                                    )
                                }
                                Box(Modifier.clickable(onClick = onOpenFollowing)) {
                                    ProfileFollowCount(
                                        count = totalFollowingCount.toLong(),
                                        label = stringResource(R.string.profile_following_label)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onEditProfileClick,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.42f)),
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.Edit,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.common_edit),
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.role_artist),
                                    color = GrandSoniqAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            if (linkedArtistHeader.bio.isNotBlank()) {
                item(key = "artist_profile_bio") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HomeDesign.Gutter)
                            .padding(top = 18.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(GrandSoniqPanel)
                            .border(1.dp, GrandSoniqDivider, RoundedCornerShape(18.dp))
                            .clickable { isArtistBioExpanded = !isArtistBioExpanded }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.artist_about),
                            color = GrandSoniqTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = linkedArtistHeader.bio,
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            maxLines = if (isArtistBioExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                if (isArtistBioExpanded) R.string.common_collapse else R.string.common_see_more
                            ),
                            color = GrandSoniqTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else {
        item {
            IconButton(
                onClick = onBack,
                modifier = Modifier.offset(x = HomeDesign.ProfileBackStart - HomeDesign.Gutter)
                    .size(HomeDesign.ProfileBackTarget)
            ) {
                Icon(
                    imageVector = GrandSoniqIcons.Back,
                    contentDescription = stringResource(R.string.common_back),
                    tint = GrandSoniqTextPrimary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val linkedArtist = state.linkedArtists.firstOrNull()
                if (isPublisherMode) {
                    val pubLogoUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        primaryPublisher?.logoUrl,
                        accessSummary.representedPublishers.firstOrNull {
                            !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl)
                        }?.logoUrl,
                        user?.representedPublishers?.firstOrNull {
                            !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl)
                        }?.logoUrl,
                        user?.effectiveAvatarUrl
                    )
                    PublisherAvatar(
                        name = displayName,
                        logoUrl = pubLogoUrl,
                        modifier = Modifier.border(1.dp, Color(0xFF453B35), CircleShape),
                        size = ProfileAvatarSize
                    )
                } else if (isArtistMode) {
                    val resolvedAvatarUrl = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        linkedArtist?.avatarUrl,
                        user?.effectiveAvatarUrl
                    )
                    ArtistInitialAvatar(
                        name = displayName,
                        avatarUrl = resolvedAvatarUrl,
                        size = ProfileAvatarSize,
                        modifier = Modifier.border(1.dp, Color(0xFF453B35), CircleShape)
                    )
                } else {
                    GrandSoniqArtwork(
                        url = user?.effectiveAvatarUrl.orEmpty(),
                        modifier = Modifier
                            .size(ProfileAvatarSize)
                            .clip(CircleShape)
                            .border(1.dp, Color(0xFF453B35), CircleShape),
                        shape = CircleShape,
                        fallbackIcon = GrandSoniqIcons.Person,
                        iconSizeFraction = 0.52f
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayName,
                        modifier = Modifier.semantics { heading() },
                        color = GrandSoniqTextPrimary,
                        fontSize = 23.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!isAdminOrEditor) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(Modifier.clickable(onClick = onOpenFollowers)) {
                                ProfileFollowCount(count = followerCount.toLong(), label = stringResource(R.string.profile_followers_label))
                            }
                            Box(Modifier.clickable(onClick = onOpenFollowing)) {
                                ProfileFollowCount(count = totalFollowingCount.toLong(), label = stringResource(R.string.profile_following_label))
                            }
                        }
                    }
                    val highestRole = accessSummary.highestPriorityRole
                    if (highestRole != null) {
                        val roleBadgeText = stringResource(highestRole.displayNameRes)
                        Text(
                            text = roleBadgeText,
                            color = GrandSoniqAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onEditProfileClick,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ProfileOutlineColor),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.common_edit),
                        color = GrandSoniqTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (user != null && !accessSummary.isRestrictedFromPersonalDiscoveryAndLibrary) {
                    OutlinedButton(
                        onClick = onOpenMusicDna,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, GrandSoniqAccent.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.profile_music_dna),
                            color = GrandSoniqAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = GrandSoniqIcons.Settings,
                        contentDescription = stringResource(
                            if (isStrictGovernance || isAdminOrEditor) R.string.settings_title else R.string.profile_privacy_title
                        ),
                        tint = GrandSoniqTextMuted,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }
        }

        if (isAdminOrEditor) {
            if (accessSummary.workspaceMode == AppWorkspaceMode.EDITOR) {
                item(key = "editor_recent_playlists_header") {
                    Text(
                        text = stringResource(R.string.profile_editor_recent_playlists_title),
                        modifier = Modifier
                            .padding(top = 24.dp, bottom = 10.dp)
                            .semantics { heading() },
                        color = GrandSoniqTextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (state.isLoading && state.myPlaylists.isEmpty()) {
                    item(key = "editor_recent_playlists_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = GrandSoniqAccent, modifier = Modifier.size(24.dp))
                        }
                    }
                } else if (state.myPlaylists.isEmpty()) {
                    item(key = "editor_recent_playlists_empty") {
                        Text(
                            text = stringResource(R.string.profile_editor_recent_playlists_empty),
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                } else {
                    items(state.myPlaylists, key = { "ed_pl_${it.id}" }) { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPlaylistClick(playlist.id) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GrandSoniqArtwork(
                                url = playlist.coverUrl,
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(8.dp),
                                fallbackIcon = GrandSoniqIcons.QueueMusic,
                                iconSizeFraction = 0.44f
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = playlist.name,
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val visibilityText = stringResource(
                                    if (playlist.isPublic) R.string.playlist_visibility_public else R.string.playlist_visibility_private
                                )
                                Text(
                                    text = stringResource(R.string.profile_playlist_meta_format, playlist.songIds.size, visibilityText),
                                    color = GrandSoniqTextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                item(key = "editor_recent_banners_header") {
                    Text(
                        text = stringResource(R.string.profile_editor_recent_banners_title),
                        modifier = Modifier
                            .padding(top = 24.dp, bottom = 10.dp)
                            .semantics { heading() },
                        color = GrandSoniqTextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (state.isLoading && state.recentBanners.isEmpty()) {
                    item(key = "editor_recent_banners_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = GrandSoniqAccent, modifier = Modifier.size(24.dp))
                        }
                    }
                } else if (state.recentBanners.isEmpty()) {
                    item(key = "editor_recent_banners_empty") {
                        Text(
                            text = stringResource(R.string.profile_editor_recent_banners_empty),
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                } else {
                    items(state.recentBanners, key = { "ed_bn_${it.id}" }) { banner ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            GrandSoniqHomeBannerCard(
                                banner = banner,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onOpenBanner(banner) }
                            )
                            Text(
                                text = stringResource(
                                    if (banner.isActive) R.string.gov_editor_banner_active else R.string.gov_editor_banner_hidden
                                ),
                                color = if (banner.isActive) GrandSoniqAccent else GrandSoniqTextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        } else if (isStrictGovernance) {
            if (isPublisherMode) {
                val sortedPubSongs = state.publishedSongs.sortedByDescending { it.createdAt }
                val pendingOnlySubmissions = state.pendingSubmissions.filter {
                    it.moderationStatus != ModerationStatus.REMOVED
                }
                val removedOnlySubmissions = state.pendingSubmissions.filter {
                    it.moderationStatus == ModerationStatus.REMOVED
                }
                profileArtistSongsSection(
                    songs = sortedPubSongs,
                    onPlaySong = onPlayRecentSong,
                    expanded = showAllProfileSongs,
                    onToggleExpanded = { showAllProfileSongs = !showAllProfileSongs }
                )
                profileArtistAlbumsSection(
                    albums = state.publishedAlbums,
                    onAlbumClick = onAlbumClick,
                    expanded = showAllProfileAlbums,
                    onToggleExpanded = { showAllProfileAlbums = !showAllProfileAlbums }
                )
                profileArtistPlaylistsSection(
                    playlists = state.myPlaylists,
                    onPlaylistClick = onPlaylistClick,
                    expanded = showAllProfilePlaylists,
                    onToggleExpanded = { showAllProfilePlaylists = !showAllProfilePlaylists }
                )
                profilePendingSubmissionsSection(
                    pendingSubmissions = pendingOnlySubmissions,
                    expanded = showAllProfilePending,
                    onToggleExpanded = { showAllProfilePending = !showAllProfilePending }
                )
                if (removedOnlySubmissions.isNotEmpty()) {
                    profileRemovedSubmissionsSection(removedSubmissions = removedOnlySubmissions)
                }
                profileRelatedPlaylistsSection(
                    playlists = state.relatedPlaylists,
                    onPlaylistClick = onPlaylistClick,
                    expanded = showAllProfileRelated,
                    onToggleExpanded = { showAllProfileRelated = !showAllProfileRelated }
                )
            }
        } else if (isArtistMode && user != null) {
            val sectionPad = if (useFullArtistHero) HomeDesign.Gutter else 0.dp
            val sortedArtistSongs = state.publishedSongs.sortedByDescending { it.createdAt }
            val pendingOnlySubmissions = state.pendingSubmissions.filter {
                it.moderationStatus != ModerationStatus.REMOVED
            }
            val removedOnlySubmissions = state.pendingSubmissions.filter {
                it.moderationStatus == ModerationStatus.REMOVED
            }
            profileArtistSongsSection(
                songs = sortedArtistSongs,
                onPlaySong = onPlayRecentSong,
                horizontalPadding = sectionPad,
                currentUserUid = user.uid,
                onReportPublisherSong = { song ->
                    reportingPublisherSong = song
                    reportPublisherReason = ""
                },
                expanded = showAllProfileSongs,
                onToggleExpanded = { showAllProfileSongs = !showAllProfileSongs }
            )
            profileArtistAlbumsSection(
                albums = state.publishedAlbums,
                onAlbumClick = onAlbumClick,
                horizontalPadding = sectionPad,
                expanded = showAllProfileAlbums,
                onToggleExpanded = { showAllProfileAlbums = !showAllProfileAlbums }
            )
            profileArtistPlaylistsSection(
                playlists = state.myPlaylists,
                onPlaylistClick = onPlaylistClick,
                horizontalPadding = sectionPad,
                expanded = showAllProfilePlaylists,
                onToggleExpanded = { showAllProfilePlaylists = !showAllProfilePlaylists }
            )
            profilePendingSubmissionsSection(
                pendingSubmissions = pendingOnlySubmissions,
                horizontalPadding = sectionPad,
                expanded = showAllProfilePending,
                onToggleExpanded = { showAllProfilePending = !showAllProfilePending }
            )
            if (removedOnlySubmissions.isNotEmpty()) {
                profileRemovedSubmissionsSection(
                    removedSubmissions = removedOnlySubmissions,
                    horizontalPadding = sectionPad
                )
            }
            profileRelatedPlaylistsSection(
                playlists = state.relatedPlaylists,
                onPlaylistClick = onPlaylistClick,
                horizontalPadding = sectionPad,
                expanded = showAllProfileRelated,
                onToggleExpanded = { showAllProfileRelated = !showAllProfileRelated }
            )
        } else if (user != null && state.visibility.playlists) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.profile_playlists_title),
                        modifier = Modifier.semantics { heading() },
                        color = GrandSoniqTextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onCreatePlaylistClick) {
                        Icon(
                            imageVector = GrandSoniqIcons.Add,
                            contentDescription = stringResource(R.string.profile_add_playlist_desc),
                            tint = GrandSoniqAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            if (state.isLoading && state.myPlaylists.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = GrandSoniqAccent, modifier = Modifier.size(28.dp))
                    }
                }
            } else if (state.myPlaylists.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.profile_no_playlists_title),
                            color = GrandSoniqTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = stringResource(R.string.profile_no_playlists_subtitle),
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onCreatePlaylistClick,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ProfileOutlineColor),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.profile_add_playlist_desc),
                                color = GrandSoniqTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else {
                items(state.myPlaylists, key = { "pl_${it.id}" }) { playlist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPlaylistClick(playlist.id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GrandSoniqArtwork(
                            url = playlist.coverUrl,
                            modifier = Modifier.size(56.dp),
                            shape = RoundedCornerShape(6.dp),
                            fallbackIcon = GrandSoniqIcons.QueueMusic,
                            iconSizeFraction = 0.44f
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = playlist.name,
                                color = GrandSoniqTextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val visibilityText = stringResource(
                                if (playlist.isPublic) R.string.playlist_visibility_public else R.string.playlist_visibility_private
                            )
                            Text(
                                text = stringResource(R.string.profile_playlist_meta_format, playlist.songIds.size, visibilityText),
                                color = GrandSoniqTextMuted,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        if (user != null && !isStrictGovernance && !isAdminOrEditor && !isArtistMode) {
            profileRecentSection(state, onSelectRecentTab, onToggleShowAllRecent, onArtistClick, onPlayRecentSong)
        }
    }

    reportingPublisherSong?.let { targetSong ->
        AlertDialog(
            onDismissRequest = {
                reportingPublisherSong = null
                reportPublisherReason = ""
            },
            containerColor = GrandSoniqPanel,
            title = {
                Text(
                    text = stringResource(R.string.profile_report_publisher_title),
                    color = GrandSoniqTextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.profile_report_publisher_body, targetSong.title),
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = reportPublisherReason,
                        onValueChange = { reportPublisherReason = it },
                        label = { Text(stringResource(R.string.profile_report_publisher_reason_label)) },
                        minLines = 3,
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GrandSoniqAccent,
                            unfocusedBorderColor = GrandSoniqDivider,
                            focusedTextColor = GrandSoniqTextPrimary,
                            unfocusedTextColor = GrandSoniqTextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = reportPublisherReason.trim().isNotBlank(),
                    onClick = {
                        onReportPublisherSong(targetSong, reportPublisherReason.trim())
                        reportingPublisherSong = null
                        reportPublisherReason = ""
                    }
                ) {
                    Text(
                        text = stringResource(R.string.profile_report_publisher_submit),
                        color = if (reportPublisherReason.trim().isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        reportingPublisherSong = null
                        reportPublisherReason = ""
                    }
                ) {
                    Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
                }
            }
        )
    }
}

@Composable
private fun ProfileCatalogTabsSection(
    state: ProfileUiState,
    displayName: String,
    canOpenPlaylists: Boolean,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onPlaySong: (Song) -> Unit
) {
    var selectedCatalogTab by remember { mutableIntStateOf(0) }
    val pubAudioPreview = rememberGovernanceAudioPreviewState()
    val songsById = remember(state.publishedSongs) { state.publishedSongs.associateBy { it.id } }
    var expandedAlbumId by remember { mutableStateOf<String?>(null) }
    var expandedPlaylistId by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.profile_pub_catalog_title),
            modifier = Modifier.semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                stringResource(R.string.gov_pub_catalog_albums, state.publishedAlbums.size),
                stringResource(R.string.gov_pub_catalog_playlists, state.myPlaylists.size),
                stringResource(R.string.gov_pub_catalog_songs, state.publishedSongs.size)
            ).forEachIndexed { idx, label ->
                RecentModeChip(
                    label = label,
                    selected = selectedCatalogTab == idx,
                    onClick = { selectedCatalogTab = idx }
                )
            }
        }
        when (selectedCatalogTab) {
            0 -> {
                if (state.publishedAlbums.isEmpty()) {
                    Text(stringResource(R.string.profile_pub_albums_empty), color = GrandSoniqTextMuted, fontSize = 13.sp)
                } else {
                    state.publishedAlbums.forEach { album ->
                        val artistLabel = album.artistName.takeIf {
                            it.isNotBlank() && !it.equals(displayName, ignoreCase = true)
                        }.orEmpty()
                        val isExpanded = expandedAlbumId == album.id
                        val albumTracks = remember(album.id, album.songIds, album.tracks, songsById, state.publishedSongs) {
                            buildList {
                                val seen = mutableSetOf<String>()
                                album.tracks.forEach { t -> if (seen.add(t.id)) add(t) }
                                album.songIds.forEach { sid ->
                                    songsById[sid]?.let { t -> if (seen.add(t.id)) add(t) }
                                }
                                state.publishedSongs
                                    .filter { it.albumId == album.id && it.id !in seen }
                                    .sortedBy { it.title.lowercase() }
                                    .forEach { t -> if (seen.add(t.id)) add(t) }
                            }
                        }
                        val trackCount = maxOf(album.songIds.size, albumTracks.size)
                        val subtitle = buildList {
                            if (artistLabel.isNotBlank()) add(artistLabel)
                            if (trackCount > 0) add(stringResource(R.string.gov_editor_album_tracks_count, trackCount))
                        }.joinToString(" · ")
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (canOpenPlaylists) {
                                            onAlbumClick(album.id)
                                        } else {
                                            expandedAlbumId = if (isExpanded) null else album.id
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GrandSoniqArtwork(
                                    url = album.coverUrl,
                                    modifier = Modifier.size(52.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    fallbackIcon = GrandSoniqIcons.Album
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(album.title, color = GrandSoniqTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            subtitle,
                                            color = GrandSoniqTextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (!canOpenPlaylists) {
                                    Icon(
                                        imageVector = GrandSoniqIcons.ChevronDown,
                                        contentDescription = null,
                                        tint = GrandSoniqTextMuted,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .rotate(if (isExpanded) 180f else 0f)
                                    )
                                }
                            }
                            if (!canOpenPlaylists && isExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, bottom = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (albumTracks.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.album_empty_songs),
                                            color = GrandSoniqTextMuted,
                                            fontSize = 12.sp
                                        )
                                    }
                                    albumTracks.forEach { track ->
                                        val audioUrl = track.audioUrls.high
                                            .ifBlank { track.audioUrls.normal }
                                            .ifBlank { track.audioUrls.lossless }
                                            .ifBlank { track.audioUrl }
                                        val key = "prof_alb_${album.id}_${track.id}"
                                        val isActive = pubAudioPreview.activeAudioKey == key
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = audioUrl.isNotBlank()) {
                                                    pubAudioPreview.toggle(key, audioUrl)
                                                }
                                                .padding(vertical = 4.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isActive && pubAudioPreview.isAudioPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                                contentDescription = stringResource(R.string.common_play),
                                                tint = if (audioUrl.isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = track.title,
                                                color = GrandSoniqTextPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (isActive) {
                                            SubmissionAudioPreviewBar(
                                                audioUrl = audioUrl,
                                                durationMs = if (pubAudioPreview.audioTotalMs > 0L) pubAudioPreview.audioTotalMs else track.duration,
                                                positionMs = pubAudioPreview.audioPosMs,
                                                isActive = true,
                                                isPlaying = pubAudioPreview.isAudioPlaying,
                                                isPreparing = pubAudioPreview.isAudioPreparing,
                                                hasError = pubAudioPreview.audioPreviewFailedKey == key,
                                                onTogglePlay = { pubAudioPreview.toggle(key, audioUrl) },
                                                onSeekTo = { pubAudioPreview.seekTo(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                if (state.myPlaylists.isEmpty()) {
                    Text(stringResource(R.string.profile_pub_playlists_empty), color = GrandSoniqTextMuted, fontSize = 13.sp)
                } else {
                    state.myPlaylists.forEach { playlist ->
                        val isExpanded = expandedPlaylistId == playlist.id
                        val plTracks = remember(playlist.id, playlist.songIds, songsById) {
                            playlist.songIds.mapNotNull { songsById[it] }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (canOpenPlaylists) {
                                            onPlaylistClick(playlist.id)
                                        } else if (plTracks.isNotEmpty()) {
                                            expandedPlaylistId = if (isExpanded) null else playlist.id
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GrandSoniqArtwork(
                                    url = playlist.coverUrl,
                                    modifier = Modifier.size(52.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    fallbackIcon = GrandSoniqIcons.QueueMusic
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(playlist.name, color = GrandSoniqTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        stringResource(R.string.gov_editor_playlist_tracks_count, playlist.songIds.size),
                                        color = GrandSoniqTextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            if (!canOpenPlaylists && isExpanded && plTracks.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, bottom = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    plTracks.forEach { track ->
                                        val audioUrl = track.audioUrls.high
                                            .ifBlank { track.audioUrls.normal }
                                            .ifBlank { track.audioUrls.lossless }
                                            .ifBlank { track.audioUrl }
                                        val key = "prof_pl_${playlist.id}_${track.id}"
                                        val isActive = pubAudioPreview.activeAudioKey == key
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = audioUrl.isNotBlank()) {
                                                    pubAudioPreview.toggle(key, audioUrl)
                                                }
                                                .padding(vertical = 4.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isActive && pubAudioPreview.isAudioPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                                contentDescription = stringResource(R.string.common_play),
                                                tint = if (audioUrl.isNotBlank()) GrandSoniqAccent else GrandSoniqTextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = track.title,
                                                color = GrandSoniqTextPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (isActive) {
                                            SubmissionAudioPreviewBar(
                                                audioUrl = audioUrl,
                                                durationMs = if (pubAudioPreview.audioTotalMs > 0L) pubAudioPreview.audioTotalMs else track.duration,
                                                positionMs = pubAudioPreview.audioPosMs,
                                                isActive = true,
                                                isPlaying = pubAudioPreview.isAudioPlaying,
                                                isPreparing = pubAudioPreview.isAudioPreparing,
                                                hasError = pubAudioPreview.audioPreviewFailedKey == key,
                                                onTogglePlay = { pubAudioPreview.toggle(key, audioUrl) },
                                                onSeekTo = { pubAudioPreview.seekTo(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                if (state.publishedSongs.isEmpty()) {
                    Text(stringResource(R.string.profile_pub_songs_empty), color = GrandSoniqTextMuted, fontSize = 13.sp)
                } else {
                    val locale = LocalConfiguration.current.locales[0]
                    state.publishedSongs.forEach { song ->
                        val artistLabel = song.artistName.takeIf {
                            it.isNotBlank() && !it.equals(displayName, ignoreCase = true)
                        }.orEmpty()
                        val subtitle = buildList {
                            if (artistLabel.isNotBlank()) add(artistLabel)
                            add(stringResource(R.string.gov_editor_plays_count, formatCount(locale, song.playCount)))
                        }.joinToString(" · ")
                        val songAudioUrl = song.audioUrls.high
                            .ifBlank { song.audioUrls.normal }
                            .ifBlank { song.audioUrls.lossless }
                            .ifBlank { song.audioUrl }
                        val songKey = "prof_song_${song.id}"
                        val isSongActive = pubAudioPreview.activeAudioKey == songKey
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (canOpenPlaylists) {
                                            onPlaySong(song)
                                        } else if (songAudioUrl.isNotBlank()) {
                                            pubAudioPreview.toggle(songKey, songAudioUrl)
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GrandSoniqArtwork(
                                    url = song.coverUrl,
                                    modifier = Modifier.size(52.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    fallbackIcon = GrandSoniqIcons.MusicNote
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(song.title, color = GrandSoniqTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        subtitle,
                                        color = GrandSoniqTextMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!canOpenPlaylists && songAudioUrl.isNotBlank()) {
                                    IconButton(
                                        onClick = { pubAudioPreview.toggle(songKey, songAudioUrl) },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSongActive && pubAudioPreview.isAudioPlaying) GrandSoniqIcons.Pause else GrandSoniqIcons.Play,
                                            contentDescription = stringResource(R.string.common_play),
                                            tint = GrandSoniqAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            if (!canOpenPlaylists && isSongActive) {
                                SubmissionAudioPreviewBar(
                                    audioUrl = songAudioUrl,
                                    durationMs = if (pubAudioPreview.audioTotalMs > 0L) pubAudioPreview.audioTotalMs else song.duration,
                                    positionMs = pubAudioPreview.audioPosMs,
                                    isActive = true,
                                    isPlaying = pubAudioPreview.isAudioPlaying,
                                    isPreparing = pubAudioPreview.isAudioPreparing,
                                    hasError = pubAudioPreview.audioPreviewFailedKey == keyOrSong(songKey),
                                    onTogglePlay = { pubAudioPreview.toggle(songKey, songAudioUrl) },
                                    onSeekTo = { pubAudioPreview.seekTo(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun keyOrSong(k: String): String = k

private const val PROFILE_LIST_PREVIEW_COUNT = 5

private fun LazyListScope.profileExpandToggleItem(
    key: String,
    totalCount: Int,
    expanded: Boolean,
    horizontalPadding: Dp,
    onToggle: () -> Unit
) {
    if (totalCount <= PROFILE_LIST_PREVIEW_COUNT) return
    item(key = key) {
        TextButton(
            onClick = onToggle,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        ) {
            Text(
                text = if (expanded) {
                    stringResource(R.string.profile_see_less)
                } else {
                    stringResource(R.string.profile_see_more, totalCount - PROFILE_LIST_PREVIEW_COUNT)
                },
                color = GrandSoniqAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun LazyListScope.profileArtistSongsSection(
    songs: List<Song>,
    onPlaySong: (Song) -> Unit,
    horizontalPadding: Dp = 0.dp,
    currentUserUid: String = "",
    onReportPublisherSong: ((Song) -> Unit)? = null,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {}
) {
    item {
        Text(
            text = stringResource(R.string.profile_artist_songs_title, songs.size),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 20.dp, bottom = 10.dp)
                .semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    if (songs.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.profile_artist_songs_empty),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPadding)
            )
        }
    } else {
        val visibleSongs = if (expanded) songs else songs.take(PROFILE_LIST_PREVIEW_COUNT)
        items(visibleSongs.size, key = { idx -> "artist_song_${visibleSongs[idx].id}" }) { index ->
            val song = visibleSongs[index]
            val canReportPublisher = onReportPublisherSong != null &&
                song.publisherId.isNotBlank() &&
                currentUserUid.isNotBlank() &&
                song.submittedByUid != currentUserUid
            var menuExpanded by remember(song.id) { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GrandSoniqPanel)
                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                    .clickable { onPlaySong(song) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${index + 1}",
                    color = if (index < 3) GrandSoniqAccent else GrandSoniqTextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(22.dp)
                )
                GrandSoniqArtwork(
                    url = song.coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(6.dp),
                    fallbackIcon = GrandSoniqIcons.MusicNote
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = song.title,
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOfNotNull(
                        song.artistName.takeIf { it.isNotBlank() },
                        if (song.playCount > 0L) NumberFormat.getIntegerInstance().format(song.playCount) else null
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            color = GrandSoniqTextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = GrandSoniqIcons.MoreVert,
                            contentDescription = stringResource(R.string.common_more_options),
                            tint = GrandSoniqTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = GrandSoniqPanel
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_play), color = GrandSoniqTextPrimary, fontSize = 13.sp) },
                            onClick = {
                                menuExpanded = false
                                onPlaySong(song)
                            }
                        )
                        if (canReportPublisher) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.profile_report_publisher_action),
                                        color = Color(0xFFFFB74D),
                                        fontSize = 13.sp
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onReportPublisherSong?.invoke(song)
                                }
                            )
                        }
                    }
                }
            }
        }
        profileExpandToggleItem(
            key = "expand_profile_songs",
            totalCount = songs.size,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggleExpanded
        )
    }
}

private fun LazyListScope.profileArtistAlbumsSection(
    albums: List<Album>,
    onAlbumClick: (String) -> Unit,
    horizontalPadding: Dp = 0.dp,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {}
) {
    item {
        Text(
            text = stringResource(R.string.profile_artist_albums_title, albums.size),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 24.dp, bottom = 10.dp)
                .semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    if (albums.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.profile_artist_albums_empty),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPadding)
            )
        }
    } else {
        val visibleAlbums = if (expanded) albums else albums.take(PROFILE_LIST_PREVIEW_COUNT)
        items(visibleAlbums, key = { "artist_album_${it.id}" }) { album ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GrandSoniqPanel)
                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                    .clickable { onAlbumClick(album.id) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = album.coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(6.dp),
                    fallbackIcon = GrandSoniqIcons.Album
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = album.title,
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.gov_editor_playlist_tracks_count, album.songIds.size),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }
        profileExpandToggleItem(
            key = "expand_profile_albums",
            totalCount = albums.size,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggleExpanded
        )
    }
}

private fun LazyListScope.profileArtistPlaylistsSection(
    playlists: List<Playlist>,
    onPlaylistClick: (String) -> Unit,
    horizontalPadding: Dp = 0.dp,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {}
) {
    item {
        Text(
            text = stringResource(R.string.profile_artist_playlists_title, playlists.size),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 24.dp, bottom = 10.dp)
                .semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    if (playlists.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.profile_artist_playlists_empty),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPadding)
            )
        }
    } else {
        val visiblePlaylists = if (expanded) playlists else playlists.take(PROFILE_LIST_PREVIEW_COUNT)
        items(visiblePlaylists, key = { "artist_pl_${it.id}" }) { playlist ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GrandSoniqPanel)
                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                    .clickable { onPlaylistClick(playlist.id) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = playlist.coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(6.dp),
                    fallbackIcon = GrandSoniqIcons.QueueMusic
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = playlist.name,
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.gov_editor_playlist_tracks_count, playlist.songIds.size),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }
        profileExpandToggleItem(
            key = "expand_profile_playlists",
            totalCount = playlists.size,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggleExpanded
        )
    }
}

private fun LazyListScope.profileRemovedSubmissionsSection(
    removedSubmissions: List<CatalogSubmission>,
    horizontalPadding: Dp = 0.dp
) {
    item {
        Text(
            text = stringResource(R.string.profile_removed_works_title, removedSubmissions.size),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 24.dp, bottom = 10.dp)
                .semantics { heading() },
            color = Color(0xFFFF7D7D),
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    items(removedSubmissions, key = { "removed_${it.type}_${it.id}" }) { sub ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(GrandSoniqPanel)
                .border(1.dp, Color(0xFFFF7D7D).copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GrandSoniqArtwork(
                    url = sub.coverUrl,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(6.dp),
                    fallbackIcon = if (sub.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = sub.title,
                        color = GrandSoniqTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val typeLabel = stringResource(
                        if (sub.type == "album") R.string.gov_artist_album_tab else R.string.gov_artist_song_tab
                    )
                    Text(
                        text = listOfNotNull(typeLabel, sub.artistName.takeIf { it.isNotBlank() }).joinToString(" · "),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(sub.moderationStatus.displayNameRes),
                    color = Color(0xFFFF7D7D),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (sub.reviewNote.isNotBlank()) {
                Text(
                    text = sub.reviewNote,
                    color = Color(0xFFFF9B9B),
                    fontSize = 12.sp
                )
            }
        }
    }
}

internal fun LazyListScope.profilePendingSubmissionsSection(
    pendingSubmissions: List<CatalogSubmission>,
    horizontalPadding: Dp = 0.dp,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {}
) {
    item {
        Text(
            text = stringResource(R.string.profile_pending_works_title),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 24.dp, bottom = 10.dp)
                .semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    if (pendingSubmissions.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.profile_pending_works_empty),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPadding)
            )
        }
    } else {
        val visiblePending = if (expanded) pendingSubmissions else pendingSubmissions.take(PROFILE_LIST_PREVIEW_COUNT)
        items(visiblePending, key = { "pending_${it.type}_${it.id}" }) { sub ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GrandSoniqPanel)
                    .border(1.dp, GrandSoniqDivider, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GrandSoniqArtwork(
                        url = sub.coverUrl,
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(6.dp),
                        fallbackIcon = if (sub.type == "album") GrandSoniqIcons.Album else GrandSoniqIcons.MusicNote
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = sub.title,
                            color = GrandSoniqTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val typeLabel = stringResource(
                            if (sub.type == "album") R.string.gov_artist_album_tab else R.string.gov_artist_song_tab
                        )
                        Text(
                            text = listOfNotNull(typeLabel, sub.artistName.takeIf { it.isNotBlank() }).joinToString(" · "),
                            color = GrandSoniqTextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(sub.moderationStatus.displayNameRes),
                        color = if (sub.moderationStatus == ModerationStatus.REJECTED || sub.moderationStatus == ModerationStatus.REMOVED) {
                            Color(0xFFFF7D7D)
                        } else {
                            GrandSoniqAccent
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (sub.reviewNote.isNotBlank()) {
                    Text(
                        text = sub.reviewNote,
                        color = Color(0xFFFF9B9B),
                        fontSize = 12.sp
                    )
                }
            }
        }
        profileExpandToggleItem(
            key = "expand_profile_pending",
            totalCount = pendingSubmissions.size,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggleExpanded
        )
    }
}

internal fun LazyListScope.profileRelatedPlaylistsSection(
    playlists: List<Playlist>,
    onPlaylistClick: (String) -> Unit,
    horizontalPadding: Dp = 0.dp,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {}
) {
    item {
        Text(
            text = stringResource(R.string.profile_related_playlists_title),
            modifier = Modifier
                .padding(horizontal = horizontalPadding)
                .padding(top = 22.dp, bottom = 10.dp)
                .semantics { heading() },
            color = GrandSoniqTextPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
    if (playlists.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.profile_related_playlists_empty),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = horizontalPadding)
            )
        }
    } else {
        val visibleRelated = if (expanded) playlists else playlists.take(PROFILE_LIST_PREVIEW_COUNT)
        items(visibleRelated, key = { "rel_pl_${it.id}" }) { playlist ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onPlaylistClick(playlist.id) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GrandSoniqArtwork(
                    url = playlist.coverUrl,
                    modifier = Modifier.size(50.dp),
                    shape = RoundedCornerShape(6.dp),
                    fallbackIcon = GrandSoniqIcons.QueueMusic
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = playlist.name,
                        color = GrandSoniqTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.gov_editor_playlist_tracks_count, playlist.songIds.size),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }
        profileExpandToggleItem(
            key = "expand_profile_related",
            totalCount = playlists.size,
            expanded = expanded,
            horizontalPadding = horizontalPadding,
            onToggle = onToggleExpanded
        )
    }
}

internal fun LazyListScope.profileRecentSection(
    state: ProfileUiState,
    onSelectRecentTab: (ProfileRecentTab) -> Unit,
    onToggleShowAllRecent: () -> Unit,
    onArtistClick: (String) -> Unit,
    onPlayRecentSong: (Song) -> Unit
) {
    if (!state.visibility.recent) return
    val visibleArtists = if (state.showAllRecent) {
        state.recentArtists
    } else {
        state.recentArtists.take(3)
    }
    val visibleSongs = if (state.showAllRecent) {
        state.recentSongs
    } else {
        state.recentSongs.take(3)
    }

    item {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 26.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (state.selectedRecentTab == ProfileRecentTab.ARTISTS) {
                    stringResource(R.string.profile_recent_artists_title)
                } else {
                    stringResource(R.string.profile_recent_songs_title)
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                color = GrandSoniqTextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (state.visibility.recentArtists && state.visibility.recentSongs) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RecentModeChip(
                    label = stringResource(R.string.profile_tab_artists),
                    selected = state.selectedRecentTab == ProfileRecentTab.ARTISTS,
                    onClick = { onSelectRecentTab(ProfileRecentTab.ARTISTS) }
                )
                RecentModeChip(
                    label = stringResource(R.string.profile_tab_songs),
                    selected = state.selectedRecentTab == ProfileRecentTab.SONGS,
                    onClick = { onSelectRecentTab(ProfileRecentTab.SONGS) }
                )
            }
        }
    }

    when (state.selectedRecentTab) {
        ProfileRecentTab.ARTISTS -> {
            if (state.recentArtists.isEmpty() && !state.isLoading) {
                item {
                    Text(
                        text = stringResource(R.string.profile_recent_artists_empty),
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp
                    )
                }
            } else {
                items(visibleArtists, key = { "artist_${it.id}" }) { artist ->
                    RecentArtistRow(
                        artist = artist,
                        onClick = { onArtistClick(artist.id) }
                    )
                }
                if (state.recentArtists.size > 3) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(
                                onClick = onToggleShowAllRecent,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, ProfileOutlineColor),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = stringResource(if (state.showAllRecent) R.string.profile_collapse else R.string.profile_see_all_artists),
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        ProfileRecentTab.SONGS -> {
            if (state.recentSongs.isEmpty() && !state.isLoading) {
                item {
                    Text(
                        text = stringResource(R.string.profile_recent_songs_empty),
                        color = GrandSoniqTextMuted,
                        fontSize = 13.sp
                    )
                }
            } else {
                items(visibleSongs, key = { "song_${it.id}" }) { song ->
                    RecentSongRow(
                        song = song,
                        onClick = { onPlayRecentSong(song) }
                    )
                }
                if (state.recentSongs.size > 3) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(
                                onClick = onToggleShowAllRecent,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, ProfileOutlineColor),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = stringResource(if (state.showAllRecent) R.string.profile_collapse else R.string.profile_see_all_songs),
                                    color = GrandSoniqTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        color = if (selected) GrandSoniqOnAccent else GrandSoniqTextMuted,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) GrandSoniqAccent else GrandSoniqElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun RecentArtistRow(
    artist: Artist,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtistInitialAvatar(
            name = artist.name,
            avatarUrl = artist.avatarUrl,
            size = 56.dp
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val locale = LocalConfiguration.current.locales[0]
            Text(
                text = artist.name.ifBlank { stringResource(R.string.common_artist) },
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.profile_artist_followers_format, formatCount(locale, artist.followerCount)),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentSongRow(
    song: Song,
    onClick: () -> Unit
) {
    val availability = songPlaybackAvailability(song)
    val playClick = songPlaybackAvailabilityClick(song, onPlay = onClick)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = playClick)
            .alpha(if (availability == SongPlaybackAvailability.AVAILABLE) 1f else 0.45f)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GrandSoniqArtwork(
            url = song.coverUrl,
            modifier = Modifier.size(56.dp),
            shape = RoundedCornerShape(6.dp),
            fallbackIcon = GrandSoniqIcons.MusicNote
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = song.title,
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val artistFallback = stringResource(R.string.common_artist)
            Text(
                text = buildString {
                    append(song.artistName.ifBlank { artistFallback })
                    if (song.duration > 0L) {
                        append(" · ${DateTimeUtils.formatTrackDuration(song.duration)}")
                    }
                },
                color = GrandSoniqTextMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SongPlaybackStatusIcon(availability)
    }
}

@Composable
private fun EditProfileDialog(
    initialName: String,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = {
            Text(text = stringResource(R.string.profile_edit_title), fontWeight = FontWeight.Bold, fontSize = 19.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.auth_display_name_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GrandSoniqAccent,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary,
                        cursorColor = GrandSoniqAccent,
                        focusedLabelColor = GrandSoniqAccent,
                        unfocusedLabelColor = GrandSoniqTextMuted
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = onSwitchAccount,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(stringResource(R.string.profile_switch_account), color = GrandSoniqAccent)
                }
                TextButton(
                    onClick = onSignOut,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(stringResource(R.string.common_sign_out), color = Color(0xFFFF7A7A))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name) },
                enabled = !isSaving && name.isNotBlank(),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent
                )
            ) {
                Text(stringResource(R.string.common_save), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
            }
        }
    )
}

@Composable
private fun ProfileFollowCount(count: Long, label: String) {
    val locale = LocalConfiguration.current.locales[0]
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold)) {
                append(formatCount(locale, count))
            }
            append(" ")
            append(label)
        },
        color = GrandSoniqTextMuted,
        fontSize = 13.sp,
        lineHeight = 18.sp
    )
}

@Composable
private fun ArtistProfileEditDialog(
    artist: Artist,
    isSaving: Boolean,
    saveError: String?,
    onUploadAvatar: suspend (Uri) -> Result<String>,
    onUploadCover: suspend (Uri) -> Result<String>,
    onDismiss: () -> Unit,
    onSave: (name: String, bio: String, avatarUrl: String, coverUrl: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember(artist.id, artist.name) { mutableStateOf(artist.name) }
    var bio by remember(artist.id, artist.bio) { mutableStateOf(artist.bio) }
    var avatarUrl by remember(artist.id, artist.avatarUrl) { mutableStateOf(artist.avatarUrl) }
    var coverUrl by remember(artist.id, artist.coverUrl) { mutableStateOf(artist.coverUrl) }
    var isUploading by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                try {
                    onUploadAvatar(uri)
                        .onSuccess { avatarUrl = it }
                        .onFailure { uploadError = it.localizedMessage }
                } finally {
                    isUploading = false
                }
            }
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                try {
                    onUploadCover(uri)
                        .onSuccess { coverUrl = it }
                        .onFailure { uploadError = it.localizedMessage }
                } finally {
                    isUploading = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving && !isUploading) onDismiss() },
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        title = {
            Text(
                text = stringResource(R.string.gov_artist_profile_section),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(108.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GrandSoniqElevated)
                ) {
                    if (coverUrl.isNotBlank()) {
                        GrandSoniqArtwork(
                            url = coverUrl,
                            modifier = Modifier.fillMaxSize(),
                            shape = RoundedCornerShape(12.dp),
                            fallbackIcon = GrandSoniqIcons.Album
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    ) {
                        GrandSoniqArtwork(
                            url = avatarUrl,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .border(2.dp, GrandSoniqAccent, CircleShape),
                            shape = CircleShape,
                            fallbackIcon = GrandSoniqIcons.Person
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { runCatching { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                        enabled = !isUploading && !isSaving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_pick_avatar_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                    }
                    OutlinedButton(
                        onClick = { runCatching { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                        enabled = !isUploading && !isSaving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.gov_pick_cover_btn), fontSize = 12.sp, color = GrandSoniqAccent)
                    }
                }
                if (isUploading) {
                    Text(stringResource(R.string.gov_uploading_media), fontSize = 11.sp, color = GrandSoniqAccent)
                }
                UploadedImageDemoCard(
                    imageUrl = avatarUrl,
                    label = stringResource(R.string.gov_pick_avatar_btn),
                    isCircle = true,
                    onClear = { avatarUrl = "" }
                )
                UploadedImageDemoCard(
                    imageUrl = coverUrl,
                    label = stringResource(R.string.gov_pick_cover_btn),
                    isWide = true,
                    onClear = { coverUrl = "" }
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.gov_artist_name_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GrandSoniqAccent,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary,
                        cursorColor = GrandSoniqAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text(stringResource(R.string.gov_artist_bio)) },
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GrandSoniqAccent,
                        unfocusedBorderColor = GrandSoniqDivider,
                        focusedTextColor = GrandSoniqTextPrimary,
                        unfocusedTextColor = GrandSoniqTextPrimary,
                        cursorColor = GrandSoniqAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                val errorText = uploadError ?: saveError
                if (!errorText.isNullOrBlank()) {
                    Text(text = errorText, color = Color(0xFFFF7D7D), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), bio.trim(), avatarUrl.trim(), coverUrl.trim()) },
                enabled = name.isNotBlank() && !isSaving && !isUploading,
                colors = ButtonDefaults.buttonColors(containerColor = GrandSoniqAccent, contentColor = GrandSoniqOnAccent)
            ) {
                Text(stringResource(R.string.gov_artist_profile_update_btn), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving && !isUploading) {
                Text(stringResource(R.string.common_cancel), color = GrandSoniqTextMuted)
            }
        }
    )
}

private fun formatCount(locale: Locale, count: Long): String =
    NumberFormat.getIntegerInstance(locale).format(count)

@Preview(showBackground = true, backgroundColor = 0xFF101311, heightDp = 820)
@Preview(
    name = "Màn hình nhỏ, chữ lớn",
    showBackground = true,
    backgroundColor = 0xFF101311,
    widthDp = 320,
    heightDp = 640,
    fontScale = 1.3f
)
@Composable
private fun ProfileScreenPreview() {
    val sampleState = ProfileUiState(
        isLoading = false,
        privacy = ProfilePrivacy(),
        user = User(
            uid = "u1",
            displayName = "Thanh Hương",
            followingArtistIds = listOf("a1", "a2", "a3", "a4")
        ),
        myPlaylists = emptyList(),
        recentArtists = listOf(
            Artist(id = "a1", name = "Shartnuss", followerCount = 17_672L),
            Artist(id = "a2", name = "Minh Huy", followerCount = 66_054L)
        )
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        ProfileScreenContent(
            state = sampleState,
            onBack = {},
            onEditProfileClick = {},
            onSettingsClick = {},
            onCreatePlaylistClick = {},
            onPlaylistClick = {},
            onSelectRecentTab = {},
            onToggleShowAllRecent = {},
            onArtistClick = {},
            onPlayRecentSong = {}
        )
    }
}

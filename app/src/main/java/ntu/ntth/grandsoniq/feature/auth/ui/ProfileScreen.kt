package ntu.ntth.grandsoniq.feature.auth.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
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
import androidx.compose.runtime.mutableIntStateOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.SongPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.SongPlaybackStatusIcon
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailability
import ntu.ntth.grandsoniq.core.ui.songPlaybackAvailabilityClick
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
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
    onOpenFollowList: (User, Boolean) -> Unit = { _, _ -> },
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GrandSoniqBackground)
    ) {
        ProfileScreenContent(
            state = state,
            onBack = onBack,
            onEditProfileClick = { viewModel.setProfileSheet(ProfileSheet.EDIT) },
            onSettingsClick = { viewModel.setProfileSheet(ProfileSheet.PRIVACY) },
            onCreatePlaylistClick = { viewModel.setCreatePlaylistDialogVisible(true) },
            onPlaylistClick = onOpenPlaylist,
            onSelectRecentTab = viewModel::selectRecentTab,
            onToggleShowAllRecent = viewModel::toggleShowAllRecent,
            onArtistClick = onOpenArtist,
            onPlayRecentSong = viewModel::playRecentSong,
            onOpenMusicDna = onOpenMusicDna,
            onOpenFollowers = { state.user?.let { onOpenFollowList(it, true) } },
            onOpenFollowing = { state.user?.let { onOpenFollowList(it, false) } },
            modifier = Modifier.homeScrollBlur(blurTop = false),
            contentBottomPadding = HomeDesign.DockContentPadding
        )

        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(HomeDesign.DockFade).homeEdgeTint(top = false)
        )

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
    onOpenFollowing: () -> Unit = {}
) {
    val user = state.user
    val displayName = user?.displayName?.ifBlank { stringResource(R.string.settings_account_fallback) }
        ?: stringResource(R.string.settings_account_fallback)
    var followerCount by remember { mutableIntStateOf(0) }
    var followingUserCount by remember { mutableIntStateOf(user?.followingUserIds?.size ?: 0) }
    val targetUid = if (LocalInspectionMode.current) null else {
        user?.uid?.takeIf { it.isNotBlank() } ?: FirebaseAuth.getInstance().currentUser?.uid
    }
    DisposableEffect(targetUid) {
        if (targetUid.isNullOrBlank()) {
            onDispose {}
        } else {
            val db = FirebaseFirestore.getInstance()
            val userDocRef = db.collection("users").document(targetUid)

            val followersReg = userDocRef.collection("followers")
                .addSnapshotListener { snap, _ ->
                    if (snap != null) followerCount = snap.size()
                }

            val followingReg = userDocRef.collection("following")
                .addSnapshotListener { snap, _ ->
                    if (snap != null) followingUserCount = snap.size()
                }

            onDispose {
                followersReg.remove()
                followingReg.remove()
            }
        }
    }
    val totalFollowingCount = (user?.followingArtistIds?.size ?: 0) + followingUserCount



    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(ProfileGradientTop, ProfileGradientMid, GrandSoniqBackground),
                        endY = 290.dp.toPx()
                    )
                )
            },
        contentPadding = PaddingValues(
            start = HomeDesign.Gutter,
            top = HomeDesign.ProfileBackTop,
            end = HomeDesign.Gutter,
            bottom = contentBottomPadding
        )
    ) {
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
                GrandSoniqArtwork(
                    url = user?.avatarUrl.orEmpty(),
                    modifier = Modifier
                        .size(100.dp)
                        .clip(CircleShape)
                        .border(1.dp, Color(0xFF453B35), CircleShape),
                    shape = CircleShape,
                    fallbackIcon = GrandSoniqIcons.Person,
                    iconSizeFraction = 0.52f
                )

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

                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = GrandSoniqIcons.Settings,
                        contentDescription = stringResource(R.string.profile_privacy_title),
                        tint = GrandSoniqTextMuted,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }

        if (state.visibility.playlists) {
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

        profileRecentSection(state, onSelectRecentTab, onToggleShowAllRecent, onArtistClick, onPlayRecentSong)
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
        GrandSoniqArtwork(
            url = artist.avatarUrl.ifBlank { artist.coverUrl },
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            fallbackIcon = GrandSoniqIcons.Person,
            iconSizeFraction = 0.52f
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

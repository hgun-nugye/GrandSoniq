package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.SkeletonBox
import ntu.ntth.grandsoniq.core.ui.homeEdgeTint
import ntu.ntth.grandsoniq.core.ui.homeScrollBlur
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.core.ui.rememberShimmerProgress
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.feature.auth.ui.followListTitle
import ntu.ntth.grandsoniq.feature.social.viewmodel.FollowListsUiState
import ntu.ntth.grandsoniq.feature.social.viewmodel.SocialViewModel
import ntu.ntth.grandsoniq.ui.theme.FollowListDesign
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

@Composable
internal fun FollowListsRoute(
    ownerUid: String,
    ownerName: String,
    initialFollowers: Boolean,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    viewModel: SocialViewModel = hiltViewModel()
) {
    val state by viewModel.followLists.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorMessage = rememberUpdatedState(stringResource(R.string.follow_list_change_failed))
    LaunchedEffect(ownerUid) { viewModel.loadFollowLists(ownerUid) }
    LaunchedEffect(viewModel) {
        viewModel.followFailed.collect { snackbar.showFeedback(errorMessage.value) }
    }

    Box(Modifier.fillMaxSize()) {
        FollowListsScreen(
            ownerName = ownerName,
            initialFollowers = initialFollowers,
            state = state,
            onBack = onBack,
            onOpenUser = onOpenUser,
            onToggleFollow = viewModel::toggleFollowFromList,
            onRetry = { viewModel.loadFollowLists(ownerUid, retry = true) }
        )
        GrandSoniqSnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun FollowListsScreen(
    ownerName: String,
    initialFollowers: Boolean,
    state: FollowListsUiState,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onToggleFollow: (User) -> Unit,
    onRetry: () -> Unit
) {
    var followers by rememberSaveable(initialFollowers) { mutableStateOf(initialFollowers) }
    var followerQuery by rememberSaveable { mutableStateOf("") }
    var followingQuery by rememberSaveable { mutableStateOf("") }
    val query = if (followers) followerQuery else followingQuery
    val people = if (followers) state.followers else state.following
    val matches = remember(people, query) {
        val key = searchKey(query)
        if (key.isEmpty()) people else people.filter { searchKey(it.displayName).contains(key) }
    }
    val shimmer = if (state.loading) rememberShimmerProgress() else null

    Box(Modifier.fillMaxSize().background(HomeDesign.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize()
                .homeScrollBlur(blurBottom = false, topFade = FollowListDesign.HeaderFade)
                .pointerInput(followers) {
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            if (drag < -56.dp.toPx()) followers = false
                            if (drag > 56.dp.toPx()) followers = true
                        }
                    ) { change, amount ->
                        change.consume()
                        drag += amount
                    }
                },
            contentPadding = PaddingValues(top = FollowListDesign.ContentTop, bottom = FollowListDesign.ContentBottom)
        ) {
            item(key = "tabs") {
                FollowTabs(
                    followers = followers,
                    followerCount = state.followers.size,
                    followingCount = state.followingCount,
                    onSelect = { followers = it },
                    modifier = Modifier.padding(top = 8.dp, start = HomeDesign.Gutter, end = HomeDesign.Gutter)
                )
            }

            when {
                state.hidden -> item(key = "hidden") {
                    FollowCenteredText(stringResource(R.string.profile_hidden_list_title))
                }
                state.failed -> item(key = "error") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 36.dp, start = HomeDesign.Gutter, end = HomeDesign.Gutter),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(stringResource(R.string.follow_list_load_failed), color = HomeDesign.Muted, textAlign = TextAlign.Center)
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry), color = HomeDesign.Lime) }
                    }
                }
                shimmer != null -> items(count = 6, key = { "loading_$it" }) { index ->
                    FollowSkeletonRow(shimmer, modifier = Modifier.padding(top = if (index == 0) 14.dp else 0.dp))
                }
                people.isEmpty() -> item(key = "empty") { FollowEmpty(followers) }
                else -> {
                    item(key = "search") {
                        FollowSearch(
                            query,
                            onChange = { if (followers) followerQuery = it else followingQuery = it },
                            modifier = Modifier.padding(top = 14.dp, bottom = 10.dp, start = HomeDesign.Gutter, end = HomeDesign.Gutter)
                        )
                    }
                    if (matches.isEmpty()) item(key = "no-results") {
                        FollowCenteredText(stringResource(R.string.follow_list_no_results))
                    }
                    items(matches, key = { it.uid }) { person ->
                        FollowPersonRow(
                            person = person,
                            followersTab = followers,
                            following = state.isFollowing(person.uid),
                            showAction = person.uid != state.viewerUid,
                            working = person.uid in state.pending,
                            onOpen = { onOpenUser(person.uid) },
                            onToggle = { onToggleFollow(person) }
                        )
                        if (person.uid != matches.last().uid) HorizontalDivider(
                            Modifier.padding(start = HomeDesign.Gutter + FollowListDesign.AvatarSize + FollowListDesign.RowGap, end = HomeDesign.Gutter),
                            color = HomeDesign.Outline
                        )
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(FollowListDesign.HeaderFade).homeEdgeTint(top = true))
        FollowHeader(ownerName, onBack)
    }
}

@Composable
private fun FollowHeader(ownerName: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(
            start = HomeDesign.ProfileBackStart,
            end = HomeDesign.Gutter,
            top = HomeDesign.ProfileBackTop
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.align(Alignment.Top).size(HomeDesign.ProfileBackTarget).clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(FollowListDesign.TouchTarget)
                    .background(FollowListDesign.HeaderSurface, CircleShape)
                    .border(1.dp, FollowListDesign.HeaderBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(GrandSoniqIcons.Back, stringResource(R.string.common_back), Modifier.size(22.dp), tint = HomeDesign.Text)
            }
        }
        Text(
            ownerName.ifBlank { stringResource(R.string.settings_account_fallback) },
            Modifier.weight(1f).semantics { heading() },
            color = HomeDesign.Text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FollowTabs(
    followers: Boolean,
    followerCount: Int,
    followingCount: Int,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier.fillMaxWidth().heightIn(min = FollowListDesign.TabHeight).clip(CircleShape)
            .background(HomeDesign.Surface).border(1.dp, HomeDesign.Outline, CircleShape)
            .padding(3.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(Modifier.matchParentSize()) {
            val gap = 4.dp
            val width = (maxWidth - gap) / 2
            val indicatorX by animateDpAsState(if (followers) 0.dp else width + gap, tween(200), label = "follow-tab")
            Box(
                Modifier.offset(x = indicatorX).width(width).fillMaxHeight()
                    .padding(vertical = 1.dp).background(HomeDesign.Lime, CircleShape)
            )
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FollowTab(true, followers, followerCount, onSelect, Modifier.weight(1f))
            FollowTab(false, !followers, followingCount, onSelect, Modifier.weight(1f))
        }
    }
}

@Composable
private fun FollowTab(
    followersTab: Boolean,
    selected: Boolean,
    count: Int,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier
) {
    val color = if (selected) HomeDesign.OnLime else HomeDesign.Muted
    Row(
        modifier.heightIn(min = FollowListDesign.TabPillHeight).clip(CircleShape)
            .selectable(selected, role = Role.Tab, onClick = { onSelect(followersTab) })
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(followListTitle(followersTab), Modifier.weight(1f, fill = false), fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, color = color, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.follow_list_count, count),
            Modifier.background(if (selected) FollowListDesign.BadgeSelected else FollowListDesign.BadgeIdle, CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1
        )
    }
}

@Composable
private fun FollowSearch(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.follow_list_search)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = HomeDesign.Text, fontSize = 14.sp),
        cursorBrush = SolidColor(HomeDesign.Lime),
        modifier = modifier.fillMaxWidth().clip(CircleShape).background(HomeDesign.Surface)
            .border(1.dp, HomeDesign.Outline, CircleShape).semantics { contentDescription = label },
        decorationBox = { innerTextField ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = FollowListDesign.SearchHeight).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(GrandSoniqIcons.Search, null, Modifier.size(20.dp), tint = HomeDesign.Muted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, color = HomeDesign.Muted, fontSize = 14.sp)
                    innerTextField()
                }
            }
        }
    )
}

@Composable
private fun FollowPersonRow(
    person: User,
    followersTab: Boolean,
    following: Boolean,
    showAction: Boolean,
    working: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    val name = person.displayName.ifBlank { stringResource(R.string.settings_account_fallback) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = FollowListDesign.RowHeight)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(horizontal = HomeDesign.Gutter, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(FollowListDesign.RowGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FollowAvatar(person, name)
        Text(name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            color = HomeDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showAction) {
            FollowAction(followersTab, following, working, name, onToggle)
        }
    }
}

@Composable
private fun FollowAvatar(person: User, name: String) {
    val colors = FollowListDesign.AvatarColors
    val color = colors[Math.floorMod(person.uid.hashCode(), colors.size)]
    val initials = remember(name) {
        name.trim().split(Regex("\\s+")).take(2)
            .joinToString("") { word -> word.take(1).uppercase() }
    }
    Box(
        Modifier.size(FollowListDesign.AvatarSize).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(initials, color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (person.avatarUrl.isNotBlank()) {
            AsyncImage(person.avatarUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun FollowAction(followersTab: Boolean, following: Boolean, working: Boolean, name: String, onToggle: () -> Unit) {
    val label = stringResource(when {
        following -> R.string.social_status_following
        followersTab -> R.string.social_status_follow_back
        else -> R.string.social_status_follow
    })
    val description = stringResource(when {
        following -> R.string.follow_list_action_unfollow
        followersTab -> R.string.follow_list_action_follow_back
        else -> R.string.follow_list_action_follow
    }, name)
    Box(
        Modifier.heightIn(min = FollowListDesign.TouchTarget).widthIn(max = 160.dp).clip(CircleShape)
            .clickable(enabled = !working, role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        val style = if (following) Modifier.border(1.dp, FollowListDesign.ActionBorder, CircleShape)
        else Modifier.background(HomeDesign.Lime, CircleShape)
        Box(
            Modifier.heightIn(min = FollowListDesign.ButtonHeight).then(style)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, color = if (following) HomeDesign.Text else HomeDesign.OnLime,
                fontSize = 13.sp, fontWeight = if (following) FontWeight.SemiBold else FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun FollowSkeletonRow(shimmer: androidx.compose.runtime.State<Float>, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(FollowListDesign.RowHeight).padding(horizontal = HomeDesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(FollowListDesign.RowGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SkeletonBox(Modifier.size(FollowListDesign.AvatarSize), CircleShape, shimmer)
        Box(Modifier.weight(1f)) {
            SkeletonBox(Modifier.width(112.dp).height(14.dp), shimmerProgress = shimmer)
        }
        SkeletonBox(Modifier.width(106.dp).height(FollowListDesign.ButtonHeight), CircleShape, shimmer)
    }
}

@Composable
private fun FollowEmpty(followers: Boolean) {
    Box(Modifier.fillMaxWidth().padding(top = FollowListDesign.EmptyTop), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = FollowListDesign.EmptyWidth).padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(FollowListDesign.EmptyIconContainer).background(FollowListDesign.EmptyIconBackground, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(GrandSoniqIcons.Group, null, Modifier.size(FollowListDesign.EmptyIconSize), tint = HomeDesign.Lime)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(if (followers) R.string.follow_list_empty_followers else R.string.follow_list_empty_following),
                color = HomeDesign.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(if (followers) R.string.follow_list_empty_followers_description else R.string.follow_list_empty_following_description),
                color = HomeDesign.Muted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun FollowCenteredText(message: String) {
    Text(
        message, Modifier.fillMaxWidth().padding(top = 24.dp, start = HomeDesign.Gutter, end = HomeDesign.Gutter),
        color = HomeDesign.Muted, fontSize = 14.sp, textAlign = TextAlign.Center
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 780, locale = "vi", fontScale = 1.3f)
@Composable
private fun FollowListsPreview() {
    val followers = listOf(User("minh", "Minh Anh"), User("thao", "Thảo Vy"), User("linh", "Linh Đan"))
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        FollowListsScreen(
            "Khánh Nguyễn", true,
            FollowListsUiState("owner", "owner", followers, followers.take(1), setOf("minh"), loading = false),
            {}, {}, {}, {}
        )
    }
}

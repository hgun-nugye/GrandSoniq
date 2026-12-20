package ntu.ntth.grandsoniq.feature.social.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamQueueTrack
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
import ntu.ntth.grandsoniq.feature.social.data.LiveJamSyncStatus
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import kotlin.random.Random

private val JamBackground = HomeDesign.Background
private val JamPanel = BrowseDesign.Surface1
private val JamAccent = BrowseDesign.Lime
private val JamMuted = BrowseDesign.Muted
private val JamSide = 20.dp

/** Thành viên đang ở trong phòng Live Jam. */
internal data class LiveJamMember(
    val id: String,
    val name: String,
    val avatarUrl: String,
    val isHost: Boolean = false,
    val isMe: Boolean = false,
    val isConnected: Boolean = true
)

/** Floating reaction item trên album cover. */
private data class FloatingReaction(
    val id: Long,
    val emoji: String,
    val senderName: String,
    val randomXPercent: Float
)

/** Dữ liệu hiển thị của phòng Live Jam. Map từ model thật sang class này. */
internal data class LiveJamSession(
    val roomId: String = "",
    val title: String = "Live Jam",
    val songTitle: String = "",
    val songArtist: String = "",
    val coverUrl: String = "",
    val addedByUid: String = "",
    val addedByName: String = "",
    val positionSeconds: Int = 0,
    val durationSeconds: Int = 0,
    val isPlaying: Boolean = true,
    val capacity: Int = 6,
    val members: List<LiveJamMember> = emptyList(),
    val inviteLink: String = "",
    val hostId: String = "",
    val isHost: Boolean = false,
    val guestCanControl: Boolean = true,
    val guestCanInvite: Boolean = true,
    val showReactions: Boolean = true,
    val queue: List<LiveJamQueueTrack> = emptyList(),
    val lastReactionEmoji: String? = null,
    val lastReactionFrom: String? = null,
    val lastReactionFromName: String? = null,
    val reactionAtMs: Long = 0L,
    val syncStatus: LiveJamSyncStatus = LiveJamSyncStatus.SYNCED
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveJamPanel(
    session: LiveJamSession,
    friends: List<FriendProfile>,
    onInviteFriend: (String) -> Unit,
    onSendEmoji: (String) -> Unit,
    onLeave: () -> Unit,
    onShare: () -> Unit = {},
    onTogglePlay: () -> Unit = {},
    onSkipNext: () -> Unit = {},
    onToggleGuestControl: (Boolean) -> Unit = {},
    onToggleGuestInvite: (Boolean) -> Unit = {},
    onKickMember: (String) -> Unit = {},
    onTransferHost: (String) -> Unit = {},
    onEndJamForEveryone: () -> Unit = {},
    onRemoveFromQueue: (String) -> Unit = {},
    onAddToQueue: (LiveJamQueueTrack) -> Unit = {}
) {
    var showInvite by rememberSaveable { mutableStateOf(false) }
    var showParticipantsSheet by rememberSaveable { mutableStateOf(false) }
    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showGuestPermissionsDialog by rememberSaveable { mutableStateOf(false) }
    var showExpandedEmojiPicker by rememberSaveable { mutableStateOf(false) }
    var showReportSyncDialog by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showInvite || showParticipantsSheet || showQueueSheet) {
        when {
            showInvite -> showInvite = false
            showParticipantsSheet -> showParticipantsSheet = false
            showQueueSheet -> showQueueSheet = false
            else -> onLeave()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onLeave,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = JamBackground,
        dragHandle = null,
        shape = RoundedCornerShape(0.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = JamSide)
                .padding(top = 8.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            if (showInvite) {
                InvitePage(
                    session = session,
                    friends = friends,
                    onBack = { showInvite = false },
                    onInviteFriend = onInviteFriend,
                    onShare = onShare
                )
            } else {
                JamPage(
                    session = session,
                    onBack = onLeave,
                    onInvite = { showInvite = true },
                    onSendEmoji = onSendEmoji,
                    onTogglePlay = onTogglePlay,
                    onSkipNext = onSkipNext,
                    onLeave = onLeave,
                    onOpenParticipants = { showParticipantsSheet = true },
                    onOpenQueue = { showQueueSheet = true },
                    onOpenGuestPermissions = { showGuestPermissionsDialog = true },
                    onOpenExpandedEmojis = { showExpandedEmojiPicker = true },
                    onReportSync = { showReportSyncDialog = true },
                    onEndJam = onEndJamForEveryone
                )
            }
        }
    }

    // Sheet Danh sách người tham gia
    if (showParticipantsSheet) {
        ParticipantsSheet(
            session = session,
            onDismiss = { showParticipantsSheet = false },
            onInvite = {
                showParticipantsSheet = false
                showInvite = true
            },
            onKick = onKickMember,
            onTransferHost = onTransferHost,
            onLeave = onLeave,
            onEndJam = onEndJamForEveryone
        )
    }

    // Sheet Hàng đợi bài hát
    if (showQueueSheet) {
        QueueSheet(
            session = session,
            onDismiss = { showQueueSheet = false },
            onRemoveTrack = onRemoveFromQueue,
            onAddTrack = onAddToQueue
        )
    }

    // Dialog Quyền Guest (chỉ Host thấy)
    if (showGuestPermissionsDialog) {
        GuestPermissionsDialog(
            guestCanControl = session.guestCanControl,
            guestCanInvite = session.guestCanInvite,
            onDismiss = { showGuestPermissionsDialog = false },
            onToggleControl = onToggleGuestControl,
            onToggleInvite = onToggleGuestInvite
        )
    }

    // Bottom Sheet Bảng chọn Emoji mở rộng
    if (showExpandedEmojiPicker) {
        ExpandedEmojiSheet(
            onDismiss = { showExpandedEmojiPicker = false },
            onSelectEmoji = { emoji ->
                onSendEmoji(emoji)
                showExpandedEmojiPicker = false
            }
        )
    }

    // Dialog Báo cáo sự cố đồng bộ
    val context = LocalContext.current
    if (showReportSyncDialog) {
        AlertDialog(
            onDismissRequest = { showReportSyncDialog = false },
            title = { Text("Báo cáo sự cố đồng bộ", color = Color.White) },
            text = { Text("Nếu phát nhạc bị lệch nhịp hoặc giật lag, hệ thống sẽ tự động gửi gói đồng bộ cứng đến toàn phòng.", color = Color(0xFFCFC8E2)) },
            confirmButton = {
                TextButton(onClick = {
                    showReportSyncDialog = false
                    Toast.makeText(context, "Đã gửi yêu cầu đồng bộ lại", Toast.LENGTH_SHORT).show()
                }) { Text("Gửi đồng bộ lại", color = JamAccent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showReportSyncDialog = false }) { Text("Đóng", color = Color.White) }
            },
            containerColor = Color(0xFF231C30)
        )
    }
}

@Composable
internal fun JamTopBar(
    title: String,
    onBack: () -> Unit,
    showMore: Boolean = false,
    syncStatus: LiveJamSyncStatus = LiveJamSyncStatus.SYNCED,
    onOpenInvite: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onToggleShowReactions: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onReportSync: () -> Unit = {},
    onLeave: () -> Unit = {},
    isHost: Boolean = false
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(JamPanel),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onBack) {
                Icon(GrandSoniqIcons.Back, contentDescription = "Quay lại", tint = Color.White)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val (dotColor, label) = when (syncStatus) {
                    LiveJamSyncStatus.SYNCED -> Pair(Color(0xFF4CAF50), "Đang đồng bộ")
                    LiveJamSyncStatus.RESYNCING -> Pair(Color(0xFFFFC107), "Đang đồng bộ lại")
                    LiveJamSyncStatus.OUT_OF_SYNC -> Pair(Color(0xFFF44336), "Mất đồng bộ")
                }
                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Text(label, color = dotColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (showMore) {
            Box {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(JamPanel)
                        .clickable { menuExpanded = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Tùy chọn", tint = Color.White)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(Color(0xFF292238))
                ) {
                    DropdownMenuItem(
                        text = { Text("Mời bạn bè", color = Color.White) },
                        leadingIcon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = JamAccent) },
                        onClick = { menuExpanded = false; onOpenInvite() }
                    )
                    DropdownMenuItem(
                        text = { Text("Sao chép liên kết", color = Color.White) },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = Color.White) },
                        onClick = { menuExpanded = false; onCopyLink() }
                    )
                    if (isHost) {
                        DropdownMenuItem(
                            text = { Text("Quyền của Guest", color = Color.White) },
                            leadingIcon = { Icon(Icons.Outlined.Group, contentDescription = null, tint = Color.White) },
                            onClick = { menuExpanded = false; onOpenPermissions() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Báo cáo sự cố đồng bộ", color = Color.White) },
                        leadingIcon = { Icon(Icons.Outlined.Sync, contentDescription = null, tint = Color.White) },
                        onClick = { menuExpanded = false; onReportSync() }
                    )
                    DropdownMenuItem(
                        text = { Text("Rời phòng", color = Color(0xFFFF8A80)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = Color(0xFFFF8A80)) },
                        onClick = { menuExpanded = false; onLeave() }
                    )
                }
            }
        }
    }
}

@Composable
private fun JamPage(
    session: LiveJamSession,
    onBack: () -> Unit,
    onInvite: () -> Unit,
    onSendEmoji: (String) -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onLeave: () -> Unit,
    onOpenParticipants: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenGuestPermissions: () -> Unit,
    onOpenExpandedEmojis: () -> Unit,
    onReportSync: () -> Unit,
    onEndJam: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    JamTopBar(
        title = "Live Jam",
        syncStatus = session.syncStatus,
        onBack = onBack,
        showMore = true,
        onOpenInvite = onInvite,
        onCopyLink = {
            clipboard.setText(AnnotatedString(session.inviteLink))
            Toast.makeText(context, "Đã sao chép liên kết phòng", Toast.LENGTH_SHORT).show()
        },
        onOpenPermissions = onOpenGuestPermissions,
        onReportSync = onReportSync,
        onLeave = onLeave,
        isHost = session.isHost
    )

    // Thẻ phòng chính
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A2D5C), Color(0xFF211A31))))
            .padding(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(JamAccent))
            Spacer(Modifier.width(8.dp))
            Text(
                "ĐANG TRỰC TIẾP",
                modifier = Modifier.weight(1f),
                color = JamAccent,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "${session.members.size} / ${session.capacity} người",
                color = Color(0xFFCFC8E2),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { onOpenParticipants() }
            )
        }
        Text(
            session.title,
            modifier = Modifier.padding(top = 14.dp, bottom = 14.dp),
            color = Color.White,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        RoomIdChip(session.roomId, Modifier.padding(bottom = 14.dp))

        // Album cover kèm Lớp Reaction Emoji Nổi
        CoverWithFloatingReactions(
            coverUrl = session.coverUrl,
            lastEmoji = session.lastReactionEmoji,
            lastFrom = session.lastReactionFromName,
            reactionAtMs = session.reactionAtMs
        )

        // Thông tin bài hát
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    session.songTitle.ifBlank { "Chưa phát bài nào" },
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (session.songArtist.isNotBlank()) {
                    Text(
                        session.songArtist,
                        color = JamMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (session.addedByName.isNotBlank()) {
                    Text(
                        "${session.addedByName} đã thêm",
                        color = JamAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Nút Điều khiển phát
            val canControl = session.isHost || session.guestCanControl
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (canControl) JamAccent else Color.Gray.copy(alpha = 0.4f))
                        .clickable(enabled = canControl, role = Role.Button, onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    if (session.isPlaying) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(2) {
                                Box(Modifier.width(3.dp).height(12.dp).clip(RoundedCornerShape(1.dp)).background(JamBackground))
                            }
                        }
                    } else {
                        Text("▶", color = JamBackground, fontSize = 14.sp)
                    }
                }

                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (canControl) Color(0xFF4A3B69) else Color.Gray.copy(alpha = 0.2f))
                        .clickable(enabled = canControl, role = Role.Button, onClick = onSkipNext),
                    contentAlignment = Alignment.Center
                ) {
                    Text("⏭", color = Color.White, fontSize = 14.sp)
                }
            }
        }

        if (!session.isHost && !session.guestCanControl) {
            Text(
                "Chỉ Host mới có quyền điều khiển phát",
                color = Color(0xFFFFB4AB),
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Thanh tiến trình
        val fraction = if (session.durationSeconds > 0) {
            (session.positionSeconds.toFloat() / session.durationSeconds).coerceIn(0f, 1f)
        } else 0f
        Box(
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF4A4358))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(JamAccent)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatJamTime(session.positionSeconds), color = JamMuted, fontSize = 12.sp)
            Text(formatJamTime(session.durationSeconds), color = JamMuted, fontSize = 12.sp)
        }
    }

    // Dải Avatar Thành viên
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FriendSectionTitle("Trong phòng (${session.members.size}/${session.capacity})")
        Text(
            "Xem tất cả ›",
            modifier = Modifier.clickable(role = Role.Button, onClick = onOpenParticipants),
            color = JamAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        session.members.take(5).forEach { member ->
            MemberAvatarBadge(member = member, modifier = Modifier.weight(1f))
        }
        if (session.members.size < session.capacity && (session.isHost || session.guestCanInvite)) {
            Box(
                Modifier
                    .weight(1f)
                    .height(84.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(JamPanel)
                    .clickable(onClick = onInvite),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Add, contentDescription = "Mời", tint = JamAccent, modifier = Modifier.size(24.dp))
                    Text("Mời", color = JamAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // Thanh Reaction Emoji
    ReactionsBar(
        onSendEmoji = onSendEmoji,
        onOpenExpanded = onOpenExpandedEmojis,
        modifier = Modifier.padding(top = 20.dp)
    )

    // Nút Hàng đợi bên dưới
    Box(
        Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF332A47))
            .clickable(role = Role.Button, onClick = onOpenQueue),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.QueueMusic, contentDescription = null, tint = JamAccent, modifier = Modifier.size(20.dp))
            Text(
                "Hàng đợi (${session.queue.size} bài)",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    // Rời phòng hoặc Kết thúc Jam
    Box(
        Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(JamPanel)
            .clickable(role = Role.Button, onClick = onLeave),
        contentAlignment = Alignment.Center
    ) {
        Text("Rời phòng", color = Color(0xFFFF8A80), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Lớp hiển thị Reaction Emoji Nổi trên Album Cover. */
@Composable
private fun CoverWithFloatingReactions(
    coverUrl: String,
    lastEmoji: String?,
    lastFrom: String?,
    reactionAtMs: Long
) {
    val floatingList = remember { mutableStateListOf<FloatingReaction>() }

    LaunchedEffect(reactionAtMs) {
        if (!lastEmoji.isNullOrBlank() && reactionAtMs > 0L) {
            val item = FloatingReaction(
                id = System.currentTimeMillis() + Random.nextLong(1000),
                emoji = lastEmoji,
                senderName = lastFrom.orEmpty().ifBlank { "Bạn bè" },
                randomXPercent = Random.nextFloat() * 0.7f + 0.15f
            )
            floatingList.add(item)
            if (floatingList.size > 8) floatingList.removeAt(0)
            delay(2500)
            floatingList.remove(item)
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5A3F7A), Color(0xFF2A2038))))
    ) {
        if (coverUrl.isNotBlank()) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().fillMaxHeight()
            )
        }

        // Overlay gradient nhẹ để chữ reaction nổi bật
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f))))
        )

        // Các emoji nổi
        floatingList.forEach { item ->
            FloatingEmojiItem(item = item)
        }
    }
}

@Composable
private fun FloatingEmojiItem(item: FloatingReaction) {
    val offsetY = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }

    LaunchedEffect(item.id) {
        launch { offsetY.animateTo(-120f, animationSpec = tween(2200)) }
        launch { delay(1400); alpha.animateTo(0f, animationSpec = tween(800)) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        Row(
            modifier = Modifier
                .offset { IntOffset(x = (item.randomXPercent * 300).toInt(), y = offsetY.value.toInt()) }
                .alpha(alpha.value)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(item.emoji, fontSize = 18.sp)
            if (item.senderName.isNotBlank()) {
                Text(item.senderName, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MemberAvatarBadge(member: LiveJamMember, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(JamPanel)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            FriendAvatar(member.avatarUrl, 42.dp)
            if (member.isHost) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(JamAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Text("👑", fontSize = 10.sp)
                }
            }
        }
        Text(
            if (member.isMe) "Bạn" else member.name,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            if (member.isHost) "Host" else "Đang nghe",
            color = JamMuted,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactionsBar(
    onSendEmoji: (String) -> Unit,
    onOpenExpanded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val emojis = listOf("❤️", "😂", "😮", "😢", "🔥", "👏")
    var comboCount by remember { mutableIntStateOf(0) }
    var lastSentEmoji by remember { mutableStateOf("") }

    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(JamPanel)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        emojis.forEach { emoji ->
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2B233A))
                    .combinedClickable(
                        onClick = {
                            if (lastSentEmoji == emoji) comboCount++ else comboCount = 1
                            lastSentEmoji = emoji
                            onSendEmoji(emoji)
                        },
                        onLongClick = onOpenExpanded
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(emoji, fontSize = 18.sp)
            }
        }

        if (comboCount > 1) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(JamAccent)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("x$comboCount", color = JamBackground, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParticipantsSheet(
    session: LiveJamSession,
    onDismiss: () -> Unit,
    onInvite: () -> Unit,
    onKick: (String) -> Unit,
    onTransferHost: (String) -> Unit,
    onLeave: () -> Unit,
    onEndJam: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1729)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Người tham gia (${session.members.size}/${session.capacity})",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                if (session.members.size < session.capacity && (session.isHost || session.guestCanInvite)) {
                    TextButton(onClick = onInvite) {
                        Text("+ Mời thêm", color = JamAccent, fontWeight = FontWeight.Bold)
                    }
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(session.members, key = { it.id }) { member ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(JamPanel)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FriendAvatar(member.avatarUrl, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (member.isMe) "${member.name} (Bạn)" else member.name,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (member.isHost) {
                                    Spacer(Modifier.width(6.dp))
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(JamAccent)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Host", color = JamBackground, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            Text("Đang kết nối", color = JamMuted, fontSize = 12.sp)
                        }

                        if (session.isHost && !member.isMe) {
                            var optionsOpen by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { optionsOpen = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = null, tint = Color.White)
                                }
                                DropdownMenu(
                                    expanded = optionsOpen,
                                    onDismissRequest = { optionsOpen = false },
                                    modifier = Modifier.background(Color(0xFF292238))
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Chuyển làm Host", color = Color.White) },
                                        onClick = {
                                            optionsOpen = false
                                            onTransferHost(member.id)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Xóa khỏi phòng", color = Color(0xFFFF8A80)) },
                                        onClick = {
                                            optionsOpen = false
                                            onKick(member.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF2E243A))
                    .clickable(onClick = onLeave),
                contentAlignment = Alignment.Center
            ) {
                Text("Rời phòng", color = Color(0xFFFF8A80), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            if (session.isHost) {
                TextButton(
                    onClick = onEndJam,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kết thúc Jam cho tất cả mọi người", color = Color(0xFFFF5252), fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    session: LiveJamSession,
    onDismiss: () -> Unit,
    onRemoveTrack: (String) -> Unit,
    onAddTrack: (LiveJamQueueTrack) -> Unit
) {
    var showAddSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1729)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hàng đợi bài hát", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showAddSearch = !showAddSearch }) {
                    Text(if (showAddSearch) "Đóng" else "+ Thêm bài", color = JamAccent, fontWeight = FontWeight.Bold)
                }
            }

            if (showAddSearch) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(JamPanel)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Tìm tên bài hát hoặc nghệ sĩ...", color = JamMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JamAccent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color(0xFF261F33),
                            unfocusedContainerColor = Color(0xFF261F33),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    // Bài mẫu demo thêm nhanh
                    listOf(
                        "Lofi Chill Beats" to "GrandSoniq Studio",
                        "Phút Ban Đầu" to "Thái Vũ",
                        "Nắng Thủy Tinh" to "Trịnh Công Sơn"
                    ).forEach { (title, artist) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAddTrack(
                                        LiveJamQueueTrack(
                                            id = System.currentTimeMillis().toString(),
                                            songId = title.hashCode().toString(),
                                            title = title,
                                            artist = artist,
                                            addedByName = "Bạn"
                                        )
                                    )
                                    showAddSearch = false
                                }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(artist, color = JamMuted, fontSize = 12.sp)
                            }
                            Icon(Icons.Outlined.Add, contentDescription = "Thêm", tint = JamAccent)
                        }
                    }
                }
            }

            if (session.queue.isEmpty()) {
                Text(
                    "Hàng đợi đang trống. Hãy thêm bài hát tiếp theo!",
                    color = JamMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(session.queue, key = { _, t -> t.id }) { index, track ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(JamPanel)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("${index + 1}", color = JamMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("${track.artist} · Thêm bởi ${track.addedByName}", color = JamMuted, fontSize = 12.sp)
                            }
                            IconButton(onClick = { onRemoveTrack(track.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Xóa", tint = Color(0xFFFF8A80))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuestPermissionsDialog(
    guestCanControl: Boolean,
    guestCanInvite: Boolean,
    onDismiss: () -> Unit,
    onToggleControl: (Boolean) -> Unit,
    onToggleInvite: (Boolean) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quyền của Guest", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Cho phép Guest điều khiển phát", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Phát, tạm dừng, chuyển bài", color = JamMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = guestCanControl,
                        onCheckedChange = onToggleControl,
                        colors = SwitchDefaults.colors(checkedThumbColor = JamAccent)
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Cho phép Guest mời người", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Gửi lời mời và sao chép link", color = JamMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = guestCanInvite,
                        onCheckedChange = onToggleInvite,
                        colors = SwitchDefaults.colors(checkedThumbColor = JamAccent)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Xong", color = JamAccent, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = Color(0xFF231C30)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpandedEmojiSheet(
    onDismiss: () -> Unit,
    onSelectEmoji: (String) -> Unit
) {
    val allEmojis = listOf(
        "❤️", "🔥", "👏", "😂", "😮", "😢",
        "🎉", "🎧", "✨", "💯", "🥳", "😍",
        "🙌", "🕺", "💃", "🎵", "🎸", "🎤",
        "🚀", "💖", "😎", "🤩", "🤯", "💥"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1729)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Chọn cảm xúc", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val rows = allEmojis.chunked(6)
            rows.forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    row.forEach { emoji ->
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(JamPanel)
                                .clickable { onSelectEmoji(emoji) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(emoji, fontSize = 22.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun InvitePage(
    session: LiveJamSession,
    friends: List<FriendProfile>,
    onBack: () -> Unit,
    onInviteFriend: (String) -> Unit,
    onShare: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val memberIds = session.members.map { it.id }.toSet()
    val free = (session.capacity - session.members.size).coerceAtLeast(0)
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }

    JamTopBar("Mời vào Jam", onBack = onBack, showMore = false)

    // Thẻ header phòng
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF3A2D5C), Color(0xFF211A31))))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "LIVE JAM  /  PHÒNG CỦA BẠN",
            color = JamAccent,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            session.title,
            color = Color.White,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${session.members.size} / ${session.capacity} người · Còn $free chỗ trống",
            color = Color(0xFFCFC8E2),
            fontSize = 13.sp
        )
    }

    if (session.members.size >= session.capacity) {
        Box(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF3B2329))
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Phòng đã đầy (${session.capacity}/${session.capacity}). Hãy chờ người khác rời phòng.", color = Color(0xFFFFB4AB), fontSize = 12.sp)
        }
    }

    // Tab lựa chọn
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selectedTab == 0) JamAccent else JamPanel)
                .clickable { selectedTab = 0 },
            contentAlignment = Alignment.Center
        ) {
            Text("Bạn bè", color = if (selectedTab == 0) JamBackground else Color.White, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selectedTab == 1) JamAccent else JamPanel)
                .clickable { selectedTab = 1 },
            contentAlignment = Alignment.Center
        ) {
            Text("Link mời", color = if (selectedTab == 1) JamBackground else Color.White, fontWeight = FontWeight.Bold)
        }
    }

    if (selectedTab == 0) {
        // Tab Bạn Bè
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Tìm kiếm bạn bè...", color = JamMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = JamAccent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = JamPanel,
                unfocusedContainerColor = JamPanel,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            singleLine = true
        )

        FriendSectionTitle("Mời từ Bạn bè", Modifier.padding(top = 16.dp, bottom = 12.dp))
        var invitedIds by remember { mutableStateOf(setOf<String>()) }
        val filtered = friends.filter { it.name.contains(searchQuery, ignoreCase = true) }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            filtered.forEach { person ->
                val inRoom = person.id in memberIds
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(JamPanel)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FriendAvatar(person.avatarUrl, 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            person.name,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val status = (if (person.isNowPlaying) "Đang nghe" else "Đang trực tuyến") +
                            if (inRoom) " · Đã tham gia" else ""
                        Text(status, color = JamMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    if (inRoom) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF2E2A3A))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text("Trong phòng", color = Color(0xFFCFC8E2), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else if (person.id in invitedIds) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF2E2A3A))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text("Đã mời", color = Color(0xFFCFC8E2), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (session.members.size < session.capacity) JamAccent else Color.Gray)
                                .clickable(enabled = session.members.size < session.capacity, role = Role.Button) {
                                    invitedIds = invitedIds + person.id
                                    onInviteFriend(person.id)
                                }
                                .padding(horizontal = 16.dp, vertical = 7.dp)
                        ) {
                            Text("Mời", color = JamBackground, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    } else {
        // Tab Link mời
        Column(
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(JamPanel)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Link, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Chia sẻ liên kết Jam", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Ai có liên kết có thể tham gia khi phòng còn chỗ.",
                        color = JamMuted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF231C30))
                    .padding(12.dp)
            ) {
                Text(session.inviteLink, color = JamAccent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(JamAccent)
                    .clickable(role = Role.Button) {
                        clipboard.setText(AnnotatedString(session.inviteLink))
                        Toast.makeText(context, "Đã sao chép liên kết phòng", Toast.LENGTH_SHORT).show()
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = JamBackground, modifier = Modifier.size(20.dp))
                    Text("Sao chép liên kết", color = JamBackground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF2E2A3A))
                    .clickable(role = Role.Button, onClick = onShare),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Text("Chia sẻ cho ứng dụng khác", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            Text("Link có hiệu lực trong 24 giờ hoặc tới khi đóng phòng.", color = JamMuted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RoomIdChip(roomId: String, modifier: Modifier = Modifier) {
    if (roomId.isBlank()) return
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x33FFFFFF))
            .clickable(role = Role.Button) {
                clipboard.setText(AnnotatedString(roomId))
                Toast.makeText(context, "Đã sao chép mã phòng", Toast.LENGTH_SHORT).show()
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Mã phòng", color = Color(0xFFCFC8E2), fontSize = 12.sp)
        Text(roomId, color = Color.White, fontSize = 12.sp, letterSpacing = 0.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text("Sao chép", color = JamAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatJamTime(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Map model phòng từ Firestore sang dữ liệu hiển thị của màn Live Jam. */
internal fun LiveJamRoom.toSession(
    myUid: String?,
    myAvatarUrl: String,
    people: List<FriendProfile>,
    /** Vị trí phát thật của trình phát trên máy này; null nếu chưa có (coi như đã đồng bộ). */
    localPositionMs: Long? = null
): LiveJamSession {
    val members = memberIds.map { uid ->
        val person = people.firstOrNull { it.id == uid }
        val isMe = uid == myUid
        LiveJamMember(
            id = uid,
            name = if (isMe) "Bạn" else person?.name ?: "Người dùng",
            avatarUrl = if (isMe) myAvatarUrl else person?.avatarUrl.orEmpty(),
            isHost = uid == hostId,
            isMe = isMe
        )
    }
    val hostMember = members.firstOrNull { it.isHost }
    val isMeHost = hostId == myUid
    val titleStr = title.ifBlank {
        when {
            isMeHost -> "Phòng của bạn"
            hostMember != null -> "Phòng của ${hostMember.name}"
            else -> "Live Jam"
        }
    }

    return LiveJamSession(
        roomId = roomId,
        title = titleStr,
        songTitle = trackTitle,
        songArtist = trackArtist,
        coverUrl = coverUrl.ifBlank {
            people.firstOrNull { trackId.isNotBlank() && it.currentSongId == trackId }?.currentSongCover.orEmpty()
        },
        addedByUid = addedByUid,
        addedByName = addedByName,
        positionSeconds = (expectedPositionMs() / 1000L).toInt(),
        durationSeconds = durationSeconds,
        isPlaying = isPlaying,
        capacity = maxMembers,
        members = members,
        inviteLink = inviteLink,
        hostId = hostId,
        isHost = isMeHost,
        guestCanControl = guestCanControl,
        guestCanInvite = guestCanInvite,
        showReactions = showReactions,
        queue = queue,
        lastReactionEmoji = lastReactionEmoji,
        lastReactionFrom = lastReactionFrom,
        lastReactionFromName = lastReactionFromName,
        reactionAtMs = reactionAtMs,
        syncStatus = localPositionMs?.let { resyncStatus(it) } ?: LiveJamSyncStatus.SYNCED
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateLiveJamSheet(
    onDismiss: () -> Unit,
    onCreateRoom: (title: String, maxMembers: Int, accessMode: String, hostOnlyControl: Boolean) -> Unit
) {
    var roomTitle by rememberSaveable { mutableStateOf("Đêm có sóng") }
    var maxMembers by rememberSaveable { mutableIntStateOf(6) }
    var accessMode by rememberSaveable { mutableStateOf("Tất cả") }
    var hostOnlyControl by rememberSaveable { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF161222),
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.3f)))
            }
        },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tạo phòng Live Jam", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Thêm thông tin cho phòng trước khi bắt đầu nghe cùng bạn bè.", color = Color(0xFFB8B0C8), fontSize = 13.sp)
            }

            // Tên phòng
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TÊN PHÒNG", color = JamAccent, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = roomTitle,
                    onValueChange = { if (it.length <= 30) roomTitle = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JamAccent,
                        unfocusedBorderColor = Color(0xFF38304D),
                        focusedContainerColor = Color(0xFF221A33),
                        unfocusedContainerColor = Color(0xFF221A33),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    trailingIcon = {
                        Text("${roomTitle.length}/30", color = Color(0xFF8C82A3), fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp))
                    }
                )
            }

            // Số người tối đa
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SỐ NGƯỜI TỐI ĐA", color = JamAccent, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4, 5, 6).forEach { num ->
                        val selected = maxMembers == num
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Color(0xFFD3CBE8) else Color(0xFF221A33))
                                .clickable { maxMembers = num },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                num.toString(),
                                color = if (selected) Color(0xFF1E162D) else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            // Ai có thể vào phòng
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI CÓ THỂ VÀO PHÒNG", color = JamAccent, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Tất cả", "Người mời", "Bạn bè", "Có liên kết").forEach { mode ->
                        val selected = accessMode == mode
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) Color(0xFFD3CBE8) else Color(0xFF221A33))
                                .clickable { accessMode = mode },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                mode,
                                color = if (selected) Color(0xFF1E162D) else Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Toggle Chỉ chủ phòng điều khiển phát
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF221A33))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Chỉ chủ phòng điều khiển phát", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Thành viên khác chỉ nghe và thả cảm xúc", color = Color(0xFF8C82A3), fontSize = 12.sp)
                }
                Switch(
                    checked = hostOnlyControl,
                    onCheckedChange = { hostOnlyControl = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = JamAccent)
                )
            }

            // Nút hành động đáy
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF2A223B))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Hủy", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(JamAccent)
                        .clickable { onCreateRoom(roomTitle, maxMembers, accessMode, hostOnlyControl) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("Tạo phòng", color = Color(0xFF1E162D), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

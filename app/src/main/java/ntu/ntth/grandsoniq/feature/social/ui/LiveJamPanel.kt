package ntu.ntth.grandsoniq.feature.social.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoomCode
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ntu.ntth.grandsoniq.core.common.GrandSoniqQrCode
import ntu.ntth.grandsoniq.core.ui.BrowseSearchField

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
    val isMe: Boolean = false
)

/** Dữ liệu hiển thị của phòng Live Jam. Map từ model thật của bạn sang class này. */
internal data class LiveJamSession(
    val roomId: String = "",
    val title: String = "Live Jam",
    val songTitle: String = "",
    val songArtist: String = "",
    val coverUrl: String = "",
    val positionSeconds: Int = 0,
    val durationSeconds: Int = 0,
    val isPlaying: Boolean = true,
    val capacity: Int = 6,
    val members: List<LiveJamMember> = emptyList(),
    val inviteLink: String = "",
    val reactionCounts: Map<String, Int> = emptyMap(),
    val lastReaction: String = ""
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
    onNextTrack: () -> Unit = {},
    canTogglePlay: Boolean = false,
    canNextTrack: Boolean = false,
    queueSongs: List<Song> = emptyList(),
    currentPlaybackSong: Song? = null,
    onSelectQueueSong: (Song) -> Unit = {},
    isSampleMode: Boolean = false,
    onMinimize: () -> Unit,
    onCloseRoom: () -> Unit,
    queueContent: (@Composable () -> Unit)? = null,
    onTransferHost: ((String) -> Unit)? = null,
    onResync: () -> Unit = {}
) {
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val isHost = session.members.any { it.isMe && it.isHost }
    var showInvite by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showInvite) { showInvite = false }

    ModalBottomSheet(
        onDismissRequest = onMinimize,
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
                LiveJamInvitePage(
                    session = session,
                    friends = friends,
                    onBack = { showInvite = false },
                    onInviteFriend = onInviteFriend,
                    onShare = onShare
                )
            } else {
                JamPage(
                    session = session,
                    isHost = isHost,
                    isSampleMode = isSampleMode,
                    onMinimize = onMinimize,
                    onInvite = { showInvite = true },
                    onSendEmoji = onSendEmoji,
                    onResync = onResync,
                    queueContent = queueContent,
                    onTogglePlay = onTogglePlay,
                    onNextTrack = onNextTrack,
                    canTogglePlay = canTogglePlay,
                    canNextTrack = canNextTrack,
                    queueSongs = queueSongs,
                    currentPlaybackSong = currentPlaybackSong,
                    onSelectQueueSong = onSelectQueueSong,
                    onExit = {
                        if (isSampleMode) onLeave() else confirmExit = true
                    }
                )
            }
        }

        if (confirmExit) {
            SocialDialog(
                title = if (isHost) "Đóng phòng?" else "Rời phòng?",
                onDismiss = { confirmExit = false }
            ) {
                Text(
                    if (isHost) "Bạn có chắc muốn đóng phòng Live Jam? Mọi người sẽ rời phòng."
                    else "Bạn có chắc muốn rời phòng không?",
                    color = JamMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                if (isHost && onTransferHost != null && session.members.size > 1) {
                    session.members.filterNot { it.isMe }.forEach { member ->
                        JamButton("Giao cho ${member.name} và rời", Modifier.fillMaxWidth(), onClick = {
                            confirmExit = false
                            onTransferHost(member.id)
                        })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JamButton(if (isHost) "Giữ phòng" else "Ở lại", Modifier.weight(1f), onClick = { confirmExit = false })
                    JamButton(
                        if (isHost) "Đóng phòng" else "Rời phòng",
                        Modifier.weight(1f),
                        primary = true,
                        onClick = {
                            confirmExit = false
                            if (isHost) onCloseRoom() else onLeave()
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun JamTopBar(title: String, onBack: () -> Unit, showMore: Boolean) {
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
        Text(
            title,
            modifier = Modifier.weight(1f),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (showMore) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(JamPanel),
                contentAlignment = Alignment.Center
            ) {
                Text("•••", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private val JamLilacButton = Color(0xFFD9CCFF)

@Composable
private fun JamButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) JamLilacButton else Color(0xFF2A2438))
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (primary) Color(0xFF1E1A2E) else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun JamPage(
    session: LiveJamSession,
    isHost: Boolean,
    isSampleMode: Boolean,
    onMinimize: () -> Unit,
    onInvite: () -> Unit,
    onSendEmoji: (String) -> Unit,
    onResync: () -> Unit,
    queueContent: (@Composable () -> Unit)?,
    onTogglePlay: () -> Unit,
    onNextTrack: () -> Unit,
    canTogglePlay: Boolean,
    canNextTrack: Boolean,
    queueSongs: List<Song>,
    currentPlaybackSong: Song?,
    onSelectQueueSong: (Song) -> Unit,
    onExit: () -> Unit
) {
    var showMembers by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val cardShape = RoundedCornerShape(18.dp)
    var displayPositionSec by remember(session.roomId, session.songTitle, session.positionSeconds) {
        mutableIntStateOf(session.positionSeconds.coerceAtLeast(0))
    }
    LaunchedEffect(session.roomId, session.songTitle, session.isPlaying, session.positionSeconds) {
        displayPositionSec = session.positionSeconds.coerceAtLeast(0)
        while (session.isPlaying && session.songTitle.isNotBlank()) {
            delay(1_000L)
            val next = displayPositionSec + 1
            displayPositionSec = if (session.durationSeconds > 0) {
                next.coerceAtMost(session.durationSeconds)
            } else next
        }
    }

    // Thanh trên: thu nhỏ, tên phòng, sao chép mã
    Row(verticalAlignment = Alignment.CenterVertically) {
        JamCircleButton("⌄", "Thu nhỏ phòng", onClick = onMinimize)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                session.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${if (isHost) "Chủ phòng" else "Thành viên"} · ${session.members.size}/${session.capacity} người",
                color = JamMuted, fontSize = 12.sp
            )
        }
        if (isSampleMode) {
            Spacer(Modifier.size(44.dp))
        } else {
            JamCircleButton("⧉", "Sao chép mã phòng") {
                copyTextToClipboard(context, "Live Jam Room ID", session.roomId)
                android.widget.Toast.makeText(context, "Đã sao chép mã phòng", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Thẻ đang phát: ảnh nằm ngang với tên bài để hàng chờ không bị đẩy xuống
    Column(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(cardShape)
            .background(Brush.verticalGradient(listOf(Color(0xFF2A1F47), JamPanel)))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF15111F)),
                contentAlignment = Alignment.Center
            ) {
                if (session.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = session.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(96.dp)
                    )
                } else {
                    JamArtwork(Modifier.size(88.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (session.isPlaying) "● ĐANG PHÁT" else "TẠM DỪNG",
                    color = JamAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
                )
                Text(
                    session.songTitle.ifBlank { "Chưa phát bài nào" },
                    color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (session.songArtist.isNotBlank()) {
                    Text(session.songArtist, color = JamMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        val fraction = if (session.durationSeconds > 0) {
            (displayPositionSec.toFloat() / session.durationSeconds).coerceIn(0f, 1f)
        } else 0f
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color(0xFF4A4358))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(JamAccent))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatJamTime(displayPositionSec), color = JamMuted, fontSize = 11.sp)
                Text(
                    if (session.durationSeconds > 0) formatJamTime(session.durationSeconds) else "--:--",
                    color = JamMuted, fontSize = 11.sp
                )
            }
        }

        if (isHost) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JamButton(
                    label = if (session.isPlaying) "⏸  Tạm dừng" else "▶  Phát nhạc",
                    modifier = Modifier.weight(2f),
                    primary = true,
                    enabled = canTogglePlay,
                    onClick = onTogglePlay
                )
                JamButton("Bài kế  ⏭", Modifier.weight(1f), enabled = canNextTrack, onClick = onNextTrack)
            }
        } else {
            Text(
                "Đang nghe theo chủ phòng",
                modifier = Modifier.fillMaxWidth(),
                color = JamMuted, fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            JamButton("⟳  Đồng bộ lại", Modifier.fillMaxWidth(), onClick = onResync)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("💚", "✨", "👏").forEach { emoji ->
                JamButton(
                    "$emoji  ${session.reactionCounts[emoji] ?: 0}",
                    Modifier.weight(1f),
                    onClick = { onSendEmoji(emoji) }
                )
            }
        }
        if (session.lastReaction.isNotBlank()) {
            Text(session.lastReaction, color = JamMuted, fontSize = 12.sp)
        }
    }

    // Tab dạng liền khối
    Row(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(JamPanel).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        JamButton("Hàng chờ", Modifier.weight(1f), primary = !showMembers, onClick = { showMembers = false })
        JamButton(
            "Thành viên (${session.members.size})",
            Modifier.weight(1f), primary = showMembers, onClick = { showMembers = true }
        )
    }
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showMembers) {
            session.members.chunked(3).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { member -> MemberCard(member, Modifier.weight(1f)) }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            JamButton("+  Mời bạn", Modifier.fillMaxWidth(), onClick = onInvite)
        } else if (queueContent != null) {
            queueContent()
        } else {
            Text("Tiếp theo", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (queueSongs.isEmpty()) {
                Text(
                    if (isHost) "Hãy chọn một bài từ trình phát để thêm vào phòng."
                    else "Chủ phòng chưa thêm bài nào vào hàng đợi.",
                    color = JamMuted,
                    fontSize = 12.sp
                )
            } else {
                queueSongs.take(8).forEach { song ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF241E33))
                            .clickable(enabled = isHost, role = Role.Button) { onSelectQueueSong(song) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                song.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                song.artistName.ifBlank { "Nghệ sĩ" },
                                color = JamMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isHost) {
                            Text("Phát", color = JamAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (isHost && currentPlaybackSong != null) {
                JamButton(
                    label = "+  Phát bài đang mở (${currentPlaybackSong.title})",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSelectQueueSong(currentPlaybackSong) }
                )
            }
        }
    }

    if (isSampleMode) {
        Text("Phiên nghe thử cục bộ", modifier = Modifier.padding(top = 12.dp), color = JamMuted, fontSize = 11.sp)
    }
    Text(
        when {
            isSampleMode -> "Đóng phiên thử"
            isHost -> "Đóng phòng"
            else -> "Rời phòng"
        },
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color(0x1FFF6B6B))
            .clickable(role = Role.Button, onClick = onExit)
            .padding(vertical = 14.dp),
        color = Color(0xFFFF9B9B), fontSize = 14.sp, fontWeight = FontWeight.Bold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

@Composable
private fun JamCircleButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(JamPanel)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, color = Color.White, fontSize = 20.sp)
    }
}

@Composable
private fun MemberCard(member: LiveJamMember, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(JamPanel)
            .padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FriendAvatar(member.avatarUrl, 44.dp)
        Text(
            if (member.isMe) "Bạn" else member.name,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            if (member.isHost) "Chủ phòng" else "Đang nghe",
            color = JamMuted,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

/** Groups the underlying room ID for legibility without changing its actual value. */
internal fun formatLiveJamRoomCode(roomId: String): String =
    if (LiveJamRoomCode.isCode(roomId)) roomId else roomId.chunked(4).joinToString(" · ")

internal fun copyTextToClipboard(context: android.content.Context, label: String, text: String) {
    val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        ?: return
    manager.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

private fun formatJamTime(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Map model phòng từ Firestore sang dữ liệu hiển thị của màn Live Jam. */
internal fun LiveJamRoom.toSession(
    myUid: String?,
    myAvatarUrl: String,
    people: List<FriendProfile>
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
    val otherHostName = members.firstOrNull { it.isHost }?.takeUnless { it.isMe }?.name
    return LiveJamSession(
        roomId = roomId,
        title = title.ifBlank { otherHostName?.let { "Phòng của $it" } ?: "Phòng của bạn" },
        songTitle = trackTitle,
        songArtist = trackArtist,
        coverUrl = people.firstOrNull { trackId.isNotBlank() && it.currentSongId == trackId }
            ?.currentSongCover.orEmpty(),
        positionSeconds = (expectedPositionMs() / 1000L).toInt(),
        isPlaying = isPlaying,
        capacity = maxMembers,
        members = members,
        inviteLink = inviteLink,
        reactionCounts = reactionCounts,
        lastReaction = lastReactionEmoji?.let { emoji ->
            val who = members.firstOrNull { it.id == lastReactionFrom }?.name ?: "Ai đó"
            "$who vừa thả $emoji"
        }.orEmpty()
    )
}

private val InviteBackground = HomeDesign.Background
private val InvitePanel = BrowseDesign.Surface1
private val InviteAccent = BrowseDesign.Lime
private val InviteMuted = BrowseDesign.Muted
private val InviteLilac = Color(0xFFD9CCFF)
private val InviteSoft = Color(0x1FFFFFFF)

@Composable
internal fun LiveJamInvitePage(
    session: LiveJamSession,
    friends: List<FriendProfile>,
    onBack: () -> Unit,
    onInviteFriend: (String) -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    var showQr by rememberSaveable { mutableStateOf(false) }

    fun copy(label: String, value: String, message: String) {
        copyTextToClipboard(context, label, value)
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    JamTopBar("Mời bạn bè", onBack, showMore = false)

    TicketCard(session) { copy("Live Jam Room ID", session.roomId, "Đã sao chép mã phòng") }

    if (session.inviteLink.isNotBlank()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ActionTile("🔗", "Sao chép link", Modifier.weight(1f)) {
                copy("Live Jam Link", session.inviteLink, "Đã sao chép liên kết")
            }
            ActionTile("▦", if (showQr) "Ẩn mã QR" else "Mã QR", Modifier.weight(1f)) { showQr = !showQr }
            ActionTile("↗", "Chia sẻ", Modifier.weight(1f), primary = true, onClick = onShare)
        }
        if (showQr) InviteQr(session.inviteLink)
    }

    FriendList(session, friends, onInviteFriend)
}

/** Thẻ dạng vé: tên phòng, mã phòng từng ô và các chỗ ngồi. */
@Composable
private fun TicketCard(session: LiveJamSession, onCopyCode: () -> Unit) {
    val free = (session.capacity - session.members.size).coerceAtLeast(0)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF4A3580), Color(0xFF2A1F47), Color(0xFF1B1728))))
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WaveformBars(color = InviteAccent)
                Text(
                    "LIVE JAM",
                    color = InviteAccent, fontSize = 12.sp, letterSpacing = 2.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Text(
                session.title,
                modifier = Modifier.padding(top = 10.dp),
                color = Color.White, fontSize = 24.sp, lineHeight = 30.sp,
                fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(
                "Nhập mã này để vào phòng",
                modifier = Modifier.padding(top = 16.dp, bottom = 10.dp),
                color = InviteLilac, fontSize = 12.sp
            )
            RoomCodeTiles(session.roomId)
            Text(
                "Sao chép mã",
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onCopyCode)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                color = InviteAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
        }

        // Đường xé vé: nét đứt và hai khuyết tròn
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val radius = size.height / 2f
            drawLine(
                color = InviteLilac.copy(alpha = 0.35f),
                start = Offset(radius * 2f, radius),
                end = Offset(size.width - radius * 2f, radius),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            )
            drawCircle(InviteBackground, radius, Offset(0f, radius))
            drawCircle(InviteBackground, radius, Offset(size.width, radius))
        }

        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(session.capacity) { index ->
                    Seat(session.members.getOrNull(index))
                }
            }
            Text(
                if (free > 0) "${session.members.size}/${session.capacity} người · còn $free chỗ"
                else "Phòng đã đủ ${session.capacity} người",
                modifier = Modifier.fillMaxWidth(),
                color = InviteLilac, fontSize = 12.sp, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun RoomCodeTiles(roomId: String) {
    if (!LiveJamRoomCode.isCode(roomId)) {
        // Phòng tạo trước khi đổi kiểu mã
        Text(
            formatLiveJamRoomCode(roomId),
            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "Mã phòng " + roomId.toList().joinToString(" ")
        },
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        roomId.forEachIndexed { index, char ->
            val isLetter = index == 0
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isLetter) InviteAccent else InviteSoft),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    char.toString(),
                    color = if (isLetter) InviteBackground else Color.White,
                    fontSize = 24.sp, fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun Seat(member: LiveJamMember?) {
    if (member != null) {
        FriendAvatar(
            member.avatarUrl, 40.dp,
            if (member.isHost) Modifier.border(2.dp, InviteAccent, CircleShape) else Modifier
        )
    } else {
        Box(
            Modifier.size(40.dp).drawBehind {
                drawCircle(
                    color = InviteLilac.copy(alpha = 0.45f),
                    radius = size.minDimension / 2f - 1.dp.toPx(),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                    )
                )
            },
            contentAlignment = Alignment.Center
        ) {
            Text("+", color = InviteLilac, fontSize = 16.sp)
        }
    }
}

@Composable
private fun ActionTile(
    symbol: String,
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    val content = if (primary) InviteBackground else Color.White
    Column(
        modifier
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (primary) InviteAccent else InvitePanel)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(symbol, color = content, fontSize = 20.sp)
        Text(label, color = content, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun InviteQr(link: String) {
    val matrix = remember(link) { runCatching { GrandSoniqQrCode.encode(link) }.getOrNull() } ?: return
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(InvitePanel)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(16.dp)
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val cell = size.width / matrix.size
                for (row in 0 until matrix.size) {
                    for (col in 0 until matrix.size) {
                        if (matrix[row, col]) {
                            drawRect(Color(0xFF121214), Offset(col * cell, row * cell), Size(cell, cell))
                        }
                    }
                }
            }
        }
        Text("Bạn bè quét mã để vào phòng", color = InviteMuted, fontSize = 12.sp)
    }
}

@Composable
private fun FriendList(
    session: LiveJamSession,
    friends: List<FriendProfile>,
    onInviteFriend: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var invited by rememberSaveable(session.roomId) { mutableStateOf(ArrayList<String>()) }
    val memberIds = session.members.map { it.id }.toSet()
    val isFull = session.members.size >= session.capacity
    val key = searchKey(query)
    val shown = friends
        .filter { searchKey(it.name).contains(key) }
        .sortedWith(compareBy<FriendProfile> { it.id in memberIds }.thenByDescending { it.isNowPlaying })

    FriendSectionTitle("Mời trực tiếp", Modifier.padding(top = 24.dp, bottom = 12.dp))

    if (friends.isEmpty()) {
        FriendsMessage("Bạn chưa có bạn bè nào. Hãy gửi mã hoặc liên kết phòng nhé.")
        return
    }
    if (friends.size > 4) {
        BrowseSearchField(
            value = query,
            onValueChange = { query = it },
            hint = "Tìm bạn bè...",
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
    if (shown.isEmpty()) FriendsMessage("Không tìm thấy bạn bè phù hợp.")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { friend ->
            val inRoom = friend.id in memberIds
            val sent = friend.id in invited
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(InvitePanel)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FriendAvatar(
                    friend.avatarUrl, 46.dp,
                    if (friend.isNowPlaying) Modifier.border(2.dp, InviteAccent, CircleShape) else Modifier
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        friend.name,
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (friend.isNowPlaying) "♪ ${friend.currentSongTitle.orEmpty()}" else "Bạn bè",
                        color = if (friend.isNowPlaying) InviteAccent else InviteMuted,
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                when {
                    inRoom -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(GrandSoniqIcons.Check, contentDescription = null, tint = InviteLilac, modifier = Modifier.size(14.dp))
                        Text("Trong phòng", color = InviteLilac, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    isFull -> Text("Hết chỗ", color = InviteMuted, fontSize = 12.sp)
                    // Vẫn bấm lại được để gửi lại nếu lời mời trước bị lỗi
                    else -> Box(
                        Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (sent) InviteSoft else InviteAccent)
                            .clickable(role = Role.Button) {
                                if (!sent) invited = ArrayList(invited + friend.id)
                                onInviteFriend(friend.id)
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (sent) "Gửi lại" else "Mời",
                            color = if (sent) Color.White else InviteBackground,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

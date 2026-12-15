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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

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
    val inviteLink: String = ""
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
    onTogglePlay: () -> Unit = {}
) {
    var showInvite by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showInvite) { showInvite = false }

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
                    onLeave = onLeave
                )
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

@Composable
private fun JamPage(
    session: LiveJamSession,
    onBack: () -> Unit,
    onInvite: () -> Unit,
    onSendEmoji: (String) -> Unit,
    onTogglePlay: () -> Unit,
    onLeave: () -> Unit
) {
    JamTopBar("Live Jam", onBack, showMore = true)

    // Thẻ phòng đang trực tiếp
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
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            session.title,
            modifier = Modifier.padding(top = 14.dp, bottom = 14.dp),
            color = Color.White,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        RoomIdChip(session.roomId, Modifier.padding(bottom = 14.dp))

        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF5A3F7A), Color(0xFF2A2038))))
        ) {
            if (session.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = session.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().fillMaxHeight()
                )
            }
        }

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
            }
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(JamAccent)
                    .clickable(role = Role.Button, onClick = onTogglePlay),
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
        }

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

    // Trạng thái đồng bộ
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp, start = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("✓", color = JamAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Đã đồng bộ", color = JamAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("Tự đồng bộ lại khi lệch hơn 1,5 giây.", color = JamMuted, fontSize = 12.sp)
        }
    }

    // Trong phòng
    Row(
        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FriendSectionTitle("Trong phòng")
        Text(
            "Mời bạn +",
            modifier = Modifier.clickable(role = Role.Button, onClick = onInvite),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        session.members.chunked(3).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowItems.forEach { member -> MemberCard(member, Modifier.weight(1f)) }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    // Thả cảm xúc
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Thả cảm xúc",
            modifier = Modifier.weight(1f),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("💚", "🔥", "👏", "✨").forEach { emoji ->
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(JamPanel)
                        .clickable { onSendEmoji(emoji) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(emoji, fontSize = 16.sp)
                }
            }
        }
    }

    // Rời phòng
    Box(
        Modifier
            .padding(top = 20.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(JamPanel)
            .clickable(role = Role.Button, onClick = onLeave),
        contentAlignment = Alignment.Center
    ) {
        Text("Rời phòng", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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

    JamTopBar("Mời vào Jam", onBack, showMore = false)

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
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${session.members.size} / ${session.capacity} người · Còn $free chỗ trống",
            color = Color(0xFFCFC8E2),
            fontSize = 13.sp
        )
        RoomIdChip(session.roomId, Modifier.padding(top = 4.dp))
    }

    Column(
        Modifier
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(JamPanel)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("🔗", fontSize = 16.sp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Chia sẻ liên kết", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(JamAccent)
                .clickable(role = Role.Button) {
                    clipboard.setText(AnnotatedString(session.inviteLink))
                    android.widget.Toast
                        .makeText(context, "Đã sao chép liên kết", android.widget.Toast.LENGTH_SHORT)
                        .show()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("🔗  Sao chép liên kết", color = JamBackground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
            Text("Chia sẻ cho bạn bè", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }

    FriendSectionTitle("Mời từ Bạn bè", Modifier.padding(top = 24.dp, bottom = 12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        friends.forEach { person ->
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
                } else {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(JamAccent)
                            .clickable(role = Role.Button) { onInviteFriend(person.id) }
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Text("Mời", color = JamBackground, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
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
                android.widget.Toast
                    .makeText(context, "Đã sao chép mã phòng", android.widget.Toast.LENGTH_SHORT)
                    .show()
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
        title = otherHostName?.let { "Phòng của $it" } ?: "Phòng của bạn",
        songTitle = trackTitle,
        songArtist = trackArtist,
        coverUrl = people.firstOrNull { trackId.isNotBlank() && it.currentSongId == trackId }
            ?.currentSongCover.orEmpty(),
        positionSeconds = (expectedPositionMs() / 1000L).toInt(),
        isPlaying = isPlaying,
        capacity = maxMembers,
        members = members,
        inviteLink = inviteLink
    )
}

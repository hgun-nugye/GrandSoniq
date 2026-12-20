package ntu.ntth.grandsoniq.feature.social.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.social.data.BlendSession
import ntu.ntth.grandsoniq.feature.social.data.CollaboratorRole
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom

private val BgDark = Color(0xFF101311)
private val CardDark = Color(0xFF191E1B)
private val LineDark = Color(0xFF343D36)
private val NeonAccent = Color(0xFFD5F47A)
private val TextMain = Color(0xFFF3F5EF)
private val TextSub = Color(0xFFB2BBB4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlendSheet(
    friendName: String,
    blend: BlendSession?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onPlayBlend: (List<String>) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = BgDark) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(stringResource(R.string.social_blend_with, friendName), color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.social_blend_subtitle), color = TextSub, fontSize = 13.sp)

            if (errorMessage != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(CardDark).border(1.dp, Color(0xFFE57373), RoundedCornerShape(12.dp)).padding(14.dp)
                ) {
                    Text(errorMessage, color = Color(0xFFFFB4AB), fontSize = 13.sp)
                }
            } else if (blend != null) {
                Box(
                    modifier = Modifier.size(110.dp).clip(CircleShape)
                        .background(NeonAccent.copy(alpha = 0.15f))
                        .border(2.dp, NeonAccent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${blend.matchPercent}%", color = NeonAccent, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                        Text(stringResource(R.string.social_blend_match_label), color = TextMain, fontSize = 12.sp)
                    }
                }
                Text(stringResource(R.string.social_blend_mixed_summary, blend.blendedSongIds.size, blend.dateKey), color = TextSub, fontSize = 13.sp)
                Button(
                    onClick = { onPlayBlend(blend.blendedSongIds) },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonAccent, contentColor = BgDark),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.social_blend_play_btn), fontWeight = FontWeight.Bold)
                }
            } else {
                CircularProgressIndicator(color = NeonAccent)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveJamSheet(
    room: LiveJamRoom,
    friends: List<FriendProfile>,
    onInviteFriend: (String) -> Unit,
    onSendEmoji: (String) -> Unit,
    onLeaveRoom: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    ModalBottomSheet(onDismissRequest = onLeaveRoom, containerColor = BgDark) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.social_live_jam_title, room.memberIds.size, room.maxMembers), color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("LiveJam", room.inviteLink))
                        Toast.makeText(context, resources.getString(R.string.social_live_jam_copied), Toast.LENGTH_SHORT).show()
                    },
                    border = BorderStroke(1.dp, NeonAccent),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(stringResource(R.string.social_copy_link), color = NeonAccent, fontSize = 12.sp)
                }
            }

            // Bài hát đang đồng bộ
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(CardDark).border(1.dp, LineDark, RoundedCornerShape(14.dp)).padding(14.dp)
            ) {
                Text(stringResource(R.string.social_live_jam_synced_badge), color = NeonAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = room.trackTitle.ifBlank { stringResource(R.string.social_live_jam_no_track) },
                    color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
                if (room.trackArtist.isNotBlank()) {
                    Text(room.trackArtist, color = TextSub, fontSize = 13.sp)
                }
            }

            // Reaction Emoji trực tiếp trong phòng
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.social_live_jam_reactions), color = TextSub, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("🔥", "❤️", "🎧", "🎉", "👏").forEach { emoji ->
                        Box(
                            modifier = Modifier.clip(CircleShape).background(CardDark)
                                .border(1.dp, LineDark, CircleShape)
                                .clickable { onSendEmoji(emoji) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(emoji, fontSize = 16.sp)
                        }
                    }
                }
            }

            // Mời nhanh bạn bè
            if (friends.isNotEmpty() && room.memberIds.size < room.maxMembers) {
                Text(stringResource(R.string.social_live_jam_invite_title), color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                friends.take(4).forEach { friend ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(friend.name, color = TextMain, fontSize = 14.sp)
                        TextButton(onClick = { onInviteFriend(friend.id) }) {
                            Text(
                                stringResource(if (friend.id in room.memberIds) R.string.social_live_jam_joined else R.string.social_live_jam_invite_btn),
                                color = NeonAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollaboratorRoleSheet(
    friendName: String,
    currentRole: CollaboratorRole,
    onSelectRole: (CollaboratorRole) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = BgDark) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.social_collab_assign_title, friendName), color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            // Không cho chọn "Chủ": quyền Chủ không thể gán cho người khác.
            CollaboratorRole.entries.filter { it != CollaboratorRole.OWNER }.forEach { role ->
                val selected = role == currentRole
                val desc = stringResource(
                    when (role) {
                        CollaboratorRole.OWNER -> R.string.social_collab_role_owner_desc
                        CollaboratorRole.EDITOR -> R.string.social_collab_role_editor_desc
                        CollaboratorRole.VIEWER -> R.string.social_collab_role_viewer_desc
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (selected) NeonAccent.copy(alpha = 0.14f) else CardDark)
                        .border(1.dp, if (selected) NeonAccent else LineDark, RoundedCornerShape(12.dp))
                        .clickable { onSelectRole(role) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(role.labelRes), color = if (selected) NeonAccent else TextMain, fontWeight = FontWeight.Bold)
                        Text(desc, color = TextSub, fontSize = 12.sp)
                    }
                    if (selected) Text("✓", color = NeonAccent, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.feature.social.data.CollaborativePlaylist
import ntu.ntth.grandsoniq.feature.social.data.CollaboratorRole
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

/**
 * Playlist chung: xem playlist mình sở hữu / được mời, mời bạn làm Cộng tác viên,
 * đổi giữa "Cộng tác viên" và "Chỉ xem", xóa người, hoặc tự rời playlist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollabPlaylistScreen(
    playlists: List<CollaborativePlaylist>,
    people: List<FriendProfile>,
    friendIds: Set<String>,
    myUid: String?,
    onInvite: (playlistId: String, friendUid: String) -> Unit,
    onSetRole: (playlistId: String, uid: String, role: CollaboratorRole) -> Unit,
    onRemove: (playlistId: String, uid: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = playlists.firstOrNull { it.id == selectedId }

    fun nameOf(uid: String) =
        if (uid == myUid) "Bạn" else people.firstOrNull { it.id == uid }?.name ?: "Thành viên"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HomeDesign.Background,
        dragHandle = null,
        shape = RoundedCornerShape(0.dp)
    ) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        selected?.title?.ifBlank { "Playlist chung" } ?: "Playlist chung",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { if (selected != null) selectedId = null else onDismiss() }) {
                        Text(if (selected != null) "Danh sách" else "Đóng", color = BrowseDesign.Lime)
                    }
                }
            }

            if (selected == null) {
                if (playlists.isEmpty()) {
                    item { FriendsMessage("Chưa có playlist nào. Tạo playlist ở Thư viện rồi quay lại để mời bạn cùng thêm bài.") }
                }
                val mine = playlists.filter { it.ownerId == myUid }
                val shared = playlists.filter { it.ownerId != myUid }
                if (mine.isNotEmpty()) {
                    item { FriendSectionTitle("Của tôi", Modifier.padding(top = 8.dp)) }
                    items(mine, key = { "m_${it.id}" }) { PlaylistRow(it) { selectedId = it.id } }
                }
                if (shared.isNotEmpty()) {
                    item { FriendSectionTitle("Được chia sẻ với tôi", Modifier.padding(top = 8.dp)) }
                    items(shared, key = { "s_${it.id}" }) { PlaylistRow(it) { selectedId = it.id } }
                }
            } else {
                val isOwner = selected.ownerId == myUid
                val myRole = if (myUid == null) CollaboratorRole.VIEWER else selected.roleOf(myUid)
                item {
                    Text(
                        "${selected.songIds.size} bài · ${selected.members.size + 1} người · Quyền của bạn: ${myRole.label}",
                        color = BrowseDesign.Muted, fontSize = 13.sp
                    )
                }
                item { FriendSectionTitle("Thành viên", Modifier.padding(top = 8.dp)) }
                val rows = listOf(selected.ownerId to CollaboratorRole.OWNER) +
                    selected.members.filterKeys { it != selected.ownerId }.toList()
                items(rows, key = { "u_${it.first}" }) { (uid, role) ->
                    MemberRow(
                        name = nameOf(uid),
                        avatarUrl = people.firstOrNull { it.id == uid }?.avatarUrl.orEmpty(),
                        role = role,
                        canManage = isOwner && role != CollaboratorRole.OWNER,
                        isMe = uid == myUid,
                        onToggleRole = {
                            val next = if (role == CollaboratorRole.EDITOR) CollaboratorRole.VIEWER else CollaboratorRole.EDITOR
                            onSetRole(selected.id, uid, next)
                        },
                        onRemove = { onRemove(selected.id, uid) }
                    )
                }
                if (isOwner) {
                    val candidates = people.filter {
                        it.id in friendIds && it.id != selected.ownerId && it.id !in selected.members
                    }
                    item { FriendSectionTitle("Mời bạn bè", Modifier.padding(top = 12.dp)) }
                    if (candidates.isEmpty()) item { FriendsMessage("Không còn người bạn nào để mời.") }
                    items(candidates, key = { "c_${it.id}" }) { friend ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BrowseDesign.Surface1)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            FriendAvatar(friend.avatarUrl, 40.dp)
                            Text(friend.name, Modifier.weight(1f), color = Color.White, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Mời", color = HomeDesign.Background, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(BrowseDesign.Lime)
                                    .clickable(role = Role.Button) { onInvite(selected.id, friend.id) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                } else if (myUid != null) {
                    item {
                        TextButton(onClick = { onRemove(selected.id, myUid); selectedId = null }) {
                            Text("Rời playlist này", color = Color(0xFFFF6B6B))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(playlist: CollaborativePlaylist, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BrowseDesign.Surface1)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(playlist.title.ifBlank { "Playlist không tên" }, color = Color.White, fontSize = 15.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${playlist.songIds.size} bài · ${playlist.members.size + 1} người",
            color = BrowseDesign.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun MemberRow(
    name: String,
    avatarUrl: String,
    role: CollaboratorRole,
    canManage: Boolean,
    isMe: Boolean,
    onToggleRole: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BrowseDesign.Surface1)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FriendAvatar(avatarUrl, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(if (isMe && name != "Bạn") "$name (Bạn)" else name, color = Color.White, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(role.label, color = BrowseDesign.Lime, fontSize = 12.sp)
        }
        if (canManage) {
            TextButton(onClick = onToggleRole) {
                Text(if (role == CollaboratorRole.EDITOR) "Chỉ xem" else "Cho chỉnh sửa", color = Color.White, fontSize = 12.sp)
            }
            TextButton(onClick = onRemove) { Text("Xóa", color = Color(0xFFFF6B6B), fontSize = 12.sp) }
        }
    }
}

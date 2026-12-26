package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.social.data.LiveJamRoom

private val QueueRow = Color(0xFF241E33)
private val QueueMuted = Color(0xFFB7B0C8)
private val QueueAccent = Color(0xFFD9CCFF)

/** Hàng chờ chung của phòng: mọi thành viên thấy cùng một danh sách. */
@Composable
internal fun LiveJamSharedQueue(
    room: LiveJamRoom,
    myUid: String,
    playerSongs: List<Song>,
    onSearch: suspend (String) -> List<Song>,
    onAdd: (Song) -> Unit,
    onVote: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onRemove: (String) -> Unit,
    onPlay: (String) -> Unit,
    onSkip: () -> Unit,
    onPermission: (String, Boolean) -> Unit
) {
    val isHost = room.hostId == myUid
    var picking by rememberSaveable { mutableStateOf(false) }

    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showPermissions by rememberSaveable { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Tiếp theo · ${room.queue.size} bài", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("Nhiều phiếu nhất được phát trước", color = QueueMuted, fontSize = 11.sp)
        }
        if (isHost || room.allowAdd) {
            QueueAction("+ Thêm bài") { picking = true }
        }
    }

    if (picking && (isHost || room.allowAdd)) {
        SongSearchDialog(
            queuedIds = room.queue.map { it.id }.toSet(),
            suggestions = playerSongs.filter { it.id.isNotBlank() }.take(15),
            onSearch = onSearch,
            onAdd = onAdd,
            onDismiss = { picking = false }
        )
    }

    if (room.queue.isEmpty()) {
        Text(
            "Chưa có bài nào trong hàng chờ.",
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            color = QueueMuted, fontSize = 13.sp, textAlign = TextAlign.Center
        )
    }

    // Mỗi dòng chỉ có tên bài và nút phiếu; chạm vào dòng để hiện thao tác khác
    room.queue.forEachIndexed { index, track ->
        val canManage = isHost || room.allowReorder || track.addedBy == myUid
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(QueueRow)) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = canManage) {
                        expandedId = if (expandedId == track.id) null else track.id
                    }
                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${index + 1}", modifier = Modifier.padding(end = 12.dp), color = QueueMuted, fontSize = 12.sp)
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title, color = Color.White, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(track.artist, color = QueueMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                QueueAction("${if (myUid in track.voters) "♥" else "♡"} ${track.voters.size}") { onVote(track.id) }
            }
            if (canManage && expandedId == track.id) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (isHost) QueueAction("▶ Phát") { onPlay(track.id) }
                    if (isHost || room.allowReorder) {
                        if (index > 0) QueueAction("↑ Lên") { onMove(track.id, -1) }
                        if (index < room.queue.lastIndex) QueueAction("↓ Xuống") { onMove(track.id, 1) }
                    }
                    if (isHost || track.addedBy == myUid) QueueAction("Xóa") { onRemove(track.id) }
                }
            }
        }
    }

    if (!isHost && room.allowSkip && room.queue.isNotEmpty()) QueueAction("Bỏ qua bài đang phát ⏭", onSkip)
    if (!isHost && !room.allowAdd) {
        Text("Chủ phòng đang tắt quyền thêm bài.", color = QueueMuted, fontSize = 12.sp)
    }

    if (isHost) {
        QueueAction(if (showPermissions) "⚙  Quyền của thành viên  ▴" else "⚙  Quyền của thành viên  ▾") {
            showPermissions = !showPermissions
        }
        if (showPermissions) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(QueueRow)
                    .padding(horizontal = 14.dp)
            ) {
                PermissionRow("Thêm bài", room.allowAdd) { onPermission("allow_add", it) }
                PermissionRow("Đổi thứ tự", room.allowReorder) { onPermission("allow_reorder", it) }
                PermissionRow("Bỏ qua bài", room.allowSkip) { onPermission("allow_skip", it) }
            }
        }
    }
}

@Composable
private fun SongSearchDialog(
    queuedIds: Set<String>,
    suggestions: List<Song>,
    onSearch: suspend (String) -> List<Song>,
    onAdd: (Song) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        failed = false
        results = emptyList()
        if (query.isBlank()) {
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(300L) // chờ gõ xong
        try {
            results = onSearch(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("LiveJamSearch", "Search failed", e)
            failed = true
        }
        searching = false
    }

    SocialDialog("Thêm bài vào hàng chờ", onDismiss) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            cursorBrush = SolidColor(QueueAccent),
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0F0F15))
                        .padding(14.dp)
                ) {
                    if (query.isEmpty()) Text("Tìm tên bài hát hoặc nghệ sĩ", color = QueueMuted, fontSize = 14.sp)
                    field()
                }
            }
        )
        val shown = if (query.isBlank()) suggestions else results
        val status = when {
            searching -> "Đang tìm…"
            failed -> "Không tìm được, vui lòng thử lại."
            query.isNotBlank() && shown.isEmpty() -> "Không có bài phù hợp."
            query.isBlank() && shown.isEmpty() -> "Nhập tên bài để tìm."
            query.isBlank() -> "Gợi ý từ trình phát của bạn"
            else -> null
        }
        status?.let { Text(it, color = QueueMuted, fontSize = 12.sp) }
        LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { song ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(QueueRow)
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title, color = Color.White, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(song.artistName, color = QueueMuted, fontSize = 11.sp, maxLines = 1)
                    }
                    if (song.id in queuedIds) {
                        Text("Đã thêm", modifier = Modifier.padding(12.dp), color = QueueMuted, fontSize = 12.sp)
                    } else {
                        QueueAction("Thêm") { onAdd(song) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        color = QueueAccent,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun PermissionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = QueueMuted, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

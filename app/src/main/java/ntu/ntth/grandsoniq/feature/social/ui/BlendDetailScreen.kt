package ntu.ntth.grandsoniq.feature.social.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.feature.social.data.*
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlendDetailScreen(
    blend: BlendSummary,
    people: List<FriendProfile>,
    repo: BlendLibraryRepository,
    onDismiss: () -> Unit,
    /** Gắn vào trình phát; để null thì chỉ báo chưa nối. */
    onPlay: ((List<BlendSong>) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }

    var detail by remember { mutableStateOf<BlendDetail?>(null) }
    var loadError by remember { mutableStateOf(false) }
    LaunchedEffect(blend.id, blend.songIds) {
        repo.loadDetail(blend)
            .onSuccess { detail = it; loadError = false }
            .onFailure { loadError = true }
    }

    fun run(success: String?, after: () -> Unit = {}, action: suspend () -> Result<Unit>) {
        busy = true
        scope.launch {
            action()
                .onSuccess {
                    success?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    after()
                }
                .onFailure { Toast.makeText(context, it.message ?: "Thao tác thất bại", Toast.LENGTH_SHORT).show() }
            busy = false
        }
    }

    // Mở Blend: đánh dấu đã xem và tự cập nhật nếu đến hạn.
    LaunchedEffect(blend.id) {
        if (blend.isDue) run(null) { repo.refresh(blend) } else repo.markSeen(blend.id)
    }

    val names = blend.memberIds.filter { it != repo.myUid }
        .map { id -> people.firstOrNull { it.id == id }?.name ?: "Thành viên" }
    val title = blend.name.ifBlank { "Bạn × ${names.joinToString()}" }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HomeDesign.Background,
        dragHandle = null,
        shape = RoundedCornerShape(0.dp)
    ) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
        ) {
            item {
                Box {
                    JamTopBar("Blend", onDismiss, showMore = false)
                    Box(Modifier.align(Alignment.TopEnd)) {
                        MoreMenu(
                            listOfNotNull(
                                "Cập nhật ngay" to { run("Đã cập nhật Blend") { repo.refresh(blend) } },
                                if (blend.allowAdd) "Thêm bài đang nghe" to {
                                    run("Đã thêm vào Blend") { repo.addMyCurrentSong(blend.id) }
                                } else null,
                                "Rời Blend" to { confirmLeave = true }
                            ),
                            enabled = !busy
                        )
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF4A3670), Color(0xFF2A2042))))
                        .padding(16.dp)
                ) {
                    Text("BLEND  /  ${blend.memberIds.size} NGƯỜI", color = BrowseDesign.Lime,
                        fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                    Row(
                        Modifier.padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
                            detail?.members.orEmpty().take(3).forEach { FriendAvatar(it.avatarUrl, 46.dp) }
                        }
                        Column {
                            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(updatedLabel(blend.updatedAtMs), color = BrowseDesign.Muted, fontSize = 12.sp)
                        }
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${blend.matchPercent}%", Modifier.alignByBaseline(), color = BrowseDesign.Lime,
                            fontSize = 56.sp, fontWeight = FontWeight.ExtraBold)
                        Text("trùng gu", Modifier.alignByBaseline(), color = Color.White,
                            fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        getBlendMatchLabel(blend.matchPercent),
                        color = BrowseDesign.Lime.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Text(
                        blend.description.ifBlank {
                            val pace = when (blend.frequency) {
                                "daily" -> "cập nhật mỗi ngày"
                                "weekly" -> "cập nhật mỗi tuần"
                                else -> "cập nhật khi bạn muốn"
                            }
                            "${if (blend.memberIds.size == 2) "Hai" else "Nhiều"} gu nghe, một playlist $pace."
                        },
                        color = BrowseDesign.Muted, fontSize = 13.sp
                    )
                }
            }
            item {
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("▶  Phát Blend", Modifier.weight(1f), enabled = !detail?.songs.isNullOrEmpty()) {
                        val playable = detail?.songs.orEmpty()
                        if (onPlay != null) onPlay(playable)
                        else Toast.makeText(context, "Chưa nối trình phát nhạc", Toast.LENGTH_SHORT).show()
                    }
                    ActionButton("+  Lưu playlist", Modifier.weight(1f), primary = false, enabled = !busy) {
                        run("Đã lưu playlist") { repo.saveAsPlaylist(blend, title) }
                    }
                }
            }
            item { FriendSectionTitle("Có trong Blend hôm nay", Modifier.padding(top = 24.dp, bottom = 8.dp)) }
            val songs = detail?.songs
            when {
                loadError -> item { FriendsMessage("Không tải được bài hát. Đóng rồi mở lại Blend.") }
                songs == null -> item { CircularProgressIndicator(color = BrowseDesign.Lime) }
                songs.isEmpty() -> item { FriendsMessage("Chưa tìm thấy bài hát nào cho Blend này.") }
            }
            itemsIndexed(songs.orEmpty(), key = { _, song -> song.id }) { index, song ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("%02d".format(index + 1), Modifier.width(20.dp), color = BrowseDesign.Muted, fontSize = 12.sp)
                    AsyncImage(
                        model = song.coverUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(BrowseDesign.Surface1)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(song.artist, song.origin).filter { it.isNotBlank() }.joinToString(" · "),
                            color = BrowseDesign.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MoreMenu(listOf("Xóa khỏi Blend" to { run(null) { repo.removeSong(blend.id, song.id) } }), !busy)
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời Blend này?") },
            text = { Text(if (blend.memberIds.size <= 2) "Blend 2 người sẽ bị xóa với cả hai." else "Bạn sẽ không còn thấy Blend này.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    run("Đã rời Blend", after = onDismiss) { repo.leave(blend) }
                }) { Text("Rời Blend") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Ở lại") } }
        )
    }
}

@Composable
private fun MoreMenu(items: List<Pair<String, () -> Unit>>, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = enabled) { Text("•••", color = Color.White) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
        }
    }
}

internal fun getBlendMatchLabel(percent: Int): String = when (percent) {
    in 0..19 -> "Hai thế giới khác nhau"
    in 20..39 -> "Hơi lệch gu, nhiều điều để khám phá"
    in 40..59 -> "Có điểm chung"
    in 60..79 -> "Khá hợp gu"
    else -> "Gần như song sinh âm nhạc"
}

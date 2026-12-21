package ntu.ntth.grandsoniq.feature.social.ui

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.ui.BrowseSwitchIndicator
import ntu.ntth.grandsoniq.feature.social.data.*
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

private val Panel = BrowseDesign.Surface1
private val Accent = BrowseDesign.Lime
private val Muted = BrowseDesign.Muted
private val Bg = HomeDesign.Background
private val Lavender = Color(0xFFD5C8FF)
private val SheetColor = Color(0xFF1D1928)

private enum class BlendFilter(val label: String) { All("Tất cả"), Recent("Gần đây"), Favorite("Yêu thích") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlendListScreen(
    people: List<FriendProfile>,
    preselectedId: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { BlendLibraryRepository(FirebaseAuth.getInstance(), FirebaseFirestore.getInstance()) }
    var loadFailed by remember { mutableStateOf(false) }
    val blends by remember { repo.observeMyBlends().catch { loadFailed = true } }
        .collectAsState(initial = null)
    var filter by rememberSaveable { mutableStateOf(BlendFilter.All) }
    var creating by rememberSaveable { mutableStateOf(preselectedId != null) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Bg,
        dragHandle = null,
        shape = RoundedCornerShape(0.dp)
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            JamTopBar("Blend của bạn", onDismiss, showMore = false)
            ActionButton("+  Tạo Blend mới", Modifier.fillMaxWidth()) { creating = true }

            val all = blends.orEmpty()
            val weekAgo = System.currentTimeMillis() - 7 * 86_400_000L
            val shown = when (filter) {
                BlendFilter.All -> all
                BlendFilter.Recent -> all.filter { it.updatedAtMs >= weekAgo }
                BlendFilter.Favorite -> all.filter { it.isFavorite }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BlendFilter.entries.forEach {
                    val label = if (it == BlendFilter.All) "${it.label} · ${all.size}" else it.label
                    Chip(label, filter == it) { filter = it }
                }
            }
            FriendSectionTitle("Blend đã tạo")
            when {
                loadFailed -> FriendsMessage("Không tải được danh sách Blend. Kiểm tra mạng rồi mở lại.")
                blends == null -> CircularProgressIndicator(color = Accent)
                shown.isEmpty() -> FriendsMessage("Chưa có Blend nào ở mục này.")
            }
            shown.forEach { blend ->
                val others = blend.memberIds.filter { it != repo.myUid }
                val names = others.mapNotNull { id -> people.firstOrNull { it.id == id }?.name }
                val title = blend.name.ifBlank { "Bạn × ${names.firstOrNull() ?: "Bạn bè"}" }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)
                        .clickable { openId = blend.id }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Initial(if (others.size > 1) "+${others.size}" else title.substringAfter("× ").take(1))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (blend.isNew) "Mới · " else "") + "${updatedLabel(blend.updatedAtMs)} · ${blend.songCount} bài",
                            color = if (blend.isNew) Accent else Muted, fontSize = 12.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${blend.matchPercent}%", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text("trùng gu", color = Muted, fontSize = 11.sp)
                    }
                    Text(
                        if (blend.isFavorite) "♥" else "♡",
                        color = if (blend.isFavorite) Accent else Muted, fontSize = 20.sp,
                        modifier = Modifier.clickable {
                            scope.launch {
                                repo.setFavorite(blend.id, !blend.isFavorite)
                                    .onFailure { toast("Không lưu được mục yêu thích") }
                            }
                        }.padding(6.dp)
                    )
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }

    blends?.firstOrNull { it.id == openId }?.let { blend ->
        BlendDetailScreen(blend, people, repo, onDismiss = { openId = null })
    }

    if (creating) {
        CreateBlendSheet(
            friends = people,
            preselectedId = preselectedId,
            saving = saving,
            onDismiss = { creating = false },
            onCreate = { draft ->
                saving = true
                scope.launch {
                    repo.create(draft)
                        .onSuccess { creating = false }
                        .onFailure { toast(it.message ?: "Không tạo được Blend") }
                    saving = false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateBlendSheet(
    friends: List<FriendProfile>,
    preselectedId: String?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onCreate: (BlendDraft) -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    var name by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOfNotNull(preselectedId?.takeIf { id ->
        friends.any { it.id == id && it.hasEnoughDataForBlend }
    })) }
    var source by rememberSaveable { mutableStateOf("30d") }
    var frequency by rememberSaveable { mutableStateOf("daily") }
    var description by rememberSaveable { mutableStateOf("") }
    var allowAdd by rememberSaveable { mutableStateOf(false) }
    var notify by rememberSaveable { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Bước $step / 2", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(if (step == 1) "Tạo Blend mới" else "Tùy chỉnh Blend",
                color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (step == 1) "Chọn bạn bè để trộn gu nghe nhạc cùng." else "Chọn cách Blend được tạo và chia sẻ.",
                color = Muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) {
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (it < step) Accent else Panel))
                }
            }

            if (step == 1) {
                Label("Tên Blend")
                Field(name, "Ví dụ: Bạn × Linh") { name = it.take(50) }
                Label("Thành viên · đã chọn ${selected.size} / 5")
                Field(query, "Tìm bạn bè") { query = it }
                val matches = friends.filter { it.name.contains(query.trim(), ignoreCase = true) }.take(20)
                if (matches.isEmpty()) FriendsMessage("Không tìm thấy bạn bè.")
                matches.forEach { friend ->
                    val checked = friend.id in selected
                    val enabled = friend.hasEnoughDataForBlend && (checked || selected.size < 5)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel)
                            .border(1.dp, if (checked) Lavender else Color.Transparent, RoundedCornerShape(16.dp))
                            .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                selected = if (it) selected + friend.id else selected - friend.id
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FriendAvatar(friend.avatarUrl, 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(friend.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(
                                when {
                                    !friend.hasEnoughDataForBlend -> "Chưa đủ dữ liệu nghe"
                                    friend.isNowPlaying -> "Đang nghe"
                                    else -> "Sẵn sàng tạo Blend"
                                },
                                color = Muted, fontSize = 12.sp
                            )
                        }
                        Text(if (checked) "✓" else "○", color = if (checked) Accent else Muted, fontSize = 20.sp)
                    }
                }
            } else {
                Label("Nguồn dữ liệu")
                Choices(listOf("30d" to "30 ngày qua", "6m" to "6 tháng", "all" to "Mọi lúc"), source) { source = it }
                Label("Tần suất cập nhật")
                Choices(listOf("daily" to "Mỗi ngày", "weekly" to "Mỗi tuần", "never" to "Không"), frequency) { frequency = it }
                Label("Mô tả (không bắt buộc)")
                Field(description, "Playlist cho những đêm mưa") { description = it.take(150) }
                SwitchRow("Cho phép thành viên thêm bài", "Mọi người cùng chỉnh sửa Blend", allowAdd) { allowAdd = it }
                SwitchRow("Thông báo khi Blend cập nhật", "Gửi cho tất cả thành viên", notify) { notify = it }
            }

            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(if (step == 1) "Hủy" else "Quay lại", Modifier.weight(1f), primary = false) {
                    if (step == 1) onDismiss() else step = 1
                }
                val ready = selected.isNotEmpty() && !saving
                ActionButton(
                    when { step == 1 -> "Tiếp tục"; saving -> "Đang tạo…"; else -> "Tạo Blend" },
                    Modifier.weight(1.4f), enabled = ready
                ) {
                    if (step == 1) step = 2
                    else onCreate(BlendDraft(
                        name = name.trim().ifBlank {
                            "Bạn × " + friends.filter { it.id in selected }.joinToString { it.name }
                        },
                        friendIds = selected.toList(), source = source, frequency = frequency,
                        description = description.trim(), allowAdd = allowAdd, notify = notify
                    ))
                }
            }
        }
    }
}

internal fun updatedLabel(ms: Long): String =
    when (val days = (System.currentTimeMillis() - ms) / DAY_MS) {
        0L -> "Cập nhật hôm nay"
        else -> "$days ngày trước"
    }

@Composable
internal fun ActionButton(
    text: String, modifier: Modifier, primary: Boolean = true,
    enabled: Boolean = true, onClick: () -> Unit
) {
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(14.dp))
            .background(if (!primary) Panel else if (enabled) Accent else Accent.copy(alpha = 0.35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (primary) Bg else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).background(if (selected) Lavender else Panel)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Bg else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Choices(options: List<Pair<String, String>>, current: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) -> Chip(label, key == current, Modifier.weight(1f)) { onSelect(key) } }
    }
}

@Composable
private fun Label(text: String) =
    Text(text, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit) {
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
        cursorBrush = SolidColor(Accent),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, color = Muted, fontSize = 14.sp)
                inner()
            }
        }
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
        BrowseSwitchIndicator(checked)
    }
}

@Composable
private fun Initial(text: String) {
    Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF6B5BD2)), contentAlignment = Alignment.Center) {
        Text(text.uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
    }
}

package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ntu.ntth.grandsoniq.feature.social.data.BlendSession
import ntu.ntth.grandsoniq.feature.social.data.FriendProfile
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

private val BlendBackground = HomeDesign.Background
private val BlendPanelColor = BrowseDesign.Surface1
private val BlendAccent = BrowseDesign.Lime
private val BlendMuted = BrowseDesign.Muted
private const val MIN_TRACKS_FOR_BLEND = 5

/** Một bài trong Blend hôm nay. */
internal data class BlendTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val coverUrl: String = ""
)

/**
 * Map danh sách id bài hát của Blend sang dữ liệu hiển thị.
 * TODO: thay bằng tra cứu bài hát thật (repository bài hát) để lấy tên, nghệ sĩ, ảnh bìa.
 * Hiện chỉ lấy được thông tin của bài mà bạn bè đang phát.
 */
internal fun BlendSession.toTracks(people: List<FriendProfile>): List<BlendTrack> =
    blendedSongIds.mapIndexed { index, songId ->
        val person = people.firstOrNull { it.currentSongId == songId }
        BlendTrack(
            id = songId,
            title = person?.currentSongTitle ?: "Bài hát ${index + 1}",
            artist = person?.currentSongArtist.orEmpty(),
            coverUrl = person?.currentSongCover.orEmpty()
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlendPanel(
    friend: FriendProfile,
    myAvatarUrl: String,
    blend: BlendSession?,
    tracks: List<BlendTrack>,
    errorMessage: String?,
    myListenedCount: Int?,
    onPlay: () -> Unit,
    onSavePlaylist: () -> Unit,
    onPickAnother: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BlendBackground,
        dragHandle = null,
        shape = RoundedCornerShape(0.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            when {
                blend != null -> BlendResult(
                    friend = friend,
                    myAvatarUrl = myAvatarUrl,
                    blend = blend,
                    tracks = tracks,
                    onPlay = onPlay,
                    onSavePlaylist = onSavePlaylist,
                    onDismiss = onDismiss
                )
                errorMessage != null -> BlendUnavailable(
                    friend = friend,
                    myAvatarUrl = myAvatarUrl,
                    myListenedCount = myListenedCount,
                    errorMessage = errorMessage,
                    onPickAnother = onPickAnother,
                    onDismiss = onDismiss
                )
                else -> {
                    JamTopBar("Blend", onDismiss, showMore = false)
                    Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BlendAccent)
                    }
                }
            }
        }
    }
}

// ==================== 07 · BLEND ====================

@Composable
private fun BlendResult(
    friend: FriendProfile,
    myAvatarUrl: String,
    blend: BlendSession,
    tracks: List<BlendTrack>,
    onPlay: () -> Unit,
    onSavePlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    JamTopBar("Blend", onDismiss, showMore = true)

    val cardColor = Color(0xFF2A2140)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A2D5C), Color(0xFF211A31))))
            .padding(16.dp)
    ) {
        Text(
            "BLEND  /  2 NGƯỜI",
            color = BlendAccent,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            Modifier.padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.width(78.dp).height(46.dp)) {
                FriendAvatar(myAvatarUrl, 46.dp, Modifier.border(2.dp, cardColor, CircleShape))
                FriendAvatar(friend.avatarUrl, 46.dp, Modifier.offset(x = 32.dp).border(2.dp, cardColor, CircleShape))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Bạn × ${friend.name}",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(blendUpdatedLabel(blend.dateKey), color = BlendMuted, fontSize = 12.sp)
            }
        }
        Row(
            Modifier.padding(top = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "${blend.matchPercent}%",
                color = BlendAccent,
                fontSize = 56.sp,
                lineHeight = 60.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                "trùng gu",
                modifier = Modifier.padding(bottom = 10.dp),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            getBlendMatchLabel(blend.matchPercent),
            color = BlendAccent.copy(alpha = 0.9f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
        )
        Text(
            "Hai gu nghe, một playlist cập nhật mỗi ngày.",
            modifier = Modifier.padding(top = 2.dp),
            color = BlendMuted,
            fontSize = 13.sp
        )
    }

    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BlendAccent)
                .clickable(role = Role.Button, onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Text("▶  Phát Blend", color = BlendBackground, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BlendPanelColor)
                .clickable(role = Role.Button, onClick = onSavePlaylist),
            contentAlignment = Alignment.Center
        ) {
            Text("+  Lưu playlist", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }

    FriendSectionTitle("Có trong Blend hôm nay", Modifier.padding(top = 24.dp, bottom = 8.dp))
    if (tracks.isEmpty()) {
        FriendsMessage("Chưa có bài hát nào trong Blend hôm nay.")
    }
    tracks.forEachIndexed { index, track ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("%02d".format(index + 1), modifier = Modifier.width(20.dp), color = BlendMuted, fontSize = 12.sp)
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF5A3F7A), Color(0xFF2A2038))))
            ) {
                if (track.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = track.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().fillMaxHeight()
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    track.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (track.artist.isNotBlank()) {
                    Text(track.artist, color = BlendMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("•••", color = BlendMuted, fontSize = 12.sp)
        }
    }
}

private fun blendUpdatedLabel(dateKey: String): String {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    return if (dateKey == today) "Đã cập nhật hôm nay" else "Cập nhật $dateKey"
}

// ==================== 08 · BLEND · CHƯA ĐỦ DỮ LIỆU ====================

@Composable
private fun BlendUnavailable(
    friend: FriendProfile,
    myAvatarUrl: String,
    myListenedCount: Int?,
    errorMessage: String,
    onPickAnother: () -> Unit,
    onDismiss: () -> Unit
) {
    JamTopBar("Tạo Blend", onDismiss, showMore = false)

    val friendEnough = friend.hasEnoughDataForBlend
    val myEnough = myListenedCount?.let { it >= MIN_TRACKS_FOR_BLEND }
    val lacksData = !friendEnough || myEnough == false
    // Lỗi không liên quan tới dữ liệu nghe (mạng, quyền...) thì hiển thị thông báo lỗi
    val isOtherError = friendEnough && myEnough == true

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A2D5C), Color(0xFF211A31))))
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x1FFFFFFF)),
                contentAlignment = Alignment.Center
            ) { androidx.compose.material3.Icon(Icons.Outlined.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp)) }
            Text(
                "CHƯA THỂ TẠO",
                color = Color(0xFFB9A8F0),
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            if (isOtherError) "Không thể tạo Blend" else "Cần thêm lượt nghe",
            modifier = Modifier.padding(top = 14.dp),
            color = Color.White,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            if (isOtherError) errorMessage
            else "Blend chỉ được tạo khi cả hai có đủ dữ liệu nghe. Lượt nghe riêng tư không được tính.",
            modifier = Modifier.padding(top = 8.dp),
            color = BlendMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
    }

    if (!isOtherError || lacksData) {
        FriendSectionTitle("Trạng thái dữ liệu", Modifier.padding(top = 22.dp, bottom = 12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DataStatusRow(avatarUrl = myAvatarUrl, name = "Bạn", enough = myEnough)
            DataStatusRow(avatarUrl = friend.avatarUrl, name = friend.name, enough = friendEnough)
        }
    }

    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .alpha(0.5f)
                .clip(RoundedCornerShape(14.dp))
                .background(BlendPanelColor),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.Icon(Icons.Outlined.Lock, contentDescription = null, tint = BlendMuted, modifier = Modifier.size(18.dp))
                Text("Tạo Blend", color = BlendMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BlendPanelColor)
                .clickable(role = Role.Button, onClick = onPickAnother),
            contentAlignment = Alignment.Center
        ) {
            Text("👥  Chọn bạn khác", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** enough == null nghĩa là đang kiểm tra. */
@Composable
private fun DataStatusRow(avatarUrl: String, name: String, enough: Boolean?) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BlendPanelColor)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FriendAvatar(avatarUrl, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when (enough) {
                    true -> "Đã đủ dữ liệu"
                    false -> "Chưa đủ dữ liệu"
                    null -> "Đang kiểm tra…"
                },
                color = BlendMuted,
                fontSize = 12.sp
            )
        }
        when (enough) {
            true -> Text("✓", color = BlendAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            false -> WaveformBars(color = Color(0xFFB9A8F0))
            null -> Unit
        }
    }
}

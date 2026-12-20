package ntu.ntth.grandsoniq.feature.social.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.core.ui.BrowseSwitchIndicator
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign

private val PrivacyPanel = BrowseDesign.Surface1
private val PrivacyAccent = BrowseDesign.Lime
private val PrivacyMuted = BrowseDesign.Muted
private val PrivacyBackground = BrowseDesign.Background

/** Màn "Quyền riêng tư": bật/tắt chế độ nghe riêng tư và giải thích tác dụng. */
@Composable
internal fun PrivateListeningScreen(
    isPrivate: Boolean,
    onToggle: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 24.dp)
    ) {
        // Thanh tiêu đề
        Row(
            Modifier.fillMaxWidth().padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(PrivacyPanel),
                contentAlignment = Alignment.Center
            ) {
                IconButton(onClick = onBack) {
                    Icon(GrandSoniqIcons.Back, contentDescription = "Quay lại", tint = Color.White)
                }
            }
            Text("Quyền riêng tư", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        // Thẻ giới thiệu
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF3A2D5C), Color(0xFF211A31))))
                .padding(18.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFFFFF)),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(Icons.Outlined.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isPrivate) PrivacyAccent else Color(0x1FFFFFFF))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (isPrivate) "ĐANG BẬT" else "ĐANG TẮT",
                        color = if (isPrivate) PrivacyBackground else PrivacyMuted,
                        fontSize = 11.sp,
                        letterSpacing = 0.8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                "Nghe riêng tư",
                modifier = Modifier.padding(top = 18.dp),
                color = Color.White,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                "Thưởng thức âm nhạc mà không chia sẻ hoạt động nghe với bạn bè.",
                modifier = Modifier.padding(top = 8.dp),
                color = PrivacyMuted,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        // Công tắc
        Row(
            Modifier
                .padding(top = 14.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(PrivacyPanel)
                .toggleable(value = isPrivate, role = Role.Switch, onValueChange = onToggle)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Chế độ nghe riêng tư", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (isPrivate) "Đang bật" else "Đang tắt",
                    color = if (isPrivate) PrivacyAccent else PrivacyMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            BrowseSwitchIndicator(isPrivate)
        }

        // Tác dụng
        FriendSectionTitle("Khi bật chế độ này", Modifier.padding(top = 24.dp, bottom = 12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrivacyInfoRow(
                title = "Ẩn trạng thái đang nghe",
                description = "Bạn bè không thấy bài bạn đang phát."
            ) { androidx.compose.material3.Icon(Icons.Outlined.Lock, contentDescription = null, tint = PrivacyMuted, modifier = Modifier.size(20.dp)) }
            PrivacyInfoRow(
                title = "Không tính vào Music DNA",
                description = "Lượt nghe riêng tư không góp vào tổng kết tuần."
            ) { WaveformBars(color = PrivacyMuted) }
            PrivacyInfoRow(
                title = "Không tính vào Blend",
                description = "Lượt nghe riêng tư không dùng để tạo playlist hay tính độ hợp gu."
            ) { androidx.compose.material3.Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = PrivacyMuted, modifier = Modifier.size(20.dp)) }
        }

        FriendsMessage(
            "Bạn có thể tắt chế độ này bất cứ lúc nào.",
            Modifier.padding(top = 18.dp, start = 4.dp)
        )
    }
}

@Composable
private fun PrivacyInfoRow(
    title: String,
    description: String,
    icon: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PrivacyPanel)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(description, color = PrivacyMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

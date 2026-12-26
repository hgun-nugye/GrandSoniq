package ntu.ntth.grandsoniq.feature.social.ui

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.social.data.BlendSession
import ntu.ntth.grandsoniq.feature.social.data.CollaboratorRole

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
            CollaboratorRole.entries.forEach { role ->
                val selected = role == currentRole
                val desc = stringResource(
                    when (role) {
                        CollaboratorRole.OWNER -> R.string.social_collab_role_owner_desc
                        CollaboratorRole.EDITOR -> R.string.social_collab_role_editor_desc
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

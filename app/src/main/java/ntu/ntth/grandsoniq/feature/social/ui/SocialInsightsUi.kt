package ntu.ntth.grandsoniq.feature.social.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.social.data.LyricLine
import ntu.ntth.grandsoniq.feature.social.data.WeeklyMusicDna
import ntu.ntth.grandsoniq.ui.theme.BrowseDesign

private val BgDark = Color(0xFF101311)
private val CardDark = Color(0xFF191E1B)
private val NeonAccent = BrowseDesign.Lime
private val TextMain = Color(0xFFF3F5EF)
private val TextSub = Color(0xFFB2BBB4)

// ==================== 1. MUSIC DNA / WRAPPED TUẦN ====================

private val DnaCardColor = Color(0xFF1B1826)
private val DnaLavender = Color(0xFFB9A8F0)

/** Khoảng ngày của tuần hiện tại, ví dụ "12–18 THG 10". */
private fun currentWeekRangeLabel(): String {
    val start = java.util.Calendar.getInstance().apply {
        firstDayOfWeek = java.util.Calendar.MONDAY
        set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
    }
    val end = (start.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_MONTH, 6) }
    val sd = start.get(java.util.Calendar.DAY_OF_MONTH)
    val sm = start.get(java.util.Calendar.MONTH) + 1
    val ed = end.get(java.util.Calendar.DAY_OF_MONTH)
    val em = end.get(java.util.Calendar.MONTH) + 1
    return if (sm == em) "$sd–$ed THG $em" else "$sd THG $sm – $ed THG $em"
}

/** Nội dung trang Music DNA (không gồm thanh tiêu đề, trang gọi tự thêm). */
@Composable
internal fun MusicDnaScreen(
    dna: WeeklyMusicDna,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val weekLabel = dna.weekKey.ifBlank { stringResource(R.string.social_this_week) }
    val peak = dna.peakHourLabel.replace(" - ", "–")
    val compatLabel = if (dna.compatFriendName.isBlank()) "Hợp gu với bạn bè"
    else "Hợp gu với ${dna.compatFriendName}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --- Hero: Wrapped tuần
        val heroShape = RoundedCornerShape(22.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(heroShape)
                .background(Brush.linearGradient(listOf(Color(0xFF4A3B82), Color(0xFF2A2145), Color(0xFF1B1826))))
                .border(1.dp, Color(0x1FFFFFFF), heroShape)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("WRAPPED TUẦN", color = DnaLavender, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(currentWeekRangeLabel(), color = DnaLavender, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    dna.totalValidPlays.toString(),
                    color = NeonAccent, fontSize = 60.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 64.sp
                )
                ntu.ntth.grandsoniq.feature.social.ui.WaveformBars(color = DnaLavender)
            }
            Text("lượt nghe tuần này", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Mỗi bài phát từ 30 giây được tính một lượt.", color = TextSub, fontSize = 12.sp)
        }

        // --- 2 ô thống kê
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DnaStatBox(peak, "Khung giờ nghe nhiều nhất", Modifier.weight(1f))
            DnaStatBox(
                if (dna.friendCompatibilityPercent > 0) "${dna.friendCompatibilityPercent}%" else "—",
                compatLabel,
                Modifier.weight(1f)
            )
        }

        // --- Top nghệ sĩ
        DnaSection("Top nghệ sĩ") {
            if (dna.topArtists.isEmpty()) {
                Text(stringResource(R.string.social_dna_unlock_hint), color = TextSub, fontSize = 13.sp)
            }
            dna.topArtists.take(3).forEachIndexed { i, name ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("%02d".format(i + 1), color = TextSub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        name, Modifier.weight(1f), color = TextMain, fontSize = 15.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    dna.topArtistPlays.getOrNull(i)?.let {
                        Text("$it lượt", color = TextSub, fontSize = 12.sp)
                    }
                }
            }
        }

        // --- Top thể loại
        DnaSection("Top thể loại") {
            if (dna.topGenres.isEmpty()) {
                Text(stringResource(R.string.social_dna_unlock_hint), color = TextSub, fontSize = 13.sp)
            }
            dna.topGenres.take(3).forEachIndexed { i, genre ->
                val percent = dna.topGenrePercents.getOrNull(i) ?: 0
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(genre, Modifier.width(72.dp), color = TextMain, fontSize = 13.sp, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Box(
                        Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((percent / 100f).coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (i == 0) NeonAccent else DnaLavender)
                        )
                    }
                    Text("$percent%", color = TextSub, fontSize = 12.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                }
            }
        }

        // --- Chia sẻ
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(50))
                .background(NeonAccent)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                    val shareText = buildString {
                        appendLine(resources.getString(R.string.social_dna_share_title, weekLabel))
                        appendLine(
                            resources.getString(
                                R.string.social_dna_share_top_artists,
                                dna.topArtists.joinToString().ifBlank { resources.getString(R.string.social_dna_updating) }
                            )
                        )
                        appendLine(resources.getString(R.string.social_dna_share_peak_hour, dna.peakHourLabel))
                        if (dna.friendCompatibilityPercent > 0) {
                            appendLine(resources.getString(R.string.social_dna_share_compat, dna.friendCompatibilityPercent))
                        }
                    }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(intent, resources.getString(R.string.social_dna_share_chooser)))
                },
            contentAlignment = Alignment.Center
        ) {
            Text("Chia sẻ tổng kết", color = Color(0xFF101311), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DnaSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DnaCardColor)
            .border(1.dp, BrowseDesign.Border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(title, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun DnaStatBox(value: String, label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(DnaCardColor)
            .border(1.dp, BrowseDesign.Border, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(value, color = NeonAccent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(label, color = TextSub, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

// ==================== 2. LYRIC CARD TỶ LỆ 9:16 ====================

@Composable
internal fun LyricCardCreatorSheet(
    songId: String,
    songTitle: String,
    artistName: String,
    coverUrl: String = "",
    albumPrimaryColor: Color = Color(0xFF6B66BA),
    allLyricLines: List<String>,
    activeLyricIndex: Int = -1,
    initialMode: LyricCardMode = LyricCardMode.LYRICS,
    onDismiss: () -> Unit
) {
    LyricCardShareSheet(
        songId = songId,
        songTitle = songTitle,
        artistName = artistName,
        coverUrl = coverUrl,
        albumPrimaryColor = albumPrimaryColor,
        allLyricLines = allLyricLines,
        activeLyricIndex = activeLyricIndex,
        initialMode = initialMode,
        onDismiss = onDismiss
    )
}
// ==================== 3. KARAOKE CHẠY CHỮ TỪNG TỪ ====================
@Composable
internal fun KaraokeLyricsView(
    lines: List<LyricLine>,
    currentPositionMs: Long,
    onSeekToLine: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 24.dp, horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(lines) { line ->
            val isActiveLine = currentPositionMs in line.startMs..line.endMs
            if (isActiveLine && line.hasWordSync) {
// Chế độ chạy chữ từng từ (Word-by-word)
                val annotated = buildAnnotatedString {
                    line.words.forEachIndexed { index, w ->
                        val sung = currentPositionMs >= w.startMs
                        withStyle(
                            SpanStyle(
                                color = if (sung) NeonAccent else Color.White.copy(alpha = 0.45f),
                                fontWeight = if (sung) FontWeight.ExtraBold else FontWeight.SemiBold
                            )
                        ) {
                            append(w.word)
                        }
                        if (index < line.words.lastIndex) append(" ")
                    }
                }
                Text(
                    text = annotated,
                    fontSize = 22.sp,
                    lineHeight = 30.sp,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth().clickable { onSeekToLine(line.startMs) }
                )
            } else {
// Fallback tự động về highlight từng dòng khi không có timestamp từng từ
                Text(
                    text = line.text,
                    color = if (isActiveLine) NeonAccent else TextSub.copy(alpha = 0.65f),
                    fontSize = if (isActiveLine) 21.sp else 17.sp,
                    lineHeight = 28.sp,
                    fontWeight = if (isActiveLine) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().clickable { onSeekToLine(line.startMs) }
                )
            }
        }
    }
}

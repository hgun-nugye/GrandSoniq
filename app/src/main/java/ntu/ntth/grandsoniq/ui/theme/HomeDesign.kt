package ntu.ntth.grandsoniq.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal object HomeDesign {
    val Background = Color(0xFF0E0D14)
    val Artwork = Color(0xFF1B1A25)
    val Surface = Color.White.copy(alpha = 0.07f)
    val Outline = Color.White.copy(alpha = 0.08f)
    val Text = Color(0xFFF4F3F8)
    val Muted = Color(0xFFB4B1C4)
    val Lime = Color(0xFFC8F25A)
    val Violet = Color(0xFF8B7CFF)
    val Coral = Color(0xFFFF8A6B)
    val OnLime = Color(0xFF10200A)
    val DnaMint = Color(0xFF7DE8B4)
    val DnaMuted = Color(0xFF1F3A12)
    val PlayerDefault = Color(0xFF2A2933)

    val Gutter = 20.dp
    val Header = 100.dp
    val HeaderFade = 132.dp
    val ProfileBackStart = 12.dp
    val ProfileBackTop = 12.dp
    val ProfileBackTarget = 48.dp
    val DockFade = 100.dp
    val DockContentPadding = 150.dp
    val NavHeight = 62.dp
    val GlowHeight = 420.dp
    val DnaHeight = 100.dp
    val DnaShape = RoundedCornerShape(26.dp)
    val SongHeight = 62.dp
    val SongPage = 306.dp
    val SongShape = RoundedCornerShape(20.dp)
    val SongCover = 46.dp
    val CoverShape = RoundedCornerShape(14.dp)
    val ArtistCover = 128.dp
    val AlbumCover = 150.dp
    val AlbumShape = RoundedCornerShape(22.dp)
    val IconTileShape = RoundedCornerShape(18.dp)
    val PlayerHeight = 64.dp
}

internal object FollowListDesign {
    val ContentTop = HomeDesign.ProfileBackTop + HomeDesign.ProfileBackTarget
    val HeaderFade = ContentTop + 24.dp
    val ContentBottom = 56.dp
    val TabHeight = 48.dp
    val TabPillHeight = 40.dp
    val SearchHeight = 44.dp
    val RowHeight = 72.dp
    val AvatarSize = 52.dp
    val RowGap = 14.dp
    val ButtonHeight = 36.dp
    val TouchTarget = 44.dp
    val EmptyTop = 96.dp
    val EmptyWidth = 280.dp
    val EmptyIconContainer = 96.dp
    val EmptyIconSize = 44.dp
    val HeaderSurface = Color.White.copy(alpha = 0.08f)
    val HeaderBorder = Color.White.copy(alpha = 0.12f)
    val ActionBorder = Color.White.copy(alpha = 0.28f)
    val BadgeSelected = HomeDesign.OnLime.copy(alpha = 0.16f)
    val BadgeIdle = Color.White.copy(alpha = 0.10f)
    val EmptyIconBackground = HomeDesign.Lime.copy(alpha = 0.12f)
    val AvatarColors = listOf(
        Color(0xFF35607F), Color(0xFFB04A3A), Color(0xFF6B4FA3),
        Color(0xFF2E6F6A), Color(0xFF8A5A2B), Color(0xFFA63A5C)
    )
}

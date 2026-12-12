package ntu.ntth.grandsoniq.core.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

internal enum class MainTab(@param:StringRes val label: Int, val icon: String) {
    Home(R.string.nav_home, "home"),
    Discover(R.string.nav_discover, "explore"),
    Library(R.string.nav_library, "library"),
    Friends(R.string.nav_friends, "friends")
}

@Composable
internal fun GrandSoniqBottomBar(
    selectedTab: MainTab,
    enabledTabs: Set<MainTab>,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    homeStyle: Boolean = false,
) {
    val tabHeight = if (homeStyle) HomeDesign.NavHeight else 71.dp
    Column(
        modifier.widthIn(max = 480.dp).fillMaxWidth()
            .then(if (homeStyle) Modifier else Modifier.background(Color(0xFF101311)))
    ) {
        if (!homeStyle) HorizontalDivider(color = Color(0xFF343D36).copy(alpha = 0.4f))
        Row(
            Modifier.fillMaxWidth().then(if (homeStyle) Modifier.heightIn(min = tabHeight) else Modifier.height(tabHeight))
                .padding(horizontal = 8.dp).selectableGroup()
        ) {
            MainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val color = if (homeStyle) {
                    if (selected) HomeDesign.Lime else HomeDesign.Muted
                } else if (selected) Color(0xFFD5F47A) else Color(0xFFB2BBB4)
                Column(
                    Modifier.weight(1f).heightIn(min = tabHeight).selectable(
                        selected = selected,
                        enabled = tab in enabledTabs,
                        role = Role.Tab,
                        onClick = { onTabSelected(tab) }
                    ).then(if (homeStyle) Modifier.padding(vertical = 6.dp) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(if (homeStyle) 3.dp else 4.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val iconSize = if (homeStyle) 22.dp else 24.dp
                    if (tab == MainTab.Home) {
                        Icon(
                            painter = painterResource(R.drawable.ic_home_new),
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(iconSize)
                        )
                    } else {
                        AssetSvgIcon("discover/${tab.icon}.svg", iconSize, tint = color)
                    }
                    Text(
                        stringResource(tab.label), color = color, fontSize = if (homeStyle) 11.sp else 12.sp,
                        lineHeight = 16.sp, letterSpacing = 0.2.sp, maxLines = if (homeStyle) 2 else 1,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = when {
                            !selected -> FontWeight.Medium
                            homeStyle -> FontWeight.Bold
                            else -> FontWeight.SemiBold
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun AssetSvgIcon(path: String, size: Dp, description: String? = null, tint: Color? = null) {
    val context = LocalContext.current
    val model = remember(context, path) {
        ImageRequest.Builder(context)
            .data("file:///android_asset/$path")
            .decoderFactory(SvgDecoder.Factory())
            .build()
    }
    AsyncImage(
        model = model,
        contentDescription = description,
        modifier = Modifier.size(size),
        colorFilter = tint?.let { ColorFilter.tint(it) }
    )
}

package ntu.ntth.grandsoniq.core.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.ui.theme.HomeDesign

internal enum class MainTab(@param:StringRes val label: Int, val icon: ImageVector) {
    Home(R.string.nav_home, GrandSoniqIcons.Nav.Home),
    Discover(R.string.nav_discover, GrandSoniqIcons.Nav.Discover),
    Library(R.string.nav_library, GrandSoniqIcons.Nav.Library),
    Friends(R.string.nav_friends, GrandSoniqIcons.Nav.Friends)
}

@Composable
internal fun GrandSoniqBottomBar(
    selectedTab: MainTab?,
    enabledTabs: Set<MainTab>,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    selectedColor: Color = HomeDesign.Lime,
    unselectedColor: Color = HomeDesign.Muted
) {
    val tabHeight = HomeDesign.NavHeight
    Column(modifier.widthIn(max = 480.dp).fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = tabHeight)
                .padding(horizontal = 8.dp).selectableGroup()
        ) {
            MainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val color = if (selected) selectedColor else unselectedColor
                Column(
                    Modifier.weight(1f).heightIn(min = tabHeight).selectable(
                        selected = selected,
                        enabled = tab in enabledTabs,
                        role = Role.Tab,
                        onClick = { onTabSelected(tab) }
                    ).padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        stringResource(tab.label), color = color, fontSize = 11.sp,
                        lineHeight = 16.sp, letterSpacing = 0.2.sp, maxLines = 2,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

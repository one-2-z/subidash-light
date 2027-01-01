package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/** The five places the TestUI shell leads to, in the reference's order and with its icons. */
enum class SubieTab(val label: String, val icon: ImageVector) {
    Dashboard("Dashboard", Icons.Rounded.Speed),
    Logger("Logger", Icons.Rounded.Timeline),
    Tests("Tests", Icons.AutoMirrored.Rounded.Assignment),
    Codes("Codes", Icons.Rounded.Warning),
    More("More", Icons.Rounded.Menu),
}

/**
 * The TestUI bottom bar (the SubieScope reference): the active tab's icon sits in a dark-blue pill
 * with its label in the primary text colour, the idle ones stay plain in the secondary colour.
 */
@Composable
fun SubieBottomBar(
    selected: SubieTab,
    modifier: Modifier = Modifier,
    onSelect: (SubieTab) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(SubieColors.SurfaceNavBar)
            .navigationBarsPadding()
            .height(64.dp),
    ) {
        SubieTab.entries.forEach { tab ->
            val active = tab == selected
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(SubieShapes.chip())
                    .clickable { onSelect(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(10.dp))
                if (active) {
                    Box(
                        Modifier
                            .clip(SubieShapes.chip())
                            .background(SubieColors.AccentBlueDark)
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                    ) {
                        Icon(tab.icon, contentDescription = tab.label, tint = SubieColors.AccentBlue, modifier = Modifier.size(22.dp))
                    }
                } else {
                    Icon(tab.icon, contentDescription = tab.label, tint = SubieColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    tab.label,
                    style = SubieTextStyles.Caption.copy(
                        fontSize = 11.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = if (active) SubieColors.TextPrimary else SubieColors.TextSecondary,
                    ),
                )
            }
        }
    }
}

/**
 * The TestUI side rail for the wide screens (840 dp and up): the same five tabs, icons only, the
 * active one in the same pill, the bar replaced by a 64 dp column beside the multi-column dashboard.
 */
@Composable
fun SubieSideRail(
    selected: SubieTab,
    modifier: Modifier = Modifier,
    onSelect: (SubieTab) -> Unit,
) {
    Column(
        modifier
            .width(SubieSpacing.SideRailWidth)
            .fillMaxHeight()
            .background(SubieColors.SurfaceNavBar)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SubieTab.entries.forEach { tab ->
            val active = tab == selected
            Box(
                Modifier
                    .clip(SubieShapes.chip())
                    .background(if (active) SubieColors.AccentBlueDark else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Icon(
                    tab.icon, contentDescription = tab.label,
                    tint = if (active) SubieColors.AccentBlue else SubieColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/**
 * The TestUI shell: the content between the navigation and the edges. At 840 dp of width and above
 * the bar moves to a side rail, the way the reference lays a tablet out.
 */
@Composable
fun SubieNavigationScaffold(
    selected: SubieTab,
    onSelect: (SubieTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(SubieColors.Background)) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                SubieSideRail(selected, onSelect = onSelect)
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { content() }
                SubieBottomBar(selected, onSelect = onSelect)
            }
        }
    }
}

@Preview(name = "Bottom bar", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 360, heightDp = 90)
@Composable
private fun PreviewSubieBottomBar() {
    SubieBottomBar(SubieTab.Dashboard) {}
}

@Preview(name = "Side rail", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 80, heightDp = 320)
@Composable
private fun PreviewSubieSideRail() {
    SubieSideRail(SubieTab.Logger) {}
}

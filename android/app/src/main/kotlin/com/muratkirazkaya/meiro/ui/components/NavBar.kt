package com.muratkirazkaya.meiro.ui.components

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** How long the bottom bar's indicator takes to move to the picked tab. */
private const val PILL_MS = 200

enum class Tab(val route: String, val label: String, val icon: () -> ImageVector) {
    Home("home", "Ana sayfa", { MeiroIcons.Home }),
    Search("search", "Ara", { MeiroIcons.Search }),
    Library("library", "Kütüphane", { MeiroIcons.Library }),
    Downloads("downloads", "İndirilenler", { MeiroIcons.Download }),
}

/**
 * The mock's bottom bar: 12dp top, 16dp bottom padding (the gesture zone; on a device with a taller
 * inset the inset wins), four equal tabs. The active indicator is 64x26 because the mock's flex layout
 * squeezes the 32dp pill to the 52dp button content (inventory pill h = 26).
 */
@Composable
fun NavBar(selected: Tab, onSelect: (Tab) -> Unit, bottomInset: Dp, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    val bottom = maxOf(16.dp, bottomInset)
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 64.dp + bottom).inv("nav", bg = c.surfaceContainer, radiusDp = 0f)
            .background(c.surfaceContainer).padding(top = 12.dp, bottom = bottom),
    ) {
        Tab.entries.forEach { tab ->
            NavItem(tab, tab == selected, { onSelect(tab) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NavItem(tab: Tab, on: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Meiro.colors
    val labelColor = if (on) c.onSurface else c.onSurfaceVariant
    val iconColor = if (on) c.onSecondaryContainer else c.onSurfaceVariant
    Column(
        modifier.fillMaxHeight().inv("nav.${tab.route}").selectableNoIndication(on, Role.Tab, onClick).padding(horizontal = 6.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The indicator grows and fades in under the tab that was picked and fades out under the one left (at rest it is
        // the mock's pill, only under the selected tab).
        val shade by animateFloatAsState(if (on) 1f else 0f, tween(PILL_MS, easing = Motion.Standard), label = "pill")
        val pill = Modifier.fillMaxSize().let { if (on) it.inv("nav.${tab.route}.pill", bg = c.secondaryContainer, radiusDp = 16f) else it }
            .graphicsLayer { alpha = shade; scaleX = 0.5f + 0.5f * shade }
            .clip(RoundedCornerShape(16.dp)).background(c.secondaryContainer)
        Box(Modifier.size(width = 64.dp, height = 26.dp), Alignment.Center) {
            Box(pill)
            MIcon(tab.icon(), iconColor, "nav.${tab.route}.icon")
        }
        // Four tabs share the width, so their words stop growing at 1.3 (a longer one would end in an ellipsis).
        CapFontScale(1.3f) { MText(tab.label, MeiroType.NavLabel, labelColor, "nav.${tab.route}.label", maxLines = 1) }
    }
}

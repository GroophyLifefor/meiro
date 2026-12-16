package com.muratkirazkaya.meiro.ui.components

import androidx.compose.foundation.layout.heightIn
import com.muratkirazkaya.meiro.ui.components.a11y
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The account avatar's letter, provided by the signed-in shell; "M" (the mock's) when nothing provides one. */
val LocalAvatarInitial = staticCompositionLocalOf { "M" }

/** Opens the account sheet (`SHEET.account`), provided by the shell; nothing when nothing provides it. */
val LocalOpenAccount = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The mock's topbar: 64dp, an optional back button (then 4dp start padding instead of 16), the title (flex 1; the
 * playlist's is empty), [actions] (icon buttons), and the account avatar button (its letter is [LocalAvatarInitial])
 * unless [avatar] is false.
 */
@Composable
fun TopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    avatar: Boolean = true,
    /** The title's opacity while a page scrolls ([heroTitleAlpha]); null: always shown. At 0 nothing is composed. */
    titleAlpha: (() -> Float)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Meiro.colors
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp).inv("topbar", bg = c.surface, radiusDp = 0f)
            .background(c.surface).padding(start = if (onBack != null) 4.dp else 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton("topbar.backBtn", "topbar.back.icon", MeiroIcons.Back, c.onSurfaceVariant, onBack)
        val shown = if (title.isEmpty()) false else if (titleAlpha == null) true else remember(titleAlpha) { derivedStateOf { titleAlpha() > 0.01f } }.value
        if (shown) MText(
            title, MeiroType.TopBarTitle, c.onSurface, "topbar.title",
            Modifier.weight(1f).then(if (titleAlpha != null) Modifier.graphicsLayer { alpha = titleAlpha() } else Modifier), maxLines = 1,
        )
        else Spacer(Modifier.weight(1f))
        actions()
        if (avatar) {
            val openAccount = LocalOpenAccount.current
            Box(Modifier.size(48.dp).clip(CircleShape).inv("topbar.avatarBtn", radiusDp = 24f).a11y("Hesap", Role.Button).clickableNoIndication(openAccount), Alignment.Center) {
                Box(
                    Modifier.size(32.dp).inv("topbar.avatar", bg = c.primaryContainer, radiusDp = 16f)
                        .clip(CircleShape).background(c.primaryContainer),
                    Alignment.Center,
                ) {
                    CapFontScale { MText(LocalAvatarInitial.current, MeiroType.AvatarInitial, c.onPrimaryContainer, "topbar.avatar.label") }
                }
            }
        }
    }
}

/** The scroll (dp) at which a page's title starts to come into the top bar, and where it is all there (the mock's `fadeTitle`). */
const val TITLE_FADE_START_DP = 210f
const val TITLE_FADE_END_DP = 274f

/**
 * How much of the page's title shows in the top bar: nothing while the hero's own title is in view, all of it once that has
 * scrolled under the bar. Read in the draw phase by [TopBar], so scrolling recomposes nothing.
 */
fun LazyListState.heroTitleAlpha(density: androidx.compose.ui.unit.Density, heroIndex: Int = 0): () -> Float = {
    when {
        firstVisibleItemIndex > heroIndex -> 1f
        firstVisibleItemIndex < heroIndex -> 0f
        else -> ((firstVisibleItemScrollOffset.toFloat() / density.density - TITLE_FADE_START_DP) / (TITLE_FADE_END_DP - TITLE_FADE_START_DP)).coerceIn(0f, 1f)
    }
}

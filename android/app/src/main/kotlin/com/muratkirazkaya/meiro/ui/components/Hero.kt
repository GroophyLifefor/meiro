package com.muratkirazkaya.meiro.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * The mock's `.hero` of a list, an album or an artist: the 220dp cover (20dp radius, or a circle with [round]), the
 * name, the kind line (with the provider's [logo] before it when there is one) and the `.hero.actions` row [actions].
 * The actions row is also a `.hero` in the mock's markup, which gives it the 8dp top and 4dp bottom padding.
 */
@Composable
fun DetailHero(
    cover: CoverSpec,
    title: String,
    kind: String,
    logo: Provider?,
    round: Boolean = false,
    /** An album's artist, a line of its own under the title ([onBy]: a tap opens the artist's page). */
    by: String? = null,
    onBy: () -> Unit = {},
    /** Null while the page loads: only the place of the buttons is kept (the mock's `album-loading`). */
    actions: (@Composable RowScope.() -> Unit)?,
) {
    val c = Meiro.colors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val radius: Dp = if (round) 110.dp else 20.dp
        val shape = if (round) CircleShape else RoundedCornerShape(20.dp)
        Cover(
            cover, radius, "hero.cover",
            Modifier.size(220.dp).shadow(16.dp, shape, clip = false, ambientColor = Color.Black.copy(0.35f), spotColor = Color.Black.copy(0.35f)),
        )
        Spacer(Modifier.height(16.dp))
        // A long title shows three lines at most (`-webkit-line-clamp:3`).
        MText(title, MeiroType.HeroTitle, c.onSurface, "hero.title", Modifier.fillMaxWidth(), maxLines = 3, textAlign = TextAlign.Center, ellipsis = true)
        if (by != null) {
            Spacer(Modifier.height(4.dp))
            MText(by, MeiroType.HeroBy, c.primary, "hero.by", Modifier.fillMaxWidth().clickableNoIndication(onBy), maxLines = 1, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(6.dp))
        if (logo != null) {
            Row(Modifier.fillMaxWidth().inv("hero.kind"), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                SourceLogo("hero.kind.logo", logo, false)
                MText(kind, MeiroType.HeroKind, c.onSurfaceVariant, "hero.kind.label", Modifier.weight(1f, fill = false), textAlign = TextAlign.Center)
            }
        } else {
            MText(kind, MeiroType.HeroKind, c.onSurfaceVariant, "hero.kind", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        if (actions == null) {
            Spacer(Modifier.height(HERO_ACTIONS_PLACE))
        } else {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically, content = actions)
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** The room the buttons' row takes under the kind line while a page loads (the mock's 88px block). */
val HERO_ACTIONS_PLACE = 88.dp

/**
 * The mock's `.hero .actions .play`: 56dp square, 18dp radius, primary, a 28dp play glyph, 8dp side margins
 * ([margin]); beside two labelled buttons (artist page) the margins are 0, so the row fits without squeezing it. On the page
 * of the list the queue plays from, [playing] shows the pause glyph and the button pauses (or plays again) that list.
 */
@Composable
fun HeroPlayButton(onPlay: () -> Unit, margin: Dp = 8.dp, playing: Boolean = false) {
    val c = Meiro.colors
    Box(
        // The press shrinks the whole button, so the pressed state sits outside the clip and the background.
        Modifier.padding(horizontal = margin).size(56.dp).inv("hero.playBtn", bg = c.primary, radiusDp = 18f)
            .a11y(if (playing) "Duraklat" else "Çal", Role.Button)
            .pressClickable(scale = PLAY_PRESS, onClick = onPlay).clip(RoundedCornerShape(18.dp)).background(c.primary),
        Alignment.Center,
    ) { MIcon(if (playing) MeiroIcons.Pause else MeiroIcons.Play, c.onPrimary, "hero.play.icon", size = 28) }
}

/**
 * The mock's `.btn.tonal` (secondary container) and `.btn.outlined` (1dp outline border, primary text): 40dp, 20dp
 * radius, 20dp side padding, an 18dp glyph and the label 8dp apart. In a row too narrow for it the label ends in an
 * ellipsis instead of pushing the row off the screen (the caller gives it a weight).
 */
@Composable
fun HeroLabelButton(key: String, icon: ImageVector, label: String, tonal: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(20.dp)
    val fg = if (tonal) c.onSecondaryContainer else c.primary
    Row(
        modifier.heightIn(min = 40.dp).inv(key, bg = if (tonal) c.secondaryContainer else null, radiusDp = 20f).clip(shape)
            .then(if (tonal) Modifier.background(c.secondaryContainer) else Modifier.border(1.dp, c.outline, shape))
            // CSS puts the 1px border outside the 20px padding.
            .clickableNoIndication(Role.Button, onClick).padding(horizontal = if (tonal) 20.dp else 21.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        MIcon(icon, fg, "$key.icon", size = 18)
        MText(label, MeiroType.ButtonLabel, fg, "$key.label", maxLines = 1)
    }
}

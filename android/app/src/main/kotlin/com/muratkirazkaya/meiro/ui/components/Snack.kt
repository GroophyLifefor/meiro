package com.muratkirazkaya.meiro.ui.components

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** A quoted title (“…”) in a snack longer than [max] characters is cut with an ellipsis, so the message fits two lines. */
fun shortQuoted(message: String, max: Int = 24): String =
    Regex("\u201C([^\u201D]*)\u201D").replace(message) { m ->
        val t = m.groupValues[1]
        if (t.length <= max) m.value else "\u201C" + t.take(max - 1).trimEnd() + "\u2026\u201D"
    }

/** How long a snack stays: 4 s with an undo, 2.6 s without (the mock's `snack`). */
fun snackMillis(hasUndo: Boolean): Long = if (hasUndo) 4000L else 2600L

/**
 * What a snack's "Geri al" does ([run]) and what is done when the snack goes without it being taken ([settle]: it
 * timed out, "Tamam" cannot be (an undo snack has no "Tamam"), another snack replaced it, or the shell went away).
 * A removal that waits for its snack to close puts its real work in [settle].
 */
class SnackUndo(
    val run: () -> Unit, val settle: () -> Unit = {},
    /** The button's text: "Geri al", or "Aç" for a snack that opens what it made (then [run] opens it). */
    val label: String = "Geri al",
    /** A second button before the main one ("Değiştir"); it settles the snack and runs. */
    val extra: SnackExtra? = null,
)

/** The second button of a snack: its [label] and what it does. */
class SnackExtra(val label: String, val run: () -> Unit)

/**
 * The one snack on screen. [seq] grows with every [show], also for a message that is the same as the one before, so the
 * timer and the fade start over for it (finding 12; keyed on the string they would not).
 */
class SnackState {
    var message by mutableStateOf<String?>(null); private set
    var undo by mutableStateOf<SnackUndo?>(null); private set
    var seq by mutableIntStateOf(0); private set

    /** How long the snack on screen stays. */
    val millis: Long get() = snackMillis(undo != null)

    /** Shows [message]; the snack that was on screen goes (its undo is settled), however alike the two are. */
    fun show(message: String, undo: SnackUndo? = null) {
        settle()
        this.message = shortQuoted(message)
        this.undo = undo
        seq++
    }

    /** "Tamam", the timer, or the shell going away: the snack goes and its undo is settled. */
    fun hide() {
        settle()
        message = null
    }

    /** The second button ("Değiştir"): the snack goes, its undo is settled (the work stays), then [SnackExtra.run]. */
    fun takeExtra() {
        val e = undo?.extra ?: return
        settle()
        message = null
        e.run()
    }

    /** "Geri al": runs the undo, which is not settled afterwards. */
    fun takeUndo() {
        val u = undo ?: return
        undo = null
        message = null
        u.run()
    }

    private fun settle() {
        val u = undo ?: return
        undo = null
        u.settle()
    }
}

/**
 * The mock's `.snack`: on-surface bar, 6dp radius, 14/16dp padding, the message and one button: "Tamam" that closes it,
 * or [action] ("Geri al") when there is something to undo. The button is at least 48dp tall (it takes the bar's own
 * padding, so the bar stays as high as the mock's). The caller places it 160dp above the bottom edge.
 */
@Composable
fun Snack(
    message: String, onAction: () -> Unit, modifier: Modifier = Modifier, action: String = "Tamam",
    extra: String? = null, onExtra: () -> Unit = {},
) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier.fillMaxWidth().shadow(3.dp, shape).background(c.onSurface, shape).padding(start = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(message, Modifier.weight(1f).padding(vertical = 14.dp), style = MeiroType.Body.toStyle(c.surface), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (extra != null) Box(Modifier.heightIn(min = 48.dp).clickableNoIndication(Role.Button, onExtra).padding(horizontal = 8.dp), Alignment.Center) {
            BasicText(extra, style = MeiroType.SnackAction.toStyle(c.primaryContainer))
        }
        Box(Modifier.heightIn(min = 48.dp).clickableNoIndication(Role.Button, onAction).padding(horizontal = 16.dp), Alignment.Center) {
            BasicText(action, style = MeiroType.SnackAction.toStyle(c.primaryContainer))
        }
    }
}

/**
 * The snack with the mock's motion (`.snack`: opacity 0 and translateY(10px) to settled in .2s). The last message stays
 * drawn while it fades out. [message] null hides it; the caller times it out. [seq] is [SnackState.seq]: a new value
 * with a message already showing fades it in again from the start.
 */
@Composable
fun SnackHost(
    message: String?, hasUndo: Boolean, seq: Int, onAction: () -> Unit, modifier: Modifier = Modifier,
    /** How far the fade has come, 0 to 1 (a test reads it). */
    p: Animatable<Float, *> = remember { Animatable(0f) },
    /** The snack swiped away: like the timer running out. */
    onDismiss: () -> Unit = {},
    /** The main button's text when [hasUndo] ("Geri al", or "Aç"), the second button and its action. */
    actionLabel: String = "Geri al", extraLabel: String? = null, onExtra: () -> Unit = {},
) {
    val last = remember { arrayOfNulls<Any>(4) }
    if (message != null) { last[0] = message; last[1] = hasUndo; last[2] = actionLabel; last[3] = extraLabel }
    val open = message != null
    LaunchedEffect(open, seq) {
        if (open) { p.snapTo(0f); p.animateTo(1f, Motion.snackSpec()) } else p.animateTo(0f, Motion.snackSpec())
    }
    val shown = last[0] as String?
    val visible by remember(open) { derivedStateOf { open || p.value > 0f } }
    if (shown != null && visible) {
        key(seq) {
            Snack(
                shown, onAction,
                modifier.graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 10.dp.toPx() }.snackSwipe(onDismiss),
                action = if (last[1] == true) last[2] as String else "Tamam",
                extra = last[3] as String?, onExtra = onExtra,
            )
        }
    }
}

package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.DelegatableNode
import kotlinx.coroutines.launch

/** The play buttons shrink to this share while pressed (`.pp:active`, `.hero .actions .play:active`, the mini player's play button). */
const val PLAY_PRESS = 0.96f

/** Click target without a ripple and without a pressed state (the parts the mock gives no `:active` rule). */
fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier = composed {
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** A button: [clickableNoIndication] that a screen reader announces as one. */
fun Modifier.clickableNoIndication(role: Role, onClick: () -> Unit): Modifier = composed {
    clickable(remember { MutableInteractionSource() }, indication = null, role = role, onClick = onClick)
}

/** A switch or a check: [on] and the click that flips it ([Role.Switch]; one node for a screen reader, with the state in it). */
fun Modifier.toggleableNoIndication(on: Boolean, enabled: Boolean = true, role: Role = Role.Switch, onToggle: () -> Unit): Modifier = composed {
    toggleable(on, remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = role, onValueChange = { onToggle() })
}

/** One of a group, [selected] or not (a tab, a chip, a segment, a colour): its own state for a screen reader. */
fun Modifier.selectableNoIndication(selected: Boolean, role: Role = Role.Tab, onClick: () -> Unit): Modifier = composed {
    selectable(selected, remember { MutableInteractionSource() }, indication = null, role = role, onClick = onClick)
}

/**
 * What a pressed element shows, the mock's `:active`: [overlay] paints the element's bounds while a finger is down
 * (`.ibtn:active`, `.row:active`, `.mi:active`; [Color.Unspecified] paints nothing) and [scale] shrinks what it draws
 * to that share for as long as the press lasts (the play buttons, 96% in .1s). One indication for every element, so the
 * pressed look is not decided call by call.
 */
class PressIndication(val overlay: Color, val scale: Float = 1f) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, overlay, scale)
    override fun equals(other: Any?): Boolean = other is PressIndication && other.overlay == overlay && other.scale == scale
    override fun hashCode(): Int = 31 * overlay.hashCode() + scale.hashCode()

    private class PressNode(private val source: InteractionSource, private val overlay: Color, private val scale: Float) : Modifier.Node(), DrawModifierNode {
        private var pressed by mutableStateOf(false)
        private val shrink = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                val down = ArrayList<PressInteraction.Press>()
                source.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> down += i
                        is PressInteraction.Release -> down -= i.press
                        is PressInteraction.Cancel -> down -= i.press
                    }
                    pressed = down.isNotEmpty()
                    if (scale != 1f) launch { shrink.animateTo(if (pressed) 1f else 0f, tween(PRESS_MS)) }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (pressed && overlay != Color.Unspecified) drawRect(overlay)
            val s = 1f - (1f - scale) * shrink.value
            if (s == 1f) drawContent() else scale(s) { this@draw.drawContent() }
        }
    }

    companion object {
        /** `transition: transform .1s` of the mock's play buttons. */
        const val PRESS_MS = 100
    }
}

/**
 * A click target with the mock's pressed state ([PressIndication]) and, with [onLongClick], a long press that gives a
 * tick of haptic feedback (a song row's long press opens its ⋮ menu). Put it before the modifiers that draw the
 * element ([clip], [background]) when [scale] should shrink them with the content.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressClickable(overlay: Color = Color.Unspecified, scale: Float = 1f, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val indication = remember(overlay, scale) { PressIndication(overlay, scale) }
    if (onLongClick == null) clickable(source, indication, onClick = onClick)
    else combinedClickable(
        source, indication, onClick = onClick,
        // The long press gives its own tick of haptic feedback (LongPress, through LocalHapticFeedback).
        onLongClick = onLongClick,
    )
}

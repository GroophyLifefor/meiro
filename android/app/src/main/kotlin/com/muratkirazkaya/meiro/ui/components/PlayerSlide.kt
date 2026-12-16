package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Where the full player is between closed and open ([closed]: 1 closed, 0 open, a share of [height]) and whether a finger
 * holds it ([dragging]). The mock's `.np` is moved by the finger the same way (`GEST` kinds `np` and `mini`).
 */
class PlayerSlide(initialClosed: Float = 1f) {
    var closed by mutableFloatStateOf(initialClosed)
    var height by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    /** How many touches that held the player have ended; each one starts a settle. */
    var releases by androidx.compose.runtime.mutableIntStateOf(0)
    /** How fast the finger was moving the player when it let go (a share of [height] per second, down positive); [PlayerPresence] takes it. */
    var releaseVelocity: Float? = null
}

/** The settle of the player is done when its closed share is this near its target (a share of the height, about half a pixel). */
const val PLAYER_SETTLE_THRESHOLD = 0.0004f

/**
 * The full player over the shell: drawn while it is open, sliding, or held by a finger; it slides with the mock's `.np`
 * curve (.32s) to open or closed whenever [open] changes or a finger lets go, from wherever it is.
 */
@Composable
fun PlayerPresence(slide: PlayerSlide, open: Boolean, keep: Boolean = false, content: @Composable (live: Boolean) -> Unit) {
    // With [keep] the player stays composed (off the screen, out of the semantics tree) from its first open on, so a swipe up
    // does not wait for the first composition. [content] is told whether the player is on screen or being moved.
    var opened by remember { mutableStateOf(open) }
    if (open) opened = true
    // `releases` counts the let goes: a touch that ends before the next frame still starts its settle.
    LaunchedEffect(open, slide.dragging, slide.releases) {
        if (slide.dragging) return@LaunchedEffect
        val target = if (open) 0f else 1f
        // A let go settles from the finger's speed with the shared spring; a button's open or close keeps the mock's .32s curve.
        val v = slide.releaseVelocity
        slide.releaseVelocity = null
        if (v != null) animate(slide.closed, target, v, Motion.settleSpec(PLAYER_SETTLE_THRESHOLD)) { x, _ -> slide.closed = x }
        else animate(slide.closed, target, animationSpec = Motion.playerSpec()) { x, _ -> slide.closed = x }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { slide.height = it.height.toFloat() }) {
        val shown = open || slide.closed < 1f || slide.dragging
        if (shown || (keep && opened)) {
            // The spring may run a hair past open: never lift the player above the top edge.
            Box(
                Modifier.fillMaxSize().graphicsLayer { translationY = slide.closed.coerceAtLeast(0f) * size.height }
                    .then(if (shown) Modifier else Modifier.clearAndSetSemantics {}),
            ) { content(shown) }
        }
    }
}

/**
 * The finger raises the lyrics out of the full player ([pull]): a swipe up, not from the seek bar (see [blocksPlayerDrag]).
 * Let go, [onCommit] runs past [Gestures.SHEET_CLOSE] of the sheet's height or with an upward flick; either way
 * [SheetPresence] then settles the sheet from where the finger left it. The axis rules are [playerDrag]'s.
 */
@Composable
fun Modifier.lyricsPull(pull: SheetPull, enabled: Boolean, guard: TabSwipeGuard?, onCommit: () -> Unit): Modifier {
    val commit by rememberUpdatedState(onCommit)
    val haptic = LocalHapticFeedback.current
    if (!enabled) return this
    return pointerInput(pull, guard) {
        val flick = Gestures.FLICK_DP_S.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guard?.blocked = false
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            val crossing = Crossing()
            var dx = 0f
            var dy = 0f
            var mine = false
            try {
                while (true) {
                    val ev = awaitPointerEvent(if (mine) PointerEventPass.Initial else PointerEventPass.Main)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (guard?.blocked == true) return@awaitEachGesture
                    if (!ch.pressed) {
                        if (mine) {
                            tracker.addPointerInputChange(ch)
                            val v = tracker.calculateVelocity().y
                            if (lyricsOpens(-dy, size.height.toFloat(), v, flick)) commit()
                        }
                        return@awaitEachGesture
                    }
                    if (!mine && ch.previousPressed && ch.isConsumed) return@awaitEachGesture
                    val d = ch.positionChangeIgnoreConsumed()
                    dx += d.x
                    dy += d.y
                    tracker.addPointerInputChange(ch)
                    if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
                        null -> continue
                        Axis.X -> return@awaitEachGesture
                        Axis.Y -> if (dy > 0f) return@awaitEachGesture else { mine = true; pull.active = true }
                    }
                    ch.consume()
                    pull.share = lyricsPullShare(-dy, size.height.toFloat())
                    crossing.update(-dy > Gestures.SHEET_CLOSE * SHEET_TALL_SHARE * size.height)?.let { haptic.performHapticFeedback(it) }
                }
            } finally {
                pull.active = false
            }
        }
    }
}

/** Set by the player's own slider when a touch starts on it, so the pull-down leaves that touch alone. */
val LocalPlayerDragGuard = staticCompositionLocalOf<TabSwipeGuard?> { null }

/** A touch that starts here is not a pull of the player (the seek bar). */
@Composable
fun Modifier.blocksPlayerDrag(): Modifier {
    val g = LocalPlayerDragGuard.current ?: return this
    return pointerInput(g) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); g.blocked = true } }
}

/**
 * The finger moves the full player ([slide]): [opening] false is a pull down on the open player, true a swipe up on the
 * mini player. The axis is decided once the finger has moved the touch slop; a sideways touch, a touch the other way or
 * one something under it took (a slider, see [blocksPlayerDrag]; a child that consumed the move) is left alone. Let go,
 * [onCommit] runs past [Gestures.SHEET_CLOSE] of the player's height or with a flick ([playerCloses], [playerOpens]);
 * either way the player then slides to where it belongs ([PlayerPresence]).
 */
@Composable
fun Modifier.playerDrag(slide: PlayerSlide, opening: Boolean, enabled: Boolean, guard: TabSwipeGuard?, onCommit: () -> Unit): Modifier {
    val commit by rememberUpdatedState(onCommit)
    val haptic = LocalHapticFeedback.current
    if (!enabled) return this
    return pointerInput(slide, opening, guard) {
        val flick = Gestures.FLICK_DP_S.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guard?.blocked = false
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            val crossing = Crossing()
            var dx = 0f
            var dy = 0f
            var mine = false
            try {
                while (true) {
                    val ev = awaitPointerEvent(if (mine) PointerEventPass.Initial else PointerEventPass.Main)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (guard?.blocked == true) return@awaitEachGesture
                    if (!ch.pressed) {
                        if (mine) {
                            tracker.addPointerInputChange(ch) // a finger that rested before it lifted has no speed
                            val v = tracker.calculateVelocity().y
                            val h = slide.height
                            // The settle starts from the finger's speed (a share of the height per second).
                            if (h > 0f) slide.releaseVelocity = v / h
                            if (if (opening) playerOpens(-dy, h, v, flick) else playerCloses(dy, h, v, flick)) commit()
                        }
                        return@awaitEachGesture
                    }
                    if (!mine && ch.previousPressed && ch.isConsumed) return@awaitEachGesture
                    val d = ch.positionChangeIgnoreConsumed()
                    dx += d.x
                    dy += d.y
                    tracker.addPointerInputChange(ch)
                    if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
                        null -> continue
                        Axis.X -> return@awaitEachGesture
                        Axis.Y -> if ((dy > 0f) == opening) return@awaitEachGesture else { mine = true; slide.dragging = true }
                    }
                    ch.consume()
                    slide.closed = playerClosedShare(opening, dy, slide.height)
                    // One tick as the pull passes 35% of the height, another as it comes back.
                    crossing.update((if (opening) -dy else dy) > Gestures.SHEET_CLOSE * slide.height)?.let { haptic.performHapticFeedback(it) }
                }
            } finally {
                slide.dragging = false
                if (mine) slide.releases++
            }
        }
    }
}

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
import androidx.compose.ui.unit.dp

/**
 * Where the full player is between closed and open ([closed]: 1 closed, 0 open, a share of [height]) and whether a finger
 * holds it ([dragging]). The mock's `.np` is moved by the finger the same way (`GEST` kinds `np` and `mini`).
 */
class PlayerSlide(initialClosed: Float = 1f) {
    var closed by mutableFloatStateOf(initialClosed)
    var height by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
}

/**
 * The full player over the shell: drawn while it is open, sliding, or held by a finger; it slides with the mock's `.np`
 * curve (.32s) to open or closed whenever [open] changes or a finger lets go, from wherever it is.
 */
@Composable
fun PlayerPresence(slide: PlayerSlide, open: Boolean, content: @Composable () -> Unit) {
    LaunchedEffect(open, slide.dragging) {
        if (!slide.dragging) animate(slide.closed, if (open) 0f else 1f, animationSpec = Motion.playerSpec()) { v, _ -> slide.closed = v }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { slide.height = it.height.toFloat() }) {
        if (open || slide.closed < 1f || slide.dragging) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = slide.closed * size.height }) { content() }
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
    if (!enabled) return this
    return pointerInput(pull, guard) {
        val flick = Gestures.FLICK_DP_S.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guard?.blocked = false
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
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
    if (!enabled) return this
    return pointerInput(slide, opening, guard) {
        val flick = Gestures.FLICK_DP_S.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guard?.blocked = false
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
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
                }
            } finally {
                slide.dragging = false
            }
        }
    }
}

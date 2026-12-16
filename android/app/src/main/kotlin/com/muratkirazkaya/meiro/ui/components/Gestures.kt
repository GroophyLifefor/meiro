package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The mock's touch gestures (`GEST` in `docs/android/mock/index.html`, "Dokunma hareketleri"): pulling a sheet down,
 * swiping between the tabs and swiping a song row to play it next. The numbers are the mock's; at rest none of them
 * draws anything, so the screens are the same as without them.
 */
object Gestures {
    /**
     * A fling faster than this (dp per second) decides by its direction alone, whatever the distance (a fast flick the
     * wrong way does not commit); a slower let go decides by the distance. The mock's `GEST.FLICK` (px per ms).
     */
    const val FLICK_DP_S = 350f
    /** A sheet let go past this share of its height closes. */
    const val SHEET_CLOSE = 0.35f
    /** A tab swipe past this share of the width opens the next tab. */
    const val TAB_COMMIT = 0.25f
    /** A row swiped past this share of its width plays the track next. */
    const val ROW_COMMIT = 0.40f
    /** Past this share of its width a row gives way slowly (a third of the finger's move). */
    const val ROW_STOP = 0.60f
    /** The mini player and the full player's cover swiped sideways past this share of their width skip the track. */
    const val SKIP_COMMIT = 0.30f
    /** A snack swiped sideways past this share of its width goes (either way). */
    const val SNACK_COMMIT = 0.35f
    /** A tab swipe is sideways only when the finger went more than this many times as far across as down. */
    const val TAB_AXIS_RATIO = 2f
}

/**
 * The one rule every let go follows (the mock's `gGo`): [toward] is the velocity (px/s) toward the commit, positive; a
 * move faster than [flick] decides by its direction alone, a slower one by whether [distance] passed [share] of [extent].
 */
fun settleCommits(distance: Float, extent: Float, share: Float, toward: Float, flick: Float): Boolean =
    if (abs(toward) > flick) toward > 0f else distance > share * extent

/** How far a row shows for a finger [raw] px left of where it went down, on a row [width] px wide: past 60% it gives way slowly. */
fun rowResisted(raw: Float, width: Float): Float {
    val stop = Gestures.ROW_STOP * width
    return if (raw <= stop) raw else stop + (raw - stop) / 3f
}

/** How near the commit point a row swiped [shown] px is (0..1): the glyph's scale and fade, and the flip of the background at 1. */
fun rowProgress(shown: Float, width: Float): Float = if (width <= 0f) 0f else (shown / (Gestures.ROW_COMMIT * width)).coerceIn(0f, 1f)

enum class Axis { X, Y }

/**
 * Null until the finger has moved [slop] from where it went down, then the axis it moved most along (a tie is vertical).
 * With a [ratio] above 1 the move is sideways only when it went more than [ratio] times as far across as down.
 */
fun dragAxis(dx: Float, dy: Float, slop: Float, ratio: Float = 1f): Axis? =
    if (dx * dx + dy * dy < slop * slop) null else if (abs(dx) > ratio * abs(dy)) Axis.X else Axis.Y

/** A sheet let go [pulled] px down (out of [height]) at [velocityY] px/s (down is positive) closes. */
fun sheetCloses(pulled: Float, height: Float, velocityY: Float, flick: Float): Boolean =
    settleCommits(pulled, height, Gestures.SHEET_CLOSE, velocityY, flick)

/** The full player let go [pulled] px down (out of [height]) at [velocityY] px/s (down positive) closes: the sheet's numbers. */
fun playerCloses(pulled: Float, height: Float, velocityY: Float, flick: Float): Boolean = sheetCloses(pulled, height, velocityY, flick)

/** The mini player swiped up so the full player has risen [risen] px (out of [height]), let go at [velocityY] px/s (up negative), opens it. */
fun playerOpens(risen: Float, height: Float, velocityY: Float, flick: Float): Boolean =
    settleCommits(risen, height, Gestures.SHEET_CLOSE, -velocityY, flick)

/** The sheet's height as a share of the screen's (the mock's `.sheet.tall`). */
const val SHEET_TALL_SHARE = 0.88f

/** How far open the lyrics sheet is (0..1) with a finger [risen] px up from where it went down, on a screen [screenHeight] px tall. */
fun lyricsPullShare(risen: Float, screenHeight: Float): Float =
    if (screenHeight <= 0f) 0f else (risen / (screenHeight * SHEET_TALL_SHARE)).coerceIn(0f, 1f)

/** The lyrics raised [risen] px (out of a screen [screenHeight] px tall) and let go at [velocityY] px/s (up negative) open for good: the sheet's numbers. */
fun lyricsOpens(risen: Float, screenHeight: Float, velocityY: Float, flick: Float): Boolean =
    settleCommits(risen, screenHeight * SHEET_TALL_SHARE, Gestures.SHEET_CLOSE, -velocityY, flick)

/** How far closed the full player is (0 open, 1 closed) with a finger [dy] px from where it went down: pulling it down from open, or raising it from closed. */
fun playerClosedShare(opening: Boolean, dy: Float, height: Float): Float =
    if (height <= 0f) (if (opening) 1f else 0f) else ((if (opening) 1f else 0f) + dy / height).coerceIn(0f, 1f)

/** What a pull of [dy] (down positive) gives back before the sheet's list scrolls: a push up first lifts a pulled sheet. */
fun sheetTakesBefore(pulled: Float, dy: Float): Float = if (pulled > 0f && dy < 0f) maxOf(dy, -pulled) else 0f

/**
 * What a pull of [dy] the sheet's list could not use (it is at its top) moves the sheet: all of a pull down, unless
 * this touch scrolled the list ([listMoved]: a list scrolled down scrolls back to its top and stops there).
 */
fun sheetTakesAfter(dy: Float, listMoved: Boolean): Float = if (dy > 0f && !listMoved) dy else 0f

/** A sideways swipe of [dx] px (left negative) let go at [velocityX] px/s opens the next tab or the one before. */
fun tabSwipeCommits(dx: Float, velocityX: Float, width: Float, flick: Float): Boolean =
    dx != 0f && settleCommits(abs(dx), width, Gestures.TAB_COMMIT, if (dx < 0f) -velocityX else velocityX, flick)

/** The mini player or the cover swiped [dx] px (left negative) on a width of [width], let go at [velocityX] px/s, skips the track. */
fun skipCommits(dx: Float, velocityX: Float, width: Float, flick: Float): Boolean =
    dx != 0f && settleCommits(abs(dx), width, Gestures.SKIP_COMMIT, if (dx < 0f) -velocityX else velocityX, flick)

/** The snack swiped [dx] px (left or right) on a width of [width], let go at [velocityX] px/s, goes: the same rule as [skipCommits]. */
fun snackSwipeCommits(dx: Float, velocityX: Float, width: Float, flick: Float): Boolean =
    dx != 0f && settleCommits(abs(dx), width, Gestures.SNACK_COMMIT, if (dx < 0f) -velocityX else velocityX, flick)

/** 1 (the next track) for a swipe to the left, -1 (the one before) to the right: the same direction as [swipeDir]. */
fun skipDir(dx: Float): Int = swipeDir(dx)

/** 1 (the next tab) for a swipe to the left, -1 (the one before) to the right. */
fun swipeDir(dx: Float): Int = if (dx < 0f) 1 else -1

/** The tab a swipe in [dir] opens from [current], or null past the ends (Ana sayfa, Ara, Kütüphane, İndirilenler). */
fun tabAfterSwipe(current: Tab, dir: Int): Tab? = Tab.entries.getOrNull(current.ordinal + dir)

/** A row swiped to [offset] px (left negative, out of [width]) and let go at [velocityX] px/s plays its track next. */
fun rowSwipeCommits(offset: Float, width: Float, velocityX: Float, flick: Float): Boolean =
    offset < 0f && settleCommits(-offset, width, Gestures.ROW_COMMIT, -velocityX, flick)

/**
 * A sheet follows a finger pulling it down: from anywhere not in a scrolling list (the handle, the head, a short menu)
 * and from its list while that list is at its top (nested scroll); a list scrolled down scrolls. Let go, it closes with
 * [onDismiss] (the scrim's tap, so its state is cleaned up the same way) past [Gestures.SHEET_CLOSE] of its height or
 * flicked down, else it slides back up with the sheet's own curve. Put it right after [sheetSlide]; null [p] (a sheet
 * drawn on its own) does nothing.
 */
@Composable
fun Modifier.sheetDrag(p: SheetProgress?, onDismiss: () -> Unit): Modifier {
    if (p == null) return this
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val flick = with(LocalDensity.current) { Gestures.FLICK_DP_S.dp.toPx() }
    val settle: (Float) -> Unit = remember(p, flick) {
        { v ->
            if (sheetCloses(p.drag, p.height, v, flick)) dismiss()
            else if (p.drag > 0f) {
                p.settling?.cancel()
                // Back up from where it is, with the speed the finger let go with.
                p.settling = scope.launch { animate(p.drag, 0f, v, Motion.settleSpec()) { x, _ -> p.drag = x } }
            }
        }
    }
    val move = remember(p) { { by: Float -> p.settling?.cancel(); p.drag = (p.drag + by).coerceAtLeast(0f) } }
    val connection = remember(p, settle) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val used = sheetTakesBefore(p.drag, available.y)
                if (used != 0f) move(used)
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y != 0f) p.listMoved = true
                val used = sheetTakesAfter(available.y, p.listMoved)
                if (used != 0f) move(used)
                return Offset(0f, used)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (p.drag <= 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }
    val state = remember(p) { DraggableState { move(it) } }
    return this
        .pointerInput(p) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); p.listMoved = false } }
        .nestedScroll(connection)
        .draggable(state, Orientation.Vertical, onDragStopped = { v -> settle(v) })
}

/** Set by a horizontally scrolling row or a field when a touch starts on it, so the tab swipe leaves that touch alone. */
class TabSwipeGuard { internal var blocked = false }

/** Provided by the shell around the tab pages; null elsewhere (nothing to guard). */
val LocalTabSwipeGuard = staticCompositionLocalOf<TabSwipeGuard?> { null }

/** A touch that starts here is not a tab swipe (the shelves, the chips, the search field). */
@Composable
fun Modifier.blocksTabSwipe(): Modifier {
    val g = LocalTabSwipeGuard.current ?: return this
    return pointerInput(g) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); g.blocked = true } }
}

/**
 * A sideways swipe over a tab's page: [onSwipe] gets 1 (to the left: the next tab) or -1 (to the right) once the finger
 * is let go past [Gestures.TAB_COMMIT] of the width or with a flick. The axis is decided once the finger has moved the
 * touch slop; a vertical touch stays the list's, and a touch something under it took (a shelf scrolling, a row
 * swiping, a field, see [blocksTabSwipe]) is left alone. No finger tracking: the tab slides in when it opens.
 */
@Composable
fun Modifier.tabSwipe(enabled: Boolean, guard: TabSwipeGuard, onSwipe: (dir: Int) -> Unit): Modifier {
    val swipe by rememberUpdatedState(onSwipe)
    val haptic = LocalHapticFeedback.current
    if (!enabled) return this
    return pointerInput(guard) {
        val flick = Gestures.FLICK_DP_S.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // This runs before the pages' own handlers (Initial pass, parent first), so a guard under the finger sets it again.
            guard.blocked = false
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var dx = 0f
            var dy = 0f
            var mine = false
            while (true) {
                // Once the swipe is ours it is taken before the pages see it (Initial pass), so a list does not scroll too.
                val ev = awaitPointerEvent(if (mine) PointerEventPass.Initial else PointerEventPass.Main)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (guard.blocked) return@awaitEachGesture
                if (!ch.pressed) {
                    if (mine) tracker.addPointerInputChange(ch)
                    if (mine && tabSwipeCommits(dx, tracker.calculateVelocity().x, size.width.toFloat(), flick)) { haptic.performHapticFeedback(Haptics.Commit); swipe(swipeDir(dx)) }
                    return@awaitEachGesture
                }
                if (!mine && ch.previousPressed && ch.isConsumed) return@awaitEachGesture
                val d = ch.positionChangeIgnoreConsumed()
                dx += d.x
                dy += d.y
                tracker.addPointerInputChange(ch)
                // Sideways only when the finger went more than twice as far across as down; a diagonal is the list's.
                if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop, Gestures.TAB_AXIS_RATIO)) {
                    null -> continue
                    Axis.Y -> return@awaitEachGesture
                    Axis.X -> mine = true
                }
                ch.consume()
            }
        }
    }
}

/**
 * Provided by the shell: runs a row's ⋮ action ([more], which opens the track menu for the row's track) as the menu's
 * "Sıradaki olarak çal" instead, so the swipe acts on exactly the track the menu would. Null (a screen drawn on its own,
 * the comparison tests): rows do not swipe.
 */
val LocalRowPlayNext = staticCompositionLocalOf<((more: () -> Unit) -> Unit)?> { null }

/**
 * A song row swiped left: it follows the finger and shows [label] ("Sıradaki", with the play-next glyph, or "Kuyruktan çıkar"
 * with the bin on the queue's rows: [icon]) in the room it leaves
 * (the mock's `.swipeact`, 14px 500, 24dp glyph, 8dp gap, 20dp from the right). The glyph and the text grow from 60% and
 * fade in as the row nears the commit point ([Gestures.ROW_COMMIT] of its width); there the room flips from the surface
 * container to the primary container, with a tick of haptic feedback (and another when the finger comes back). Past
 * [Gestures.ROW_STOP] the row gives way slowly ([rowResisted]). Let go past the commit point or flicked left
 * it calls [onCommit]; either way it springs back with the speed the finger had. A swipe to the right or a vertical touch
 * is left to the list and the tab swipe. Null [onCommit]: nothing.
 */
@Composable
fun Modifier.rowSwipe(onCommit: (() -> Unit)?, label: String = "Sıradaki", icon: androidx.compose.ui.graphics.vector.ImageVector = MeiroIcons.Playnext): Modifier {
    if (onCommit == null) return this
    val commit by rememberUpdatedState(onCommit)
    val c = Meiro.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    val back = remember { arrayOfNulls<Job>(1) }
    val glyph = rememberVectorPainter(icon)
    val measurer = rememberTextMeasurer()
    val style = MeiroType.ButtonLabel.toStyle(c.onPrimaryContainer)
    return this
        .pointerInput(Unit) {
            val flick = Gestures.FLICK_DP_S.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                val crossing = Crossing()
                var dx = 0f
                var dy = 0f
                var mine = false
                var letGo = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { letGo = true; break }
                    if (!mine && ch.isConsumed) return@awaitEachGesture
                    val d = ch.positionChangeIgnoreConsumed()
                    dx += d.x
                    dy += d.y
                    tracker.addPointerInputChange(ch)
                    if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
                        null -> continue
                        Axis.Y -> return@awaitEachGesture
                        Axis.X -> if (dx < 0f) { mine = true; back[0]?.cancel() } else return@awaitEachGesture
                    }
                    ch.consume()
                    val w = size.width.toFloat()
                    offset = -rowResisted(-minOf(0f, dx), w)
                    crossing.update(rowProgress(-offset, w) >= 1f)?.let { haptic.performHapticFeedback(it) }
                }
                if (!mine) return@awaitEachGesture
                val v = tracker.calculateVelocity().x
                if (letGo && rowSwipeCommits(offset, size.width.toFloat(), v, flick)) commit()
                val from = offset
                back[0] = scope.launch { animate(from, 0f, v, Motion.settleSpec()) { x, _ -> offset = x } }
            }
        }
        .drawBehind {
            val shown = -offset
            if (shown <= 0f) return@drawBehind
            val p = rowProgress(shown, size.width)
            val flipped = p >= 1f
            val bg = if (flipped) c.primaryContainer else c.surfaceContainerHigh
            val fg = if (flipped) c.onPrimaryContainer else c.onSurfaceVariant
            val left = size.width - shown
            clipRect(left = left) {
                drawRect(bg, topLeft = Offset(left, 0f), size = Size(shown, size.height))
                val text = measurer.measure(label, style)
                val g = 24.dp.toPx()
                val gap = 8.dp.toPx()
                val textX = size.width - 20.dp.toPx() - text.size.width
                val groupLeft = textX - gap - g
                val groupW = g + gap + text.size.width
                // Grows from 60% and fades in as the commit point nears.
                val k = 0.6f + 0.4f * p
                scale(k, k, pivot = Offset(groupLeft + groupW / 2f, size.height / 2f)) {
                    drawText(text, color = fg, alpha = p, topLeft = Offset(textX, (size.height - text.size.height) / 2f))
                    translate(groupLeft, (size.height - g) / 2f) {
                        with(glyph) { draw(Size(g, g), alpha = p, colorFilter = ColorFilter.tint(fg)) }
                    }
                }
            }
        }
        .graphicsLayer { translationX = offset }
}

/**
 * The mini player and the full player's cover swiped sideways: the content follows the finger (fading to half), and
 * let go past [Gestures.SKIP_COMMIT] of its width or flicked, [onSkip] gets 1 (the next track, a swipe to the left) or -1
 * (the one before); the new track then comes in from the side the finger went to with the settle spring. Under that it
 * springs back. A tick of haptic feedback marks the commit point both ways. The axis rules are [playerDrag]'s: a
 * vertical touch is the player's pull, a touch something under it took is left alone.
 */
@Composable
fun Modifier.skipSwipe(enabled: Boolean, onSkip: (dir: Int) -> Unit): Modifier {
    val skip by rememberUpdatedState(onSkip)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    val back = remember { arrayOfNulls<Job>(1) }
    if (!enabled) return this
    return this
        .pointerInput(Unit) {
            val flick = Gestures.FLICK_DP_S.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                val crossing = Crossing()
                var dx = 0f
                var dy = 0f
                var mine = false
                var letGo = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { letGo = true; break }
                    if (!mine && ch.isConsumed) return@awaitEachGesture
                    val d = ch.positionChangeIgnoreConsumed()
                    dx += d.x
                    dy += d.y
                    tracker.addPointerInputChange(ch)
                    if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
                        null -> continue
                        Axis.Y -> return@awaitEachGesture
                        Axis.X -> { mine = true; back[0]?.cancel() }
                    }
                    ch.consume()
                    offset = dx
                    crossing.update(abs(dx) > Gestures.SKIP_COMMIT * size.width)?.let { haptic.performHapticFeedback(it) }
                }
                if (!mine) return@awaitEachGesture
                val v = tracker.calculateVelocity().x
                val w = size.width.toFloat()
                val go = letGo && skipCommits(offset, v, w, flick)
                val from = offset
                val dir = skipDir(from)
                back[0] = scope.launch {
                    if (go) {
                        haptic.performHapticFeedback(Haptics.Commit)
                        skip(dir)
                        // The next track comes in from the side the finger went to.
                        animate(dir * w, 0f, -dir * abs(v), Motion.settleSpec()) { x, _ -> offset = x }
                    } else animate(from, 0f, v, Motion.settleSpec()) { x, _ -> offset = x }
                }
            }
        }
        .graphicsLayer {
            translationX = offset
            alpha = 1f - 0.5f * (abs(offset) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
}

/**
 * The snack swiped sideways (the mock's `snack` gesture kind): it follows the finger and fades; let go past
 * [Gestures.SNACK_COMMIT] of its width or flicked it leaves that way and [onDismiss] runs (the snack's undo is settled
 * as when it times out); under that it springs back. A touch on the action button that does not move is a tap.
 */
@Composable
fun Modifier.snackSwipe(onDismiss: () -> Unit): Modifier {
    val dismiss by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    val back = remember { arrayOfNulls<Job>(1) }
    return this
        .pointerInput(Unit) {
            val flick = Gestures.FLICK_DP_S.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                var dx = 0f
                var dy = 0f
                var mine = false
                var letGo = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { letGo = true; break }
                    val d = ch.positionChangeIgnoreConsumed()
                    dx += d.x
                    dy += d.y
                    tracker.addPointerInputChange(ch)
                    if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
                        null -> continue
                        Axis.Y -> return@awaitEachGesture
                        Axis.X -> { mine = true; back[0]?.cancel() }
                    }
                    ch.consume()
                    offset = dx
                }
                if (!mine) return@awaitEachGesture
                val v = tracker.calculateVelocity().x
                val w = size.width.toFloat()
                val go = letGo && snackSwipeCommits(offset, v, w, flick)
                val from = offset
                back[0] = scope.launch {
                    if (go) {
                        haptic.performHapticFeedback(Haptics.Commit)
                        animate(from, if (from < 0f) -w else w, v, Motion.settleSpec()) { x, _ -> offset = x }
                        dismiss()
                    } else animate(from, 0f, v, Motion.settleSpec()) { x, _ -> offset = x }
                }
            }
        }
        .graphicsLayer {
            translationX = offset
            alpha = 1f - (abs(offset) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
}

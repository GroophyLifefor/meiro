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
    /** A fling faster than this (dp per second) counts, whatever the distance. */
    const val FLICK_DP_S = 800f
    /** A sheet let go past this share of its height closes. */
    const val SHEET_CLOSE = 0.35f
    /** A tab swipe past this share of the width opens the next tab. */
    const val TAB_COMMIT = 0.25f
    /** A row swiped past this share of its width plays the track next. */
    const val ROW_COMMIT = 0.40f
}

enum class Axis { X, Y }

/** Null until the finger has moved [slop] from where it went down, then the axis it moved most along (a tie is vertical). */
fun dragAxis(dx: Float, dy: Float, slop: Float): Axis? =
    if (dx * dx + dy * dy < slop * slop) null else if (abs(dx) > abs(dy)) Axis.X else Axis.Y

/** A sheet let go [pulled] px down (out of [height]) at [velocityY] px/s (down is positive) closes. */
fun sheetCloses(pulled: Float, height: Float, velocityY: Float, flick: Float): Boolean =
    pulled > Gestures.SHEET_CLOSE * height || velocityY > flick

/** The full player let go [pulled] px down (out of [height]) at [velocityY] px/s (down positive) closes: the sheet's numbers. */
fun playerCloses(pulled: Float, height: Float, velocityY: Float, flick: Float): Boolean = sheetCloses(pulled, height, velocityY, flick)

/** The mini player swiped up so the full player has risen [risen] px (out of [height]), let go at [velocityY] px/s (up negative), opens it. */
fun playerOpens(risen: Float, height: Float, velocityY: Float, flick: Float): Boolean =
    risen > Gestures.SHEET_CLOSE * height || -velocityY > flick

/** The sheet's height as a share of the screen's (the mock's `.sheet.tall`). */
const val SHEET_TALL_SHARE = 0.88f

/** How far open the lyrics sheet is (0..1) with a finger [risen] px up from where it went down, on a screen [screenHeight] px tall. */
fun lyricsPullShare(risen: Float, screenHeight: Float): Float =
    if (screenHeight <= 0f) 0f else (risen / (screenHeight * SHEET_TALL_SHARE)).coerceIn(0f, 1f)

/** The lyrics raised [risen] px (out of a screen [screenHeight] px tall) and let go at [velocityY] px/s (up negative) open for good: the sheet's numbers. */
fun lyricsOpens(risen: Float, screenHeight: Float, velocityY: Float, flick: Float): Boolean =
    risen > Gestures.SHEET_CLOSE * screenHeight * SHEET_TALL_SHARE || -velocityY > flick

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
    dx != 0f && (abs(dx) > Gestures.TAB_COMMIT * width || (if (dx < 0f) velocityX < -flick else velocityX > flick))

/** 1 (the next tab) for a swipe to the left, -1 (the one before) to the right. */
fun swipeDir(dx: Float): Int = if (dx < 0f) 1 else -1

/** The tab a swipe in [dir] opens from [current], or null past the ends (Ana sayfa, Ara, Kütüphane, İndirilenler). */
fun tabAfterSwipe(current: Tab, dir: Int): Tab? = Tab.entries.getOrNull(current.ordinal + dir)

/** A row swiped to [offset] px (left negative, out of [width]) and let go at [velocityX] px/s plays its track next. */
fun rowSwipeCommits(offset: Float, width: Float, velocityX: Float, flick: Float): Boolean =
    offset < 0f && (-offset > Gestures.ROW_COMMIT * width || velocityX < -flick)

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
                p.settling = scope.launch { animate(p.drag, 0f, animationSpec = Motion.sheetSpec()) { x, _ -> p.drag = x } }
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
                    if (mine && tabSwipeCommits(dx, tracker.calculateVelocity().x, size.width.toFloat(), flick)) swipe(swipeDir(dx))
                    return@awaitEachGesture
                }
                if (!mine && ch.previousPressed && ch.isConsumed) return@awaitEachGesture
                val d = ch.positionChangeIgnoreConsumed()
                dx += d.x
                dy += d.y
                tracker.addPointerInputChange(ch)
                if (!mine) when (dragAxis(dx, dy, viewConfiguration.touchSlop)) {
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
 * A song row swiped left: it follows the finger and shows "Sıradaki" with the play-next glyph in the room it leaves
 * (the mock's `.swipeact`: primary container, 14px 500, 24dp glyph, 8dp gap, 20dp from the right). Let go past
 * [Gestures.ROW_COMMIT] of its width or flicked left it calls [onCommit]; either way it slides back with the sheet's
 * curve. A swipe to the right or a vertical touch is left to the list and the tab swipe. Null [onCommit]: nothing.
 */
@Composable
fun Modifier.rowSwipe(onCommit: (() -> Unit)?): Modifier {
    if (onCommit == null) return this
    val commit by rememberUpdatedState(onCommit)
    val c = Meiro.colors
    val scope = rememberCoroutineScope()
    var offset by remember { mutableFloatStateOf(0f) }
    val back = remember { arrayOfNulls<Job>(1) }
    val glyph = rememberVectorPainter(MeiroIcons.Playnext)
    val measurer = rememberTextMeasurer()
    val style = MeiroType.ButtonLabel.toStyle(c.onPrimaryContainer)
    val bg = c.primaryContainer
    val fg = c.onPrimaryContainer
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
                    offset = minOf(0f, dx)
                }
                if (!mine) return@awaitEachGesture
                if (letGo && rowSwipeCommits(offset, size.width.toFloat(), tracker.calculateVelocity().x, flick)) commit()
                val from = offset
                back[0] = scope.launch { animate(from, 0f, animationSpec = Motion.sheetSpec()) { x, _ -> offset = x } }
            }
        }
        .drawBehind {
            val w = -offset
            if (w <= 0f) return@drawBehind
            val left = size.width - w
            clipRect(left = left) {
                drawRect(bg, topLeft = Offset(left, 0f), size = Size(w, size.height))
                val text = measurer.measure("Sıradaki", style)
                val textX = size.width - 20.dp.toPx() - text.size.width
                drawText(text, topLeft = Offset(textX, (size.height - text.size.height) / 2f))
                val g = 24.dp.toPx()
                translate(textX - 8.dp.toPx() - g, (size.height - g) / 2f) {
                    with(glyph) { draw(Size(g, g), colorFilter = ColorFilter.tint(fg)) }
                }
            }
        }
        .graphicsLayer { translationX = offset }
}

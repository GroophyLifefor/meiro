package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.theme.Meiro
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * The drag of a list's rows to another place, shared by the up-next queue and the playlist's "Sırayı düzenle" (W8b): live
 * make-room, the held row drawn as an overlay under the finger (the mock's `.row.lift`), the list scrolling by itself near its
 * edges, and the W4 haptics per slot. What a drag holds is read while drawing (the finger moves 60 times a second and
 * recomposes nothing). The held row is drawn by [HeldRow], [top] + [fingerDy] px from the list's top, whatever the list does
 * under it; the rows it passes step aside by one row's height ([rowPx]) between its place and [slot]. After a let go
 * [keysAtDrop] is the list the move was asked against: the drag ends the moment the list is another one (the move arrived)
 * or after [SETTLE_WAIT_MS].
 */
@Stable
class Reorder internal constructor(internal val list: LazyListState) {
    var heldKey by mutableStateOf<String?>(null)
    /** The held row's top, in the list's own coordinates, where it was picked up. */
    var top by mutableFloatStateOf(0f)
    /** How far the finger has moved since the pick-up. */
    var fingerDy by mutableFloatStateOf(0f)
    var slot by mutableIntStateOf(-1)
    var rowPx by mutableFloatStateOf(0f)
    var keysAtDrop by mutableStateOf<List<String>?>(null)

    /** The list's item keys of the rows (the places the move is asked in), as of the last composition. */
    @Volatile internal var keys: List<String> = emptyList()
    /** Whether the row at that place may be held and may be a place to drop on (a heading may not). */
    @Volatile internal var movable: (Int) -> Boolean = { true }
    @Volatile internal var onMove: (Int, Int) -> Unit = { _, _ -> }

    fun begin(key: String, from: Int, top: Float, rowPx: Float) { heldKey = key; this.top = top; fingerDy = 0f; slot = from; this.rowPx = rowPx; keysAtDrop = null }
    fun end() { heldKey = null; fingerDy = 0f; slot = -1; keysAtDrop = null }

    /** Where the held row's middle is, in the list's coordinates. */
    fun centre(): Float = top + fingerDy + rowPx / 2f

    /** Whether the drag still shapes the list: a held row, and the list it was let go on is still the list. */
    val active: Boolean get() = heldKey != null && (keysAtDrop == null || keysAtDrop == keys)

    /** The held row's place in the list, or -1. */
    val held: Int get() = if (active) keys.indexOf(heldKey) else -1

    /** How far the row at list place [i] steps aside for the held row at [from] going to [slot]: one row's height up or down. */
    fun shift(i: Int, from: Int): Float = when {
        from < 0 || i == from -> 0f
        from < slot && i > from && i <= slot -> -rowPx
        from > slot && i < from && i >= slot -> rowPx
        else -> 0f
    }

    companion object { const val SETTLE_WAIT_MS = 800L }
}

/** The list place (a movable row) a row's middle at [centre] is over, or [fallback] when no such row is in view. */
internal fun reorderSlotAt(visible: List<LazyListItemInfo>, keys: List<String>, movable: (Int) -> Boolean, centre: Float, fallback: Int): Int {
    val rows = visible.mapNotNull { v -> keys.indexOf(v.key as? String ?: "").takeIf { it >= 0 && movable(it) }?.let { v to it } }
    if (rows.isEmpty()) return fallback
    rows.firstOrNull { (v, _) -> centre >= v.offset && centre < v.offset + v.size }?.let { return it.second }
    // Past the first or the last visible row: the end of what is visible in that direction.
    return if (centre < rows.first().first.offset) rows.first().second else rows.last().second
}

/** A frame, as an animation the tests may stop (the same way as [rememberLivePosition]). */
private suspend fun awaitDragFrame() {
    val policy = coroutineContext[InfiniteAnimationPolicy]
    if (policy == null) withFrameNanos { } else policy.onInfiniteOperation { withFrameNanos { } }
}

/** The mock's `.row.lift`: 3% larger and a shadow under the held row. */
private const val LIFT_SCALE = 0.03f
private val LIFT_ELEVATION = 8.dp
/** The list scrolls by itself while the held row's middle is this near its top or bottom edge, up to [AUTO_SCROLL_STEP] a frame. */
private val AUTO_SCROLL_ZONE = 56.dp
private val AUTO_SCROLL_STEP = 12.dp
/** The drag handle: 48dp square, from 4dp of the row's left edge (the glyph, 24dp, 16dp from it as the mock draws it). */
private val HANDLE_LEFT = 4.dp
private val HANDLE_SIZE = 48.dp
private const val SHIFT_MS = 150
private const val LIFT_MS = 120

/**
 * A reorderable list: [keys] are the list keys of the rows (a row keeps its key as the rows around it move), [movable] says
 * which of them may be held, and [onMove] is asked, once the held row has glided to its place, to move the row at the first
 * place to the second (both are places in [keys]). Give the result to [reorderModifier] (each row), [HeldRow] (over the
 * list) and put [dragModifier] on the list.
 */
@Composable
fun rememberReorder(list: LazyListState, keys: List<String>, movable: (Int) -> Boolean = { true }, onMove: (Int, Int) -> Unit): Reorder {
    val drag = remember(list) { Reorder(list) }
    drag.keys = keys; drag.movable = movable; drag.onMove = onMove
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The held row's move arrived (the list is another one now), or never will: the drag is over.
    LaunchedEffect(drag.heldKey, drag.keysAtDrop, keys) {
        val at = drag.keysAtDrop ?: return@LaunchedEffect
        if (at != keys) { drag.end(); return@LaunchedEffect }
        delay(Reorder.SETTLE_WAIT_MS)
        drag.end()
    }
    // While a row is held: the slot it is over follows it (and the list under it), and near the edge of the list the list scrolls
    // by itself, so a row can be taken further than what is in view.
    LaunchedEffect(drag.heldKey, drag.keysAtDrop) {
        if (drag.heldKey == null || drag.keysAtDrop != null) return@LaunchedEffect
        val zone = with(density) { AUTO_SCROLL_ZONE.toPx() }
        val step = with(density) { AUTO_SCROLL_STEP.toPx() }
        while (true) {
            awaitDragFrame()
            val info = list.layoutInfo
            val centre = drag.centre()
            val top = info.viewportStartOffset + zone
            val bottom = info.viewportEndOffset - zone
            val v = when { centre < top -> -(top - centre) / zone; centre > bottom -> (centre - bottom) / zone; else -> 0f }.coerceIn(-1f, 1f)
            if (v != 0f) list.scrollBy(v * step)
            val now = reorderSlotAt(list.layoutInfo.visibleItemsInfo, drag.keys, drag.movable, centre, drag.slot)
            if (now != drag.slot) { drag.slot = now; haptic.performHapticFeedback(Haptics.Slot) }
        }
    }
    return drag
}

/**
 * The finger's drag, taken for the whole list before the rows see it (so it goes on when the held row's own place leaves
 * the screen): it starts on a row's drag handle (48dp square) and moves vertically; anything else is left to the rows and the list.
 */
@Composable
fun Reorder.dragModifier(): Modifier {
    val drag = this
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    return Modifier.pointerInput(drag) {
        val slop = viewConfiguration.touchSlop
        val left = HANDLE_LEFT.toPx(); val size = HANDLE_SIZE.toPx()
        val state = drag.list
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (drag.heldKey != null) return@awaitEachGesture
            val ks = drag.keys
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { v ->
                val mid = v.offset + v.size / 2f
                down.position.y >= mid - size / 2f && down.position.y <= mid + size / 2f && down.position.y >= v.offset && down.position.y < v.offset + v.size &&
                    ks.indexOf(v.key as? String ?: "").let { it >= 0 && drag.movable(it) }
            } ?: return@awaitEachGesture
            if (down.position.x < left || down.position.x > left + size) return@awaitEachGesture
            val key = item.key as String
            var dx = 0f; var dy = 0f
            var mine = false
            // The touch slop is not part of the row's move (the row starts under the finger as it was, and follows from there).
            var slopShare = 0f
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                val d = ch.positionChangeIgnoreConsumed()
                dx += d.x; dy += d.y
                if (!mine) when (dragAxis(dx, dy, slop)) {
                    null -> continue
                    Axis.X -> return@awaitEachGesture
                    Axis.Y -> {
                        val at = drag.keys.indexOf(key)
                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@awaitEachGesture
                        if (at < 0) return@awaitEachGesture
                        mine = true
                        slopShare = if (dy >= 0f) slop else -slop
                        drag.begin(key, at, info.offset.toFloat(), info.size.toFloat())
                        haptic.performHapticFeedback(Haptics.PickUp)
                    }
                }
                ch.consume()
                if (drag.keysAtDrop != null) continue
                drag.fingerDy = dy - slopShare
                val now = reorderSlotAt(state.layoutInfo.visibleItemsInfo, drag.keys, drag.movable, drag.centre(), drag.slot)
                if (now != drag.slot) { drag.slot = now; haptic.performHapticFeedback(Haptics.Slot) }
            }
            if (!mine) return@awaitEachGesture
            // Let go (or cancelled): the held row glides to the place it was let go over, then the move is asked for; the
            // list goes on as it is until the move arrives, so nothing jumps.
            val ksNow = drag.keys
            val from = ksNow.indexOf(key); val to = drag.slot
            if (from < 0 || to < 0 || from == to || !drag.movable(from) || !drag.movable(to)) { drag.end(); return@awaitEachGesture }
            val goal = (state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == ksNow[to] }?.offset?.toFloat() ?: (drag.top + drag.fingerDy)) - drag.top
            drag.keysAtDrop = ksNow
            scope.launch {
                animate(drag.fingerDy, goal, 0f, Motion.settleSpec()) { x, _ -> drag.fingerDy = x }
                drag.onMove(from, to)
            }
        }
    }
}

/**
 * The modifier of the row at list place [i] (inside the list's item): it glides to its place as the list changes, steps
 * aside for the held row, and the held row's own place keeps its room but is not drawn (the overlay of [HeldRow] is the row in the hand).
 */
@Composable
fun LazyItemScope.reorderModifier(drag: Reorder, i: Int): Modifier {
    // While a row is held or has just been let go, rows do not glide to a place on their own: the drag moves them.
    val place: FiniteAnimationSpec<IntOffset>? = if (drag.heldKey != null) null else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold)
    val shift = remember { Animatable(0f) }
    val active = drag.active
    val shiftTo = if (active) drag.shift(i, drag.held) else 0f
    LaunchedEffect(shiftTo, active) { if (active) shift.animateTo(shiftTo, tween(SHIFT_MS)) else shift.snapTo(0f) }
    val isHeld = active && i == drag.held
    return Modifier.animateItem(placementSpec = place).graphicsLayer {
        translationY = if (isHeld) 0f else if (active) shift.value else 0f
        alpha = if (isHeld) 0f else 1f
    }
}

/**
 * The row in the hand: lifted (3% larger, a shadow) and drawn where the finger has taken it, over the list. [content] draws the
 * row at the list place it is given, with the modifier to put on it. Put it in the box that holds the list (same origin).
 */
@Composable
fun HeldRow(drag: Reorder, content: @Composable (index: Int, modifier: Modifier) -> Unit) {
    val held = drag.held
    if (held < 0) return
    val lift = remember { Animatable(0f) }
    LaunchedEffect(Unit) { lift.animateTo(1f, tween(LIFT_MS)) }
    content(
        held,
        Modifier.offset { IntOffset(0, (drag.top + drag.fingerDy).roundToInt()) }
            .graphicsLayer {
                val k = 1f + LIFT_SCALE * lift.value
                scaleX = k; scaleY = k
                shadowElevation = LIFT_ELEVATION.toPx() * lift.value
            }
            .background(Meiro.colors.surfaceContainerHigh),
    )
}

/**
 * What a screen reader offers on a row that can be moved or taken out (the drag and the swipe have no gesture for it): "Yukarı
 * taşı", "Aşağı taşı" and "Kuyruktan çıkar" ([remove]'s words are [removeLabel]); an action is left out when its callback is null.
 */
fun rowMoveActions(up: (() -> Unit)?, down: (() -> Unit)?, remove: (() -> Unit)? = null, removeLabel: String = "Kuyruktan çıkar"): List<androidx.compose.ui.semantics.CustomAccessibilityAction> =
    listOfNotNull(
        up?.let { a -> androidx.compose.ui.semantics.CustomAccessibilityAction("Yukarı taşı") { a(); true } },
        down?.let { a -> androidx.compose.ui.semantics.CustomAccessibilityAction("Aşağı taşı") { a(); true } },
        remove?.let { a -> androidx.compose.ui.semantics.CustomAccessibilityAction(removeLabel) { a(); true } },
    )

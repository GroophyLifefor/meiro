package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.runtime.State
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import com.muratkirazkaya.meiro.ui.components.Axis
import com.muratkirazkaya.meiro.ui.components.dragAxis
import kotlin.math.roundToInt
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.unit.IntOffset
import com.muratkirazkaya.meiro.ui.components.Motion
import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import com.muratkirazkaya.meiro.ui.components.Haptics
import com.muratkirazkaya.meiro.ui.components.LocalSheetProgress
import com.muratkirazkaya.meiro.ui.components.sheetScrim
import com.muratkirazkaya.meiro.ui.components.sheetSlide
import com.muratkirazkaya.meiro.ui.components.sheetDrag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** Where a generated track of the queue came from (the mock's `.qlabel` tags). */
enum class SuggestionKind { Meiro, Ytm }

/** One line of the up-next list: a track at [index] of the queue, or the heading over a run of generated tracks. */
sealed class QueueRow {
    data class Song(val index: Int, val row: SongRowData) : QueueRow()
    data class Label(val kind: SuggestionKind) : QueueRow()
}

/** What the up-next tab (`SHEET.qsheet`, tab `upnext`) shows: the auto-play switch, the source line and the queue. */
data class UpNextUi(val autoPlay: Boolean, val sourceLine: String, val rows: List<QueueRow>)

class UpNextActions(
    val onClose: () -> Unit = {},
    val onAutoPlay: (Boolean) -> Unit = {},
    val onClear: () -> Unit = {},
    /** A tap on the track at that place of the queue. */
    val onRow: (Int) -> Unit = {},
    /** A drag moved the track at the first place of the queue to the second. */
    val onMove: (Int, Int) -> Unit = { _, _ -> },
    val onTab: (PlayerTab) -> Unit = {},
    /** "Senkron" (true) or "Düz" (false) chosen for timed lyrics. */
    val onLyricsSynced: (Boolean) -> Unit = {},
    /** A tap on a timed lyric line: seek to when it is sung. */
    val onLyricSeek: (Long) -> Unit = {},
    /** A tap on the related track at that place of the related list. */
    val onRelated: (Int) -> Unit = {},
    /** ⋮ of the track at that place of the queue: the track menu. */
    val onRowMore: (Int) -> Unit = {},
    /** A swipe left on the queue row at that place of the queue (not the one playing): takes the track out of the queue. */
    val onRemove: (Int) -> Unit = {},
    /** ⋮ of the related track at that place: the track menu. */
    val onRelatedMore: (Int) -> Unit = {},
    /** The link button of the queue's, and of the related list's, track at that place: the link sheet. */
    val onRowLink: (Int) -> Unit = {},
    val onRelatedLink: (Int) -> Unit = {},
)

/**
 * The mock's queue sheet (`.sheet.tall`, 88% of the screen) over the full player: the handle, the three tabs and the
 * chosen tab's content. "Sıradakiler": "Otomatik devam" with its switch, "<list>'nden çalıyor · N sırada" with
 * "Temizle", and the queue's rows with drag handles; generated tracks sit under "Önerilenler" with the tag of where
 * they came from. "Sözler": [lyrics] ([LyricsTab]). "Benzerler": [related] ([RelatedTab]).
 */
@Composable
fun UpNextSheet(
    ui: UpNextUi, playing: Boolean, bars: SystemBars, actions: UpNextActions = UpNextActions(), state: LazyListState = rememberLazyListState(),
    tab: PlayerTab = PlayerTab.UpNext, lyrics: LyricsUi = LyricsUi(), related: RelatedUi = RelatedUi(), positionMs: Long = 0,
    /** The player's clock, read by the lyrics tab alone (the queue and the related list do not follow it); [positionMs] when null. */
    clock: State<Long>? = null,
) {
    val c = Meiro.colors
    com.muratkirazkaya.meiro.ui.components.RecompositionProbe("upnext.sheet")
    val prog = LocalSheetProgress.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().sheetScrim(prog).background(c.scrim).clickableNoIndication(actions.onClose))
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * 0.88f).sheetSlide(prog).sheetDrag(prog, actions.onClose)
                .inv("q.sheet", bg = c.surfaceContainerLow, radiusDp = 28f).clip(shape).background(c.surfaceContainerLow)
                .clickableNoIndication {}.padding(bottom = maxOf(20.dp, bars.bottom)),
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 8.dp).size(width = 32.dp, height = 4.dp)
                    .inv("q.handle", bg = c.outline, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.outline),
            )
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth()
                    .inv("q.tabs", bg = c.surfaceContainerHigh, radiusDp = 22f).clip(RoundedCornerShape(22.dp)).background(c.surfaceContainerHigh).padding(4.dp),
            ) {
                QTab("q.tab.upnext", "Sıradakiler", tab == PlayerTab.UpNext, Modifier.weight(1f)) { actions.onTab(PlayerTab.UpNext) }
                QTab("q.tab.lyrics", "Sözler", tab == PlayerTab.Lyrics, Modifier.weight(1f)) { actions.onTab(PlayerTab.Lyrics) }
                QTab("q.tab.related", "Benzerler", tab == PlayerTab.Related, Modifier.weight(1f)) { actions.onTab(PlayerTab.Related) }
            }
            when (tab) {
                PlayerTab.UpNext -> QueueList(ui, playing, actions, state, Modifier.weight(1f))
                PlayerTab.Lyrics -> LyricsTab(lyrics, positionMs, actions, Modifier.weight(1f), playing, clock)
                PlayerTab.Related -> RelatedTab(related, playing, actions, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QTab(key: String, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.heightIn(min = 36.dp).inv(key, bg = if (on) c.secondaryContainer else null, radiusDp = 18f).clip(shape)
            .then(if (on) Modifier.background(c.secondaryContainer) else Modifier).clickableNoIndication(onClick),
        Alignment.Center,
    ) { MText(label, MeiroType.QTab, if (on) c.onSecondaryContainer else c.onSurfaceVariant, "$key.label", maxLines = 1) }
}

/**
 * What a drag of a queue row holds, read while drawing (the finger moves 60 times a second and recomposes nothing). The held
 * row is drawn by the list's overlay, [top] + [fingerDy] px from the list's top, whatever the list does under it (it
 * scrolls by itself near the edges, and the row's own place in the list may leave the screen); the rows it passes step
 * aside by one row's height ([rowPx]) between its place and [slot]. After a let go [keysAtDrop] is the list the move was
 * asked against: the drag ends the moment the list is another one (the move arrived) or after [SETTLE_WAIT_MS].
 */
@Stable
class QueueDrag {
    var heldKey by mutableStateOf<String?>(null)
    /** The held row's top, in the list's own coordinates, where it was picked up. */
    var top by mutableFloatStateOf(0f)
    /** How far the finger has moved since the pick-up. */
    var fingerDy by mutableFloatStateOf(0f)
    var slot by mutableIntStateOf(-1)
    var rowPx by mutableFloatStateOf(0f)
    var keysAtDrop by mutableStateOf<List<String>?>(null)

    fun begin(key: String, from: Int, top: Float, rowPx: Float) { heldKey = key; this.top = top; fingerDy = 0f; slot = from; this.rowPx = rowPx; keysAtDrop = null }
    fun end() { heldKey = null; fingerDy = 0f; slot = -1; keysAtDrop = null }

    /** Where the held row's middle is, in the list's coordinates. */
    fun centre(): Float = top + fingerDy + rowPx / 2f

    /** Whether the drag still shapes the list: a held row, and the list it was let go on is still the list. */
    fun active(keys: List<String>): Boolean = heldKey != null && (keysAtDrop == null || keysAtDrop == keys)

    /** How far the row at list place [i] steps aside for the held row at [from] going to [slot]: one row's height up or down. */
    fun shift(i: Int, from: Int): Float = when {
        from < 0 || i == from -> 0f
        from < slot && i > from && i <= slot -> -rowPx
        from > slot && i < from && i >= slot -> rowPx
        else -> 0f
    }

    companion object { const val SETTLE_WAIT_MS = 800L }
}

/** The list place (a song row) a row's middle at [centre] is over, or [fallback] when no song row is in view. */
internal fun queueSlotAt(visible: List<LazyListItemInfo>, keys: List<String>, rows: List<QueueRow>, centre: Float, fallback: Int): Int {
    val songs = visible.mapNotNull { v -> keys.indexOf(v.key as? String ?: "").takeIf { it >= 0 && rows[it] is QueueRow.Song }?.let { v to it } }
    if (songs.isEmpty()) return fallback
    songs.firstOrNull { (v, _) -> centre >= v.offset && centre < v.offset + v.size }?.let { return it.second }
    // Past the first or the last visible song row: the end of what is visible in that direction.
    return if (centre < songs.first().first.offset) songs.first().second else songs.last().second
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

@Composable
private fun QueueList(ui: UpNextUi, playing: Boolean, actions: UpNextActions, state: LazyListState, modifier: Modifier) {
    val c = Meiro.colors
    com.muratkirazkaya.meiro.ui.components.RecompositionProbe("upnext.queue")
    val drag = remember { QueueDrag() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // List keys (a track keeps its key as rows around it move, so a removal, an undo and a move animate), and the inventory
    // keys of the rows (the n-th track row is `q.song<n>`, the n-th heading `q.label<n>`).
    var labels = 0
    var songs = 0
    val names = ui.rows.map { r -> when (r) { is QueueRow.Song -> "q.song${++songs}"; is QueueRow.Label -> "q.label${++labels}" } }
    val keys = stableKeys(ui.rows) { r -> when (r) { is QueueRow.Song -> "s/${r.row.key}"; is QueueRow.Label -> "l/${r.kind}" } }
    val latestKeys by rememberUpdatedState(keys)
    val latestRows by rememberUpdatedState(ui.rows)
    val latestMove by rememberUpdatedState(actions.onMove)
    val active = drag.active(keys)
    val held = if (active) keys.indexOf(drag.heldKey) else -1
    // The held row's move arrived (the list is another one now), or never will: the drag is over.
    LaunchedEffect(drag.heldKey, drag.keysAtDrop, keys) {
        val at = drag.keysAtDrop ?: return@LaunchedEffect
        if (at != keys) { drag.end(); return@LaunchedEffect }
        delay(QueueDrag.SETTLE_WAIT_MS)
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
            val info = state.layoutInfo
            val centre = drag.centre()
            val top = info.viewportStartOffset + zone
            val bottom = info.viewportEndOffset - zone
            val v = when { centre < top -> -(top - centre) / zone; centre > bottom -> (centre - bottom) / zone; else -> 0f }.coerceIn(-1f, 1f)
            if (v != 0f) state.scrollBy(v * step)
            val now = queueSlotAt(state.layoutInfo.visibleItemsInfo, latestKeys, latestRows, centre, drag.slot)
            if (now != drag.slot) { drag.slot = now; haptic.performHapticFeedback(Haptics.Slot) }
        }
    }
    // The finger's drag, taken for the whole list before the rows see it (so it goes on when the held row's own place leaves
    // the screen): it starts on a row's drag handle (48dp square) and moves vertically; anything else is left to the rows and the list.
    val dragModifier = Modifier.pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        val left = HANDLE_LEFT.toPx(); val size = HANDLE_SIZE.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (drag.heldKey != null) return@awaitEachGesture
            val rows = latestRows; val ks = latestKeys
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { v ->
                val mid = v.offset + v.size / 2f
                down.position.y >= mid - size / 2f && down.position.y <= mid + size / 2f && down.position.y >= v.offset && down.position.y < v.offset + v.size &&
                    rows.getOrNull(ks.indexOf(v.key as? String ?: ""))?.let { it is QueueRow.Song } == true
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
                        val at = latestKeys.indexOf(key)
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
                val now = queueSlotAt(state.layoutInfo.visibleItemsInfo, latestKeys, latestRows, drag.centre(), drag.slot)
                if (now != drag.slot) { drag.slot = now; haptic.performHapticFeedback(Haptics.Slot) }
            }
            if (!mine) return@awaitEachGesture
            // Let go (or cancelled): the held row glides to the place it was let go over, then the move is asked for; the
            // list goes on as it is until the move arrives, so nothing jumps.
            val rowsNow = latestRows; val ksNow = latestKeys
            val from = ksNow.indexOf(key); val to = drag.slot
            val a = rowsNow.getOrNull(from) as? QueueRow.Song
            val b = rowsNow.getOrNull(to) as? QueueRow.Song
            if (a == null || b == null || a.index == b.index) { drag.end(); return@awaitEachGesture }
            val goal = (state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == ksNow[to] }?.offset?.toFloat() ?: (drag.top + drag.fingerDy)) - drag.top
            drag.keysAtDrop = ksNow
            scope.launch {
                animate(drag.fingerDy, goal, 0f, Motion.settleSpec()) { x, _ -> drag.fingerDy = x }
                latestMove(a.index, b.index)
            }
        }
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().then(dragModifier), state = state) {
            item("auto") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MText("Otomatik devam", MeiroType.QHeadTitle, c.onSurface, "q.auto.title", Modifier.fillMaxWidth())
                        MText("Kuyruk bitince benzer müzik ekle", MeiroType.QHeadSub, c.onSurfaceVariant, "q.auto.sub", Modifier.fillMaxWidth())
                    }
                    Switch(ui.autoPlay) { actions.onAutoPlay(!ui.autoPlay) }
                }
            }
            item("source") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    MText(ui.sourceLine, MeiroType.QHeadSub, c.onSurfaceVariant, "q.source", Modifier.weight(1f))
                    Box(
                        Modifier.heightIn(min = 40.dp).inv("q.clearBtn", radiusDp = 20f).clip(RoundedCornerShape(20.dp))
                            .clickableNoIndication(actions.onClear).padding(horizontal = 12.dp),
                        Alignment.Center,
                    ) { MText("Temizle", MeiroType.ButtonLabel, c.primary, "q.clear.label", maxLines = 1) }
                }
            }
            itemsIndexed(ui.rows, key = { i, _ -> keys[i] }, contentType = { _, r -> if (r is QueueRow.Song) RowType.Song else RowType.Label }) { i, r ->
                // While a row is held or has just been let go, rows do not glide to a place on their own: the drag moves them.
                val place: FiniteAnimationSpec<IntOffset>? = if (drag.heldKey != null) null else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold)
                val shift = remember { Animatable(0f) }
                val shiftTo = if (active) drag.shift(i, held) else 0f
                LaunchedEffect(shiftTo, active) { if (active) shift.animateTo(shiftTo, tween(SHIFT_MS)) else shift.snapTo(0f) }
                val isHeld = active && i == held
                // The held row's own place keeps its room but is not drawn: the overlay below is the row in the hand.
                val rowModifier = Modifier.animateItem(placementSpec = place)
                    .graphicsLayer {
                        translationY = if (isHeld) 0f else if (active) shift.value else 0f
                        alpha = if (isHeld) 0f else 1f
                    }
                when (r) {
                    is QueueRow.Label -> QLabel(names[i], r.kind, rowModifier)
                    is QueueRow.Song -> SongRow(
                        names[i], r.row, playing, { actions.onRow(r.index) }, onMore = { actions.onRowMore(r.index) }, onLink = { actions.onRowLink(r.index) },
                        modifier = rowModifier,
                        onSwipeRemove = if (!r.row.now) ({ actions.onRemove(r.index) }) else null,
                        // The handle is drawn by the row; the drag itself is the list's ([dragModifier]).
                        dragHandle = Modifier,
                    )
                }
            }
        }
        // The row in the hand: lifted (3% larger, a shadow) and drawn where the finger has taken it, over the list.
        val heldRow = (latestRows.getOrNull(held) as? QueueRow.Song)?.takeIf { active }
        if (heldRow != null) {
            val lift = remember { Animatable(0f) }
            LaunchedEffect(Unit) { lift.animateTo(1f, tween(LIFT_MS)) }
            SongRow(
                "q.held", heldRow.row, playing, {},
                modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(0, (drag.top + drag.fingerDy).roundToInt()) }
                    .graphicsLayer {
                        val k = 1f + LIFT_SCALE * lift.value
                        scaleX = k; scaleY = k
                        shadowElevation = LIFT_ELEVATION.toPx() * lift.value
                    }
                    .background(c.surfaceContainerHigh),
                dragHandle = Modifier,
            )
        }
    }
}

private const val SHIFT_MS = 150
private const val LIFT_MS = 120

/** `.sw` of "Otomatik devam": the shared switch, with this sheet's own inventory keys. */
@Composable
private fun Switch(on: Boolean, onClick: () -> Unit) = com.muratkirazkaya.meiro.ui.components.MeiroSwitch("q.auto.switch", on, onClick, knobKey = "q.auto.knob")

/** `.qlabel`: "Önerilenler" and the tag of where the tracks under it came from. */
@Composable
private fun QLabel(key: String, kind: SuggestionKind, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    Row(
        modifier.fillMaxWidth().inv(key).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        MText("Önerilenler", MeiroType.QLabel, c.onSurfaceVariant, "$key.text", maxLines = 1)
        val (bg, fg, text) = when (kind) {
            SuggestionKind.Meiro -> Triple(c.tertiaryContainer, c.onTertiaryContainer, "Meiro: zevkine göre")
            SuggestionKind.Ytm -> Triple(c.surfaceContainerHighest, c.onSurfaceVariant, "YouTube Music")
        }
        Box(Modifier.inv("$key.tag", bg = bg, radiusDp = 6f).clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 8.dp)) {
            MText(text, MeiroType.QTag, fg, "$key.tag.text", maxLines = 1)
        }
    }
}

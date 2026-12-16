package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.rowMoveActions
import com.muratkirazkaya.meiro.ui.components.selectableNoIndication
import com.muratkirazkaya.meiro.ui.components.toggleableNoIndication
import com.muratkirazkaya.meiro.ui.components.a11y
import com.muratkirazkaya.meiro.ui.components.blockTouches
import androidx.compose.ui.semantics.Role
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
import com.muratkirazkaya.meiro.ui.components.HeldRow
import com.muratkirazkaya.meiro.ui.components.dragModifier
import com.muratkirazkaya.meiro.ui.components.rememberReorder
import com.muratkirazkaya.meiro.ui.components.reorderModifier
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
        Box(Modifier.fillMaxSize().sheetScrim(prog).background(c.scrim).a11y("Kapat", Role.Button).clickableNoIndication(actions.onClose))
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * 0.88f).sheetSlide(prog).sheetDrag(prog, actions.onClose)
                .inv("q.sheet", bg = c.surfaceContainerLow, radiusDp = 28f).clip(shape).background(c.surfaceContainerLow)
                .blockTouches().padding(bottom = maxOf(20.dp, bars.bottom)),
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
            .then(if (on) Modifier.background(c.secondaryContainer) else Modifier).selectableNoIndication(on, Role.Tab, onClick),
        Alignment.Center,
    ) { MText(label, MeiroType.QTab, if (on) c.onSecondaryContainer else c.onSurfaceVariant, "$key.label", maxLines = 1) }
}

@Composable
private fun QueueList(ui: UpNextUi, playing: Boolean, actions: UpNextActions, state: LazyListState, modifier: Modifier) {
    val c = Meiro.colors
    com.muratkirazkaya.meiro.ui.components.RecompositionProbe("upnext.queue")
    // List keys (a track keeps its key as rows around it move, so a removal, an undo and a move animate), and the inventory
    // keys of the rows (the n-th track row is `q.song<n>`, the n-th heading `q.label<n>`).
    var labels = 0
    var songs = 0
    val names = ui.rows.map { r -> when (r) { is QueueRow.Song -> "q.song${++songs}"; is QueueRow.Label -> "q.label${++labels}" } }
    val keys = stableKeys(ui.rows) { r -> when (r) { is QueueRow.Song -> "s/${r.row.key}"; is QueueRow.Label -> "l/${r.kind}" } }
    val latestRows by rememberUpdatedState(ui.rows)
    val latestMove by rememberUpdatedState(actions.onMove)
    // The shared drag of rows ([rememberReorder]): a song row may be held and dropped on, a heading may not.
    val drag = rememberReorder(state, keys, movable = { latestRows.getOrNull(it) is QueueRow.Song }) { from, to ->
        val a = latestRows.getOrNull(from) as? QueueRow.Song
        val b = latestRows.getOrNull(to) as? QueueRow.Song
        if (a != null && b != null && a.index != b.index) latestMove(a.index, b.index)
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().then(drag.dragModifier()), state = state) {
            item("auto") {
                Row(
                    Modifier.fillMaxWidth().toggleableNoIndication(ui.autoPlay) { actions.onAutoPlay(!ui.autoPlay) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        MText("Otomatik devam", MeiroType.QHeadTitle, c.onSurface, "q.auto.title", Modifier.fillMaxWidth())
                        MText("Kuyruk bitince benzer müzik ekle", MeiroType.QHeadSub, c.onSurfaceVariant, "q.auto.sub", Modifier.fillMaxWidth())
                    }
                    Switch(ui.autoPlay)
                }
            }
            item("source") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    MText(ui.sourceLine, MeiroType.QHeadSub, c.onSurfaceVariant, "q.source", Modifier.weight(1f))
                    Box(
                        Modifier.heightIn(min = 40.dp).inv("q.clearBtn", radiusDp = 20f).clip(RoundedCornerShape(20.dp))
                            .clickableNoIndication(Role.Button, actions.onClear).padding(horizontal = 12.dp),
                        Alignment.Center,
                    ) { MText("Temizle", MeiroType.ButtonLabel, c.primary, "q.clear.label", maxLines = 1) }
                }
            }
            itemsIndexed(ui.rows, key = { i, _ -> keys[i] }, contentType = { _, r -> if (r is QueueRow.Song) RowType.Song else RowType.Label }) { i, r ->
                val rowModifier = reorderModifier(drag, i)
                when (r) {
                    is QueueRow.Label -> QLabel(names[i], r.kind, rowModifier)
                    is QueueRow.Song -> SongRow(
                        names[i], r.row, playing, { actions.onRow(r.index) }, onMore = { actions.onRowMore(r.index) }, onLink = { actions.onRowLink(r.index) },
                        modifier = rowModifier,
                        onSwipeRemove = if (!r.row.now) ({ actions.onRemove(r.index) }) else null,
                        // The same moves for a screen reader: the nearest song row above or below (a heading is no place).
                        moveActions = run {
                            val above = ui.rows.subList(0, i).lastOrNull { it is QueueRow.Song } as? QueueRow.Song
                            val below = ui.rows.subList(i + 1, ui.rows.size).firstOrNull { it is QueueRow.Song } as? QueueRow.Song
                            rowMoveActions(
                                above?.let { { actions.onMove(r.index, it.index) } }, below?.let { { actions.onMove(r.index, it.index) } },
                                if (!r.row.now) ({ actions.onRemove(r.index) }) else null,
                            )
                        },
                        // The handle is drawn by the row; the drag itself is the list's ([dragModifier]).
                        dragHandle = Modifier,
                    )
                }
            }
        }
        // The row in the hand: lifted (3% larger, a shadow) and drawn where the finger has taken it, over the list.
        HeldRow(drag) { held, mod ->
            (latestRows.getOrNull(held) as? QueueRow.Song)?.let { SongRow("q.held", it.row, playing, {}, modifier = mod, dragHandle = Modifier) }
        }
    }
}


/** `.sw` of "Otomatik devam": the shared switch, with this sheet's own inventory keys. */
@Composable
private fun Switch(on: Boolean) = com.muratkirazkaya.meiro.ui.components.MeiroSwitch("q.auto.switch", on, {}, knobKey = "q.auto.knob")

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

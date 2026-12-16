package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.layout.heightIn
import com.muratkirazkaya.meiro.ui.components.selectableNoIndication
import androidx.compose.ui.semantics.Role
import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import kotlin.coroutines.coroutineContext
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import com.muratkirazkaya.meiro.ui.components.Spinner
import androidx.compose.foundation.interaction.DragInteraction
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * What the lyrics tab (`SHEET.qsheet`, tab `lyrics`) shows. [lines] are the timed lines when [times] is given (the
 * "Senkron" view, one time per line), else the plain text line by line ("Düz", or lyrics that have no times). [timed]
 * says whether the track has timed lines at all (then the two chips are shown). [source] is "Kaynak: LRCLIB" and the
 * like; [message] stands in for the lyrics when there are none, or they could not be loaded. Everything empty: loading.
 */
data class LyricsUi(
    val lines: List<String> = emptyList(),
    val times: List<Long>? = null,
    val timed: Boolean = false,
    val source: String = "",
    val message: String? = null,
    /** The lookup is on its way: a spinner shows. */
    val loading: Boolean = false,
)

/** What the related tab (`SHEET.qsheet`, tab `related`) shows: the note, then the tracks, or a [message] in their place. */
data class RelatedUi(val rows: List<SongRowData> = emptyList(), val message: String? = null)

/** The mock's `.note` over the related tracks, word for word. */
const val RELATED_NOTE = "Çalan şarkıya benzer. YouTube Music ve SoundCloud'dan, sonra MusicBrainz ile eşleştirilir."

/** The line being sung at [positionMs] (`lrclib.IndexAt`): the last one that has started, -1 before the first. */
fun lyricIndexAt(times: List<Long>, positionMs: Long): Int {
    var lo = 0; var hi = times.size
    while (lo < hi) { val mid = (lo + hi) ushr 1; if (times[mid] > positionMs) hi = mid else lo = mid + 1 }
    return lo - 1
}

/** A line lights this long before its stamp: the eye needs it, and the clock is read a tick late. */
const val LYRIC_LEAD_MS = 150L

/** How long the list stays where the listener put it after the finger lifts, before it follows the song again. */
const val LYRIC_HOLD_MS = 3_000L

/** The line to light at [positionMs]: the one being sung, [LYRIC_LEAD_MS] early. */
fun lyricLineAt(times: List<Long>, positionMs: Long): Int = lyricIndexAt(times, positionMs + LYRIC_LEAD_MS)

/** The position between the player's 250 ms ticks: [positionMs] plus the time since the tick while [playing] (one frame at a time). */
@Composable
fun rememberLivePosition(positionMs: Long, playing: Boolean): State<Long> {
    val live = remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs, playing) {
        live.longValue = positionMs
        if (!playing) return@LaunchedEffect
        // An infinite animation as far as tests are concerned: they stop it instead of waiting for it to end.
        val policy = coroutineContext[InfiniteAnimationPolicy]
        suspend fun frame(): Long = if (policy == null) withFrameNanos { it } else policy.onInfiniteOperation { withFrameNanos { it } }
        val t0 = frame()
        while (true) { val t = frame(); live.longValue = positionMs + (t - t0) / 1_000_000 }
    }
    return live
}

/** The mock's `.lyrics p` colour and fade: the line being sung, the ones before it, the ones after it. */
private const val LYRIC_FADE_MS = 200

/**
 * The lyrics tab: `.lyrsrc` (the "Senkron"/"Düz" chips when the lines are timed, "Kaynak: …" at the end) and `.lyrics`.
 * Synced, the line being sung has the primary colour, the ones before it 60% and the ones after 35% (the mock's
 * `.on`, `.past` and plain `p`; the change fades over [LYRIC_FADE_MS]), the list keeps two sung lines above it as it
 * moves on, and a tap on a line seeks there (the desktop's `lyricLine`). The clock between the player's ticks is
 * interpolated and a line lights [LYRIC_LEAD_MS] early. While the listener scrolls, and for [LYRIC_HOLD_MS] after, the
 * list does not follow the song, and "Şarkıya dön" brings it back at once. Loading shows a spinner. The chips row stays
 * put while the lines scroll.
 */
@Composable
fun LyricsTab(ui: LyricsUi, positionMs: Long, actions: UpNextActions, modifier: Modifier = Modifier, playing: Boolean = false, clock: State<Long>? = null) {
    val c = Meiro.colors
    com.muratkirazkaya.meiro.ui.components.RecompositionProbe("lyrics.tab")
    val times = ui.times
    // Other lyrics, or the other view of them, start from the top: their lines are not the ones scrolled past.
    val state = remember(ui.lines, times == null) { LazyListState() }
    val live = rememberLivePosition(clock?.value ?: positionMs, playing)
    val now by remember(times) { derivedStateOf { if (times != null) lyricLineAt(times, live.value) else -1 } }
    // The listener's hand is on the list (a drag of theirs: our own scrolls are not drags), and for [LYRIC_HOLD_MS] after it lifts: it stays put.
    var away by remember(times) { mutableStateOf(false) }
    LaunchedEffect(state, times) {
        if (times == null) return@LaunchedEffect
        var hold: Job? = null
        state.interactionSource.interactions.collect { i ->
            when (i) {
                is DragInteraction.Start -> { hold?.cancel(); away = true }
                is DragInteraction.Stop, is DragInteraction.Cancel -> { hold?.cancel(); hold = launch { delay(LYRIC_HOLD_MS); away = false } }
            }
        }
    }
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxSize()) {
            if (ui.timed || ui.source.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (ui.timed) {
                        SmallChip("q.lyr.synced", "Senkron", times != null) { actions.onLyricsSynced(true) }
                        SmallChip("q.lyr.plain", "Düz", times == null) { actions.onLyricsSynced(false) }
                    }
                    Box(Modifier.weight(1f), Alignment.CenterEnd) {
                        if (ui.source.isNotEmpty()) MText(ui.source, MeiroType.LyricSource, c.onSurfaceVariant, "q.lyr.source", maxLines = 1)
                    }
                }
            }
            if (ui.loading) Box(Modifier.fillMaxWidth().padding(top = 48.dp), Alignment.TopCenter) {
                Spinner("q.lyr.spinner", 22, 3f, c.outlineVariant, c.primary)
            }
            ui.message?.let { MText(it, MeiroType.Note, c.onSurfaceVariant, "q.lyr.message", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) }
            // The first placement jumps, the rest glide (the desktop's `settled`).
            val placed = remember(times) { booleanArrayOf(false) }
            LaunchedEffect(now, times, away) {
                if (times == null || now < 0 || away) return@LaunchedEffect
                val target = maxOf(0, now - 2)
                if (placed[0]) state.animateScrollToItem(target) else state.scrollToItem(target)
                placed[0] = true
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = state, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 40.dp)) {
                var n = 0
                val keys = ui.lines.map { l -> if (times == null && l.isBlank()) null else "q.lyr.line${++n}" }
                itemsIndexed(ui.lines) { i, line ->
                    val key = keys[i]
                    if (key == null) { Spacer(Modifier.height(14.dp)); return@itemsIndexed }
                    val lit = times != null && i == now
                    val color by animateColorAsState(if (lit) c.primary else c.onSurface, tween(LYRIC_FADE_MS), label = "lyr-color")
                    val alpha by animateFloatAsState(
                        when { times == null || lit -> 1f; i < now -> 0.6f; else -> 0.35f }, tween(LYRIC_FADE_MS), label = "lyr-alpha",
                    )
                    MText(
                        line.ifBlank { "♪" }, MeiroType.Lyric, color, key,
                        Modifier.fillMaxWidth().padding(bottom = 14.dp).graphicsLayer { this.alpha = alpha }
                            .then(if (times != null) Modifier.clickableNoIndication { actions.onLyricSeek(times[i]) } else Modifier),
                    )
                }
            }
        }
        if (away && times != null) BackToSongChip { away = false }
    }
}

/** "Şarkıya dön": the tonal chip over the lyrics' foot while the list is not following the song. */
@Composable
private fun BoxScope.BackToSongChip(onClick: () -> Unit) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).heightIn(min = 32.dp).inv("q.lyr.back", bg = c.secondaryContainer, radiusDp = 16f)
            .shadow(3.dp, shape).clip(shape).background(c.secondaryContainer).clickableNoIndication(Role.Button, onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        MIcon(MeiroIcons.Sync, c.onSecondaryContainer, "q.lyr.back.icon", size = 16)
        MText("Şarkıya dön", MeiroType.LyricChip, c.onSecondaryContainer, "q.lyr.back.label", maxLines = 1)
    }
}

/** The mock's small `.chip` (24dp, 8dp radius, 12px): selected, the secondary container with the check glyph; else a 1dp outline. */
@Composable
private fun SmallChip(key: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.heightIn(min = 24.dp).inv(key, bg = if (selected) c.secondaryContainer else null, radiusDp = 8f).clip(shape)
            .then(if (selected) Modifier.background(c.secondaryContainer) else Modifier.border(1.dp, c.outlineVariant, shape))
            // 10dp padding plus the 1dp border, which CSS adds outside the padding (also on the selected chip, transparent).
            .selectableNoIndication(selected, Role.RadioButton, onClick).padding(horizontal = 11.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        val fg = if (selected) c.onSecondaryContainer else c.onSurfaceVariant
        if (selected) MIcon(MeiroIcons.Check, fg, "$key.icon", size = 14)
        MText(label, MeiroType.LyricChip, fg, "$key.label", maxLines = 1)
    }
}

/** The related tab: the mock's note, then the related tracks as the mock's song rows (a tap plays from that row). */
@Composable
fun RelatedTab(ui: RelatedUi, playing: Boolean, actions: UpNextActions, modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState()) {
    val c = Meiro.colors
    LazyColumn(modifier.fillMaxWidth(), state = state) {
        item("note") { MText(RELATED_NOTE, MeiroType.Note, c.onSurfaceVariant, "q.rel.note", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) }
        ui.message?.let { m -> item("message") { MText(m, MeiroType.Note, c.onSurfaceVariant, "q.rel.message", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) } }
        val rowKeys = stableKeys(ui.rows) { it.key }
        itemsIndexed(ui.rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, r ->
            SongRow("q.rel${i + 1}", r, playing, { actions.onRelated(i) }, modifier = Modifier.animateItem(), onMore = { actions.onRelatedMore(i) }, onLink = { actions.onRelatedLink(i) })
        }
    }
}

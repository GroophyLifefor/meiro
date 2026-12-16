package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.rowMoveActions
import androidx.compose.ui.semantics.Role
import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import com.muratkirazkaya.meiro.ui.components.HeldRow
import com.muratkirazkaya.meiro.ui.components.dragModifier
import com.muratkirazkaya.meiro.ui.components.rememberReorder
import com.muratkirazkaya.meiro.ui.components.reorderModifier
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.muratkirazkaya.meiro.ui.components.HeroSeed
import com.muratkirazkaya.meiro.ui.components.heroTitleAlpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.DetailHero
import com.muratkirazkaya.meiro.ui.components.HeroPlayButton
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.IconButton
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.EmptyState
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SearchField
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** What the playlist screen shows (`V.playlist`, Meiro list). [kind] is "Meiro listesi · N parça · duration". */
data class PlaylistUi(
    val title: String,
    val cover: CoverSpec,
    val kind: String,
    val summary: String,
    val rows: List<SongRowData>,
    val similar: List<SongRowData> = emptyList(),
    /** The logo before [kind]: Meiro for the user's own list, YouTube Music for a list of the account's (M6g). */
    val provider: Provider = Provider.Meiro,
)

/**
 * M6h: the page's search bar and order (mock `plsearch`, `plsort`). [rows][PlaylistUi.rows] are given already searched
 * and ordered; [sortLabel] is the sort button's text; [share] false leaves the share button inert (a Meiro list has no
 * public link). [editing] is "Sırayı düzenle" (mock `pledit`): a drag handle on every row, "Bitti" where the sort button was.
 */
data class PlaylistTools(val searching: Boolean = false, val query: String = "", val sortLabel: String = "Ekleme sırası", val share: Boolean = false, val editing: Boolean = false, val canEdit: Boolean = true)

class PlaylistToolActions(
    /** The top bar's search button and the bar's ×: the bar opens, or closes and the whole list is back. */
    val onSearch: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    /** "Ekleme sırası": the order sheet. */
    val onSort: () -> Unit = {},
    /** The hero's share button (a YouTube Music list: Android's share sheet with its link). */
    val onShare: () -> Unit = {},
    /** The hero's edit button ("Sırayı düzenle") and "Bitti": the order edit opens, or closes and saves. */
    val onEdit: () -> Unit = {},
    /** A drag moved the row at the first place of the shown rows to the second (editing only). */
    val onMove: (Int, Int) -> Unit = { _, _ -> },
)

/**
 * Mock screens `playlist`, `plsearch` and `plsort`: top bar (back, search and ⋮; no avatar), the search bar while it is
 * open, the hero (cover, name, kind line, five actions), the summary row with the sort button, the tracks, and
 * "Benzer şarkılar" with its tracks when there are any (not while a search is typed). share on a Meiro list is inert (no public link); ⋮ opens the list menu, a track's ⋮
 * the track menu, its link button the link sheet.
 */
@Composable
fun PlaylistScreen(
    ui: PlaylistUi?,
    playing: Boolean,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onRow: (Int) -> Unit,
    state: LazyListState = rememberLazyListState(),
    /** ⋮ of the track at that place: the track menu. */
    onMore: (Int) -> Unit = {},
    /** ⋮ in the top bar: the list menu. */
    onListMenu: () -> Unit = {},
    /** The link button of the track at that place: the link sheet. */
    onLink: (Int) -> Unit = {},
    /** The hero's download button: the list's tracks are downloaded. */
    onDownload: () -> Unit = {},
    /** M6g, a YouTube Music list: [ui] null while it loads (only the top bar), [error] when YouTube Music did not answer. */
    error: String? = null,
    onRetry: () -> Unit = {},
    tools: PlaylistTools = PlaylistTools(),
    toolActions: PlaylistToolActions = PlaylistToolActions(),
    /** This page is the list the queue plays from, and it plays: the hero button shows pause. */
    heroPlaying: Boolean = false,
    /** What the row that opened the page showed: the hero is drawn from it, over skeleton rows, while the list is read. */
    seed: HeroSeed? = null,
    errorTitle: String = "YouTube Music cevap vermedi",
    errorOffline: Boolean = false,
    /** The list's next pages of tracks are still being read: a turning circle after its last row (the mock's `.more-load`). */
    loadingMore: Boolean = false,
) {
    val c = Meiro.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        // The search bar is the list's first item while it is open; the hero then is the second.
        TopBar(ui?.title.orEmpty(), onBack = onBack, avatar = false, titleAlpha = remember(state, density, tools.searching) { state.heroTitleAlpha(density, if (tools.searching) 1 else 0) }) {
            if (ui != null) {
                IconButton("topbar.searchBtn", "topbar.search.icon", MeiroIcons.Search, c.onSurfaceVariant, toolActions.onSearch)
                IconButton("topbar.moreBtn", "topbar.more.icon", MeiroIcons.More, c.onSurfaceVariant, onListMenu)
            }
        }
        if (ui == null) {
            DetailPending(seed, error, errorTitle, errorOffline, onRetry)
            return@Column
        }
        // The search bar opens above the hero: the list goes back to its top so it shows.
        androidx.compose.runtime.LaunchedEffect(tools.searching) { if (tools.searching) state.scrollToItem(0) }
        val rowKeys = stableKeys(ui.rows) { it.key }
        // "Sırayı düzenle": the shared drag of rows (also the queue's); every row is a place to hold and to drop on, nothing else is.
        val drag = rememberReorder(state, rowKeys, onMove = { from, to -> toolActions.onMove(from, to) })
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().then(if (tools.editing) drag.dragModifier() else Modifier), state) {
            if (tools.searching) item(key = "search") {
                SearchField(tools.query, toolActions.onQuery, {}, toolActions.onSearch, placeholder = "Listede ara", keyPrefix = "plsearch", alwaysClose = true, autoFocus = true)
            }
            item { Hero(ui, onPlay, onShuffle, onDownload, if (tools.share) toolActions.onShare else ({}), heroPlaying, if (tools.canEdit) toolActions.onEdit else null) }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    MText(ui.summary, MeiroType.HeroKind, c.onSurfaceVariant, "tools.summary", Modifier.weight(1f))
                    if (tools.editing) DoneButton(toolActions.onEdit) else SortButton(tools.sortLabel, toolActions.onSort)
                }
            }
            itemsIndexed(ui.rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, r ->
                if (tools.editing) SongRow("song${i + 1}", r, playing, { onRow(i) }, modifier = reorderModifier(drag, i), onMore = { onMore(i) }, onLink = { onLink(i) }, dragHandle = Modifier,
                    moveActions = rowMoveActions(if (i > 0) ({ toolActions.onMove(i, i - 1) }) else null, if (i < ui.rows.size - 1) ({ toolActions.onMove(i, i + 1) }) else null))
                else SongRow("song${i + 1}", r, playing, { onRow(i) }, modifier = Modifier.animateItem(), onMore = { onMore(i) }, onLink = { onLink(i) })
            }
            if (loadingMore) item(key = "more.load") {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), Alignment.Center) {
                    com.muratkirazkaya.meiro.ui.components.Spinner("more.spinner", 22, 3f, c.outlineVariant, c.primary)
                }
            }
            if (ui.similar.isNotEmpty() && tools.query.isBlank()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp)) {
                        MText("Benzer şarkılar", MeiroType.SectionTitle, c.onSurface, "similar.title")
                    }
                }
                val similarKeys = stableKeys(ui.similar, "similar/") { it.key }
                itemsIndexed(ui.similar, key = { i, _ -> similarKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, r -> SongRow("similar${i + 1}", r, playing, {}) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
        if (tools.editing) HeldRow(drag) { held, mod -> ui.rows.getOrNull(held)?.let { SongRow("held", it, playing, {}, modifier = mod, dragHandle = Modifier) } }
        }
    }
}

@Composable
private fun Hero(ui: PlaylistUi, onPlay: () -> Unit, onShuffle: () -> Unit, onDownload: () -> Unit = {}, onShare: () -> Unit = {}, playing: Boolean = false, onEdit: (() -> Unit)? = null) {
    val c = Meiro.colors
    DetailHero(ui.cover, ui.title, ui.kind, ui.provider) {
        IconButton("hero.downloadBtn", "hero.download.icon", MeiroIcons.Download, c.onSurfaceVariant, onDownload)
        IconButton("hero.shuffleBtn", "hero.shuffle.icon", MeiroIcons.Shuffle, c.onSurfaceVariant, onShuffle)
        HeroPlayButton(onPlay, playing = playing)
        if (onEdit != null) IconButton("hero.editBtn", "hero.edit.icon", MeiroIcons.Edit, c.onSurfaceVariant, onEdit)
        IconButton("hero.shareBtn", "hero.share.icon", MeiroIcons.Share, c.onSurfaceVariant, onShare)
    }
}

/** The mock's `.btn.text` "Bitti", where the sort button was while the order is edited. */
@Composable
private fun DoneButton(onClick: () -> Unit) {
    val c = Meiro.colors
    Box(
        Modifier.heightIn(min = 40.dp).inv("tools.done", radiusDp = 20f).clip(RoundedCornerShape(20.dp)).clickableNoIndication(Role.Button, onClick).padding(horizontal = 12.dp),
        Alignment.Center,
    ) { MText("Bitti", MeiroType.ButtonLabel, c.primary, "tools.done.label", maxLines = 1) }
}

/** The mock's `.btn.text` "Ekleme sırası": the order the page shows ([label]); a tap opens the order sheet. */
@Composable
private fun SortButton(label: String, onClick: () -> Unit) {
    val c = Meiro.colors
    Row(
        Modifier.heightIn(min = 40.dp).inv("tools.sort", radiusDp = 20f).clip(RoundedCornerShape(20.dp)).clickableNoIndication(Role.Button, onClick)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        MIcon(MeiroIcons.Sort, c.primary, "tools.sort.icon", size = 18)
        MText(label, MeiroType.ButtonLabel, c.primary, "tools.sort.label", maxLines = 1)
    }
}

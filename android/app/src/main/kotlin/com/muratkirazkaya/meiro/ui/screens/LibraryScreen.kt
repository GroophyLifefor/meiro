package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.muratkirazkaya.meiro.ui.components.PullIndicator
import com.muratkirazkaya.meiro.ui.components.PullRefreshState
import com.muratkirazkaya.meiro.ui.components.SkeletonList
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.IconButton
import com.muratkirazkaya.meiro.ui.components.LibraryTabs
import com.muratkirazkaya.meiro.ui.components.ListRow
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.NewListFab
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The mock's note under the YouTube Music tab's lists. */
const val YTM_LIBRARY_NOTE = "YouTube Music sekmesi yalnız YouTube Music girişi varken görünür. Bir listeyi Meiro listesine kopyalamak için ⋮ menüsü."

/** The quiet line over the Meiro lists while the YouTube Music ones come over. */
@Composable
internal fun ImportingLine(text: String, modifier: Modifier = Modifier) =
    MText(text, MeiroType.Note, Meiro.colors.onSurfaceVariant, "importing", modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp))

/**
 * Mock screens `library` and `library-ytm` (`V.library`): top bar with the (inert) sort button and avatar, the tabs,
 * then the selected tab. Meiro tab: the lists, the sync note and the "Yeni liste" FAB. "YouTube Music" tab (only with
 * [ytmTab], a YouTube Music sign-in; [ytmSelected]): the liked songs, the account's playlists and saved albums
 * ([ytmRows]) and the note; no FAB. Without lists the Meiro tab is [LibraryEmptyScreen] instead.
 */
@Composable
fun LibraryScreen(
    rows: List<ListRowData>,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    ytmTab: Boolean = false,
    /** ⋮ of a list: the list menu. */
    onMore: (String) -> Unit = {},
    ytmSelected: Boolean = false,
    /** A tap on a tab: true for "YouTube Music". */
    onTab: (Boolean) -> Unit = {},
    ytmRows: List<ListRowData> = emptyList(),
    onYtmOpen: (String) -> Unit = {},
    onYtmMore: (String) -> Unit = {},
    /** The audio runs: the list that is playing shows its equaliser. */
    playing: Boolean = false,
    /** Each tab keeps its own scroll while the other is shown (and across a visit to another page). */
    meiroState: LazyListState = rememberLazyListState(),
    ytmState: LazyListState = rememberLazyListState(),
    /** The YouTube Music tab's lists are being read: skeleton rows under the tabs. */
    ytmLoading: Boolean = false,
    /** Pull to refresh (the mock's `.ptr`). */
    pull: PullRefreshState? = null,
    /** The sort button: the order sheet. */
    onSort: () -> Unit = {},
    /** "Listeler aktarılıyor · 3/12" while the YouTube Music lists come over; null otherwise. */
    importing: String? = null,
) {
    val c = Meiro.colors
    val ytm = ytmTab && ytmSelected
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Kütüphane") { IconButton("topbar.sortBtn", "topbar.sort.icon", MeiroIcons.Sort, c.onSurfaceVariant, onSort) }
            LibraryTabs(ytmTab = ytmTab, ytmSelected = ytm, onTab = onTab)
            val offline = com.muratkirazkaya.meiro.ui.components.LocalOffline.current
            if (ytm && ytmLoading) { SkeletonList(6); return@Column }
            LazyColumn(Modifier.fillMaxSize().then(if (pull != null) Modifier.nestedScroll(pull.connection) else Modifier), if (ytm) ytmState else meiroState) {
                if (offline) item(key = "banner") { com.muratkirazkaya.meiro.ui.components.OfflineBanner() }
                item(key = "top") { Spacer(Modifier.height(8.dp)) }
                if (ytm) {
                    val ytmKeys = stableKeys(ytmRows, "y/") { it.id }
                    itemsIndexed(ytmRows, key = { i, _ -> ytmKeys[i] }, contentType = { _, _ -> RowType.List }) { i, r ->
                        ListRow("row${i + 1}", r, { onYtmOpen(r.id) }, modifier = Modifier.animateItem(), onMore = { onYtmMore(r.id) }, playing = playing)
                    }
                    item(key = "ytm.note") {
                        MText(YTM_LIBRARY_NOTE, MeiroType.Note, c.onSurfaceVariant, "note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp))
                    }
                    item(key = "ytm.end") { Spacer(Modifier.height(16.dp)) }
                } else {
                    if (importing != null) item(key = "importing") { ImportingLine(importing, Modifier.animateItem()) }
                    val rowKeys = stableKeys(rows, "m/") { it.id }
                    itemsIndexed(rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> RowType.List }) { i, r ->
                        ListRow("row${i + 1}", r, { onOpen(r.id) }, modifier = Modifier.animateItem(), onMore = { onMore(r.id) }, playing = playing)
                    }
                    item(key = "note") {
                        MText(
                            "Listeler Meiro hesabında tutulur, masaüstüyle iki yönlü eşitlenir.", MeiroType.Note, c.onSurfaceVariant, "note",
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                        )
                    }
                    item { Spacer(Modifier.height(88.dp + 16.dp)) }
                }
            }
        }
        if (!ytm) NewListFab(onNew, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp))
        if (pull != null) PullIndicator(pull, 64.dp)
    }
}

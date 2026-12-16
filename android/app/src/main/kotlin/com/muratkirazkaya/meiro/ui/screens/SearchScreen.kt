package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import com.muratkirazkaya.meiro.ui.components.blocksTabSwipe
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.AlbumTile
import com.muratkirazkaya.meiro.ui.components.ArtistRow
import com.muratkirazkaya.meiro.ui.components.ArtistRowData
import com.muratkirazkaya.meiro.ui.components.ListRow
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.RecentRow
import com.muratkirazkaya.meiro.ui.components.SearchChipBox
import com.muratkirazkaya.meiro.ui.components.SearchLoadingRow
import com.muratkirazkaya.meiro.ui.components.SearchField
import com.muratkirazkaya.meiro.ui.components.SectionHead
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.SourceLogo
import com.muratkirazkaya.meiro.ui.components.TileData
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The mock's filter chips, in its order. */
enum class SearchChip(val label: String, val key: String) {
    All("Hepsi", "all"), Songs("Şarkılar", "songs"), Artists("Sanatçılar", "artists"), Albums("Albümler", "albums"), Lists("Listeler", "lists"),
}

/**
 * What the search screen shows. Before a search ([results] false) the recent searches; after one the filter and
 * provider chips and the sections the chosen filter shows (a section without rows is left out). [note] is the line the
 * mock's offline state shows over results that came from this device.
 */
data class SearchUi(
    val query: String = "",
    val results: Boolean = false,
    val recent: List<String> = emptyList(),
    val chip: SearchChip = SearchChip.All,
    val ytmOn: Boolean = true,
    val scOn: Boolean = true,
    val note: String? = null,
    val artists: List<ArtistRowData> = emptyList(),
    val songs: List<SongRowData> = emptyList(),
    val albums: List<TileData> = emptyList(),
    val lists: List<ListRowData> = emptyList(),
    /**
     * YouTube Music did not answer but SoundCloud did (or still may): the mock's `error` state. The line under
     * "YouTube Music cevap vermedi"; the block stands in place of the chips, SoundCloud's rows follow it untitled.
     */
    val ytmError: String? = null,
    /** W7: the loading row's text while a provider has not answered (null: nothing is awaited). */
    val loading: String? = null,
    /** W7: the search found nothing (and nothing is awaited): "“q” için sonuç yok". */
    val noResultsFor: String? = null,
    /** W7: YouTube Music's suggestions for the typed text, shown before the first search in place of the recent ones. */
    val suggestions: List<String> = emptyList(),
    /** W7: "Kütüphanende", the user's own lists and tracks that match, on top of the results. */
    val libraryLists: List<ListRowData> = emptyList(),
    val librarySongs: List<SongRowData> = emptyList(),
    /** W7: "Hepsi" cut some artists or tracks off; "Tümü" opens their chip. */
    val moreArtists: Boolean = false,
    val moreSongs: Boolean = false,
) {
    /** No section has a row. */
    val isEmpty get() = artists.isEmpty() && songs.isEmpty() && albums.isEmpty() && lists.isEmpty() && libraryLists.isEmpty() && librarySongs.isEmpty()
}

class SearchActions(
    val onQuery: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onRecent: (String) -> Unit = {},
    val onForget: (String) -> Unit = {},
    val onClearRecent: () -> Unit = {},
    val onChip: (SearchChip) -> Unit = {},
    val onProvider: (Provider) -> Unit = {},
    val onSong: (Int) -> Unit = {},
    /** ⋮ of the track at that place: the track menu. */
    val onSongMore: (Int) -> Unit = {},
    /** The list was scrolled to its end (the next page of a filtered search is asked for). */
    val onEnd: () -> Unit = {},
    /** An artist row and an album tile: they open the artist and the album page. */
    val onArtist: (Int) -> Unit = {},
    val onAlbum: (Int) -> Unit = {},
    /** The MusicBrainz link button of the track, and of the artist, at that place: the link sheet. */
    val onSongLink: (Int) -> Unit = {},
    val onArtistLink: (Int) -> Unit = {},
    /** "Tekrar dene" of the error block: YouTube Music is asked again. */
    val onRetry: () -> Unit = {},
    /** M6h: a YouTube Music list row opens its playlist page (`open-playlist`), its ⋮ the list menu (`listmenu`). */
    val onList: (Int) -> Unit = {},
    val onListMore: (Int) -> Unit = {},
    /** W7: a suggestion under the field: it is searched. */
    val onSuggestion: (String) -> Unit = {},
    /** W7: "Kütüphanende": an own list opens its page (its ⋮ the list menu); an own track plays (its ⋮ the track menu, its badge the link sheet). */
    val onLibraryList: (Int) -> Unit = {},
    val onLibraryListMore: (Int) -> Unit = {},
    val onLibrarySong: (Int) -> Unit = {},
    val onLibrarySongMore: (Int) -> Unit = {},
    val onLibrarySongLink: (Int) -> Unit = {},
)

/**
 * Mock screens `search` and `search-done` (`V.search`): top bar "Ara" with the avatar, the search bar, then either
 * "Son aramalar" or the results: filter chips, provider chips, Sanatçılar, Şarkılar, Albümler (a shelf) and Listeler.
 * A list row opens its playlist page and its ⋮ the list menu (M6h); a track's ⋮ opens the track menu, the link buttons the link sheet.
 */
@Composable
fun SearchScreen(
    ui: SearchUi, playing: Boolean, actions: SearchActions, state: LazyListState = rememberLazyListState(),
    /** Counts up when the Ara tab is tapped while it is open: the field takes the focus and selects its text. */
    focusSignal: Int = 0,
) {
    val c = Meiro.colors
    // A tap on Ara counted up before this screen was composed is not for it (coming back to the tab does not focus the field).
    var handled by remember { androidx.compose.runtime.mutableIntStateOf(focusSignal) }
    val atEnd by remember(state) {
        derivedStateOf { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= state.layoutInfo.totalItemsCount - 2 } == true }
    }
    LaunchedEffect(atEnd, ui.songs.size) { if (atEnd && ui.results) actions.onEnd() }
    // The keyboard goes away once the user has chosen something (a recent search, a suggestion, a result) or drags the list.
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dismiss = { focus.clearFocus(); keyboard?.hide() }
    LaunchedEffect(state) { state.interactionSource.interactions.collect { if (it is DragInteraction.Start) dismiss() } }
    fun <A> kept(f: (A) -> Unit): (A) -> Unit = { a -> dismiss(); f(a) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Ara")
        val offline = com.muratkirazkaya.meiro.ui.components.LocalOffline.current
        LazyColumn(Modifier.fillMaxSize(), state) {
            // The search bar's own 8dp top margin collapses into the banner's 8dp bottom margin (the mock's CSS).
            if (offline) item(key = "banner") { com.muratkirazkaya.meiro.ui.components.OfflineBanner(bottom = 0.dp) }
            item(key = "field") { SearchField(ui.query, actions.onQuery, actions.onSubmit, actions.onClear, focusSignal = if (focusSignal > handled) focusSignal else 0, onFocusHandled = { handled = focusSignal }) }
            if (!ui.results) {
                if (ui.suggestions.isNotEmpty()) {
                    // The mock's `search-suggest`: YouTube Music's suggestions for what is typed, in the recent searches' rows.
                    itemsIndexed(ui.suggestions, key = { _, q -> "g/$q" }, contentType = { _, _ -> RowType.Recent }) { i, q ->
                        RecentRow("suggest${i + 1}", q, { dismiss(); actions.onSuggestion(q) }, icon = MeiroIcons.Search)
                    }
                } else if (ui.recent.isNotEmpty()) {
                    item(key = "recent.head") { SectionHead("Son aramalar", "recent.title", "Temizle", "recent.clearBtn", actions.onClearRecent) }
                    itemsIndexed(ui.recent, key = { _, q -> "r/$q" }, contentType = { _, _ -> RowType.Recent }) { i, q ->
                        RecentRow("recent${i + 1}", q, { dismiss(); actions.onRecent(q) }, { actions.onForget(q) })
                    }
                }
                return@LazyColumn
            }
            if (ui.ytmError != null) {
                // The mock's `V.error`: the block, then SoundCloud's rows without a section title.
                item(key = "ytmError") { com.muratkirazkaya.meiro.ui.components.EmptyState("YouTube Music cevap vermedi", ui.ytmError, "Tekrar dene", onButton = actions.onRetry, error = true) }
                val songKeys = stableKeys(ui.songs, "s/") { it.key }
                itemsIndexed(ui.songs, key = { i, _ -> songKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, s ->
                    SongRow("song${i + 1}", s, playing, { dismiss(); actions.onSong(i) }, modifier = Modifier.animateItem(), onMore = { actions.onSongMore(i) }, onLink = { actions.onSongLink(i) })
                }
                item(key = "end") { Spacer(Modifier.height(24.dp)) }
                return@LazyColumn
            }
            item(key = "chips") {
                LazyRow(Modifier.blocksTabSwipe(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchChip.entries.size) { i ->
                        val f = SearchChip.entries[i]
                        val sel = f == ui.chip
                        SearchChipBox("chip.${f.key}", f.label, sel, { dismiss(); actions.onChip(f) }) {
                            if (sel) MIcon(MeiroIcons.Check, c.onSecondaryContainer, "chip.${f.key}.check", size = 14)
                        }
                    }
                }
            }
            item(key = "providers") {
                LazyRow(Modifier.blocksTabSwipe(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { SearchChipBox("prov.ytm", "YouTube Music", ui.ytmOn, { actions.onProvider(Provider.Ytm) }) { SourceLogo("prov.ytm.logo", Provider.Ytm, false) } }
                    item { SearchChipBox("prov.sc", "SoundCloud", ui.scOn, { actions.onProvider(Provider.Sc) }) { SourceLogo("prov.sc.logo", Provider.Sc, false) } }
                }
            }
            ui.note?.let { n ->
                item(key = "note") {
                    MText(n, MeiroType.Note, c.onSurfaceVariant, "note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp))
                }
            }
            if (ui.libraryLists.isNotEmpty() || ui.librarySongs.isNotEmpty()) {
                // "Kütüphanende": the user's own lists, then own tracks, above what the providers found.
                item(key = "library.head") { SectionHead("Kütüphanende", "library.title") }
                val listKeys = stableKeys(ui.libraryLists, "ll/") { it.id }
                itemsIndexed(ui.libraryLists, key = { i, _ -> listKeys[i] }, contentType = { _, _ -> RowType.List }) { i, l ->
                    ListRow("liblist${i + 1}", l, { dismiss(); actions.onLibraryList(i) }, modifier = Modifier.animateItem(), onMore = { actions.onLibraryListMore(i) })
                }
                val songKeys = stableKeys(ui.librarySongs, "ls/") { it.key }
                itemsIndexed(ui.librarySongs, key = { i, _ -> songKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, s ->
                    SongRow("libsong${i + 1}", s, playing, { dismiss(); actions.onLibrarySong(i) }, modifier = Modifier.animateItem(), onMore = { actions.onLibrarySongMore(i) }, onLink = { actions.onLibrarySongLink(i) })
                }
            }
            if (ui.artists.isNotEmpty()) {
                item(key = "artists.head") { SectionHead("Sanatçılar", "artists.title", "Tümü".takeIf { ui.moreArtists }, "artists.allBtn") { dismiss(); actions.onChip(SearchChip.Artists) } }
                val artistKeys = stableKeys(ui.artists, "a/") { it.key }
                itemsIndexed(ui.artists, key = { i, _ -> artistKeys[i] }, contentType = { _, _ -> RowType.Artist }) { i, a -> ArtistRow("artist${i + 1}", a, { dismiss(); actions.onArtist(i) }, { actions.onArtistLink(i) }) }
            }
            if (ui.songs.isNotEmpty()) {
                // The offline note stands over its rows without a section title, as in the mock's offline state.
                if (ui.note == null) item(key = "songs.head") { SectionHead("Şarkılar", "songs.title", "Tümü".takeIf { ui.moreSongs }, "songs.allBtn") { dismiss(); actions.onChip(SearchChip.Songs) } }
                val songKeys = stableKeys(ui.songs, "s/") { it.key }
                itemsIndexed(ui.songs, key = { i, _ -> songKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, s ->
                    SongRow("song${i + 1}", s, playing, { dismiss(); actions.onSong(i) }, modifier = Modifier.animateItem(), onMore = { actions.onSongMore(i) }, onLink = { actions.onSongLink(i) })
                }
            }
            if (ui.albums.isNotEmpty()) {
                item(key = "albums.head") { SectionHead("Albümler", "albums.title") }
                item(key = "albums") {
                    LazyRow(Modifier.blocksTabSwipe(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val albumKeys = stableKeys(ui.albums, "t/") { it.key }
                        itemsIndexed(ui.albums, key = { i, _ -> albumKeys[i] }, contentType = { _, _ -> RowType.Tile }) { i, t -> AlbumTile("album${i + 1}", t) { dismiss(); actions.onAlbum(i) } }
                    }
                }
            }
            if (ui.lists.isNotEmpty()) {
                item(key = "lists.head") { SectionHead("Listeler", "lists.title") }
                val listKeys = stableKeys(ui.lists, "l/") { it.id }
                itemsIndexed(ui.lists, key = { i, _ -> listKeys[i] }, contentType = { _, _ -> RowType.List }) { i, l ->
                    ListRow("list${i + 1}", l, { dismiss(); actions.onList(i) }, modifier = Modifier.animateItem(), onMore = { actions.onListMore(i) })
                }
            }
            // A provider has not answered: the loading row stays below what has arrived, so arriving rows land above it.
            ui.loading?.let { t -> item(key = "loading") { SearchLoadingRow(t) } }
            // Nothing found and nothing awaited (the mock's `search-empty`).
            ui.noResultsFor?.let { q ->
                item(key = "noresults") { com.muratkirazkaya.meiro.ui.components.EmptyState("\u201C$q\u201D i\u00E7in sonu\u00E7 yok", "Yazımı değiştir ya da başka bir şey ara.", null, icon = MeiroIcons.Search) }
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

package com.muratkirazkaya.meiro.ui

import android.content.Context
import android.content.Intent
import com.muratkirazkaya.meiro.applog.Log
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import com.muratkirazkaya.meiro.ui.components.SheetPresence
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.muratkirazkaya.meiro.AppContainer
import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.playback.PlaybackHost
import com.muratkirazkaya.meiro.ui.components.SnackExtra
import com.muratkirazkaya.meiro.ui.components.SnackUndo
import com.muratkirazkaya.meiro.ui.TrackMenuMapping.toListItem
import com.muratkirazkaya.meiro.ui.screens.AddToSheet
import com.muratkirazkaya.meiro.ui.screens.DeleteListSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuActions
import com.muratkirazkaya.meiro.ui.screens.ListMenuSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.ui.screens.NewListSheet
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.TrackMenuActions
import com.muratkirazkaya.meiro.ui.screens.TrackMenuSheet
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.ui.screens.LinkSheet
import com.muratkirazkaya.meiro.ui.screens.LinkSheetActions
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * What a list ⋮ opened on: one of the user's lists ([listId]), or an album page (copy only). [copyName], [copyCover]
 * and [copyItems] are what "Meiro listesi olarak kopyala" makes a new list of.
 */
data class ListMenuTarget(
    val listId: String?, val ui: ListMenuUi, val copyName: String, val copyCover: String, val copyItems: List<Item>,
    /**
     * M6g: a list of the YouTube Music account opened from the Library's row, whose tracks are not read yet: copy,
     * download and link read them first (`withPageTracks`), then act on them.
     */
    val load: (suspend () -> Pair<String, List<Item>>)? = null,
) {
    companion object {
        fun own(lib: Library) = ListMenuTarget(lib.id, TrackMenuMapping.listMenu(lib), lib.name, lib.cover, lib.items)
    }
}

/** The rename sheet: the list, the name it has, and the name being typed. */
data class Rename(val id: String, val original: String, val typed: String)

/** What the link sheet links: a song (to a MusicBrainz recording), or an artist by name. */
data class LinkTarget(val song: QItem? = null, val artist: String? = null) {
    companion object {
        fun song(item: QItem) = LinkTarget(song = item)
        fun artist(name: String) = LinkTarget(artist = name)
    }
}

/** Opens the track menu, the list menu and the link sheet from any screen (provided by the shell). */
class MenuOpeners(
    val track: (MenuTarget) -> Unit, val list: (ListMenuTarget) -> Unit, val link: (LinkTarget) -> Unit = {}, val sort: (SortTarget) -> Unit = {},
    val libSort: (LibSortTarget) -> Unit = {},
)

/** The Library's order sheet: the order in use, and what a pick does. */
class LibSortTarget(val sort: LibrarySort, val onPick: (LibrarySort) -> Unit)

/** M6h: the playlist page's order sheet: the order shown, and what a pick does. */
class SortTarget(val sort: PlSort, val onPick: (PlSortField) -> Unit)

internal val LocalMenus = staticCompositionLocalOf { MenuOpeners({}, {}) }

/** Which menu sheet is open, at most one of each kind at a time; the shell draws them with [MenuLayer]. */
class MenuState {
    var track by mutableStateOf<MenuTarget?>(null)
    var list by mutableStateOf<ListMenuTarget?>(null)
    var addTo by mutableStateOf<MenuTarget?>(null)
    /** The new-list sheet opened from the add-to sheet: the new list will hold this track. */
    var newFor by mutableStateOf<MenuTarget?>(null)
    var newName by mutableStateOf("")
    /** The rename sheet. */
    var rename by mutableStateOf<Rename?>(null)
    /** The link sheet (`SHEET.link`). */
    var link by mutableStateOf<LinkTarget?>(null)
    /** "Listeyi sil" asks first (`SHEET.dellist`): the list id and its name. */
    var delete by mutableStateOf<Pair<String, String>?>(null)
    /** M6h: the playlist page's order sheet (`SHEET.plsort`). */
    var sort by mutableStateOf<SortTarget?>(null)
    /** The Library's order sheet (`SHEET.libsort`): what it is now, and what a pick does. */
    var libSort by mutableStateOf<LibSortTarget?>(null)

    val open get() = track != null || list != null || addTo != null || newFor != null || rename != null || link != null || delete != null || sort != null || libSort != null

    /** Back closes the sheet on top. */
    fun back() {
        when {
            link != null -> link = null
            sort != null -> sort = null
            libSort != null -> libSort = null
            delete != null -> delete = null
            rename != null -> rename = null
            newFor != null -> newFor = null
            addTo != null -> addTo = null
            track != null -> track = null
            list != null -> list = null
        }
    }
}

/** Where a menu item leads outside the sheets: the artist and album pages, and the full player closing on the way. */
class MenuNav(
    val openArtist: (String) -> Unit, val openAlbum: (String) -> Unit, val closePlayer: () -> Unit, val openList: (String) -> Unit = {},
    /** The YouTube Music sign-in page (the heart's "Giriş"). */
    val openYtmLogin: () -> Unit = {},
)

/**
 * The track menu, the add-to sheet, the new-list sheet a track is added to, the list menu and the rename sheet, over
 * everything else, and the link sheet (M6a). Every item does what the desktop does (`songMenu`, `libraryRow`'s menu,
 * `libraryPickerDialog`); "MusicBrainz'e bağla" opens the link sheet and "Hepsini MusicBrainz'e bağla" auto-links the
 * list's tracks; "İndir" and "Hepsini indir" download (M5), the heart likes on YouTube Music (M6h; nothing signed out);
 * "Bunu önerme" (the desktop has no such feature) does nothing.
 */
@Composable
fun MenuLayer(c: AppContainer, m: MenuState, bars: SystemBars, nav: MenuNav, snack: (String) -> Unit, snackUndo: (String, SnackUndo?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by c.libraries.version.collectAsState()
    val linkVersion by c.linker.version.collectAsState()
    BackHandler(enabled = m.open) { m.back() }

    // A failed action says which one it was and offers to run it again (W8 item 8).
    fun launch(what: String, block: suspend () -> Unit) {
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.i(AppContainer.TAG, "menu: $what failed: $e")
                snackUndo(failedText(what), SnackUndo({ launch(what, block) }, label = "Tekrar dene"))
            }
        }
    }

    SheetPresence(m.track) { t ->
        val libs = remember(version) { c.libraries.list() }
        val item = t.item
        val held = t.listId?.let { id -> libs.firstOrNull { it.id == id }?.items?.firstOrNull { it.activeRef() == (item.provider() to item.key) } }
        val state = remember(version, linkVersion, item) { c.linker.stateOf(item).ifEmpty { held?.state.orEmpty() } }
        val keptVersion by c.downloads.version.collectAsState()
        val kept = remember(keptVersion, item) { c.downloads.has(item) }
        val queue by c.downloader.state.collectAsState()
        val playingKey = PlaybackHost.core.collectAsState().value?.item?.key
        val downloading = remember(queue, item) { c.downloader.percentOf(item) }
        // M6h: the heart is the account's YouTube Music like of the track's video (`like-in`: it toggles and closes the
        // sheet). Signed out, or for a track with no YouTube Music video, it does nothing.
        val likes by c.ytmLikes.state.collectAsState()
        val videoId = item.refFor(com.muratkirazkaya.meiro.data.Source.YTM)
        LaunchedEffect(videoId) { c.ytmLikes.learn(videoId) }
        TrackMenuSheet(
            TrackMenuMapping.menu(t, state).copy(
                downloaded = kept, downloading = downloading,
                canSwitchSource = playingKey == item.key || (t.listId != null && held != null), liked = videoId != null && likes[videoId] == com.muratkirazkaya.meiro.youtube.LikeStatus.Liked), bars,
            TrackMenuActions(
                onDismiss = { m.track = null },
                onLike = { if (likeTrack(c, videoId, item.title, snackUndo, nav.openYtmLogin)) m.track = null },
                onPlayNext = { enqueueWithUndo(ctx, item, true, snackUndo); m.track = null },
                onQueue = { enqueueWithUndo(ctx, item, false, snackUndo); m.track = null },
                onAddTo = { m.track = null; m.addTo = t },
                // "İndir" asks for the track's download (`startDownload`); "İndirildi · kaldır" takes it out (`removeDownloadItem`).
                onDownload = {
                    m.track = null
                    val pct = c.downloader.percentOf(item)
                    if (pct != null) {
                        // On its way: a tap stops it, and "Geri al" asks for it again.
                        c.downloader.batchOf(item)?.let { id -> c.downloader.cancel(id) }?.let { b -> snackUndo("İndirme durduruldu", SnackUndo({ c.downloader.download(b.items, b.name, b.cover) })) }
                    } else if (kept) {
                        // The file goes when the snack closes; "Geri al" before that keeps it.
                        val src = item.provider()
                        if (c.hideDownload(src, item.key)) snackUndo(
                            "“${item.title}” indirilenlerden kaldırıldı",
                            SnackUndo(run = { c.unhideDownload(src, item.key) }, settle = { c.finishRemoveDownload(src, item.key) }),
                        )
                    } else {
                        val target = if (item.thumbnail.isEmpty() && t.albumArt.isNotEmpty()) item.copy(thumbnail = t.albumArt) else item
                        val ask = c.downloader.download(listOf(target), null)
                        snack(if (ask.started > 0) DOWNLOAD_STARTED else "“${item.title}” zaten iniyor")
                    }
                },
                onLink = { m.track = null; m.link = LinkTarget.song(item) },
                onSource = { source(ctx, c, t, held, m, snack, ::launch) },
                onArtist = {
                    m.track = null
                    launch("artist") {
                        val id = TrackMenuMapping.artistPage(item) { c.findArtist(it) }
                        if (id == null) snack("Sanatçı bulunamadı") else { nav.closePlayer(); nav.openArtist(id) }
                    }
                },
                onAlbum = {
                    m.track = null
                    launch("album") {
                        val id = TrackMenuMapping.albumPage(item) { al, ar -> c.findAlbum(al, ar) }
                        if (id == null) snack("Albüm bulunamadı") else { nav.closePlayer(); nav.openAlbum(id) }
                    }
                },
                // "Bunu önerme": never recommended again (the Daily mix and up next lose it now); "Sanatçıyı da" takes the artist too.
                onNoRecommend = {
                    m.track = null
                    launch("dislike") {
                        val gone = c.dislike(item.title, item.artist, wholeArtist = false)
                        snackUndo(
                            "Bir daha önerilmeyecek",
                            SnackUndo(
                                run = { launch("dislike undo") { c.undoDislike(item.title, item.artist, false, gone) } },
                                extra = if (item.artist.isBlank()) null else SnackExtra("Sanatçıyı da") {
                                    launch("dislike") {
                                        val more = c.dislike(item.title, item.artist, wholeArtist = true)
                                        snackUndo("“${item.artist}” bir daha önerilmeyecek", SnackUndo({ launch("dislike undo") { c.undoDislike(item.title, item.artist, true, more); c.undoDislike(item.title, item.artist, false, gone) } }))
                                    }
                                },
                            ),
                        )
                    }
                },
                onShare = {
                    TrackMenuMapping.shareLink(item)?.let { share(ctx, item.title, it) }
                    m.track = null
                },
                // Opened from a queue row: the track leaves the queue, and "Geri al" puts it back where it stood.
                onQueueRemove = {
                    m.track = null
                    PlaybackHost.removeQueueItem(ctx, t.queueIndex, item.queueKey()) { r ->
                        if (r != null) snackUndo("Kuyruktan çıkarıldı", SnackUndo({ PlaybackHost.restoreQueueItem(ctx, r) }))
                    }
                },
                onRemove = {
                    val listId = t.listId
                    val lib = libs.firstOrNull { it.id == listId }
                    m.track = null
                    if (lib != null && held != null) launch("remove") {
                        val taken = c.removeFromList(lib.id, held.key)
                        snackUndo(
                            "“${item.title}” “${lib.name}” listesinden çıkarıldı",
                            SnackUndo({ launch("restore") { c.restoreToList(lib.id, taken) } }),
                        )
                    }
                },
            ),
        )
    }

    SheetPresence(m.addTo) { t ->
        val target = remember(t) { t.item.toListItem(t.albumArt) }
        val ui = remember(version, t) { TrackMenuMapping.addTo(c.libraries.list(), c.engine.settings.dailyMixId, target) }
        AddToSheet(
            ui.lists, bars,
            onDismiss = { m.addTo = null },
            onNew = { m.addTo = null; m.newName = ListNaming.defaultName(ui.lists.map { it.name }); m.newFor = t },
            onPick = { id ->
                m.addTo = null
                val row = ui.lists.firstOrNull { it.id == id }
                val name = row?.name.orEmpty()
                val held = c.libraries.list().firstOrNull { it.id == id }?.let { TrackMenuMapping.heldIn(it, target) }
                if (row?.holds == true && held != null) launch("remove") {
                    // A tap on a list that holds the track takes it out; "Geri al" puts it back where it stood.
                    val taken = c.removeFromList(id, held.key)
                    snackUndo("“${t.item.title}” “$name” listesinden çıkarıldı", SnackUndo({ launch("restore") { c.restoreToList(id, taken) } }))
                } else launch("add") {
                    val added = c.addToList(id, target)
                    if (!added) snack("“${t.item.title}” zaten “$name” listesinde")
                    else {
                        val key = target.key
                        val undoAdd = { launch("remove") { c.removeFromList(id, key) } }
                        // "Değiştir" takes the track out of this list again and asks where it should go.
                        snackUndo("“$name” listesine eklendi", SnackUndo(run = { undoAdd() }, extra = SnackExtra("Değiştir") { undoAdd(); m.addTo = t }))
                    }
                }
            },
            recent = ui.recent, filterable = ui.filterable,
        )
    }

    SheetPresence(m.newFor) { t ->
        val names = remember(version) { c.libraries.list().map { it.name } }
        val check = ListNaming.check(m.newName, names)
        val create = {
            val n = m.newName.trim()
            if (check == ListNaming.Check.Ok) {
                m.newFor = null
                launch("new list") {
                    val id = c.createList(n)
                    c.addToList(id, t.item.toListItem(t.albumArt))
                    snackUndo("“$n” listesine eklendi", SnackUndo({ nav.openList(id) }, label = "Aç"))
                }
            }
        }
        NewListSheet(m.newName, { m.newName = it }, { m.newFor = null }, create, bars, hint = ListNaming.hint(check), enabled = ListNaming.enabled(check))
    }

    SheetPresence(m.list) { l ->
        val keptVersion by c.downloads.version.collectAsState()
        val kept = remember(keptVersion, l) { l.copyItems.filter { c.downloads.has(it.toQItem()) } }
        ListMenuSheet(
            l.ui.copy(allKept = l.copyItems.isNotEmpty() && kept.size == l.copyItems.size), bars,
            ListMenuActions(
                onDismiss = { m.list = null },
                onCopy = {
                    m.list = null
                    if (l.load != null) launch("copy") {
                        snack(LIST_READING)
                        val (cover, items) = l.load.invoke()
                        if (items.isNotEmpty()) {
                            val (id, _) = c.copyAsList(l.copyName, l.copyCover.ifEmpty { cover }, items)
                            snackUndo("“${l.copyName}” Meiro listesi olarak kopyalandı", SnackUndo({ nav.openList(id) }, label = "Aç"))
                        } else snack(COPY_EMPTY)
                    } else if (l.copyItems.isNotEmpty()) launch("copy") {
                        val (id, _) = c.copyAsList(l.copyName, l.copyCover, l.copyItems)
                        snackUndo("“${l.copyName}” Meiro listesi olarak kopyalandı", SnackUndo({ nav.openList(id) }, label = "Aç"))
                    } else snack(COPY_EMPTY)
                },
                onRemoveDownloads = {
                    m.list = null
                    // The files go when the snack closes; "Geri al" before that keeps them all.
                    val hidden = kept.filter { c.hideDownload(it.source, it.key) }
                    if (hidden.isNotEmpty()) snackUndo(
                        "“${l.copyName}” indirilenleri kaldırıldı",
                        SnackUndo(run = { hidden.forEach { c.unhideDownload(it.source, it.key) } }, settle = { hidden.forEach { c.finishRemoveDownload(it.source, it.key) } }),
                    )
                },
                onQueue = {
                    m.list = null
                    // Every track of the list goes to the end of the queue; "Geri al" takes them out again.
                    val adds = mutableListOf<com.muratkirazkaya.meiro.playback.QueueAdd>()
                    val all = l.copyItems.map { it.toQItem() }
                    var left = all.size
                    c.noteQueued(all, playNext = false)
                    all.forEach { q ->
                        PlaybackHost.enqueue(ctx, q, false) { a ->
                            a?.let { adds += it }
                            if (--left == 0) snackUndo("${all.size} şarkı kuyruğun sonuna eklendi", SnackUndo({ adds.reversed().forEach { PlaybackHost.undoEnqueue(ctx, it) } }))
                        }
                    }
                },
                onRename = { m.list = null; l.listId?.let { m.rename = Rename(it, l.copyName, l.copyName) } },
                onDownload = {
                    m.list = null
                    if (l.load != null) launch("download") {
                        snack(LIST_READING)
                        val (cover, items) = l.load.invoke()
                        snack(downloadAll(c, items.map { it.toQItem() }, l.copyName, l.copyCover.ifEmpty { cover }))
                    } else snack(downloadAll(c, l.copyItems.map { it.toQItem() }, l.copyName, l.copyCover))
                },
                onLinkAll = {
                    m.list = null
                    launch("link all") {
                        if (l.load != null) snack(LIST_READING)
                        val items = (l.load?.invoke()?.second ?: l.copyItems).map { it.toQItem() }
                        var asked = 0
                        val n = withContext(Dispatchers.IO) {
                            c.linker.autoLinkAll(items, ignoreRecent = true) { linked, _ -> scope.launch { snack(LinkMapping.allDone(linked, asked)) } }
                        }
                        asked = n
                        snack(if (n == 0) "Bağlanacak parça yok" else "$n parça MusicBrainz'de aranıyor")
                    }
                },
                onDelete = { m.list = null; l.listId?.let { m.delete = it to l.copyName } },
            ),
        )
    }

    SheetPresence(m.delete) { (id, name) ->
        DeleteListSheet(name, bars, onCancel = { m.delete = null }) {
            m.delete = null
            launch("delete") { c.deleteList(id); snack("“$name” silindi") }
        }
    }

    SheetPresence(m.rename) { r ->
        val names = remember(version) { c.libraries.list().map { it.name } }
        val check = ListNaming.check(r.typed, names, r.original)
        val save = {
            val n = r.typed.trim()
            when (check) {
                // Nothing changed: nothing is written and no snack says it was.
                ListNaming.Check.Unchanged -> m.rename = null
                ListNaming.Check.Ok -> {
                    m.rename = null
                    launch("rename") { c.renameList(r.id, n); snack("“$n” olarak yeniden adlandırıldı") }
                }
                else -> {}
            }
        }
        // A late edit from the field (it lets go of its text as the sheet closes) must not open the sheet again.
        NewListSheet(r.typed, { if (m.rename != null) m.rename = r.copy(typed = it) }, { m.rename = null }, save, bars, title = "Yeniden adlandır", action = "Kaydet", note = false,
            hint = ListNaming.hint(check), enabled = ListNaming.enabled(check))
    }

    SheetPresence(m.link) { t -> LinkLayer(c, t, bars, close = { m.link = null }, snack = snack, launch = ::launch) }

    SheetPresence(m.libSort) { t -> com.muratkirazkaya.meiro.ui.screens.LibrarySortSheet(t.sort, bars, onDismiss = { m.libSort = null }) { f -> m.libSort = null; t.onPick(f) } }

    SheetPresence(m.sort) { t -> com.muratkirazkaya.meiro.ui.screens.PlaylistSortSheet(t.sort, bars, onDismiss = { m.sort = null }) { f -> m.sort = null; t.onPick(f) } }
}

/**
 * The link sheet over everything (`linkDialog`): it searches MusicBrainz at once for the song's own names (or the
 * artist's name), again when the keyboard's search key is pressed; the first result is chosen. "Bağla" links the chosen
 * record (a recording also links its first artist), "Hiçbiri: "diğer"" marks the song or artist as one MusicBrainz does
 * not hold; both close the sheet with the mock's snack and go to the server with the next sync.
 */
@Composable
private fun LinkLayer(c: AppContainer, t: LinkTarget, bars: SystemBars, close: () -> Unit, snack: (String) -> Unit, launch: (String, suspend () -> Unit) -> Unit) {
    val initial = remember(t) { LinkMapping.initialQuery(t) }
    var query by remember(t) { mutableStateOf(initial) }
    var asked by remember(t) { mutableStateOf(initial to 0) }
    var found by remember(t) { mutableStateOf<List<com.muratkirazkaya.meiro.musicbrainz.LinkCandidate>?>(null) }
    var failed by remember(t) { mutableStateOf(false) }
    var selected by remember(t) { mutableStateOf(0) }
    LaunchedEffect(t, asked) {
        found = null; failed = false; selected = 0
        val q = asked.first.trim()
        if (q.isEmpty()) { found = emptyList(); return@LaunchedEffect }
        found = try {
            withContext(Dispatchers.IO) {
                withTimeout(com.muratkirazkaya.meiro.musicbrainz.LinkRules.TIMEOUT_MS) {
                    val song = t.song
                    if (song != null) c.linker.searchSong(song, LinkMapping.searchTitle(song, q, initial)) else c.linker.searchArtist(q)
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.i(AppContainer.TAG, "link: search \"$q\" timed out"); failed = true; emptyList()
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.i(AppContainer.TAG, "link: search \"$q\" failed: $e"); failed = true; emptyList()
        }
        Log.i(AppContainer.TAG, "link: search \"$q\" -> ${found?.size} results")
    }
    val shown = found?.take(com.muratkirazkaya.meiro.musicbrainz.LinkRules.RESULTS_SHOWN)
    fun answer(state: String, chosen: com.muratkirazkaya.meiro.musicbrainz.LinkCandidate?, message: String) {
        close()
        launch("link") {
            withContext(Dispatchers.IO) {
                val song = t.song
                if (song != null) c.linker.applySong(song, state, chosen) else c.linker.applyArtist(t.artist.orEmpty(), state, chosen)
            }
            snack(message)
        }
    }
    LinkSheet(
        LinkMapping.ui(t, query, shown, failed, selected), bars,
        LinkSheetActions(
            onClose = close,
            onQuery = { query = it },
            onSearch = { asked = query to asked.second + 1 },
            onSelect = { selected = it },
            onOther = { answer(com.muratkirazkaya.meiro.data.LinkState.OTHER, null, LINK_OTHER_SNACK) },
            onLink = { shown?.getOrNull(selected)?.let { answer(com.muratkirazkaya.meiro.data.LinkState.MATCHED, it, LinkMapping.doneSnack(c.session().signedIn)) } },
        ),
    )
}

/** The mock's snacks after "Bağla" and "Hiçbiri: "diğer"". */
const val LINK_DONE_SNACK = "Bağlandı · bütün cihazlarda görünür"
const val LINK_OTHER_SNACK = "\"Diğer\" olarak işaretlendi"

/** A YouTube Music list is read before it is copied, downloaded or linked. */
const val LIST_READING = "Liste okunuyor…"
const val COPY_EMPTY = "Listede kopyalanacak şarkı yok"

/** The snack a menu action that failed shows (YouTube Music or the store did not answer). */
const val MENU_FAILED = "Olmadı, biraz sonra tekrar dene"

/**
 * "Kaynağı değiştir": the track plays from its other provider from now on. The track playing switches at the place it
 * reached (and the lists holding it follow, as the player's source buttons do); a row of one of the user's lists
 * switches in that list. A track held by one provider only gets the mock's "… bu şarkı bulunamadı" snack. Elsewhere (a
 * search row held by both) there is nothing to keep the choice in, so nothing happens.
 */
private fun source(
    ctx: Context, c: AppContainer, t: MenuTarget, held: Item?, m: MenuState, snack: (String) -> Unit,
    launch: (String, suspend () -> Unit) -> Unit,
) {
    val item = t.item
    val other = TrackMenuMapping.otherSource(item)
    if (other == null) {
        val missing = if (item.provider() == com.muratkirazkaya.meiro.data.Source.YTM) com.muratkirazkaya.meiro.data.Source.SOUNDCLOUD else com.muratkirazkaya.meiro.data.Source.YTM
        m.track = null
        snack("${TrackMenuMapping.sourceName(missing)}'da bu şarkı bulunamadı")
        return
    }
    when {
        PlaybackHost.ui.value?.item?.key == item.key -> {
            m.track = null
            PlaybackHost.switchSource(ctx, other) { old -> launch("source") { c.switchListSource(old, other) } }
        }
        t.listId != null && held != null -> {
            m.track = null
            launch("source") { c.setListSource(t.listId, held.key, other) }
        }
        else -> {}
    }
}

/** "Bağlantıyı paylaş": Android's share sheet with the track's link. */
internal fun share(ctx: Context, title: String, link: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, link)
    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The snack of a menu action that failed: what it was (the [what] names in [MenuLayer.launch]), with "Tekrar dene". */
fun failedText(what: String): String = when (what) {
    "add" -> "Listeye eklenemedi"
    "new list" -> "Liste oluşturulamadı"
    "rename" -> "Yeniden adlandırılamadı"
    "delete" -> "Liste silinemedi"
    "copy" -> "Liste kopyalanamadı"
    "download" -> "İndirme başlatılamadı"
    "link", "link all" -> "MusicBrainz'e bağlanamadı"
    "artist" -> "Sanatçı açılamadı"
    "album" -> "Albüm açılamadı"
    "remove", "restore" -> "Listeden çıkarılamadı"
    "source" -> "Kaynak değiştirilemedi"
    else -> MENU_FAILED
}

/** The snack when the heart is pressed with no YouTube Music account in (its "Giriş" opens the sign-in page). */
const val LIKE_SIGN_IN = "Beğenmek için YouTube Music'e gir"

/**
 * The heart: likes or unlikes [videoId] on YouTube Music. Signed out it says so with a "Giriş" button, and a refused
 * like says which it was with "Tekrar dene". True when the like went out (the menu closes then).
 */
fun likeTrack(c: AppContainer, videoId: String?, title: String, snackUndo: (String, SnackUndo?) -> Unit, signIn: () -> Unit): Boolean {
    if (!c.ytmLikes.signedIn) { snackUndo(LIKE_SIGN_IN, SnackUndo({ signIn() }, label = "Giriş")); return false }
    return c.ytmLikes.toggle(videoId) { like, _ ->
        snackUndo(likeFailed(title, like), SnackUndo({ likeTrack(c, videoId, title, snackUndo, signIn) }, label = "Tekrar dene"))
    }
}

/** M6h: the snack when YouTube refused a like (the desktop's "Could not like “title”"; the mock has none). */
internal fun likeFailed(title: String, like: Boolean) = if (like) "“$title” YouTube Music'te beğenilemedi" else "“$title” beğenisi YouTube Music'te geri alınamadı"

/** M6h: an album's or a playlist's YouTube Music page (`youtube.BrowseURL`: the desktop's "Copy link"). */
internal fun browseUrl(browseId: String): String {
    // Go's `url.PathEscape`: unreserved characters and the path's own sub-delimiters stay, every other byte is %XX.
    val keep = "-._~$&+,:;=@"
    val out = StringBuilder("https://music.youtube.com/browse/")
    for (b in browseId.toByteArray(Charsets.UTF_8)) {
        val c = b.toInt() and 0xFF
        if (c < 0x80 && (c.toChar().isLetterOrDigit() || c.toChar() in keep)) out.append(c.toChar()) else out.append("%%%02X".format(c))
    }
    return out.toString()
}

/**
 * "Sıradaki olarak çal" and "Kuyruğa ekle" (the track menu and the row swipe): adds the track and shows the mock's snack
 * with "Geri al", which takes exactly that entry out again. With nothing playing the track starts to play on its own,
 * and there is nothing to take back: the snack keeps "Tamam".
 */
fun enqueueWithUndo(ctx: Context, item: QItem, playNext: Boolean, show: (String, SnackUndo?) -> Unit) {
    (ctx.applicationContext as? com.muratkirazkaya.meiro.MeiroApplication)?.containerNow()?.noteQueued(listOf(item), playNext)
    PlaybackHost.enqueue(ctx, item, playNext) { add ->
        show(
            if (playNext) "Sıradaki olarak eklendi" else "Kuyruğun sonuna eklendi",
            add?.let { a -> SnackUndo({ PlaybackHost.undoEnqueue(ctx, a) }) },
        )
    }
}

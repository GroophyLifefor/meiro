package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.a11y
import com.muratkirazkaya.meiro.ui.components.blockTouches
import androidx.compose.ui.semantics.Role
import com.muratkirazkaya.meiro.ui.TrackMenuMapping
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.muratkirazkaya.meiro.ui.components.LocalSheetProgress
import com.muratkirazkaya.meiro.ui.components.sheetScrim
import com.muratkirazkaya.meiro.ui.components.sheetSlide
import com.muratkirazkaya.meiro.ui.components.sheetDrag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.Cover
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.IconButton
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SourceLogo
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.components.pressClickable
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.icons.MeiroLogos
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * What the track menu (`SHEET.menu`) shows for one track: its cover, title and artist, the MusicBrainz state on the
 * right of "MusicBrainz'e bağla" ("eşleşti", "diğer" or "unknown", the mock's words), the providers it is held by (the
 * logos right of "Kaynağı değiştir"), whether it is downloaded ("İndirildi · kaldır" in place of "İndir"), whether it
 * names an album ("Albüme git" is shown only then, as in the mock) and whether the menu was opened from a row of one of
 * the user's lists ("Listeden çıkar", which the mock does not have).
 */
data class TrackMenuUi(
    val title: String,
    val artist: String,
    val cover: CoverSpec,
    val link: String = "unknown",
    val sources: List<Provider> = listOf(Provider.Ytm),
    val downloaded: Boolean = false,
    val album: Boolean = false,
    val inList: Boolean = false,
    /** M6h: the account likes the track on YouTube Music (the filled heart). */
    val liked: Boolean = false,
    /** Opened from a row of the queue (not the track playing): "Kuyruktan çıkar" takes it out of the queue (the mock's `st.menuQ`). */
    val inQueue: Boolean = false,
    /** "Kaynağı değiştir" works only for the track playing and for a row of one of the user's lists; elsewhere it is left out. */
    val canSwitchSource: Boolean = true,
    /** The track is on its way: how far it is, in percent. "İniyor · %NN" in place of "İndir"; a tap stops it. */
    val downloading: Int? = null,
)

class TrackMenuActions(
    val onDismiss: () -> Unit = {},
    val onLike: () -> Unit = {},
    val onPlayNext: () -> Unit = {},
    val onQueue: () -> Unit = {},
    val onAddTo: () -> Unit = {},
    val onDownload: () -> Unit = {},
    val onLink: () -> Unit = {},
    val onSource: () -> Unit = {},
    val onArtist: () -> Unit = {},
    val onAlbum: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onNoRecommend: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onQueueRemove: () -> Unit = {},
)

/**
 * The mock's bottom sheet frame (`.scrim` + `.sheet`): the scrim (a tap closes), the sheet in surface-container-low with
 * 28dp top corners, at most 88% of the screen high ([tall]: always 88%, the mock's `.sheet.tall`), the handle, and
 * [content]. [p] prefixes the inventory keys.
 */
@Composable
fun MenuSheetFrame(p: String, bars: SystemBars, onDismiss: () -> Unit, tall: Boolean = false, scrimKey: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Meiro.colors
    val prog = LocalSheetProgress.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A short sheet leaves the scrim's middle in view, so the mock lists it ([scrimKey]); a tall one covers it.
        Box(Modifier.fillMaxSize().sheetScrim(prog).then(if (scrimKey) Modifier.inv("$p.scrim", bg = c.scrim) else Modifier).background(c.scrim).a11y("Kapat", Role.Button).clickableNoIndication(onDismiss))
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (tall) Modifier.height(maxHeight * 0.88f) else Modifier.heightIn(max = maxHeight * 0.88f))
                .sheetSlide(prog).sheetDrag(prog, onDismiss)
                .inv("$p.sheet", bg = c.surfaceContainerLow, radiusDp = 28f).clip(shape).background(c.surfaceContainerLow)
                .blockTouches().padding(bottom = maxOf(20.dp, bars.bottom)),
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 8.dp).size(width = 32.dp, height = 4.dp)
                    .inv("$p.handle", bg = c.outline, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.outline),
            )
            content()
        }
    }
}

/** The mock's `.sheet .div`: a 1dp outline-variant line with 4dp above and below. */
@Composable
fun SheetDivider(key: String) {
    val c = Meiro.colors
    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).inv(key, bg = c.outlineVariant).background(c.outlineVariant))
}

/** The mock's `.shead` with an `h3` title, and the close button when [onClose] is set. */
@Composable
fun SheetTitleHead(p: String, title: String, onClose: (() -> Unit)? = null) {
    val c = Meiro.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        MText(title, MeiroType.SheetTitle, c.onSurface, "$p.title", Modifier.weight(1f))
        if (onClose != null) IconButton("$p.closeBtn", "$p.close.icon", MeiroIcons.Close, c.onSurfaceVariant, onClose)
    }
}

/**
 * The mock's `.mi`: 52dp, 20dp sides, the 24dp glyph and the 15px label 16dp apart, an optional right part (`.r`,
 * pushed to the end); [warn] draws it in the error colour (`.mi.warn`).
 */
@Composable
fun MenuItem(
    key: String, icon: ImageVector, label: String, onClick: () -> Unit, warn: Boolean = false,
    right: (@Composable () -> Unit)? = null,
) {
    val c = Meiro.colors
    val fg = if (warn) c.error else c.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).inv(key).pressClickable(Meiro.colors.surfaceContainerHigh, onClick = onClick).padding(horizontal = 20.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        MIcon(icon, if (warn) c.error else c.onSurfaceVariant, "$key.icon")
        MText(label, MeiroType.MenuItem, fg, "$key.label", Modifier.weight(1f), maxLines = 1)
        right?.invoke()
    }
}

/**
 * The track menu (`SHEET.menu`), the same for every track ⋮ (rows of every list, the full player's ⋮): the head (cover,
 * title, artist, the heart), then "Sıradaki olarak çal", "Kuyruğa ekle", "Listeye ekle", "İndir", "MusicBrainz'e bağla",
 * "Kaynağı değiştir"; a line; "Sanatçıya git", "Albüme git" (when the track names an album), "Bağlantıyı paylaş",
 * "Bunu önerme". Opened from a row of one of the user's lists it also offers "Listeden çıkar" last (not in the mock).
 */
@Composable
fun TrackMenuSheet(ui: TrackMenuUi, bars: SystemBars, actions: TrackMenuActions = TrackMenuActions()) {
    val c = Meiro.colors
    MenuSheetFrame("menu", bars, actions.onDismiss) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Cover(ui.cover, 8.dp, "menu.head.cover", Modifier.size(48.dp))
            Column(Modifier.weight(1f)) {
                MText(ui.title, MeiroType.SheetHeadTitle, c.onSurface, "menu.head.title", Modifier.fillMaxWidth(), maxLines = 1)
                MText(ui.artist, MeiroType.SheetHeadSub, c.onSurfaceVariant, "menu.head.artist")
            }
            IconButton("menu.likeBtn", "menu.like.icon", if (ui.liked) MeiroIcons.Heartf else MeiroIcons.Heart, c.onSurfaceVariant, actions.onLike, state = if (ui.liked) "Beğenildi" else "Beğenilmedi")
        }
        SheetDivider("menu.div1")
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (ui.inQueue) MenuItem("menu.qremove", MeiroIcons.Close, "Kuyruktan çıkar", actions.onQueueRemove)
            MenuItem("menu.next", MeiroIcons.Playnext, "Sıradaki olarak çal", actions.onPlayNext)
            MenuItem("menu.queue", MeiroIcons.Queue, "Kuyruğa ekle", actions.onQueue)
            MenuItem("menu.addto", MeiroIcons.Add, "Listeye ekle", actions.onAddTo)
            MenuItem(
                "menu.download", if (ui.downloading != null) MeiroIcons.Close else if (ui.downloaded) MeiroIcons.Done else MeiroIcons.Download,
                if (ui.downloading != null) "İniyor · %${ui.downloading}" else if (ui.downloaded) "İndirildi · kaldır" else "İndir", actions.onDownload,
            )
            MenuItem("menu.link", MeiroIcons.Link, "MusicBrainz'e bağla", actions.onLink) {
                MText(ui.link, MeiroType.MenuRight, c.onSurfaceVariant, "menu.link.state", maxLines = 1)
            }
            if (ui.canSwitchSource) MenuItem("menu.source", MeiroIcons.Sync, "Kaynağı değiştir", actions.onSource) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (s in ui.sources) SourceLogo24("menu.source.${s.name.lowercase()}", s)
                }
            }
            SheetDivider("menu.div2")
            MenuItem("menu.artist", MeiroIcons.Person, "Sanatçıya git", actions.onArtist)
            if (ui.album) MenuItem("menu.album", MeiroIcons.Album, "Albüme git", actions.onAlbum)
            MenuItem("menu.share", MeiroIcons.Share, "Bağlantıyı paylaş", actions.onShare)
            MenuItem("menu.noRec", MeiroIcons.Close, "Bunu önerme", actions.onNoRecommend, warn = true)
            if (ui.inList) MenuItem("menu.remove", MeiroIcons.Del, "Listeden çıkar", actions.onRemove, warn = true)
        }
    }
}

/** A source logo at the `.mi svg` size (24dp): the mock's rule for the menu's glyphs reaches the logos too. */
@Composable
private fun SourceLogo24(key: String, source: Provider) {
    val icon = when (source) { Provider.Ytm -> MeiroLogos.Ytm; Provider.Sc -> MeiroLogos.Sc; Provider.Meiro -> MeiroLogos.Meiro }
    androidx.compose.foundation.Image(icon, null, Modifier.size(24.dp).inv(key))
}

/**
 * The list menu (`SHEET.listmenu`) for a Meiro list or an album: "Liste", a line, "Meiro listesi olarak kopyala",
 * "Hepsini indir", "Yeniden adlandır", "Hepsini MusicBrainz'e bağla" (with "N unknown" on the right), "Listeyi sil".
 * An album (not the user's own list) cannot be renamed or deleted, so [own] false leaves those two out.
 */
/** [unknown] is how many tracks have no link yet; null for a YouTube Music list that is not read (its tracks are not known yet). */
data class ListMenuUi(
    val unknown: Int?, val own: Boolean,
    /** The Daily mix's menu: copy, download, add to the queue; nothing else. */ val mix: Boolean = false,
    /** Every track of the list is downloaded: "İndirilenleri kaldır" is offered. */
    val allKept: Boolean = false,
    /** The name over a mix's menu: "Daily mix", or a server mix's own ("Daily Mix 2"). */
    val mixName: String = "Daily mix",
)

class ListMenuActions(
    val onDismiss: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onDownload: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onLinkAll: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** The Daily mix's "Kuyruğa ekle": all its tracks go to the end of the queue. */
    val onQueue: () -> Unit = {},
    /** "İndirilenleri kaldır": the list's downloaded tracks go (with "Geri al"). */
    val onRemoveDownloads: () -> Unit = {},
)

@Composable
fun ListMenuSheet(ui: ListMenuUi, bars: SystemBars, actions: ListMenuActions = ListMenuActions()) {
    val c = Meiro.colors
    MenuSheetFrame("lmenu", bars, actions.onDismiss, scrimKey = true) {
        SheetTitleHead("lmenu", if (ui.mix) ui.mixName else "Liste")
        SheetDivider("lmenu.div")
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            MenuItem("lmenu.copy", MeiroIcons.Copy, "Meiro listesi olarak kopyala", actions.onCopy)
            MenuItem("lmenu.download", MeiroIcons.Download, "Hepsini indir", actions.onDownload)
            if (ui.allKept) MenuItem("lmenu.removeDownloads", MeiroIcons.Done, "İndirilenleri kaldır", actions.onRemoveDownloads)
            if (ui.mix) { MenuItem("lmenu.queue", MeiroIcons.Queue, "Kuyruğa ekle", actions.onQueue); return@Column }
            if (ui.own) MenuItem("lmenu.rename", MeiroIcons.Edit, "Yeniden adlandır", actions.onRename)
            MenuItem("lmenu.link", MeiroIcons.Link, "Hepsini MusicBrainz'e bağla", actions.onLinkAll) {
                if (ui.unknown != null) MText("${ui.unknown} ${TrackMenuMapping.UNLINKED}", MeiroType.MenuRight, c.onSurfaceVariant, "lmenu.link.state", maxLines = 1)
            }
            if (ui.own) MenuItem("lmenu.delete", MeiroIcons.Del, "Listeyi sil", actions.onDelete, warn = true)
        }
    }
}

/**
 * The add-to sheet (`SHEET.addto`; as tall as its content, 88% at most): "Listeye ekle" with the close button, "Yeni
 * liste", a line, a filter field when there are [filterable] many lists, "Son kullanılan" with the lists a track went to
 * last (once there are any), and the user's lists (cover, name, the Meiro logo and "N parça"). A list that holds the track
 * has a check; a tap on a list adds the track to it, or takes it out when the list holds it.
 */
@Composable
fun AddToSheet(
    lists: List<ListRowData>, bars: SystemBars, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (String) -> Unit,
    recent: List<ListRowData> = emptyList(), filterable: Boolean = false,
) {
    val c = Meiro.colors
    var filter by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val q = com.muratkirazkaya.meiro.data.Match.normalize(filter)
    val shown = if (q.isEmpty()) lists else lists.filter { com.muratkirazkaya.meiro.data.Match.normalize(it.name).contains(q) }
    MenuSheetFrame("addto", bars, onDismiss, scrimKey = true) {
        SheetTitleHead("addto", "Listeye ekle", onDismiss)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            item("new") {
                MenuItem("addto.new", MeiroIcons.Add, "Yeni liste", onNew)
                SheetDivider("addto.div")
            }
            if (filterable) item("filter") {
                com.muratkirazkaya.meiro.ui.components.SearchField(
                    filter, { filter = it }, {}, { filter = "" }, Modifier.padding(horizontal = 0.dp),
                    placeholder = "Listelerde ara", keyPrefix = "addto.filter",
                )
            }
            if (recent.isNotEmpty() && q.isEmpty()) {
                item("recent.h") { AddToGroup("addto.recent", "Son kullanılan") }
                items(recent.size, key = { "r:" + recent[it].id }) { i -> AddToRow("addto.recent${i + 1}", recent[i], onPick) }
                item("all.h") { AddToGroup("addto.all", "Tüm listeler") }
            }
            items(shown.size, key = { shown[it].id }) { i -> AddToRow("addto.row${i + 1}", shown[i], onPick) }
        }
    }
}

@Composable
private fun AddToGroup(p: String, title: String) {
    MText(title, MeiroType.SettingsGroup, Meiro.colors.primary, "$p.label", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp), maxLines = 1)
}

@Composable
private fun AddToRow(p: String, l: ListRowData, onPick: (String) -> Unit) {
    val c = Meiro.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickableNoIndication { onPick(l.id) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Cover(l.cover, 8.dp, "$p.cover", Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            MText(l.name, MeiroType.ListTitle, c.onSurface, "$p.title", Modifier.fillMaxWidth(), maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceLogo("$p.logo", l.logo, false)
                MText(l.meta, MeiroType.ListMeta, c.onSurfaceVariant, "$p.meta", Modifier.weight(1f, fill = false), maxLines = 1)
            }
        }
        if (l.holds) Box(Modifier.size(48.dp), Alignment.Center) { MIcon(MeiroIcons.Check, c.primary, "$p.check") }
    }
}

/**
 * The mock's `SHEET.dellist`, opened by "Listeyi sil": the title, the note naming the list ("… Meiro'dan silinir, bu
 * geri alınamaz.", the desktop's dialog in Turkish) and the "İptal" / "Sil" buttons. Deleting reaches every device at
 * the next sync and cannot be undone, so the list menu asks here first, as the desktop does.
 */
@Composable
fun DeleteListSheet(name: String, bars: SystemBars, onCancel: () -> Unit, onDelete: () -> Unit) =
    ConfirmSheet("dellist", "Listeyi sil", "“$name” Meiro'dan silinir, bu geri alınamaz.", "Sil", bars, onCancel, onDelete)

/**
 * A question before something that cannot be undone (the mock's `SHEET.dellist` and `SHEET.clearhist`): the title, the
 * note saying what goes, and "İptal" / [confirm] in the error colour (`.btn.filled.danger`). [p] prefixes the inventory keys.
 */
@Composable
fun ConfirmSheet(p: String, title: String, note: String, confirm: String, bars: SystemBars, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val c = Meiro.colors
    MenuSheetFrame(p, bars, onCancel, scrimKey = true) {
        SheetTitleHead(p, title)
        MText(
            note, MeiroType.Note, c.onSurfaceVariant,
            "$p.note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.heightIn(min = 40.dp).inv("$p.cancel", radiusDp = 20f).clip(RoundedCornerShape(20.dp))
                    .clickableNoIndication(Role.Button, onCancel).padding(horizontal = 12.dp),
                Alignment.Center,
            ) { MText("İptal", MeiroType.ButtonLabel, c.primary, "$p.cancel.label", maxLines = 1) }
            Box(
                Modifier.heightIn(min = 40.dp).inv("$p.delete", bg = c.error, radiusDp = 20f).clip(RoundedCornerShape(20.dp))
                    .background(c.error).clickableNoIndication(Role.Button, onConfirm).padding(horizontal = 20.dp),
                Alignment.Center,
            ) { MText(confirm, MeiroType.ButtonLabel, c.surface, "$p.delete.label", maxLines = 1) }
        }
    }
}

/** The Library's order (`SHEET.libsort`): "Sırala", a line, the three orders (the one in use with a check) and the note. */
@Composable
fun LibrarySortSheet(sort: com.muratkirazkaya.meiro.ui.LibrarySort, bars: SystemBars, onDismiss: () -> Unit, onPick: (com.muratkirazkaya.meiro.ui.LibrarySort) -> Unit) {
    val c = Meiro.colors
    MenuSheetFrame("libsort", bars, onDismiss, scrimKey = true) {
        SheetTitleHead("libsort", "Sırala")
        SheetDivider("libsort.div")
        for (f in com.muratkirazkaya.meiro.ui.LibrarySort.entries) {
            val key = "libsort." + f.name.lowercase()
            val icon = when (f) {
                com.muratkirazkaya.meiro.ui.LibrarySort.Recent -> MeiroIcons.History
                com.muratkirazkaya.meiro.ui.LibrarySort.Added -> MeiroIcons.Add
                com.muratkirazkaya.meiro.ui.LibrarySort.Name -> MeiroIcons.Lines
            }
            MenuItem(key, icon, f.label, { onPick(f) }, right = if (sort != f) null else { { MIcon(MeiroIcons.Check, c.onSurfaceVariant, "$key.check") } })
        }
        MText("Seçtiğin sıra bu telefonda hatırlanır.", MeiroType.Note, c.onSurfaceVariant, "libsort.note", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
    }
}

/**
 * M6h, the playlist page's order (`SHEET.plsort`): "Sırala", a line, "Ekleme sırası", "Ad", "Sanatçı", "Süre" (the
 * chosen one with "artan"/"azalan" and a check on the right), and the note. A tap picks the order and closes the sheet.
 */
@Composable
fun PlaylistSortSheet(sort: com.muratkirazkaya.meiro.ui.PlSort, bars: SystemBars, onDismiss: () -> Unit, onPick: (com.muratkirazkaya.meiro.ui.PlSortField) -> Unit) {
    val c = Meiro.colors
    MenuSheetFrame("plsort", bars, onDismiss, scrimKey = true) {
        SheetTitleHead("plsort", "Sırala")
        SheetDivider("plsort.div")
        for (f in com.muratkirazkaya.meiro.ui.PlSortField.entries) {
            val key = "plsort." + when (f) {
                com.muratkirazkaya.meiro.ui.PlSortField.Original -> "added"
                com.muratkirazkaya.meiro.ui.PlSortField.Title -> "name"
                com.muratkirazkaya.meiro.ui.PlSortField.Artist -> "artist"
                com.muratkirazkaya.meiro.ui.PlSortField.Duration -> "length"
            }
            val icon = when (f) {
                com.muratkirazkaya.meiro.ui.PlSortField.Original -> MeiroIcons.Add
                com.muratkirazkaya.meiro.ui.PlSortField.Title -> MeiroIcons.Lines
                com.muratkirazkaya.meiro.ui.PlSortField.Artist -> MeiroIcons.Person
                com.muratkirazkaya.meiro.ui.PlSortField.Duration -> MeiroIcons.History
            }
            MenuItem(key, icon, f.label, { onPick(f) }, right = if (sort.field != f) null else {
                {
                    Row(Modifier.inv("$key.r"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        MText(if (sort.desc) "azalan" else "artan", MeiroType.MenuRight, c.onSurfaceVariant, "$key.dir", maxLines = 1)
                        MIcon(MeiroIcons.Check, c.onSurfaceVariant, "$key.check")
                    }
                }
            })
        }
        MText("Seçili sıraya yeniden dokununca ters çevrilir.", MeiroType.Note, c.onSurfaceVariant, "plsort.note", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
    }
}

package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.RowType
import com.muratkirazkaya.meiro.ui.components.stableKeys
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.muratkirazkaya.meiro.ui.components.HeroSeed
import com.muratkirazkaya.meiro.ui.components.heroTitleAlpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.DetailHero
import com.muratkirazkaya.meiro.ui.components.EmptyState
import com.muratkirazkaya.meiro.ui.components.HeroPlayButton
import com.muratkirazkaya.meiro.ui.components.IconButton
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** What the album page shows (`V.album`): [kind] is "Albüm · artist · year · N parça", [nums] the track numbers. */
data class AlbumUi(
    val title: String,
    val cover: CoverSpec,
    val kind: String,
    val rows: List<SongRowData>,
    val nums: List<String>,
    /** The album's artist, a line under the title ("" when the page names none) and the browse id a tap on it opens ("" when it links none). */
    val artist: String = "",
    val artistId: String = "",
)

/** The mock's note under an album's tracks. */
const val ALBUM_NOTE = "Albüm şarkılarında kapak yoksa albüm kapağı kullanılır. Kapaklar telefonda önbelleğe alınır."

class DetailActions(
    val onBack: () -> Unit = {},
    val onPlay: () -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onRow: (Int) -> Unit = {},
    /** Album: "Meiro listesi olarak kopyala". */
    val onCopy: () -> Unit = {},
    /** Artist: an album tile of the "Albümler" shelf, and an artist of "Benzer sanatçılar". */
    val onAlbum: (Int) -> Unit = {},
    val onArtist: (Int) -> Unit = {},
    val onRetry: () -> Unit = {},
    /** ⋮ of the track at that place: the track menu. */
    val onMore: (Int) -> Unit = {},
    /** ⋮ in the top bar: the list menu (album; the mix page's ⋮ opens nothing in the mock). */
    val onListMenu: () -> Unit = {},
    /** The link button of the track at that place: the link sheet. */
    val onLink: (Int) -> Unit = {},
    /** Artist: "Bağı değiştir", the artist's link sheet. */
    val onArtistLink: () -> Unit = {},
    /** Album and Daily mix: the hero's download button ("Hepsini indir" for the page's tracks). */
    val onDownload: () -> Unit = {},
    /** Daily mix: the hero's settings button (the settings screen, where the recommendations are). */
    val onSettings: () -> Unit = {},
    /** M6h, album: the hero's share button (Android's share sheet with the album's YouTube Music link). */
    val onShare: () -> Unit = {},
    /** Album: the artist line under the title opens the artist's page. */
    val onBy: () -> Unit = {},
    /** Artist: "Tümü" of "Popüler" opens the list of all the artist's popular songs; a tile of "Single ve EP'ler" opens its album. */
    val onAll: () -> Unit = {},
    val onSingle: (Int) -> Unit = {},
)

/**
 * Mock screen `album`: top bar (back and ⋮), the hero (cover, name, YouTube Music logo and kind line; download,
 * shuffle, play, "Meiro listesi olarak kopyala", share), the tracks with their numbers, and the note. Every control works
 * (share: Android's share sheet with the album's link, M6h; ⋮ opens the list menu, a track's ⋮ the track menu, its link button the link sheet). [ui] null: the page is loading (only the top bar);
 * [error] set: YouTube Music did not answer (the mock's `error` block with "Tekrar dene").
 */
@Composable
fun AlbumScreen(
    ui: AlbumUi?,
    playing: Boolean,
    actions: DetailActions,
    error: String? = null,
    state: LazyListState = rememberLazyListState(),
    /** This page is the list the queue plays from, and it plays: the hero button shows pause. */
    heroPlaying: Boolean = false,
    /** What the tile that opened the page showed: the hero is drawn from it, over skeleton rows, while the page is read. */
    seed: HeroSeed? = null,
    errorTitle: String = "YouTube Music cevap vermedi",
    errorOffline: Boolean = false,
) {
    val c = Meiro.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        TopBar(ui?.title.orEmpty(), onBack = actions.onBack, avatar = false, titleAlpha = remember(state, density) { state.heroTitleAlpha(density) }) {
            if (ui != null) IconButton("topbar.moreBtn", "topbar.more.icon", MeiroIcons.More, c.onSurfaceVariant, actions.onListMenu)
        }
        if (ui == null) {
            DetailPending(seed, error, errorTitle, errorOffline, actions.onRetry)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state) {
            item {
                DetailHero(ui.cover, ui.title, ui.kind, Provider.Ytm, by = ui.artist.ifEmpty { null }, onBy = actions.onBy) {
                    IconButton("hero.downloadBtn", "hero.download.icon", MeiroIcons.Download, c.onSurfaceVariant, actions.onDownload)
                    IconButton("hero.shuffleBtn", "hero.shuffle.icon", MeiroIcons.Shuffle, c.onSurfaceVariant, actions.onShuffle)
                    HeroPlayButton(actions.onPlay, playing = heroPlaying)
                    IconButton("hero.copyBtn", "hero.copy.icon", MeiroIcons.Copy, c.onSurfaceVariant, actions.onCopy)
                    IconButton("hero.shareBtn", "hero.share.icon", MeiroIcons.Share, c.onSurfaceVariant, actions.onShare)
                }
            }
            val rowKeys = stableKeys(ui.rows) { it.key }
            itemsIndexed(ui.rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, r ->
                SongRow("song${i + 1}", r, playing, { actions.onRow(i) }, modifier = Modifier.animateItem(), num = ui.nums.getOrElse(i) { "${i + 1}" }, onMore = { actions.onMore(i) }, onLink = { actions.onLink(i) })
            }
            item {
                MText(ALBUM_NOTE, MeiroType.Note, c.onSurfaceVariant, "note", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

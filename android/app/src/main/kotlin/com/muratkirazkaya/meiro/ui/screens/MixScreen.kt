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
import com.muratkirazkaya.meiro.ui.components.HeroPlayButton
import com.muratkirazkaya.meiro.ui.components.IconButton
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.MixBrush
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * What the Daily mix page shows (`V.mix`). [kind] is "Bugün için · N parça · her sabah yenilenir"; each row carries its
 * reason. A Daily Mix the server made (`V.mix` with `st.mixPage`) has its own [title] ("Daily Mix 1"), its artists in
 * [kind] and its own [note].
 */
data class MixPageUi(
    val kind: String,
    val rows: List<SongRowData>,
    val title: String = "Daily mix",
    val note: String = MIX_NOTE,
)

/** The mock's note over the mix's tracks. */
const val MIX_NOTE = "Neden önerildiği her şarkının altında. Bir şarkıyı beğenmezsen ⋮ → \"Bunu önerme\"."

/** The note over the tracks of a Daily Mix the server made: it makes them, the same on every device. */
const val SERVER_MIX_NOTE = "Neden önerildiği her şarkının altında. Meiro sunucusu her gün yeniden yapar, her cihazda aynı."

/** The notes over the tracks of the server's other lists, each saying when it makes it again (the mock's `SLIST`). */
const val DAYLIST_NOTE = "Neden önerildiği her şarkının altında. Meiro sunucusu günde dört kez, günün saatine göre yeniden yapar, her cihazda aynı."
const val DISCOVER_NOTE = "Neden önerildiği her şarkının altında. Meiro sunucusu her pazartesi yeniden yapar, her cihazda aynı."
const val RADAR_NOTE = "Neden önerildiği her şarkının altında. Meiro sunucusu her cuma yeniden yapar, her cihazda aynı."

/** The mix page's cover: the mix's own gradient, not a picture (the mock's `.big` with the `.mix` background). */
val MixCover = CoverSpec(brush = MixBrush)

/**
 * Mock screen `mix`: top bar (back and ⋮; no avatar), the hero (the mix's gradient, "Daily mix", Meiro logo and kind
 * line; download, shuffle, play, settings, share), the note, and the tracks, each with why it was recommended under its
 * meta. Download plays the downloads, settings opens the settings; share sends the track list as text, the top bar's ⋮ opens the mix's menu; a track's ⋮ opens the track menu, its link button the link sheet.
 */
@Composable
fun MixScreen(
    ui: MixPageUi?,
    playing: Boolean,
    actions: DetailActions,
    state: LazyListState = rememberLazyListState(),
    /** This page is the list the queue plays from, and it plays: the hero button shows pause. */
    heroPlaying: Boolean = false,
    /** The kind line the page can say before its rows are mapped (the page is mapped off the main thread). */
    pendingKind: String = "",
    /** The name the page can say before then ("Daily mix", or a server mix's "Daily Mix 2"). */
    pendingTitle: String = "Daily mix",
) {
    val c = Meiro.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        TopBar(ui?.title.orEmpty(), onBack = actions.onBack, avatar = false, titleAlpha = remember(state, density) { state.heroTitleAlpha(density) }) {
            if (ui != null) IconButton("topbar.moreBtn", "topbar.more.icon", MeiroIcons.More, c.onSurfaceVariant, actions.onListMenu)
        }
        if (ui == null) {
            DetailPending(HeroSeed(pendingTitle, MixCover, pendingKind, logo = Provider.Meiro), null, "", false, {})
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state) {
            item(key = "hero") {
                DetailHero(MixCover, ui.title, ui.kind, Provider.Meiro) {
                    IconButton("hero.downloadBtn", "hero.download.icon", MeiroIcons.Download, c.onSurfaceVariant, actions.onDownload)
                    IconButton("hero.shuffleBtn", "hero.shuffle.icon", MeiroIcons.Shuffle, c.onSurfaceVariant, actions.onShuffle)
                    HeroPlayButton(actions.onPlay, playing = heroPlaying)
                    IconButton("hero.settingsBtn", "hero.settings.icon", MeiroIcons.Settings, c.onSurfaceVariant, actions.onSettings)
                    IconButton("hero.shareBtn", "hero.share.icon", MeiroIcons.Share, c.onSurfaceVariant, actions.onShare)
                }
            }
            item(key = "note") {
                // `.note` (6dp 16dp margins) with the page's own margin-bottom of 8px.
                MText(ui.note, MeiroType.Note, c.onSurfaceVariant, "note", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp))
            }
            val rowKeys = stableKeys(ui.rows) { it.key }
            itemsIndexed(ui.rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> RowType.Song }) { i, r ->
                SongRow("song${i + 1}", r, playing, { actions.onRow(i) }, modifier = Modifier.animateItem(), onMore = { actions.onMore(i) }, onLink = { actions.onLink(i) })
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

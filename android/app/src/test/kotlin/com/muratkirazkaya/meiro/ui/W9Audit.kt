package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.AccountSheet
import com.muratkirazkaya.meiro.ui.screens.AddToSheet
import com.muratkirazkaya.meiro.ui.screens.AlbumScreen
import com.muratkirazkaya.meiro.ui.screens.ArtistScreen
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.ui.screens.DownloadsScreen
import com.muratkirazkaya.meiro.ui.screens.HomeActions
import com.muratkirazkaya.meiro.ui.screens.HomeScreen
import com.muratkirazkaya.meiro.ui.screens.LibraryScreen
import com.muratkirazkaya.meiro.ui.screens.LibrarySortSheet
import com.muratkirazkaya.meiro.ui.screens.LinkSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen
import com.muratkirazkaya.meiro.ui.screens.PlayerTab
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.SearchActions
import com.muratkirazkaya.meiro.ui.screens.SearchScreen
import com.muratkirazkaya.meiro.ui.screens.SettingsScreen
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.TrackMenuSheet
import com.muratkirazkaya.meiro.ui.screens.UpNextSheet
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import java.io.File

/** One main screen of the app as the W9 audits render it: [scroll] pixels of scrolling in its list (0 = the top). */
class W9Screen(val name: String, val scroll: Int = 0, val content: @Composable (LazyListState) -> Unit)

private val W9Bars = SystemBars(36.dp, 16.dp)

/** The screens the accessibility and font scale audits walk (the mock's data, the same composables the app shows). */
val W9Screens: List<W9Screen> = listOf(
    W9Screen("signin") {
        com.muratkirazkaya.meiro.ui.screens.SignInScreen(
            server = "meiro.muratkirazkaya.com", email = "murat@", password = "12345678", onServer = {}, onEmail = {}, onPassword = {},
            focused = com.muratkirazkaya.meiro.ui.screens.SignInField.Email, onFocus = { _, _ -> }, bars = W9Bars, onSubmit = {}, onSkip = {},
        )
    },
    W9Screen("home") { MeiroShell(Tab.Home, {}, W9Bars, SampleMini) { HomeScreen(MockHome, true, HomeActions(), state = it) } },
    W9Screen("search-done") { MeiroShell(Tab.Search, {}, W9Bars, SampleMini) { SearchScreen(MockSearchDone, true, SearchActions()) } },
    W9Screen("search-recent") { MeiroShell(Tab.Search, {}, W9Bars, SampleMini) { SearchScreen(MockSearch, true, SearchActions()) } },
    W9Screen("library") { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true) } },
    W9Screen("downloads") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { DownloadsScreen(MockDownloads, true) } },
    W9Screen("playlist") { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, it) } },
    W9Screen("album") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { AlbumScreen(MockAlbum, true, DetailActions()) } },
    W9Screen("artist") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { ArtistScreen(MockArtist, true, DetailActions()) } },
    W9Screen("np") { NowPlayingScreen(MockNp, W9Bars) },
    W9Screen("upnext") { Box(Modifier.fillMaxSize()) { NowPlayingScreen(MockNp, W9Bars); UpNextSheet(MockUpNext, true, W9Bars) } },
    W9Screen("lyrics") {
        Box(Modifier.fillMaxSize()) {
            NowPlayingScreen(MockNp, W9Bars)
            UpNextSheet(MockUpNext, true, W9Bars, tab = PlayerTab.Lyrics, lyrics = MockLyrics, positionMs = MockLyricsPosition)
        }
    },
    W9Screen("related") { Box(Modifier.fillMaxSize()) { NowPlayingScreen(MockNp, W9Bars); UpNextSheet(MockUpNext, true, W9Bars, tab = PlayerTab.Related, related = MockRelated) } },
    W9Screen("menu") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}) }; TrackMenuSheet(MockMenu, W9Bars) } },
    W9Screen("addto") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}) }; AddToSheet(MockAddTo, W9Bars, {}, {}, {}) } },
    W9Screen("listmenu") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}) }; ListMenuSheet(ListMenuUi(null, own = true, mix = false), W9Bars) } },
    W9Screen("libsort") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true) }; LibrarySortSheet(com.muratkirazkaya.meiro.ui.LibrarySort.Recent, W9Bars, {}, {}) } },
    W9Screen("link") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}) }; LinkSheet(MockLink, W9Bars) } },
    W9Screen("account") { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, W9Bars, SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}) }; AccountSheet(MockAccount, W9Bars) } },
    W9Screen("settings") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { SettingsScreen(MockSettings, state = it) } },
    W9Screen("settings-2", scroll = 700) { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { SettingsScreen(MockSettings, state = it) } },
    W9Screen("settings-3", scroll = 1500) { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { SettingsScreen(MockSettings, state = it) } },
    W9Screen("feedback") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { com.muratkirazkaya.meiro.ui.screens.FeedbackScreen(com.muratkirazkaya.meiro.ui.screens.FeedbackUi()) } },
    W9Screen("feedback-full") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { com.muratkirazkaya.meiro.ui.screens.FeedbackScreen(MockFeedbackFull) } },
    W9Screen("feedback-failed") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { com.muratkirazkaya.meiro.ui.screens.FeedbackScreen(MockFeedbackFailed) } },
    W9Screen("feedback-signin") { MeiroShell(Tab.Downloads, {}, W9Bars, SampleMini) { com.muratkirazkaya.meiro.ui.screens.FeedbackScreen(com.muratkirazkaya.meiro.ui.screens.FeedbackUi(signedIn = false)) } },
)

/** Renders [s] (370 x 824 dp, [fontScale]) and returns its semantics tree, merged and unmerged. */
fun renderW9(rule: ComposeContentTestRule, s: W9Screen, fontScale: Float, dark: Boolean = false, widthDp: Int = 370): Pair<List<SemanticsNode>, List<SemanticsNode>> {
    val state = LazyListState()
    rule.setContent {
        val d = LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
            MeiroTheme(darkTheme = dark) {
                if (s.scroll != 0) androidx.compose.runtime.LaunchedEffect(Unit) { state.scrollBy(s.scroll.toFloat()) }
                Box(Modifier.size(widthDp.dp, 824.dp)) { s.content(state) }
            }
        }
    }
    rule.waitForIdle()
    fun walk(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { walk(it) }
    return walk(rule.onRoot().fetchSemanticsNode()) to walk(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
}

private fun SemanticsNode.isClickable() = config.getOrNull(SemanticsActions.OnClick) != null || config.getOrNull(SemanticsActions.OnLongClick) != null

/** What a screen reader says for [n]: its description, else its own text (the merged tree has the text of what it holds). */
private fun SemanticsNode.label(): String =
    (config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: "").ifBlank {
        (config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "")
    }.ifBlank { config.getOrNull(SemanticsProperties.EditableText)?.text ?: "" }.trim()

private fun SemanticsNode.id(): String = config.getOrNull(SemanticsProperties.TestTag) ?: layoutInfo.let { "node$id" }

/**
 * The offenders of one rendered screen: every clickable node with no label, every clickable node whose touch bounds
 * (what a screen reader and a finger get) are under 48 x 48 dp, every progress bar without a way to set it, every
 * icon only clickable without a role. One line each, with the node's tag, bounds and what it says.
 */
fun w9Offenders(screen: String, merged: List<SemanticsNode>, density: Float): List<String> {
    val out = ArrayList<String>()
    fun dp(px: Float) = px / density
    for (n in merged) {
        val b = n.touchBoundsInRoot
        val tag = n.config.getOrNull(SemanticsProperties.TestTag)
        val lb = n.boundsInRoot
        val desc = "${tag ?: "id${n.id}"} layout ${"%.0f".format(dp(lb.width))}x${"%.0f".format(dp(lb.height))} touch [${"%.0f".format(dp(b.width))}x${"%.0f".format(dp(b.height))} dp at ${"%.0f".format(dp(b.left))},${"%.0f".format(dp(b.top))}] label='${n.label()}'"
        if (n.isClickable()) {
            if (n.label().isEmpty()) out += "$screen NO-LABEL $desc"
            // A node scrolled partly under a bar shows less than it is: its size says nothing until it is whole (it is whole at another scroll).
            val whole = lb.width >= n.size.width - 1f && lb.height >= n.size.height - 1f
            if (whole && (dp(b.width) < 47.5f || dp(b.height) < 47.5f)) out += "$screen SMALL $desc"
            if (n.config.getOrNull(SemanticsProperties.ContentDescription) != null && n.config.getOrNull(SemanticsProperties.Text) == null &&
                n.config.getOrNull(SemanticsProperties.EditableText) == null && n.config.getOrNull(SemanticsProperties.Role) == null) out += "$screen NO-ROLE $desc"
        }
        if (n.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null) {
            if (n.config.getOrNull(SemanticsActions.SetProgress) == null) out += "$screen NO-SETPROGRESS $desc"
            if (dp(b.height) < 47.5f && n.config.getOrNull(SemanticsActions.SetProgress) != null) out += "$screen SMALL $desc"
        }
    }
    return out
}

/**
 * Information, not a failure: clickable nodes whose layout box is under 48 x 48 dp, with the touch bounds they get (the platform
 * widens a touch target to 48dp around it, for the finger and for a screen reader's bounds). The drawn size stays the mock's.
 */
fun w9SmallLayout(screen: String, merged: List<SemanticsNode>, density: Float): List<String> = merged.filter {
    (it.config.getOrNull(SemanticsActions.OnClick) != null) && (it.size.width < 47.5f * density || it.size.height < 47.5f * density) &&
        it.boundsInRoot.width >= it.size.width - 1f && it.boundsInRoot.height >= it.size.height - 1f
}.map {
    val t = it.touchBoundsInRoot
    "$screen ${it.config.getOrNull(SemanticsProperties.TestTag) ?: "id${it.id}"} layout ${"%.0f".format(it.size.width / density)}x${"%.0f".format(it.size.height / density)} -> touch ${"%.0f".format(t.width / density)}x${"%.0f".format(t.height / density)} dp"
}

/** Writes [lines] to build/check/ux-w9/[name] (the audit's proof) and returns them. */
fun w9Save(name: String, lines: List<String>): List<String> {
    val dir = File(com.muratkirazkaya.meiro.ui.compare.Dirs.out, "ux-w9-audit").also { it.mkdirs() }
    File(dir, name).writeText(lines.joinToString("\n") + "\n")
    return lines
}

/** The mock key map whose structural rules apply to [screen] (its own name unless it is a scrolled state or a variant). */
fun w9Keys(screen: String): String = when (screen) {
    "search-recent" -> "search"
    "listmenu" -> "menu"
    "settings-2" -> "settings-scrolled1"
    "settings-3" -> "settings-scrolled3"
    else -> screen
}

/**
 * Text that is cut off, found two ways: the text layout itself says it overflows (a line that must not end in an ellipsis
 * does, or the text is taller than the box its parent gave it), and the text's box is clipped by an ancestor that is not a
 * list's viewport (a fixed height parent drawing less than the text needs). One line each.
 */
fun w9ClippedText(screen: String, nodes: List<SemanticsNode>): List<String> {
    val out = ArrayList<String>()
    fun rect(n: SemanticsNode) = androidx.compose.ui.geometry.Rect(n.positionInRoot, androidx.compose.ui.geometry.Size(n.size.width.toFloat(), n.size.height.toFloat()))
    for (n in nodes) {
        if (n.config.getOrNull(com.muratkirazkaya.meiro.ui.inv.InvTextKey) == null) continue
        val tag = n.config.getOrNull(SemanticsProperties.TestTag) ?: continue
        val r = rect(n)
        if (n.config.getOrNull(com.muratkirazkaya.meiro.ui.inv.InvOverflowKey) == true && n.config.getOrNull(com.muratkirazkaya.meiro.ui.inv.InvSingleLineKey) != true)
            out += "$screen CLIPPED-TEXT $tag: the text layout overflows its box $r"
        else if (n.config.getOrNull(com.muratkirazkaya.meiro.ui.inv.InvOverflowHeightKey) == true)
            out += "$screen CLIPPED-TEXT $tag: the text is taller than its box $r"
        val vis = n.boundsInRoot
        if (vis.width <= 0f || vis.height <= 0f) continue
        // Cut at the sides, or at the top or bottom by something that is not a scrolling list's edge.
        var viewport: androidx.compose.ui.geometry.Rect? = null
        var inHScroll = false
        var p = n.parent
        while (p != null) {
            if (viewport == null && p.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null) viewport = p.boundsInRoot
            if (p.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null) inHScroll = true
            p = p.parent
        }
        val sideCut = !inHScroll && vis.width < r.width - 0.5f
        val vertCut = vis.height < r.height - 0.5f && (viewport == null || (r.top >= viewport.top - 0.5f && r.bottom <= viewport.bottom + 0.5f))
        if (sideCut || vertCut) out += "$screen CLIPPED-BOX $tag: box $r is drawn as $vis (a parent clips it)"
    }
    return out
}

package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.github.takahirom.roborazzi.captureRoboImage
import com.muratkirazkaya.meiro.playback.ContextKind
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.playback.ResumePoint
import com.muratkirazkaya.meiro.playback.ResumePoints
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.HeroSeed
import com.muratkirazkaya.meiro.ui.components.LocalOffline
import com.muratkirazkaya.meiro.ui.components.LocalSkeletonAnimates
import com.muratkirazkaya.meiro.ui.components.PullIndicator
import com.muratkirazkaya.meiro.ui.components.PullRefreshState
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.components.TabStates
import com.muratkirazkaya.meiro.ui.components.TileData
import com.muratkirazkaya.meiro.ui.components.rememberPullRefresh
import com.muratkirazkaya.meiro.ui.screens.AlbumScreen
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.ui.screens.DetailErrors
import com.muratkirazkaya.meiro.ui.screens.DownloadsActions
import com.muratkirazkaya.meiro.ui.screens.DownloadsScreen
import com.muratkirazkaya.meiro.ui.screens.DownloadsUi
import com.muratkirazkaya.meiro.ui.screens.HistoryScreen
import com.muratkirazkaya.meiro.ui.screens.LibraryScreen
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.MeterUi
import com.muratkirazkaya.meiro.ui.screens.MixScreen
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.SearchActions
import com.muratkirazkaya.meiro.ui.screens.SearchScreen
import com.muratkirazkaya.meiro.ui.screens.SearchUi
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

private val Bars = SystemBars(36.dp, 16.dp)

/** W6 screens that have a mock counterpart: the detail page while it loads and offline, the empty downloads, the Library's YouTube Music tab loading. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W6ScreenTest {
    @get:Rule val rule = createComposeRule()

    private val albumSeed = HeroSeed("Random Access Memories", CoverSpec(null, 36, 80), "Albüm", by = "Daft Punk")

    /** The mock's `album-loading`: the cover, the name, the artist and the kind the tile gave, skeleton rows where the tracks will be. */
    private fun albumLoading(theme: String) = checkScreen(rule, "album-loading", theme) {
        CompositionLocalProvider(LocalSkeletonAnimates provides false) {
            MeiroShell(Tab.Downloads, {}, Bars, SampleMini) { AlbumScreen(null, true, DetailActions(), seed = albumSeed) }
        }
    }
    @Test fun albumLoadingLight() = albumLoading("light")
    @Test fun albumLoadingDark() = albumLoading("dark")

    /** The mock's `album-offline`: the offline banner and "Bağlantı yok" in Turkish. */
    private fun albumOffline(theme: String) = checkScreen(rule, "album-offline", theme) {
        CompositionLocalProvider(LocalOffline provides true) {
            MeiroShell(Tab.Downloads, {}, Bars, SampleMini) {
                AlbumScreen(null, true, DetailActions(), error = DetailErrors.OFFLINE_BODY, errorTitle = DetailErrors.OFFLINE_TITLE, errorOffline = true)
            }
        }
    }
    @Test fun albumOfflineLight() = albumOffline("light")
    @Test fun albumOfflineDark() = albumOffline("dark")

    /** The mock's `downloads-empty` ("710 MB" of playback caches, the bar's parts 9% and 5%). */
    private fun downloadsEmpty(theme: String) = checkScreen(rule, "downloads-empty", theme) {
        val meter = MeterUi("1,6 GB", "kullanılıyor · telefonda 41 GB boş", 0f, 0.0899f, 0.0507f, 0.18f, listOf("İndirilen 0 B · 0", "YT önbellek 480 MB", "SC önbellek 230 MB", "Mix 900 MB"))
        MeiroShell(Tab.Downloads, {}, Bars, SampleMini) { DownloadsScreen(DownloadsUi(meter), true) }
    }
    @Test fun downloadsEmptyLight() = downloadsEmpty("light")
    @Test fun downloadsEmptyDark() = downloadsEmpty("dark")

    /** The mock's `library-ytm-loading`. */
    private fun libraryLoading(theme: String) = checkScreen(rule, "library-ytm-loading", theme) {
        CompositionLocalProvider(LocalSkeletonAnimates provides false) {
            MeiroShell(Tab.Library, {}, Bars, SampleMini) { LibraryScreen(emptyList(), {}, {}, ytmTab = true, ytmSelected = true, ytmLoading = true) }
        }
    }
    @Test fun libraryLoadingLight() = libraryLoading("light")
    @Test fun libraryLoadingDark() = libraryLoading("dark")

    /** The first frame of a page that is opened from a tile already has its hero (nothing blank, no error), then the rows. */
    @Test fun theHeroIsThereInTheFirstFrame() {
        val ui = MockAlbum
        var loaded by mutableStateOf<com.muratkirazkaya.meiro.ui.screens.AlbumUi?>(null)
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalSkeletonAnimates provides false) { MeiroTheme { AlbumScreen(loaded, true, DetailActions(), seed = albumSeed) } } }
        // The very first composed frame.
        rule.onNodeWithTag("hero.title", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("hero.by", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("skel.row1.cover", useUnmergedTree = true).assertExists()
        assertTrue(rule.onAllNodes(hasTestTag("empty.title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasTestTag("song1.title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        rule.runOnUiThread { loaded = ui }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag("song1.title", useUnmergedTree = true).assertExists()
        assertTrue(rule.onAllNodes(hasTestTag("skel.row1.cover"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /** The mix, the history, an own list and a YouTube Music list have the same: hero or top bar and skeleton rows, never an empty frame. */
    @Test fun everyPageThatIsBuiltOffTheMainThreadHasAFirstFrame() {
        rule.setContent {
            CompositionLocalProvider(LocalSkeletonAnimates provides false) {
                MeiroTheme {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.height(300.dp).testTag("mix")) { MixScreen(null, true, DetailActions(), pendingKind = "Bugün için · 30 parça · her sabah yenilenir") }
                        Box(Modifier.height(300.dp).testTag("history")) { HistoryScreen(null, true) }
                        Box(Modifier.height(300.dp).testTag("playlist")) {
                            PlaylistScreen(null, true, {}, {}, {}, {}, seed = HeroSeed("Gece Sürüşü", CoverSpec(null, 280, 80), "Meiro listesi · 28 parça", logo = null))
                        }
                    }
                }
            }
        }
        // `testTag` names are duplicated across the three screens; look at each box's own children by text instead.
        val roots = rule.onAllNodes(hasTestTag("hero.title"), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(2, roots.size) // the mix and the playlist have a hero; the history has its top bar
        assertTrue(rule.onAllNodes(hasTestTag("skel.row1.cover"), useUnmergedTree = true).fetchSemanticsNodes().size == 3)
    }

    /** The page's title comes into the top bar as the hero's own scrolls away: nothing at rest, partly at 230 dp, all past 274 dp. */
    @Test fun theTitleFadesIntoTheTopBar() {
        val state = LazyListState()
        val long = MockAlbum.copy(rows = List(30) { MockAlbum.rows[it % 2].copy(key = "s$it") }, nums = List(30) { "${it + 1}" })
        rule.setContent { MeiroTheme { AlbumScreen(long, true, DetailActions(), state = state) } }
        assertTrue(rule.onAllNodes(hasTestTag("topbar.title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        rule.runOnIdle { runBlocking { state.scrollBy(230f) } }
        rule.onNodeWithTag("topbar.title", useUnmergedTree = true).assertExists()
        rule.runOnIdle { runBlocking { state.scrollBy(60f) } }
        rule.onNodeWithTag("topbar.title", useUnmergedTree = true).assertExists()
        rule.runOnIdle { runBlocking { state.scrollBy(-400f) } }
        assertTrue(rule.onAllNodes(hasTestTag("topbar.title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /** A line of its own under an album's title opens the artist. */
    @Test fun theAlbumsArtistIsATap() {
        val calls = mutableListOf<String>()
        rule.setContent { MeiroTheme { AlbumScreen(MockAlbum, true, DetailActions(onBy = { calls += "by" })) } }
        rule.onNodeWithTag("hero.by", useUnmergedTree = true).performClick()
        assertEquals(listOf("by"), calls)
    }

    /** A tap on the open tab scrolls it to the top; each tab keeps its place while the others are used. */
    @Test fun aRetapScrollsToTheTopAndTabsKeepTheirPlace() {
        lateinit var tabs: TabStates
        lateinit var scope: kotlinx.coroutines.CoroutineScope
        var shown by mutableStateOf(Tab.Search)
        rule.setContent {
            scope = androidx.compose.runtime.rememberCoroutineScope()
            val h = rememberLazyListState(); val s = rememberLazyListState(); val lm = rememberLazyListState(); val ly = rememberLazyListState(); val d = rememberLazyListState()
            tabs = remember { TabStates(h, s, lm, ly, d) }
            MeiroTheme {
                val state = tabs.of(shown, false)
                // Only the shown tab is composed, as the navigation host does; its state outlives it.
                LazyColumn(Modifier.fillMaxSize().testTag("list-${shown.route}"), state) { items(100) { Box(Modifier.height(60.dp)) } }
            }
        }
        rule.runOnIdle { runBlocking { tabs.search.scrollToItem(40) } }
        rule.runOnIdle { shown = Tab.Downloads }
        rule.runOnIdle { runBlocking { tabs.downloads.scrollToItem(12) } }
        rule.runOnIdle { shown = Tab.Search }
        rule.runOnIdle { assertEquals(40, tabs.search.firstVisibleItemIndex); assertEquals(12, tabs.downloads.firstVisibleItemIndex); assertEquals(0, tabs.home.firstVisibleItemIndex) }
        rule.runOnIdle { tabs.retap(Tab.Search, false, scope) }
        rule.waitUntil(5_000) { tabs.search.firstVisibleItemIndex == 0 && tabs.search.firstVisibleItemScrollOffset == 0 }
        // The other tab did not move; Ara counted a focus request, the others did not.
        assertEquals(12, tabs.downloads.firstVisibleItemIndex)
        assertEquals(1, tabs.searchFocus)
        rule.runOnIdle { shown = Tab.Downloads }
        rule.runOnIdle { tabs.retap(Tab.Downloads, false, scope) }
        rule.waitUntil(5_000) { tabs.downloads.firstVisibleItemIndex == 0 }
        assertEquals(1, tabs.searchFocus)
    }

    /** The Library's two tabs have a state each. */
    @Test fun theLibraryTabsHaveSeparateScroll() {
        val h = LazyListState(); val s = LazyListState(); val lm = LazyListState(); val ly = LazyListState(); val d = LazyListState()
        val tabs = TabStates(h, s, lm, ly, d)
        assertTrue(tabs.of(Tab.Library, false) === lm)
        assertTrue(tabs.of(Tab.Library, true) === ly)
        assertFalse(lm === ly)
    }

    /** A tap on Ara while it is open focuses the field and selects what is typed. */
    @Test fun aRetapOnAraFocusesTheFieldAndSelectsItsText() {
        var signal by mutableStateOf(0)
        rule.setContent { MeiroTheme { SearchScreen(SearchUi(query = "daft punk"), true, SearchActions(), focusSignal = signal) } }
        signal = 1
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        val sel = rule.onNode(hasSetTextAction()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
        assertEquals(TextRange(0, 9), sel)
    }

    /** A pull down that is long enough asks for a refresh; a short one does not; the circle draws nothing at rest. */
    @Test fun pullToRefresh() {
        val asked = mutableListOf<String>()
        var pull: PullRefreshState? = null
        rule.setContent {
            val p = rememberPullRefresh(false) { asked += "refresh" }
            pull = p
            MeiroTheme {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize().nestedScroll(p.connection)) { items(60) { Box(Modifier.height(60.dp)) } }
                    PullIndicator(p, 64.dp)
                }
            }
        }
        // Half of the finger's move is the circle's: 120 px of finger is 60 dp of circle, enough (56).
        rule.onRoot().performTouchInput { down(center.copy(y = 100f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); up() }
        rule.waitForIdle()
        assertTrue("a 60 px pull is too short: $asked", asked.isEmpty())
        rule.onRoot().performTouchInput { down(center.copy(y = 100f)); for (i in 1..8) moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); up() }
        rule.waitForIdle()
        assertEquals(listOf("refresh"), asked)
        assertFalse(pull!!.isRefreshing)
    }

    /** While a YouTube Music list's next pages are read a turning circle follows its last row (the mock's `playlist-more`); a frame is saved. */
    @Test fun theFootSpinnerShowsWhileMorePagesLoad() {
        val rows = List(14) { com.muratkirazkaya.meiro.ui.components.SongRowData("t$it", "Şarkı $it", "Sanatçı · 3:30", true, false, true, CoverSpec(null, it * 20)) }
        val ui = com.muratkirazkaya.meiro.ui.screens.PlaylistUi("Liste", CoverSpec(null, 10, 80), "YouTube Music listesi · 100 parça", "YT 100 · SC 0 · eşleşen 0", rows)
        val state = LazyListState()
        var more by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent { MeiroTheme { Box(Modifier.size(370.dp, 824.dp)) { PlaylistScreen(ui, true, {}, {}, {}, {}, state = state, loadingMore = more) } } }
        rule.runOnIdle { runBlocking { state.scrollToItem(20) } }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("more.spinner", useUnmergedTree = true).assertExists()
        val dir = java.io.File(com.muratkirazkaya.meiro.ui.compare.Dirs.out, "playlist-more").also { it.mkdirs() }
        rule.onRoot().captureRoboImage(java.io.File(dir, "foot-spinner.png").path)
        rule.runOnUiThread { more = false }
        rule.mainClock.advanceTimeByFrame()
        assertTrue(rule.onAllNodes(hasTestTag("more.spinner"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /** A list that is not at its top scrolls instead of pulling. */
    @Test fun aScrolledListDoesNotPull() {
        val asked = mutableListOf<String>()
        val state = LazyListState()
        rule.setContent {
            val p = rememberPullRefresh(false) { asked += "refresh" }
            MeiroTheme { LazyColumn(Modifier.fillMaxSize().nestedScroll(p.connection), state) { items(60) { Box(Modifier.height(60.dp)) } } }
        }
        rule.runOnIdle { runBlocking { state.scrollToItem(20) } }
        rule.onRoot().performTouchInput { down(center.copy(y = 100f)); for (i in 1..8) moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)); up() }
        rule.waitForIdle()
        assertTrue(asked.isEmpty())
        assertTrue(state.firstVisibleItemIndex < 20)
    }

    /** The empty downloads say how to download, and the button goes to the Library. */
    @Test fun theEmptyDownloadsSayHow() {
        val calls = mutableListOf<String>()
        rule.setContent {
            MeiroTheme { DownloadsScreen(DownloadsUi(MeterUi("0 B", "kullanılıyor · telefonda 41 GB boş", 0f, 0f, 0f, 0f, listOf("İndirilen 0 B · 0", "YT önbellek 0 B", "SC önbellek 0 B"))), false, DownloadsActions(onLibrary = { calls += "library" })) }
        }
        rule.onNodeWithTag("empty.title", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("empty.button", useUnmergedTree = true).performClick()
        assertEquals(listOf("library"), calls)
    }
}

/** W6 logic: the Turkish page errors, the seeds, the saved places, the saved menus and the shared reason text. */
class W6MappingTest {
    @Test fun noNetworkIsAConnectionMessageInTurkish() {
        val offline = DetailErrors.of(IOException("Unable to resolve host \"music.youtube.com\""), online = false)
        assertEquals("Bağlantı yok", offline.title)
        assertEquals("İnternete bağlanınca sayfa kendiliğinden yeniden denenecek.", offline.body)
        assertTrue(offline.offline)
        // Never the exception's own words.
        assertFalse(offline.body.contains("resolve") || offline.title.contains("resolve"))
    }

    @Test fun aFailureWithTheNetworkUpNamesTheServiceNotTheException() {
        val io = DetailErrors.of(IOException("timeout"), online = true)
        assertEquals("YouTube Music'a ulaşılamadı", io.title)
        assertFalse(io.offline)
        val other = DetailErrors.of(IllegalStateException("youtube: invalid album ID"), online = true, service = "MusicBrainz")
        assertEquals("MusicBrainz cevap vermedi", other.title)
        assertFalse(other.body.contains("invalid") || other.body.contains("youtube:"))
    }

    @Test fun anAlbumTileSeedsItsPage() {
        val s = HeroSeed.album(TileData("MPREb_x", "OutRun", "Kavinsky · Albüm", CoverSpec(null, 300, 80)))
        assertEquals("OutRun", s.title); assertEquals("Albüm", s.kind); assertEquals("Kavinsky", s.by)
        // A year or a kind word is no artist.
        assertNull(HeroSeed.album(TileData("m", "Time", "2013 · Single", CoverSpec(null, 1, 80))).by)
        val a = HeroSeed.artist("Daft Punk", CoverSpec(null, 36), BrowseMapping.ARTIST_KIND)
        assertTrue(a.round)
    }

    @Test fun theSeedsKeepTheNewestOnly() {
        val seeds = com.muratkirazkaya.meiro.ui.components.HeroSeeds()
        for (i in 1..40) seeds.put("id$i", HeroSeed("t$i", CoverSpec(null, 0), "k"))
        assertNull(seeds["id1"]); assertEquals("t40", seeds["id40"]?.title)
    }

    private fun q(key: String, dur: String = "4:00") = QItem(source = "ytm", key = key, title = key, artist = "a", duration = dur)

    @Test fun aTrackLeftInTheMiddleIsPickedUpThereInItsList() {
        val item = q("t2")
        val ctx = QueueContext.playlist("L1", "Gece")
        val point = ResumePoint("ytm:t2", 95_000, 240_000, ctx, 0)
        val list = listOf(q("t1"), q("t2"), q("t3"))
        val plan = ResumeMapping.plan(item, point) { c -> if (c.kind == ContextKind.Playlist && c.id == "L1") list else null }
        assertEquals(95_000, plan.startAtMs)
        assertEquals(1, plan.index); assertEquals(3, plan.items.size); assertEquals(ctx, plan.context)
    }

    @Test fun aTrackWhoseListIsNotKnownPlaysAloneFromItsPlace() {
        val item = q("t2")
        val point = ResumePoint("ytm:t2", 30_000, 240_000, QueueContext.search("daft"), 0)
        val plan = ResumeMapping.plan(item, point) { null }
        assertEquals(30_000, plan.startAtMs); assertEquals(1, plan.items.size); assertEquals(0, plan.index)
        assertEquals(ContextKind.Home, plan.context.kind)
        // No saved place: from the start.
        assertEquals(0, ResumeMapping.plan(item, null) { null }.startAtMs)
    }

    @Test fun aTrackThatLeftTheListItWasPlayedFromPlaysAlone() {
        val item = q("t9")
        val point = ResumePoint("ytm:t9", 60_000, 240_000, QueueContext.playlist("L1", "Gece"), 0)
        val plan = ResumeMapping.plan(item, point) { listOf(q("t1")) }
        assertEquals(1, plan.items.size); assertEquals("t9", plan.items[0].key)
    }

    @Test fun aPlaceWorthKeepingIsNotTheStartOrTheEnd() {
        assertFalse(ResumePoints.worthy(2_000, 240_000))
        assertTrue(ResumePoints.worthy(5_000, 240_000))
        assertTrue(ResumePoints.worthy(229_000, 240_000))
        assertFalse(ResumePoints.worthy(231_000, 240_000))
        assertTrue(ResumePoints.worthy(120_000, 0))
        // A place near the end is not picked up.
        assertEquals(0, ResumeMapping.plan(q("t1"), ResumePoint("ytm:t1", 236_000, 240_000, QueueContext.NONE, 0)) { null }.startAtMs)
    }

    @Test fun theSavedPlacesKeepTheLastOnesAndForgetAFinishedTrack() {
        val dir = java.nio.file.Files.createTempDirectory("resume").toFile()
        val f = java.io.File(dir, "resume-points.json")
        val rp = ResumePoints.of(f)
        rp.leave("ytm:a", 61_000, 200_000, QueueContext.album("MPREb_1", "RAM"), 1)
        rp.leave("ytm:b", 3_000, 200_000, QueueContext.NONE, 2) // the very start: nothing kept
        assertEquals(61_000L, rp.get("ytm:a")?.positionMs); assertNull(rp.get("ytm:b"))
        // Written to the file and read back by a fresh reader of it.
        val again = ResumePoints.of(java.io.File(dir, "resume-points.json").also { })
        assertEquals(ContextKind.Album, again.get("ytm:a")?.context?.kind)
        // Finished: forgotten.
        rp.leave("ytm:a", 199_000, 200_000, QueueContext.NONE, 3)
        assertNull(rp.get("ytm:a"))
        for (i in 1..40) rp.leave("ytm:k$i", 60_000, 200_000, QueueContext.NONE, i.toLong())
        assertTrue(rp.get("ytm:k40") != null && rp.get("ytm:k1") == null)
        dir.deleteRecursively()
    }

    /** The up-next list's reasons are the Daily mix page's Turkish words: one mapping. */
    @Test fun theUpNextReasonsAreInTurkishLikeTheMixPage() {
        val fresh = QItem(source = "ytm", key = "v1", title = "Nightcall", artist = "Kavinsky", why = "New to you, like Daft Punk")
        val known = QItem(source = "ytm", key = "v2", title = "Genesis", artist = "Justice", why = "Because you listen to Daft Punk")
        val row1 = NowPlayingMapping.songRow(fresh, false, true) { _, _ -> null }
        val row2 = NowPlayingMapping.songRow(known, false, true) { _, _ -> null }
        assertEquals("Yeni sanatçı · Daft Punk ile benzer", row1.why)
        assertEquals("Daft Punk ile benzer", row2.why)
        assertEquals(MixMapping.whyText(fresh.why), row1.why)
        // A track the listener chose has no reason line.
        assertEquals("", NowPlayingMapping.songRow(fresh, false, false) { _, _ -> null }.why)
    }
}

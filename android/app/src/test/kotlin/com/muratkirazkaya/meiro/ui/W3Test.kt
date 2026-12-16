package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.ContextKind
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.ui.SearchMapping.toQItem
import com.muratkirazkaya.meiro.ui.compare.Dirs
import com.muratkirazkaya.meiro.ui.components.Gestures
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.LocalPlayerDragGuard
import com.muratkirazkaya.meiro.ui.components.LocalSheetProgress
import com.muratkirazkaya.meiro.ui.components.SheetPresence
import com.muratkirazkaya.meiro.ui.components.SheetProgress
import com.muratkirazkaya.meiro.ui.components.SheetPull
import com.muratkirazkaya.meiro.ui.components.TabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.TileData
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.lyricsOpens
import com.muratkirazkaya.meiro.ui.components.lyricsPull
import com.muratkirazkaya.meiro.ui.components.lyricsPullShare
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.screens.LYRIC_LEAD_MS
import com.muratkirazkaya.meiro.ui.screens.LyricsTab
import com.muratkirazkaya.meiro.ui.screens.LyricsUi
import com.muratkirazkaya.meiro.ui.screens.UpNextActions
import com.muratkirazkaya.meiro.ui.screens.NowPlayingActions
import com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen
import com.muratkirazkaya.meiro.ui.screens.NowPlayingUi
import com.muratkirazkaya.meiro.ui.screens.NpLink
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.lyricLineAt
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.playback.RepeatMode
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import com.muratkirazkaya.meiro.youtube.BrowsePage
import com.muratkirazkaya.meiro.youtube.YtmBrowse
import com.muratkirazkaya.meiro.youtube.YtmSearch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** UX W3: the ids a track carries, the page a context names, what marks the list that plays, and the swipe up to the lyrics. */
class W3MappingTest {
    private fun fixture(name: String) = W3MappingTest::class.java.getResourceAsStream("/fixtures/$name")!!.readBytes().decodeToString()
    private val albumId = "MPREb_K8qWMWVqXGi"
    private val artistId = "UCRr1xG_2WIDs18a6cIiCxeA"

    // ---- the ids reach the tracks ----

    @Test fun albumPageTracksKnowTheirAlbumByTheTitleAndThePageId() {
        val d = BrowseMapping.album(albumId, YtmBrowse.parse(fixture("ytm_browse_album_ram.json")))
        assertEquals(13, d.queue.size)
        assertTrue(d.queue.all { it.album == "Random Access Memories" && it.albumId == albumId })
        // The player's menu on such a track offers "Albüme git" and the id is what it goes to: no search needed.
        assertTrue(TrackMenuMapping.menu(MenuTarget(d.queue[4]), null).album)
        assertEquals(albumId, runBlocking { TrackMenuMapping.albumPage(d.queue[4]) { _, _ -> error("searched") } })
    }

    @Test fun artistPageTopSongsKnowTheAlbumOfTheirFourthColumnAndTheirArtist() {
        val d = BrowseMapping.artist(artistId, YtmBrowse.parse(fixture("ytm_browse_artist_daft_punk.json")))
        val first = d.queue[0]
        assertEquals("Random Access Memories", first.album)
        assertEquals(albumId, first.albumId)
        assertEquals(artistId, first.artistId)
        assertTrue(d.queue.all { it.artistId.isNotEmpty() })
        assertEquals(artistId, runBlocking { TrackMenuMapping.artistPage(first) { error("searched") } })
    }

    @Test fun artistPageSongThatLinksNoArtistTakesThePagesOwn() {
        val p = YtmBrowse.parse(fixture("ytm_browse_artist_daft_punk.json"))
        val bare = p.copy(sections = p.sections.map { s -> com.muratkirazkaya.meiro.youtube.Renderers.Section(s.title, s.kind, s.items.map { it.copy(artist = "", artists = "", artistId = "") }, s.continuationToken) })
        assertTrue(BrowseMapping.artist(artistId, bare).queue.all { it.artistId == artistId })
    }

    @Test fun searchRowsCarryTheIdsTheirBylineLinks() {
        val r = YtmSearch.parseSearch(fixture("ytm_search_daft_punk_songs.json"))
        val q = with(SearchMapping) { r.items[0].toQItem() }
        assertEquals("Random Access Memories", q.album)
        assertEquals(albumId, q.albumId)
        assertEquals(artistId, q.artistId)
        assertTrue(r.items.all { with(SearchMapping) { it.toQItem() }.artistId.startsWith("UC") })
    }

    @Test fun withoutAnIdTheNameIsSearchedAndWithoutAnythingNothingIs() = runBlocking {
        val named = QItem(Source.YTM, "k", "T", "Daft Punk, Pharrell Williams", album = "Discovery")
        var asked: Pair<String, String>? = null
        assertEquals("found", TrackMenuMapping.albumPage(named) { al, ar -> asked = al to ar; "found" })
        assertEquals("Discovery" to "Daft Punk", asked)
        var artistAsked = ""
        assertEquals("a", TrackMenuMapping.artistPage(named) { artistAsked = it; "a" })
        assertEquals("Daft Punk", artistAsked)
        val bare = QItem(Source.YTM, "k", "T", "")
        assertFalse(TrackMenuMapping.menu(MenuTarget(bare), null).album)
        assertNull(TrackMenuMapping.albumPage(bare) { _, _ -> error("searched") })
        assertNull(TrackMenuMapping.artistPage(bare) { error("searched") })
    }

    @Test fun anAlbumIdAloneShowsAlbumeGit() {
        assertTrue(TrackMenuMapping.menu(MenuTarget(QItem(Source.YTM, "k", "T", "A", albumId = "MPREb_x")), null).album)
        assertTrue(TrackMenuMapping.menu(MenuTarget(QItem(Source.YTM, "k", "T", "A", album = "Name")), null).album)
        assertFalse(TrackMenuMapping.menu(MenuTarget(QItem(Source.YTM, "k", "T", "A")), null).album)
    }

    // ---- the list that plays ----

    @Test fun contextsNameTheRowsTheListsAndTilesCarry() {
        assertEquals("p1", QueueContext.playlist("p1", "x").rowKey())
        assertEquals("m1", QueueContext.mix("m1").rowKey())
        assertEquals("ytm:pl:PLx", QueueContext.ytmList("PLx", "x").rowKey())
        assertEquals("ytm:al:MPREb_1", QueueContext.album("MPREb_1", "x").rowKey())
        assertEquals("", QueueContext.search("q").rowKey())
        assertEquals("", QueueContext.history().rowKey())
    }

    @Test fun onlyTheListThatPlaysIsMarked() {
        val rows = listOf(ListRowData("a", "A", "", CoverSpec(null, 1)), ListRowData("b", "B", "", CoverSpec(null, 2)))
        assertEquals(listOf(false, true), rows.markingPlaying(QueueContext.playlist("b", "B")).map { it.now })
        assertEquals(listOf(false, false), rows.markingPlaying(QueueContext.album("b", "B")).map { it.now }) // an album is not a Meiro list
        assertEquals(listOf(false, false), rows.markingPlaying(null).map { it.now })
        val tiles = listOf(TileData("a", "A", "", CoverSpec(null, 1)), TileData("ytm:pl:L", "Beğenilenler", "", CoverSpec(null, 2)))
        assertEquals(listOf(false, true), tiles.markingTilesPlaying(QueueContext.ytmList("L", "Beğenilenler")).map { it.now })
        assertEquals(listOf(true, false), tiles.markingTilesPlaying(QueueContext.mix("a")).map { it.now })
    }

    @Test fun theHeroTellsItsPageFromAnotherByKindAndId() {
        val playing = QueueContext.album("MPREb_1", "Albüm")
        assertTrue(playing.isPlayingFrom(QueueContext.album("MPREb_1", "A renamed one")))
        assertFalse(playing.isPlayingFrom(QueueContext.album("MPREb_2", "Albüm")))
        assertFalse(playing.isPlayingFrom(QueueContext.playlist("MPREb_1", "Albüm")))
        assertFalse((null as QueueContext?).isPlayingFrom(playing))
    }

    // ---- the lyrics ----

    @Test fun aLineLightsA150msEarlier() {
        val times = listOf(0L, 1_000L, 2_000L)
        assertEquals(0, lyricLineAt(times, 0))
        assertEquals(0, lyricLineAt(times, 1_000 - LYRIC_LEAD_MS - 1))
        assertEquals(1, lyricLineAt(times, 1_000 - LYRIC_LEAD_MS))
        assertEquals(2, lyricLineAt(times, 5_000))
        assertEquals(150L, LYRIC_LEAD_MS)
        assertEquals(-1, lyricLineAt(listOf(500L), 100))
    }

    @Test fun theSwipeUpNumbersAreTheSheetsAndTheMockHasTheGesture() {
        val h = 1000f
        // The sheet is 88% of the screen; 35% of it opens.
        assertEquals(0.5f, lyricsPullShare(440f, h), 1e-6f)
        assertEquals(1f, lyricsPullShare(2000f, h), 0f)
        assertEquals(0f, lyricsPullShare(-30f, h), 0f)
        assertTrue(lyricsOpens(309f, h, 0f, Gestures.FLICK_DP_S))
        assertFalse(lyricsOpens(307f, h, 0f, Gestures.FLICK_DP_S))
        assertTrue(lyricsOpens(40f, h, -801f, Gestures.FLICK_DP_S))
        assertFalse("a flick down is not an opening", lyricsOpens(40f, h, 900f, Gestures.FLICK_DP_S))
        val js = File(Dirs.mock, "index.html").readText()
        assertTrue(js.contains("g.kind = 'lyr'"))
        assertTrue(js.contains("gGo(-g.off, g.h, GEST.SHEET, -v.y)"))
        assertTrue("the mock has the spinner and the chip", js.contains("lyrload") && js.contains("Şarkıya dön") && js.contains("lyr-back"))
    }
}

/** The player's links and the swipe up, driven with real touch input. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W3ScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun ui(contextOpens: Boolean) = NowPlayingUi(
        title = "Instant Crush", artist = "Daft Punk", context = "Gece Sürüşü", cover = CoverSpec(null, 10), link = NpLink.Unknown, liked = false,
        ytm = true, sc = false, active = Provider.Ytm, positionMs = 0, durationMs = 200_000, playing = true, preparing = false, shuffle = false,
        repeat = RepeatMode.Off, contextOpens = contextOpens,
    )

    @Test fun theContextLineTheTitleAndTheArtistAreLinks() {
        var ctx = 0; var title = 0; var artist = 0
        rule.setContent {
            MeiroTheme {
                NowPlayingScreen(ui(true), SystemBars(36.dp, 16.dp), NowPlayingActions(onContext = { ctx++ }, onTitle = { title++ }, onArtist = { artist++ }))
            }
        }
        rule.onNodeWithTag("np.ctx", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("np.title", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("np.artist", useUnmergedTree = true).performClick()
        assertEquals(Triple(1, 1, 1), Triple(ctx, title, artist))
    }

    @Test fun aContextThatOpensNoPageIsNotALink() {
        var ctx = 0
        rule.setContent { MeiroTheme { NowPlayingScreen(ui(false), SystemBars(36.dp, 16.dp), NowPlayingActions(onContext = { ctx++ })) } }
        rule.onNodeWithTag("np.ctx", useUnmergedTree = true).performClick()
        assertEquals(0, ctx)
    }

    private val pull = SheetPull()
    private var progress: SheetProgress? = null

    private fun player(onCommit: () -> Unit = {}): (Boolean) -> Unit {
        var open by mutableStateOf<String?>(null)
        val guard = TabSwipeGuard()
        pull.share = 0f
        rule.setContent {
            MeiroTheme {
                CompositionLocalProvider(LocalPlayerDragGuard provides guard) {
                    Box(Modifier.fillMaxSize().lyricsPull(pull, true, guard) { open = "lyrics"; onCommit() }.inv("np"))
                    SheetPresence(open, pull, "lyrics") { _ ->
                        progress = LocalSheetProgress.current
                        Box(Modifier.fillMaxWidth().height(300.dp).testTag("sheet"))
                    }
                }
            }
        }
        rule.waitForIdle()
        return { open = if (it) "lyrics" else null }
    }

    private fun TouchInjectionScope.slow(from: Offset, by: Offset, steps: Int = 24) {
        down(from); repeat(steps) { moveBy(Offset(by.x / steps, by.y / steps), delayMillis = 48) }; up()
    }

    private fun TouchInjectionScope.fast(from: Offset, by: Offset) {
        down(from); repeat(4) { moveBy(Offset(by.x / 4, by.y / 4), delayMillis = 8) }; up()
    }

    @Test fun theLyricsRiseUnderTheFingerAndStayPast35PercentOrOnAFlick() {
        var committed = 0
        val set = player { committed++ }
        rule.onNodeWithTag("sheet", useUnmergedTree = true).assertDoesNotExist()
        // Held a third of the screen up: the sheet is there, partway, and follows.
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput {
            down(Offset(centerX, 700f)); repeat(10) { moveBy(Offset(0f, -24f)) }
        }
        rule.waitForIdle()
        assertTrue("pulling", pull.active)
        assertTrue("the sheet follows the finger: ${pull.share}", pull.share in 0.2f..0.45f)
        rule.onNodeWithTag("sheet", useUnmergedTree = true).assertExists()
        assertEquals(pull.share, progress!!.sheet.value, 0.02f)
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { advanceEventTime(300); up() }
        rule.waitForIdle()
        assertEquals("under 35%: it goes back down", 0, committed)
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithTag("sheet", useUnmergedTree = true).assertDoesNotExist() }.isSuccess }
        // A slow pull past 35% opens it, and it goes on to fully open.
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(centerX, 800f), Offset(0f, -500f)) }
        rule.waitForIdle()
        assertEquals(1, committed)
        rule.waitUntil(3_000) { progress!!.sheet.value > 0.99f }
        // Closed again, a short quick flick up opens it too.
        set(false); rule.waitUntil(3_000) { runCatching { rule.onNodeWithTag("sheet", useUnmergedTree = true).assertDoesNotExist() }.isSuccess }
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { fast(Offset(centerX, 700f), Offset(0f, -70f)) }
        rule.waitForIdle()
        assertEquals(2, committed)
    }

    // ---- the lyrics tab ----

    private val lines = (1..40).map { "Line $it" }
    private val times = (0 until 40).map { it * 1_000L }

    @Test fun lyricsShowASpinnerWhileTheyLoadAndNotAfter() {
        var ui by mutableStateOf(LyricsUi(loading = true))
        rule.setContent { MeiroTheme { LyricsTab(ui, 0, UpNextActions(), Modifier.fillMaxSize()) } }
        rule.onNodeWithTag("q.lyr.spinner", useUnmergedTree = true).assertExists()
        ui = LyricsUi(lines, times, true, "Kaynak: LRCLIB")
        rule.waitForIdle()
        rule.onNodeWithTag("q.lyr.spinner", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("q.lyr.line1", useUnmergedTree = true).assertExists()
    }

    @Test fun scrollingHoldsTheListForThreeSecondsAndTheChipBringsItBack() {
        rule.mainClock.autoAdvance = false
        rule.setContent { MeiroTheme { LyricsTab(LyricsUi(lines, times, true, "Kaynak: LRCLIB"), 30_000, UpNextActions(), Modifier.fillMaxSize()) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).assertDoesNotExist()
        // The list placed itself two lines above the one being sung (our own scroll is not the listener's).
        rule.onNodeWithTag("q.lyr.line29", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("q.lyr.line30", useUnmergedTree = true).performTouchInput { swipeDown() }
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).assertExists()
        // The finger lifted: the list stays where it is for 3 s, then follows the song and the chip goes.
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).assertExists()
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).assertDoesNotExist()
        // Scrolled again, the chip's tap brings the list back at once.
        rule.onNodeWithTag("q.lyr.line30", useUnmergedTree = true).performTouchInput { swipeDown() }
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).performClick()
        // The click is taken at the next frame and the chip goes the one after.
        repeat(3) { rule.mainClock.advanceTimeBy(50); rule.waitForIdle() }
        rule.onNodeWithTag("q.lyr.back", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun aPullDownOrSidewaysLeavesTheLyricsAlone() {
        var committed = 0
        player { committed++ }
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(centerX, 300f), Offset(0f, 400f)) }
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(100f, 500f), Offset(200f, -20f)) }
        rule.waitForIdle()
        assertEquals(0, committed); assertFalse(pull.active)
        rule.onNodeWithTag("sheet", useUnmergedTree = true).assertDoesNotExist()
    }
}

package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.compare.Dirs
import com.muratkirazkaya.meiro.ui.components.Axis
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.Gestures
import com.muratkirazkaya.meiro.ui.components.LocalPlayerDragGuard
import com.muratkirazkaya.meiro.ui.components.LocalRowPlayNext
import com.muratkirazkaya.meiro.ui.components.PlayerPresence
import com.muratkirazkaya.meiro.ui.components.PlayerSlide
import com.muratkirazkaya.meiro.ui.components.blocksPlayerDrag
import com.muratkirazkaya.meiro.ui.components.playerClosedShare
import com.muratkirazkaya.meiro.ui.components.playerCloses
import com.muratkirazkaya.meiro.ui.components.playerDrag
import com.muratkirazkaya.meiro.ui.components.playerOpens
import com.muratkirazkaya.meiro.ui.components.LocalSheetProgress
import com.muratkirazkaya.meiro.ui.components.LocalTabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.Motion
import com.muratkirazkaya.meiro.ui.components.SheetPresence
import com.muratkirazkaya.meiro.ui.components.SheetProgress
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.components.TabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.blocksTabSwipe
import com.muratkirazkaya.meiro.ui.components.dragAxis
import com.muratkirazkaya.meiro.ui.components.rowSwipeCommits
import com.muratkirazkaya.meiro.ui.components.sheetCloses
import com.muratkirazkaya.meiro.ui.components.sheetTakesAfter
import com.muratkirazkaya.meiro.ui.components.sheetTakesBefore
import com.muratkirazkaya.meiro.ui.components.swipeDir
import com.muratkirazkaya.meiro.ui.components.swipeEnter
import com.muratkirazkaya.meiro.ui.components.swipeExit
import com.muratkirazkaya.meiro.ui.components.tabAfterSwipe
import com.muratkirazkaya.meiro.ui.components.tabSwipe
import com.muratkirazkaya.meiro.ui.components.tabSwipeCommits
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.screens.MenuSheetFrame
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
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

/**
 * The mock's touch gestures (`GEST` in the mock, "Dokunma hareketleri"): the numbers, the axis decision, the nested
 * scroll rule, and each gesture driven with real touch input: a sheet pulled down, a tab swipe, a row swiped to play
 * its track next. mdpi, so 1 px is 1 dp and 800 dp/s is 800 px/s.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class GestureTest {
    @get:Rule val rule = createComposeRule()

    private val flick = Gestures.FLICK_DP_S

    @Test fun numbersAreTheMocks() {
        val js = File(Dirs.mock, "index.html").readText()
        val gest = Regex("""const GEST = \{([^}]*)\}""").find(js)!!.groupValues[1]
        fun num(k: String) = Regex("""\b$k: ([0-9.]+)""").find(gest)!!.groupValues[1].toFloat()
        assertEquals(Gestures.FLICK_DP_S / 1000f, num("FLICK"), 1e-6f) // px per ms in the mock
        assertEquals(Gestures.SHEET_CLOSE, num("SHEET"), 1e-6f)
        assertEquals(Gestures.TAB_COMMIT, num("TAB"), 1e-6f)
        assertEquals(Gestures.ROW_COMMIT, num("ROW"), 1e-6f)
        assertEquals(Motion.TAB_SWIPE_MS.toFloat(), num("TAB_MS"), 0f)
        // The mock's 8 px slop is Android's 8 dp touch slop.
        assertEquals(8f, num("SLOP"), 0f)
        // The spring back is the sheet's own tween (the mock's .28s cubic-bezier(.2,0,0,1)).
        assertTrue(js.contains("BACK: 'transform .28s cubic-bezier(.2,0,0,1)'"))
    }

    @Test fun axisIsDecidedAfterTheSlopByTheLargerMove() {
        assertNull(dragAxis(5f, 5f, 8f))
        assertNull(dragAxis(-7.9f, 0f, 8f))
        assertEquals(Axis.X, dragAxis(-9f, 3f, 8f))
        assertEquals(Axis.Y, dragAxis(3f, 9f, 8f))
        assertEquals(Axis.Y, dragAxis(-6f, -6f, 8f)) // a tie stays vertical: lists keep scrolling
        assertEquals(Axis.X, dragAxis(30f, -29f, 8f))
    }

    @Test fun sheetClosesPast35PercentOrOnAFlickDown() {
        assertTrue(sheetCloses(36f, 100f, 0f, flick))
        assertFalse(sheetCloses(34f, 100f, 0f, flick))
        assertFalse(sheetCloses(34f, 100f, 349f, flick)) // under the flick speed the distance decides
        assertTrue(sheetCloses(10f, 100f, 351f, flick)) // a flick down closes whatever the distance
        assertFalse(sheetCloses(30f, 100f, -2000f, flick)) // flicked back up: stays
        assertFalse("a flick back up wins over a distance past 35%", sheetCloses(60f, 100f, -351f, flick))
    }

    @Test fun nestedScrollRule() {
        // Pulled down, a push up first lifts the sheet back, never past its place.
        assertEquals(-20f, sheetTakesBefore(50f, -20f), 0f)
        assertEquals(-50f, sheetTakesBefore(50f, -80f), 0f)
        assertEquals(0f, sheetTakesBefore(0f, -20f), 0f)
        assertEquals(0f, sheetTakesBefore(50f, 20f), 0f)
        // What the list (at its top) left of a pull down is the sheet's, unless this touch scrolled the list.
        assertEquals(12f, sheetTakesAfter(12f, listMoved = false), 0f)
        assertEquals(0f, sheetTakesAfter(12f, listMoved = true), 0f)
        assertEquals(0f, sheetTakesAfter(-12f, listMoved = false), 0f)
    }

    @Test fun tabSwipeRules() {
        assertTrue(tabSwipeCommits(-93f, 0f, 370f, flick)) // past 25% of 370
        assertFalse(tabSwipeCommits(-92f, 0f, 370f, flick))
        assertTrue(tabSwipeCommits(-30f, -900f, 370f, flick)) // a flick
        assertFalse(tabSwipeCommits(-30f, 900f, 370f, flick)) // a flick the other way does not count
        assertTrue(tabSwipeCommits(100f, 0f, 370f, flick))
        assertEquals(1, swipeDir(-10f)); assertEquals(-1, swipeDir(10f))
        assertEquals(Tab.Search, tabAfterSwipe(Tab.Home, 1))
        assertEquals(Tab.Library, tabAfterSwipe(Tab.Downloads, -1))
        assertNull(tabAfterSwipe(Tab.Home, -1))
        assertNull(tabAfterSwipe(Tab.Downloads, 1))
        // Only a swipe between two tabs slides; a tap (dir 0) and pages keep their own motion.
        assertTrue(swipeEnter(1, "home", "search") != null && swipeExit(-1, "search", "home") != null)
        assertNull(swipeEnter(0, "home", "search"))
        assertNull(swipeEnter(1, "home", "playlist/{id}"))
    }

    @Test fun rowSwipeRules() {
        assertTrue(rowSwipeCommits(-149f, 370f, 0f, flick))
        assertFalse(rowSwipeCommits(-147f, 370f, 0f, flick))
        assertTrue(rowSwipeCommits(-40f, 370f, -351f, flick))
        assertFalse(rowSwipeCommits(-40f, 370f, -349f, flick))
        assertFalse(rowSwipeCommits(0f, 370f, -900f, flick))
        assertFalse(rowSwipeCommits(-40f, 370f, 900f, flick))
        assertFalse("a flick back to the right wins over a pull past 40%", rowSwipeCommits(-200f, 370f, 400f, flick))
    }

    // ---- driven with touch input ----

    /** A slow, even move (48 ms a step, a little over a second): far below the 350 dp/s flick. */
    private fun TouchInjectionScope.slow(from: Offset, by: Offset, steps: Int = 24) {
        down(from)
        repeat(steps) { moveBy(Offset(by.x / steps, by.y / steps), delayMillis = 48) }
        up()
    }

    private fun TouchInjectionScope.fast(from: Offset, by: Offset) {
        down(from)
        repeat(4) { moveBy(Offset(by.x / 4, by.y / 4), delayMillis = 8) }
        up()
    }

    private var progress: SheetProgress? = null

    private fun sheet(listState: LazyListState?, onDismiss: () -> Unit): () -> Unit {
        var open by mutableStateOf<String?>("x")
        rule.setContent {
            MeiroTheme {
                SheetPresence(open) { _ ->
                    progress = LocalSheetProgress.current
                    MenuSheetFrame("t", SystemBars(36.dp, 16.dp), { onDismiss(); open = null }, tall = listState != null) {
                        if (listState != null) LazyColumn(Modifier.weight(1f).inv("t.list"), listState) { items(60) { Box(Modifier.fillMaxWidth().height(48.dp)) } }
                        else Box(Modifier.fillMaxWidth().height(300.dp).inv("t.body"))
                    }
                }
            }
        }
        rule.waitForIdle()
        return { open = "x" }
    }

    @Test fun sheetPulledHalfwayClosesAndAShortPullSlidesBack() {
        var dismissed = 0
        val reopen = sheet(null) { dismissed++ }
        val h = progress!!.height
        assertTrue("sheet measured, $h", h > 300f)
        // A short pull (20%) slides back, nothing closes, the scrim comes back.
        rule.onNodeWithTag("t.handle", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, h * 0.2f)) }
        rule.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(0f, progress!!.drag, 0.01f)
        assertEquals(1f, progress!!.dragKeep, 0f)
        // Halfway, slowly: closes the way the scrim does.
        rule.onNodeWithTag("t.handle", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, h * 0.5f)) }
        rule.waitForIdle()
        assertEquals(1, dismissed)
        // Opened again it starts with no pull; a short flick down from the body closes it.
        reopen(); rule.waitForIdle()
        assertEquals(0f, progress!!.drag, 0f)
        rule.onNodeWithTag("t.body", useUnmergedTree = true).performTouchInput { fast(center, Offset(0f, 60f)) }
        rule.waitForIdle()
        assertEquals(2, dismissed)
    }

    @Test fun sheetMidPullFollowsTheFingerAndFadesTheScrim() {
        var dismissed = 0
        sheet(null) { dismissed++ }
        val h = progress!!.height
        rule.onNodeWithTag("t.handle", useUnmergedTree = true).performTouchInput {
            down(center); repeat(10) { moveBy(Offset(0f, h * 0.03f)) }
        }
        rule.waitForIdle()
        assertEquals(h * 0.3f - 8f, progress!!.drag, 10f) // the finger's travel past the touch slop
        assertTrue(progress!!.dragKeep < 0.8f)
        rule.onNodeWithTag("t.handle", useUnmergedTree = true).performTouchInput { advanceEventTime(300); up() } // held still, then let go
        rule.waitForIdle()
        assertEquals("held, then let go under 35%: stays", 0, dismissed)
        assertEquals(0f, progress!!.drag, 0.01f)
    }

    @Test fun aScrolledListScrollsAndOnlyAListAtItsTopPullsTheSheet() {
        var dismissed = 0
        val scrolled = LazyListState(firstVisibleItemIndex = 20)
        sheet(scrolled) { dismissed++ }
        rule.onNodeWithTag("t.list", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, 300f)) }
        rule.waitForIdle()
        assertEquals("a scrolled list scrolls instead", 0, dismissed)
        assertTrue(scrolled.firstVisibleItemIndex < 20)
        assertEquals(0f, progress!!.drag, 0.01f)
        // At its top, a push up scrolls the list and the sheet stays.
        rule.runOnIdle { kotlinx.coroutines.runBlocking { scrolled.scrollToItem(0) } }
        rule.onNodeWithTag("t.list", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, -200f)) }
        rule.waitForIdle()
        assertEquals(0, dismissed)
        assertTrue(scrolled.firstVisibleItemIndex > 0)
        // At its top, a pull down in the list pulls the sheet and closes it.
        rule.runOnIdle { kotlinx.coroutines.runBlocking { scrolled.scrollToItem(0) } }
        rule.onNodeWithTag("t.list", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, progress!!.height * 0.5f)) }
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    private fun tabPage(got: MutableList<Int>, rowPlayed: MutableList<String>? = null): LazyListState {
        val guard = TabSwipeGuard()
        val list = LazyListState()
        rule.setContent {
            MeiroTheme {
                CompositionLocalProvider(
                    LocalTabSwipeGuard provides guard,
                    LocalRowPlayNext provides { more -> rowPlayed?.add("swipe"); more() },
                ) {
                    Column(Modifier.fillMaxSize().tabSwipe(true, guard) { got += it }.inv("page")) {
                        LazyRow(Modifier.blocksTabSwipe().height(100.dp).fillMaxWidth().inv("shelf")) { items(20) { Box(Modifier.size(100.dp)) } }
                        SongRow("row", SongRowData("k", "Şarkı", "Sanatçı · 3:00", true, false, true, CoverSpec()), false, { rowPlayed?.add("tap") }, Modifier.testTag("rowbox"), onMore = { rowPlayed?.add("more") })
                        LazyColumn(Modifier.weight(1f).inv("list"), list) { items(60) { Box(Modifier.fillMaxWidth().height(48.dp)) } }
                    }
                }
            }
        }
        rule.waitForIdle()
        return list
    }

    @Test fun tabSwipeBothWaysNotShortNotVerticalNotFromAShelf() {
        val got = mutableListOf<Int>()
        val list = tabPage(got)
        val node = rule.onNodeWithTag("list", useUnmergedTree = true)
        node.performTouchInput { slow(center, Offset(-width * 0.4f, 0f)) }
        rule.waitForIdle(); assertEquals(listOf(1), got)
        node.performTouchInput { slow(center, Offset(width * 0.4f, 6f)) }
        rule.waitForIdle(); assertEquals(listOf(1, -1), got)
        node.performTouchInput { slow(center, Offset(-width * 0.15f, 0f)) }
        rule.waitForIdle(); assertEquals("short and slow: nothing", listOf(1, -1), got)
        node.performTouchInput { fast(center, Offset(-width * 0.15f, 0f)) }
        rule.waitForIdle(); assertEquals("a flick", listOf(1, -1, 1), got)
        node.performTouchInput { slow(center, Offset(30f, -300f)) }
        rule.waitForIdle()
        assertEquals("vertical: the list scrolls, no tab", listOf(1, -1, 1), got)
        assertTrue(list.firstVisibleItemIndex > 0)
        rule.onNodeWithTag("shelf", useUnmergedTree = true).performTouchInput { slow(center, Offset(-width * 0.5f, 0f)) }
        rule.waitForIdle(); assertEquals("from a shelf: nothing", listOf(1, -1, 1), got)
    }

    @Test fun rowSwipePlaysNextPastFortyPercentAndWinsOverTheTabSwipe() {
        val got = mutableListOf<Int>()
        val row = mutableListOf<String>()
        tabPage(got, row)
        val node = rule.onNodeWithTag("rowbox", useUnmergedTree = true)
        // Past 40% of the row: the ⋮ action runs as "play next"; no tap, no tab.
        node.performTouchInput { slow(Offset(300f, centerY), Offset(-200f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf("swipe", "more"), row); assertEquals(emptyList<Int>(), got)
        // Under it: nothing.
        node.performTouchInput { slow(Offset(300f, centerY), Offset(-100f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf("swipe", "more"), row); assertEquals(emptyList<Int>(), got)
        // A flick left: plays next.
        node.performTouchInput { fast(Offset(300f, centerY), Offset(-60f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf("swipe", "more", "swipe", "more"), row)
        // To the right the row does nothing; it is the tab swipe's.
        node.performTouchInput { slow(Offset(50f, centerY), Offset(200f, 0f)) }
        rule.waitForIdle()
        assertEquals(4, row.size); assertEquals(listOf(-1), got)
        // Taps still work: the row and its ⋮.
        node.performClick(); rule.waitForIdle()
        rule.onNodeWithTag("row.moreBtn", useUnmergedTree = true).performClick(); rule.waitForIdle()
        assertEquals(listOf("swipe", "more", "swipe", "more", "tap", "more"), row)
    }

    @Test fun queueRowsWithADragHandleDoNotSwipe() {
        val row = mutableListOf<String>()
        rule.setContent {
            MeiroTheme {
                CompositionLocalProvider(LocalRowPlayNext provides { more -> row += "swipe"; more() }) {
                    SongRow("q", SongRowData("k", "Şarkı", "Sanatçı", true, false, true, CoverSpec()), false, {}, Modifier.testTag("qbox"), dragHandle = Modifier, onMore = { row += "more" })
                }
            }
        }
        // Quicker than the long press timeout (a row held for 400 ms opens its menu).
        rule.onNodeWithTag("qbox", useUnmergedTree = true).performTouchInput { down(Offset(300f, centerY)); repeat(24) { moveBy(Offset(-250f / 24f, 0f), delayMillis = 12) }; up() }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), row)
    }

    // ---- the full player and the mini player (D17) ----

    @Test fun playerNumbersAreTheSheetsAndTheMocksHandlesThem() {
        assertTrue(playerCloses(36f, 100f, 0f, flick)); assertFalse(playerCloses(34f, 100f, 349f, flick)); assertTrue(playerCloses(10f, 100f, 351f, flick))
        assertTrue(playerOpens(36f, 100f, 0f, flick)); assertFalse(playerOpens(34f, 100f, -349f, flick)); assertTrue(playerOpens(10f, 100f, -351f, flick))
        assertFalse("a flick down is not an opening", playerOpens(10f, 100f, 900f, flick))
        // 0 open, 1 closed: pulled down from open, raised from closed, never outside.
        assertEquals(0.25f, playerClosedShare(false, 25f, 100f), 1e-6f)
        assertEquals(0f, playerClosedShare(false, -30f, 100f), 0f)
        assertEquals(0.75f, playerClosedShare(true, -25f, 100f), 1e-6f)
        assertEquals(1f, playerClosedShare(true, 30f, 100f), 0f)
        val js = File(Dirs.mock, "index.html").readText()
        assertTrue(js.contains("g.kind = 'np'") && js.contains("g.kind = 'mini'"))
        assertTrue("the mock closes and opens with the sheet's 35% and the flick", js.contains("gGo(g.off, g.h, GEST.SHEET, v.y)") && js.contains("gGo(-g.off, g.h, GEST.SHEET, -v.y)"))
        assertTrue("not from the seek bar, not with a sheet open", js.contains("!open && st.npOpen && \$('np').contains(t) && !t.closest('.seek')"))
    }

    private val slide = PlayerSlide(0f)

    private fun player(startOpen: Boolean, onClose: () -> Unit = {}, onOpen: () -> Unit = {}): (Boolean) -> Unit {
        var open by mutableStateOf(startOpen)
        slide.closed = if (startOpen) 0f else 1f
        val guard = TabSwipeGuard()
        rule.setContent {
            MeiroTheme {
                CompositionLocalProvider(LocalPlayerDragGuard provides guard) {
                    Box(Modifier.fillMaxSize()) {
                        PlayerPresence(slide, open) {
                            Box(Modifier.fillMaxSize().playerDrag(slide, false, true, guard) { open = false; onClose() }.inv("np")) {
                                Box(Modifier.fillMaxWidth().height(40.dp).padding().blocksPlayerDrag().inv("seek"))
                            }
                        }
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp).playerDrag(slide, true, !open, null) { open = true; onOpen() }.inv("mini"))
                    }
                }
            }
        }
        rule.waitForIdle()
        return { open = it }
    }

    @Test fun playerFollowsAFingerPulledDownAndClosesPast35PercentOrOnAFlick() {
        var closed = 0
        val set = player(true, onClose = { closed++ })
        val h = slide.height
        assertTrue("measured, $h", h > 700f)
        // Held at 30%: it is under the finger (the touch slop is the finger's first 8 dp).
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput {
            down(Offset(centerX, 200f)); repeat(10) { moveBy(Offset(0f, h * 0.03f)) }
        }
        rule.waitForIdle()
        assertTrue("dragging", slide.dragging)
        assertEquals(0.3f, slide.closed, 0.03f)
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { advanceEventTime(300); up() }
        rule.waitForIdle()
        assertEquals("let go under 35%: it slides back, nothing closes", 0, closed)
        assertEquals(0f, slide.closed, 0.001f); assertFalse(slide.dragging)
        // A slow pull past 35% closes, and it slides on out of sight.
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(centerX, 200f), Offset(0f, h * 0.5f)) }
        rule.waitForIdle()
        assertEquals(1, closed); assertEquals(1f, slide.closed, 0.001f)
        rule.onNodeWithTag("np", useUnmergedTree = true).assertDoesNotExist()
        // Opened again, a short quick flick down closes it.
        set(true); rule.waitForIdle()
        assertEquals(0f, slide.closed, 0.001f)
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { fast(Offset(centerX, 200f), Offset(0f, 70f)) }
        rule.waitForIdle()
        assertEquals(2, closed)
    }

    /**
     * A quick short flick (4 steps of 10 px at 8 ms, 40 px in all, about 1200 px/s, far under 35%) closes the player and
     * the same 40 px pulled slowly does not. The speed is read with `addPointerInputChange` (the finger's own move) and not
     * from the finger's position inside the player's layer, which follows the finger and hardly changes on a phone. This
     * test cannot show that difference (a Robolectric layer does not move between two injected samples; the emulator
     * run in android/build/check/ux-w1/ does), it keeps the flick path itself closing.
     */
    @Test fun aShortFastFlickClosesThePlayerAndTheSameSlowPullDoesNot() {
        var closed = 0
        val set = player(true, onClose = { closed++ })
        val h = slide.height
        assertTrue("40 px is far under 35% of $h", 40f < 0.35f * h)
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput {
            down(Offset(centerX, 200f)); repeat(4) { moveBy(Offset(0f, 10f), delayMillis = 8) }; up()
        }
        rule.waitForIdle()
        assertEquals("a quick short flick closes", 1, closed)
        set(true); rule.waitForIdle()
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput {
            down(Offset(centerX, 200f)); repeat(4) { moveBy(Offset(0f, 10f), delayMillis = 100) }; up()
        }
        rule.waitForIdle()
        assertEquals("a slow short pull slides back", 1, closed)
    }

    @Test fun playerPullLeavesTheSeekBarSidewaysAndUpwardTouchesAlone() {
        var closed = 0
        player(true, onClose = { closed++ })
        val h = slide.height
        // Starting on the seek bar (a slider): the player does not move, however far it goes.
        rule.onNodeWithTag("seek", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, h * 0.6f)) }
        rule.waitForIdle()
        assertEquals(0, closed); assertEquals(0f, slide.closed, 0.001f)
        // Sideways and upward on the player: nothing.
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(centerX, 300f), Offset(h * 0.4f, 20f)) }
        rule.onNodeWithTag("np", useUnmergedTree = true).performTouchInput { slow(Offset(centerX, 500f), Offset(0f, -h * 0.4f)) }
        rule.waitForIdle()
        assertEquals(0, closed); assertEquals(0f, slide.closed, 0.001f)
    }

    @Test fun miniPlayerSwipedUpRaisesThePlayerUnderTheFingerAndOpensPast35PercentOrOnAFlick() {
        var opened = 0
        val set = player(false, onOpen = { opened++ })
        val h = slide.height
        rule.onNodeWithTag("np", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("mini", useUnmergedTree = true).performTouchInput {
            down(center); repeat(10) { moveBy(Offset(0f, -h * 0.03f)) }
        }
        rule.waitForIdle()
        assertTrue(slide.dragging)
        assertEquals("risen by about 30%", 0.7f, slide.closed, 0.03f)
        rule.onNodeWithTag("np", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("mini", useUnmergedTree = true).performTouchInput { advanceEventTime(300); up() }
        rule.waitForIdle()
        assertEquals("under 35% it goes back down", 0, opened)
        assertEquals(1f, slide.closed, 0.001f)
        rule.onNodeWithTag("np", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("mini", useUnmergedTree = true).performTouchInput { slow(center, Offset(0f, -h * 0.5f)) }
        rule.waitForIdle()
        assertEquals(1, opened); assertEquals(0f, slide.closed, 0.001f)
        rule.onNodeWithTag("np", useUnmergedTree = true).assertExists()
        set(false); rule.waitForIdle()
        assertEquals(1f, slide.closed, 0.001f)
        rule.onNodeWithTag("mini", useUnmergedTree = true).performTouchInput { fast(center, Offset(0f, -60f)) }
        rule.waitForIdle()
        assertEquals("a flick up opens", 2, opened)
    }
}

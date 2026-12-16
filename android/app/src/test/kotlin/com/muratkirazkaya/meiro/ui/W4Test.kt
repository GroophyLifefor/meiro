package com.muratkirazkaya.meiro.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.muratkirazkaya.meiro.ui.compare.Dirs
import com.muratkirazkaya.meiro.ui.components.Axis
import com.muratkirazkaya.meiro.ui.components.BACKDROP_MS
import com.muratkirazkaya.meiro.ui.components.Crossing
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.Gestures
import com.muratkirazkaya.meiro.ui.components.Haptics
import com.muratkirazkaya.meiro.ui.components.LocalPlayerDragGuard
import com.muratkirazkaya.meiro.ui.components.LocalRowPlayNext
import com.muratkirazkaya.meiro.ui.components.LocalTabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.MiniPlayer
import com.muratkirazkaya.meiro.ui.components.MiniState
import com.muratkirazkaya.meiro.ui.components.Motion
import com.muratkirazkaya.meiro.ui.components.PLAY_PRESS
import com.muratkirazkaya.meiro.ui.components.PlayerPresence
import com.muratkirazkaya.meiro.ui.components.PlayerSlide
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.SongRow
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.TabSwipeGuard
import com.muratkirazkaya.meiro.ui.components.dragAxis
import com.muratkirazkaya.meiro.ui.components.hueColours
import com.muratkirazkaya.meiro.ui.components.coverBrush
import com.muratkirazkaya.meiro.ui.components.playerDrag
import com.muratkirazkaya.meiro.ui.components.pressClickable
import com.muratkirazkaya.meiro.ui.components.rememberCoverBackdrop
import com.muratkirazkaya.meiro.ui.components.rowProgress
import com.muratkirazkaya.meiro.ui.components.rowResisted
import com.muratkirazkaya.meiro.ui.components.rowSwipeCommits
import com.muratkirazkaya.meiro.ui.components.settleCommits
import com.muratkirazkaya.meiro.ui.components.skipCommits
import com.muratkirazkaya.meiro.ui.components.skipDir
import com.muratkirazkaya.meiro.ui.components.tabSwipe
import com.muratkirazkaya.meiro.ui.components.tabSwipeCommits
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.NowPlayingActions
import com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.UpNextActions
import com.muratkirazkaya.meiro.ui.screens.UpNextSheet
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroColors
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private fun mockJs() = File(Dirs.mock, "index.html").readText()

/** UX pass W4, the numbers and rules: the mock's GEST constants and the one release rule, against the app's. */
class W4MappingTest {
    private val flick = Gestures.FLICK_DP_S

    @Test fun theFlickIs350AndMatchesTheMock() {
        assertEquals(350f, flick, 0f)
        val gest = Regex("""const GEST = \{([^}]*)\}""").find(mockJs())!!.groupValues[1]
        fun num(k: String) = Regex("""\b$k: ([0-9.]+)""").find(gest)!!.groupValues[1].toFloat()
        assertEquals(flick / 1000f, num("FLICK"), 1e-6f) // px per ms in the mock
        assertEquals(Gestures.ROW_STOP, num("ROW_STOP"), 1e-6f)
        assertEquals(Gestures.SKIP_COMMIT, num("SKIP"), 1e-6f)
        assertEquals("Android's long press timeout", 400f, num("LONG"), 0f)
    }

    @Test fun theMocksReleaseRuleIsTheAppsRule() {
        val js = mockJs()
        assertTrue(js.contains("function gGo(dist, size, share, toward){ return Math.abs(toward) > GEST.FLICK ? toward > 0 : dist > share * size; }"))
        // Every kind of let go in the mock goes through it.
        for (call in listOf("gGo(g.off, g.h, GEST.SHEET, v.y)", "gGo(-g.off, g.h, GEST.SHEET, -v.y)", "gGo(-g.off, g.el.offsetWidth, GEST.ROW, -v.x)",
            "gGo(Math.abs(g.off), w, GEST.TAB, dir > 0 ? -v.x : v.x)", "gGo(Math.abs(g.off), w, GEST.SKIP, dir > 0 ? -v.x : v.x)")) {
            assertTrue(call, js.contains(call))
        }
        assertFalse("no distance-or-speed rule is left in the mock", js.contains("|| v.y > GEST.FLICK") || js.contains("|| v.x < -GEST.FLICK"))
    }

    @Test fun aFlickDecidesBySignAboveTheThresholdAndADragByDistanceBelowIt() {
        // Above the threshold: the sign alone, whatever the distance.
        assertTrue(settleCommits(1f, 100f, 0.35f, 351f, flick))
        assertFalse(settleCommits(99f, 100f, 0.35f, -351f, flick))
        // At or below it: the distance (35% here).
        assertFalse(settleCommits(34f, 100f, 0.35f, 350f, flick))
        assertTrue(settleCommits(36f, 100f, 0.35f, -350f, flick))
        assertTrue(settleCommits(36f, 100f, 0.35f, 0f, flick))
        assertFalse(settleCommits(0f, 100f, 0.35f, 0f, flick))
    }

    @Test fun everyGestureUsesThatRule() {
        // Sheet and player (down), mini player (up), lyrics (up), row (left), tab and skip (either side).
        assertTrue(com.muratkirazkaya.meiro.ui.components.sheetCloses(5f, 100f, 400f, flick))
        assertFalse(com.muratkirazkaya.meiro.ui.components.sheetCloses(90f, 100f, -400f, flick))
        assertTrue(com.muratkirazkaya.meiro.ui.components.playerOpens(5f, 100f, -400f, flick))
        assertFalse(com.muratkirazkaya.meiro.ui.components.playerOpens(90f, 100f, 400f, flick))
        assertTrue(com.muratkirazkaya.meiro.ui.components.lyricsOpens(5f, 1000f, -400f, flick))
        assertTrue(rowSwipeCommits(-10f, 370f, -400f, flick))
        assertFalse(rowSwipeCommits(-300f, 370f, 400f, flick))
        assertTrue(tabSwipeCommits(-10f, -400f, 370f, flick)); assertTrue(tabSwipeCommits(10f, 400f, 370f, flick))
        assertFalse(tabSwipeCommits(-300f, 400f, 370f, flick)); assertFalse(tabSwipeCommits(300f, -400f, 370f, flick))
        assertTrue(skipCommits(-10f, -400f, 354f, flick)); assertTrue(skipCommits(10f, 400f, 354f, flick))
        assertFalse(skipCommits(-10f, 0f, 354f, flick)); assertTrue(skipCommits(-107f, 0f, 354f, flick)); assertFalse(skipCommits(-105f, 0f, 354f, flick))
        assertEquals(1, skipDir(-5f)); assertEquals(-1, skipDir(5f))
    }

    @Test fun theTabAxisIsLockedAtTwoToOne() {
        assertEquals(Axis.Y, dragAxis(30f, 20f, 8f, Gestures.TAB_AXIS_RATIO))   // 1.5 : 1, a diagonal: the list's
        assertEquals(Axis.Y, dragAxis(40f, 20f, 8f, Gestures.TAB_AXIS_RATIO))   // exactly 2 : 1 is not more than twice
        assertEquals(Axis.X, dragAxis(41f, 20f, 8f, Gestures.TAB_AXIS_RATIO))
        assertEquals(Axis.X, dragAxis(-60f, 5f, 8f, Gestures.TAB_AXIS_RATIO))
        assertNull(dragAxis(5f, 5f, 8f, Gestures.TAB_AXIS_RATIO))
        // The other gestures keep the plain rule.
        assertEquals(Axis.X, dragAxis(30f, 20f, 8f))
        assertEquals(2f, Gestures.TAB_AXIS_RATIO, 0f)
        assertTrue(mockJs().contains("const x2 = Math.abs(dx) > 2 * Math.abs(dy);") && mockJs().contains("else if (x2 && g.tab) g.kind = 'tab';"))
    }

    @Test fun theRowGivesWayPast60PercentAndItsGlyphGrowsToTheCommitPoint() {
        assertEquals(100f, rowResisted(100f, 370f), 0f)
        assertEquals(222f, rowResisted(222f, 370f), 0f)
        assertEquals(222f + 78f / 3f, rowResisted(300f, 370f), 1e-4f)
        assertEquals(0f, rowProgress(0f, 370f), 0f)
        assertEquals(0.5f, rowProgress(74f, 370f), 1e-6f)
        assertEquals(1f, rowProgress(148f, 370f), 0f)
        assertEquals(1f, rowProgress(300f, 370f), 0f)
        val js = mockJs()
        assertTrue(js.contains("function gRow(raw, w){ const stop = GEST.ROW_STOP * w; return raw <= stop ? raw : stop + (raw - stop) / 3; }"))
        assertTrue(js.contains("g.act.classList.toggle('go', p >= 1)") && js.contains(".swipeact.go{background:var(--primary-container)"))
    }

    @Test fun theSettleSpringIsCriticallyDampedAtStiffness500() {
        assertEquals(1f, Motion.SETTLE_DAMPING, 0f)
        assertEquals(500f, Motion.SETTLE_STIFFNESS, 0f)
        val s: SpringSpec<Float> = Motion.settleSpec()
        assertEquals(1f, s.dampingRatio, 0f); assertEquals(500f, s.stiffness, 0f)
    }

    @Test fun crossingTellsOncePerCrossingNotPerFrame() {
        val c = Crossing()
        assertNull(c.update(false)); assertNull(c.update(false))
        assertEquals(Haptics.Cross, c.update(true))
        assertNull(c.update(true)); assertNull(c.update(true)); assertNull(c.update(true))
        assertEquals(Haptics.CrossBack, c.update(false))
        assertNull(c.update(false))
        assertEquals(Haptics.Cross, c.update(true))
        c.reset()
        assertEquals("a new touch starts on the near side", Haptics.Cross, c.update(true))
    }

    @Test fun thePressedStateIsTheMocks() {
        val js = mockJs()
        assertTrue(js.contains(".ibtn:active{background:var(--surface-container-high)}"))
        assertTrue(js.contains(".row:active{background:var(--surface-container)}"))
        assertTrue(js.contains(".mi:active{background:var(--surface-container-high)}"))
        assertTrue(js.contains(".ctrls .pp:active,.hero .actions .play:active,.mini .ibtn[data-act=\"toggle\"]:active{transform:scale(.96)}"))
        assertEquals(0.96f, PLAY_PRESS, 0f)
    }

    @Test fun theHueFallbackIsTheMocksGradient() {
        val (a, b) = hueColours(10)
        assertEquals(Color.hsl(10f, 0.55f, 0.52f), a)
        assertEquals(Color.hsl(80f, 0.60f, 0.26f), b)
        assertEquals(400, BACKDROP_MS)
    }
}

/** A haptic feedback that writes down what it was asked for. */
class RecordingHaptics : HapticFeedback {
    val events = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { events += hapticFeedbackType }
}

/** UX pass W4, driven with real touch input: pressed states, long press, haptics once per crossing, release physics, the swipes on the players. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W4ScreenTest {
    @get:Rule val rule = createComposeRule()

    private val haptics = RecordingHaptics()
    private lateinit var colors: MeiroColors

    private fun TouchInjectionScope.slow(from: Offset, by: Offset, steps: Int = 24) {
        down(from); repeat(steps) { moveBy(Offset(by.x / steps, by.y / steps), delayMillis = 48) }; up()
    }

    private fun TouchInjectionScope.fast(from: Offset, by: Offset) {
        down(from); repeat(4) { moveBy(Offset(by.x / 4, by.y / 4), delayMillis = 8) }; up()
    }

    private fun content(block: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                MeiroTheme { colors = Meiro.colors; block() }
            }
        }
        rule.waitForIdle()
    }

    private val out = File(System.getProperty("roborazzi.output.dir") ?: "build/check/roborazzi").absoluteFile.parentFile.resolve("ux-w4-tests").also { it.mkdirs() }
    private var shots = 0

    /** What a node drew (Roborazzi's capture: Compose's own captureToImage cannot run on the JVM), also kept as a frame. */
    private fun shot(node: androidx.compose.ui.test.SemanticsNodeInteraction, name: String): android.graphics.Bitmap {
        val f = File(out, "${javaClass.simpleName}-${shots++}-$name.png")
        node.captureRoboImage(f.path)
        return android.graphics.BitmapFactory.decodeFile(f.path)
    }

    // ---- pressed state ----

    @Test fun aPressedElementShowsTheMocksOverlayAndLosesItOnRelease() {
        content {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Box(Modifier.size(100.dp).testTag("btn").background(Color.White).pressClickable(Color(0xFFFF0000)) {})
            }
        }
        val node = rule.onNodeWithTag("btn")
        assertEquals(Color.White.toArgb(), shot(node, "px").getPixel(50, 50))
        node.performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals("pressed: the overlay colour", Color(0xFFFF0000).toArgb(), shot(node, "px").getPixel(50, 50))
        node.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("released: back", Color.White.toArgb(), shot(node, "px").getPixel(50, 50))
    }

    @Test fun thePlayButtonsShrinkTo96PercentWhilePressed() {
        rule.mainClock.autoAdvance = true
        content {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Box(Modifier.size(100.dp).testTag("play").pressClickable(scale = PLAY_PRESS) {}.background(Color.Black))
            }
        }
        val node = rule.onNodeWithTag("play")
        assertEquals("at rest the button fills its box", Color.Black.toArgb(), shot(node, "px").getPixel(0, 50))
        node.performTouchInput { down(center) }
        rule.waitForIdle()
        // 4% of 100 px is 2 px on each side: the outermost pixels are the page's white now, the middle is still black.
        assertEquals(Color.White.toArgb(), shot(node, "px").getPixel(0, 50))
        assertEquals(Color.Black.toArgb(), shot(node, "px").getPixel(50, 50))
        node.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(Color.Black.toArgb(), shot(node, "px").getPixel(0, 50))
    }

    @Test fun aSongRowIsPaintedWithTheSurfaceContainerWhilePressedAndAMenuItemWithTheHighOne() {
        content {
            Column(Modifier.fillMaxSize().background(Color.White)) {
                SongRow("row", SongRowData("k", "Şarkı", "Sanatçı · 3:00", true, false, true, CoverSpec()), false, {}, Modifier.testTag("rowbox"))
                com.muratkirazkaya.meiro.ui.screens.MenuItem("mi", com.muratkirazkaya.meiro.ui.icons.MeiroIcons.More, "Menü", {})
            }
        }
        val row = rule.onNodeWithTag("rowbox")
        row.performTouchInput { down(Offset(width - 150f, 4f)) }
        rule.waitForIdle()
        assertEquals(colors.surfaceContainer.toArgb(), shot(row, "px").getPixel(200, 4))
        row.performTouchInput { up() }
        val mi = rule.onNodeWithTag("mi")
        mi.performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals(colors.surfaceContainerHigh.toArgb(), shot(mi, "px").getPixel(5, 5))
        mi.performTouchInput { up() }
    }

    // ---- long press ----

    @Test fun aLongPressOnASongRowOpensItsMenuWithOneHapticAndATapDoesNot() {
        val got = mutableListOf<String>()
        content {
            SongRow("row", SongRowData("k", "Şarkı", "Sanatçı · 3:00", true, false, true, CoverSpec()), false, { got += "tap" }, Modifier.testTag("rowbox"), onMore = { got += "more" })
        }
        val node = rule.onNodeWithTag("rowbox")
        node.performClick(); rule.waitForIdle()
        assertEquals(listOf("tap"), got); assertEquals(emptyList<HapticFeedbackType>(), haptics.events)
        node.performTouchInput { longClick(Offset(100f, 10f)) }
        rule.waitForIdle()
        assertEquals("the long press runs the ⋮ action, no second tap", listOf("tap", "more"), got)
        assertEquals("one haptic, not two", listOf(Haptics.PickUp), haptics.events)
    }

    @Test fun aRowWithoutAMenuHasNoLongPress() {
        val got = mutableListOf<String>()
        content {
            SongRow("row", SongRowData("k", "Şarkı", "Sanatçı", true, false, true, CoverSpec(), menu = false), false, { got += "tap" }, Modifier.testTag("rowbox"), onMore = { got += "more" })
        }
        rule.onNodeWithTag("rowbox").performTouchInput { longClick(Offset(100f, 10f)) }
        rule.waitForIdle()
        assertEquals("held and let go it is only a tap: no menu, no tick", listOf("tap"), got)
        assertEquals(emptyList<HapticFeedbackType>(), haptics.events)
    }

    @Test fun movingBeforeTheLongPressTimeoutMakesNoLongPress() {
        val got = mutableListOf<String>()
        content {
            SongRow("row", SongRowData("k", "Şarkı", "Sanatçı", true, false, true, CoverSpec()), false, {}, Modifier.testTag("rowbox"), onMore = { got += "more" })
        }
        rule.onNodeWithTag("rowbox").performTouchInput { slow(Offset(100f, 10f), Offset(0f, 150f)) }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), got)
    }

    // ---- the row swipe ----

    private fun rowPage(played: MutableList<String>) = content {
        CompositionLocalProvider(LocalRowPlayNext provides { more -> played += "swipe"; more() }) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                SongRow("row", SongRowData("k", "Şarkı", "Sanatçı · 3:00", true, false, true, CoverSpec()), false, {}, Modifier.testTag("rowbox"), onMore = { played += "more" })
            }
        }
    }

    @Test fun theRowSwipeTicksOncePerCrossingOfFortyPercentBothWays() {
        val played = mutableListOf<String>()
        rowPage(played)
        val node = rule.onNodeWithTag("rowbox")
        node.performTouchInput {
            down(Offset(340f, 32f))
            repeat(10) { moveBy(Offset(-10f, 0f), delayMillis = 48) }   // 100 px: under 148
        }
        assertEquals("under 40%: nothing yet", emptyList<HapticFeedbackType>(), haptics.events)
        node.performTouchInput { repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 160 px: past
        assertEquals(listOf(Haptics.Cross), haptics.events)
        node.performTouchInput { repeat(10) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 260 px, past the resistance too
        assertEquals("staying past it ticks no more", listOf(Haptics.Cross), haptics.events)
        node.performTouchInput { repeat(16) { moveBy(Offset(10f, 0f), delayMillis = 48) } } // back to 100 px
        assertEquals(listOf(Haptics.Cross, Haptics.CrossBack), haptics.events)
        node.performTouchInput { repeat(7) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 170 px again
        assertEquals(listOf(Haptics.Cross, Haptics.CrossBack, Haptics.Cross), haptics.events)
        node.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("let go past 40%: plays next", listOf("swipe", "more"), played)
    }

    @Test fun theRowsRoomFlipsFromTheNeutralToThePrimaryContainerAtTheCommitPointAndTheRowGivesWayPast60Percent() {
        val played = mutableListOf<String>()
        rowPage(played)
        val node = rule.onNodeWithTag("rowbox")
        node.performTouchInput { down(Offset(340f, 32f)); repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 60 px, 16%
        rule.waitForIdle()
        val root = rule.onRoot()
        assertEquals("before the commit point: the neutral room", colors.surfaceContainerHigh.toArgb(), shot(root, "px").getPixel(367, 4))
        node.performTouchInput { repeat(10) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 160 px, past 40%
        rule.waitForIdle()
        assertEquals("past it: the primary container", colors.primaryContainer.toArgb(), shot(root, "px").getPixel(367, 4))
        // Resistance: 100 more px of finger past 60% (222) move the row by a third.
        node.performTouchInput { repeat(20) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 360 px of finger
        rule.waitForIdle()
        val shown = 222f + (360f - 222f) / 3f
        val bounds = rule.onNodeWithTag("row.cover", useUnmergedTree = true).getBoundsInRoot()
        assertEquals("the cover started 16 dp from the left", 16f - shown, bounds.left.value, 3f)
        node.performTouchInput { up() }
        rule.waitForIdle()
    }

    @Test fun theRowSpringsBackWithTheFingersSpeedAndSettlesAtRest() {
        val played = mutableListOf<String>()
        rowPage(played)
        val node = rule.onNodeWithTag("rowbox")
        node.performTouchInput { fast(Offset(340f, 32f), Offset(-60f, 0f)) }
        rule.waitForIdle()
        assertEquals("a flick left plays next", listOf("swipe", "more"), played)
        assertEquals(16f, rule.onNodeWithTag("row.cover", useUnmergedTree = true).getBoundsInRoot().left.value, 0.6f)
        node.performTouchInput { slow(Offset(340f, 32f), Offset(-60f, 0f)) }
        rule.waitForIdle()
        assertEquals("a short slow drag does not", 2, played.size)
        assertEquals(16f, rule.onNodeWithTag("row.cover", useUnmergedTree = true).getBoundsInRoot().left.value, 0.6f)
    }

    // ---- the tab swipe's axis ----

    @Test fun aTabSwipeNeedsTwiceAsMuchAcrossAsDown() {
        val got = mutableListOf<Int>()
        val guard = TabSwipeGuard()
        content {
            CompositionLocalProvider(LocalTabSwipeGuard provides guard) {
                Box(Modifier.fillMaxSize().tabSwipe(true, guard) { got += it }.inv("page"))
            }
        }
        val node = rule.onNodeWithTag("page")
        node.performTouchInput { slow(center, Offset(-150f, 100f)) }   // 1.5 : 1
        rule.waitForIdle(); assertEquals("a diagonal is not a tab swipe", emptyList<Int>(), got)
        node.performTouchInput { slow(center, Offset(-150f, 60f)) }    // 2.5 : 1
        rule.waitForIdle(); assertEquals(listOf(1), got)
        assertEquals("the tab swipe's commit ticks once", listOf(Haptics.Commit), haptics.events)
    }

    // ---- the full player's pull ----

    private val slide = PlayerSlide(0f)

    private fun playerPage(onClose: () -> Unit = {}): () -> Boolean {
        var open by mutableStateOf(true)
        slide.closed = 0f
        val guard = TabSwipeGuard()
        content {
            CompositionLocalProvider(LocalPlayerDragGuard provides guard) {
                Box(Modifier.fillMaxSize()) {
                    PlayerPresence(slide, open) {
                        Box(Modifier.fillMaxSize().playerDrag(slide, false, true, guard) { open = false; onClose() }.inv("np"))
                    }
                }
            }
        }
        return { open }
    }

    @Test fun aFastShortFlickDownClosesThePlayerAndASlowShortDragDoesNot() {
        val isOpen = playerPage()
        val h = slide.height
        assertTrue(h > 700f)
        rule.onNodeWithTag("np").performTouchInput { slow(Offset(185f, 200f), Offset(0f, h * 0.08f)) } // 8%, slowly
        rule.waitForIdle()
        assertTrue("slow and short: stays open", isOpen())
        assertEquals(0f, slide.closed, 1e-3f)
        rule.onNodeWithTag("np").performTouchInput { fast(Offset(185f, 200f), Offset(0f, h * 0.08f)) } // 8% in 32 ms: about 2000 px/s
        rule.waitForIdle()
        assertFalse("fast and short: closes", isOpen())
        assertEquals(1f, slide.closed, 1e-3f)
    }

    @Test fun aFlickBackUpAfterPullingPast35PercentKeepsThePlayerOpen() {
        val isOpen = playerPage()
        val h = slide.height
        rule.onNodeWithTag("np").performTouchInput {
            down(Offset(185f, 200f))
            repeat(24) { moveBy(Offset(0f, h * 0.4f / 24f), delayMillis = 48) } // 40% down, slowly
            repeat(4) { moveBy(Offset(0f, -12f), delayMillis = 8) }              // then a quick flick back up
            up()
        }
        rule.waitForIdle()
        assertTrue("past 35% but flicked back up: the direction wins", isOpen())
        assertEquals(0f, slide.closed, 1e-3f)
    }

    @Test fun thePullTicksOnceWhenItPasses35PercentAndOnceWhenItComesBack() {
        playerPage()
        val h = slide.height
        val node = rule.onNodeWithTag("np")
        node.performTouchInput { down(Offset(185f, 200f)); repeat(10) { moveBy(Offset(0f, h * 0.02f), delayMillis = 48) } } // 20%
        assertEquals(emptyList<HapticFeedbackType>(), haptics.events)
        node.performTouchInput { repeat(10) { moveBy(Offset(0f, h * 0.02f), delayMillis = 48) } }                          // 40%
        assertEquals(listOf(Haptics.Cross), haptics.events)
        node.performTouchInput { repeat(5) { moveBy(Offset(0f, h * 0.02f), delayMillis = 48) } }                           // 50%: no more
        assertEquals(listOf(Haptics.Cross), haptics.events)
        node.performTouchInput { repeat(10) { moveBy(Offset(0f, -h * 0.02f), delayMillis = 48) } }                         // 30%
        assertEquals(listOf(Haptics.Cross, Haptics.CrossBack), haptics.events)
        node.performTouchInput { up() }
        rule.waitForIdle()
    }

    @Test fun aLetGoStartsTheSettleFromTheFingersSpeed() {
        val isOpen = playerPage()
        val h = slide.height
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("np").performTouchInput { fast(Offset(185f, 200f), Offset(0f, h * 0.08f)) }
        assertFalse(isOpen())
        // The release speed (share of the height per second, down positive) waits for the settle to take it.
        val v = slide.releaseVelocity
        assertNotNull(v)
        assertTrue("a downward flick of about 2000 px/s: $v", v!! * h > 1000f)
        frames(4)
        assertNull("taken by the settle", slide.releaseVelocity)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1f, slide.closed, 1e-3f)
    }

    // ---- the mini player and the cover ----

    private fun mini(next: MutableList<String>) = content {
        Box(Modifier.fillMaxSize()) {
            MiniPlayer(SampleMini, Modifier.align(Alignment.Center), onNext = { next += "next" }, onPrev = { next += "prev" }, onOpen = { next += "open" })
        }
    }

    @Test fun theMiniPlayerFollowsASidewaysFingerAndSkipsPastThirtyPercent() {
        val got = mutableListOf<String>()
        mini(got)
        val node = rule.onNodeWithTag("mini")
        val left0 = node.getBoundsInRoot().left.value
        node.performTouchInput { down(center); repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 60 px, 17%
        rule.waitForIdle()
        assertEquals("it follows the finger", left0 - 60f, node.getBoundsInRoot().left.value, 2f)
        assertEquals("under 30%: no tick yet", emptyList<HapticFeedbackType>(), haptics.events)
        node.performTouchInput { repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) } } // 120 px, past 30% of 354
        assertEquals(listOf(Haptics.Cross), haptics.events)
        node.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("to the left: the next track", listOf("next"), got)
        assertEquals("and it comes to rest", left0, node.getBoundsInRoot().left.value, 0.6f)
        node.performTouchInput { slow(center, Offset(120f, 0f)) }
        rule.waitForIdle()
        assertEquals("to the right: the one before", listOf("next", "prev"), got)
    }

    @Test fun aShortSlowDragOnTheMiniPlayerSpringsBackAndAFlickSkips() {
        val got = mutableListOf<String>()
        mini(got)
        val node = rule.onNodeWithTag("mini")
        val left0 = node.getBoundsInRoot().left.value
        node.performTouchInput { slow(center, Offset(-60f, 0f)) }
        rule.waitForIdle()
        assertEquals("under 30% and slow: nothing", emptyList<String>(), got)
        assertEquals(left0, node.getBoundsInRoot().left.value, 0.6f)
        node.performTouchInput { fast(center, Offset(-40f, 0f)) }
        rule.waitForIdle()
        assertEquals("a flick", listOf("next"), got)
        node.performTouchInput { fast(center, Offset(40f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf("next", "prev"), got)
        node.performClick(); rule.waitForIdle()
        assertEquals("a tap still opens the player", listOf("next", "prev", "open"), got)
    }

    @Test fun aVerticalDragOnTheMiniPlayerIsNotASkip() {
        val got = mutableListOf<String>()
        mini(got)
        rule.onNodeWithTag("mini", useUnmergedTree = true).performTouchInput { slow(center, Offset(10f, -80f)) }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), got)
    }

    @Test fun theFullPlayersCoverFollowsASidewaysFingerAndSkips() {
        val got = mutableListOf<String>()
        content {
            NowPlayingScreen(
                MockNp, SystemBars(36.dp, 16.dp),
                NowPlayingActions(onNext = { got += "next" }, onPrev = { got += "prev" }),
            )
        }
        val art = rule.onNodeWithTag("np.art", useUnmergedTree = true)
        val left0 = art.getBoundsInRoot().left.value
        art.performTouchInput { down(center); repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) } }
        rule.waitForIdle()
        assertEquals(left0 - 60f, art.getBoundsInRoot().left.value, 2f)
        art.performTouchInput { repeat(6) { moveBy(Offset(-10f, 0f), delayMillis = 48) }; up() }
        rule.waitForIdle()
        assertEquals(listOf("next"), got)
        art.performTouchInput { slow(center, Offset(20f, 0f)) }
        rule.waitForIdle()
        assertEquals("a short slow drag springs back", listOf("next"), got)
        assertEquals(left0, art.getBoundsInRoot().left.value, 0.6f)
        art.performTouchInput { fast(center, Offset(40f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf("next", "prev"), got)
    }

    // ---- the full player's other ticks ----

    @Test fun grabbingTheSeekKnobTicksOnceWhateverTheDragDoes() {
        content { NowPlayingScreen(MockNp, SystemBars(36.dp, 16.dp), NowPlayingActions()) }
        rule.onNodeWithTag("np.seek.line", useUnmergedTree = true).performTouchInput { down(center); repeat(6) { moveBy(Offset(10f, 0f), delayMillis = 48) }; up() }
        rule.waitForIdle()
        assertEquals("one tick for the grab, none while it moves", listOf(Haptics.Grab), haptics.events)
    }

    @Test fun theHeartTicksOnWhenItLikesAndOffWhenItUnlikes() {
        val liked = mutableListOf<String>()
        var ui by mutableStateOf(MockNp.copy(liked = false))
        content { NowPlayingScreen(ui, SystemBars(36.dp, 16.dp), NowPlayingActions(onLike = { liked += "like" })) }
        rule.onNodeWithTag("np.likeBtn", useUnmergedTree = true).performClick(); rule.waitForIdle()
        assertEquals(listOf(Haptics.On), haptics.events)
        ui = ui.copy(liked = true); rule.waitForIdle()
        rule.onNodeWithTag("np.likeBtn", useUnmergedTree = true).performClick(); rule.waitForIdle()
        assertEquals(listOf(Haptics.On, Haptics.Off), haptics.events)
        assertEquals(listOf("like", "like"), liked)
    }

    @Test fun theQueuePickUpAndEachSlotCrossedTick() {
        content { UpNextSheet(MockUpNext, true, SystemBars(36.dp, 16.dp), UpNextActions(), LazyListState()) }
        val handle = rule.onNodeWithTag("q.song2.drag", useUnmergedTree = true)
        handle.performTouchInput { down(center); moveBy(Offset(0f, 12f), delayMillis = 48); moveBy(Offset(0f, 12f), delayMillis = 48); moveBy(Offset(0f, 12f), delayMillis = 48) }
        rule.waitForIdle()
        assertEquals("the pick-up: one firm tick", listOf(Haptics.PickUp), haptics.events)
        handle.performTouchInput { repeat(4) { moveBy(Offset(0f, 12f), delayMillis = 48) } } // 84 px: into the next row
        rule.waitForIdle()
        assertEquals("one slot crossed", listOf(Haptics.PickUp, Haptics.Slot), haptics.events)
        handle.performTouchInput { repeat(2) { moveBy(Offset(0f, 2f), delayMillis = 48) }; up() }
        rule.waitForIdle()
        assertEquals("staying in the slot: no more", listOf(Haptics.PickUp, Haptics.Slot), haptics.events)
    }

    // ---- the mini player appears, the bottom bar's pill ----

    @Test fun theMiniPlayerSlidesInAndOutInsteadOfPopping() {
        var mini by mutableStateOf<MiniState?>(null)
        rule.mainClock.autoAdvance = false
        content {
            MeiroShell(com.muratkirazkaya.meiro.ui.components.Tab.Home, {}, SystemBars(36.dp, 16.dp), mini) { Box(Modifier.fillMaxSize()) }
        }
        rule.onNodeWithTag("mini", useUnmergedTree = true).assertDoesNotExistCompat()
        rule.runOnUiThread { mini = SampleMini }
        frames(3); rule.mainClock.advanceTimeBy(48)
        val partial = rule.onNodeWithTag("mini", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("part way in: ${partial.bottom - partial.top}", partial.bottom - partial.top < 64.dp)
        rule.mainClock.advanceTimeBy(Motion.SHEET_MS + 100L)
        assertEquals("settled at its full height", 64f, rule.onNodeWithTag("mini", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }.value, 0.6f)
        rule.runOnUiThread { mini = null }
        frames(3); rule.mainClock.advanceTimeBy(48)
        assertTrue("on its way out it is still there", rule.onNodeWithTag("mini", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top } < 64.dp)
        rule.mainClock.advanceTimeBy(Motion.SHEET_MS + 100L)
        rule.onNodeWithTag("mini", useUnmergedTree = true).assertDoesNotExistCompat()
    }

    @Test fun theBottomBarsPillGrowsInUnderThePickedTab() {
        var tab by mutableStateOf(com.muratkirazkaya.meiro.ui.components.Tab.Home)
        rule.mainClock.autoAdvance = false
        content { MeiroShell(tab, { tab = it }, SystemBars(36.dp, 16.dp), null) { Box(Modifier.fillMaxSize()) } }
        // The pill is 64x26; the corner of its box is outside the rounding, the middle of its left end is inside it when full width.
        assertEquals(colors.secondaryContainer.toArgb(), shot(rule.onNodeWithTag("nav.home.pill", useUnmergedTree = true), "pill-home").getPixel(8, 13))
        rule.runOnUiThread { tab = com.muratkirazkaya.meiro.ui.components.Tab.Search }
        frames(3); rule.mainClock.advanceTimeBy(32)
        // Half the width at the start: its left end (8 px in) is not covered yet, and it is still faint.
        assertNotEquals("part way: not yet the pill colour", colors.secondaryContainer.toArgb(), shot(rule.onNodeWithTag("nav.search.pill", useUnmergedTree = true), "pill-growing").getPixel(8, 13))
        rule.mainClock.advanceTimeBy(400)
        assertEquals(colors.secondaryContainer.toArgb(), shot(rule.onNodeWithTag("nav.search.pill", useUnmergedTree = true), "pill-search").getPixel(8, 13))
        assertTrue("the old tab's pill is gone", rule.onAllNodesWithTag("nav.home.pill", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    // ---- the player's background ----

    private val gate = java.util.concurrent.atomic.AtomicBoolean(true)

    /** A loader whose pictures are one flat colour by address ("red" or else blue) and wait while [gate] is shut. */
    private fun colourLoader(): coil.ImageLoader {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        return coil.ImageLoader.Builder(ctx).memoryCache(null).diskCache(null).components {
            add(coil.fetch.Fetcher.Factory<android.net.Uri> { data, options, _ ->
                coil.fetch.Fetcher {
                    while (!gate.get()) kotlinx.coroutines.delay(10)
                    val b = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
                    b.eraseColor(if (data.toString().contains("red")) android.graphics.Color.rgb(200, 30, 30) else android.graphics.Color.rgb(30, 60, 200))
                    coil.fetch.DrawableResult(android.graphics.drawable.BitmapDrawable(options.context.resources, b), false, coil.decode.DataSource.MEMORY)
                }
            })
        }.build()
    }

    /** With the clock held: lets the main looper run (state changes reach the composition) and moves it on [n] frames. */
    private fun frames(n: Int) = repeat(n) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame() }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < end) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
            if (cond()) return
            Thread.sleep(40)
        }
        org.junit.Assert.fail("timed out waiting for $what")
    }

    @Test fun theBackgroundKeepsTheOldColoursUntilTheNewOnesAreReadThenFadesToThem() {
        var url by mutableStateOf<String?>(null)
        val loader = colourLoader()
        content {
            CompositionLocalProvider(com.muratkirazkaya.meiro.ui.components.LocalCoverImageLoader provides loader) {
                val brush = rememberCoverBackdrop(url, 10)
                Box(Modifier.size(50.dp).testTag("bd").drawBehind { drawRect(brush.value) })
            }
        }
        fun corner(): Int {
            val f = File(out, "backdrop-live.png")
            rule.onNodeWithTag("bd").captureRoboImage(f.path)
            return android.graphics.BitmapFactory.decodeFile(f.path).getPixel(1, 1)
        }
        fun hueOf(argb: Int): Float { val h = FloatArray(3); android.graphics.Color.colorToHSV(argb, h); return h[0] }
        // No picture: the mock's hue gradient from the first frame.
        assertTrue("the hue gradient", near(hueColours(10).first.toArgb(), corner()))
        // A picture: its colours arrive and the background fades to them (red hue about 0, blue about 225).
        url = "https://x/red.jpg"
        waitFor("the red cover's colours") { val h = hueOf(corner()); h < 5f || h > 355f }
        // A new track whose picture is not ready: the old colours stay.
        gate.set(false)
        url = "https://x/blue.jpg"
        repeat(6) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(100); Thread.sleep(30) }
        val keptPixel = corner()
        val kept = hueOf(keptPixel)
        assertTrue("still the old colours while the new picture loads: hue $kept", kept < 5f || kept > 355f)
        // Ready: it moves over BACKDROP_MS, so part way it is neither.
        rule.mainClock.autoAdvance = false
        gate.set(true)
        val end = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < end && near(corner(), keptPixel, 6)) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(16); Thread.sleep(20)
        }
        val midPixel = corner()
        rule.mainClock.advanceTimeBy(BACKDROP_MS + 100L)
        val lastPixel = corner()
        val last = hueOf(lastPixel)
        assertTrue("part way it is neither the old nor the new colour", !near(midPixel, keptPixel, 6) && !near(midPixel, lastPixel, 6))
        assertEquals("settled on the blue cover's colours", 225f, last, 15f)
        // No picture again: back to the hue gradient.
        rule.runOnUiThread { url = null }
        waitFor("the hue gradient again") { near(hueColours(10).first.toArgb(), corner()) }
    }

    /** The corner pixel of a diagonal gradient is within a few levels of its first colour. */
    private fun near(a: Int, b: Int, tol: Int = 12) =
        listOf(16, 8, 0).all { sh -> Math.abs(((a shr sh) and 0xFF) - ((b shr sh) and 0xFF)) <= tol }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() {
    val here = try { fetchSemanticsNode(); true } catch (e: AssertionError) { false }
    org.junit.Assert.assertFalse("the node should not exist", here)
}

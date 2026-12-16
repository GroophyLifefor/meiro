package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.playback.QueueView
import com.muratkirazkaya.meiro.playback.PlayerUi
import com.muratkirazkaya.meiro.playback.QItem
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.muratkirazkaya.meiro.ThemeBoot
import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.data.LinkState
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.ui.compare.Dirs
import com.muratkirazkaya.meiro.ui.components.Built
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.Haptics
import com.muratkirazkaya.meiro.ui.components.MiniPlayer
import com.muratkirazkaya.meiro.ui.components.PLAYER_BARS_SWITCH
import com.muratkirazkaya.meiro.ui.components.PlayerPresence
import com.muratkirazkaya.meiro.ui.components.PlayerSlide
import com.muratkirazkaya.meiro.ui.components.PlayerSystemBars
import com.muratkirazkaya.meiro.ui.components.RecompositionProbe
import com.muratkirazkaya.meiro.ui.components.Recompositions
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.SEARCH_DEBOUNCE_MS
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.lightBarIcons
import com.muratkirazkaya.meiro.ui.components.markingNow
import com.muratkirazkaya.meiro.ui.components.rememberBuilt
import com.muratkirazkaya.meiro.ui.components.rememberDebounced
import com.muratkirazkaya.meiro.ui.components.stableKeys
import com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen
import com.muratkirazkaya.meiro.ui.screens.PlayerTab
import com.muratkirazkaya.meiro.ui.screens.PlaylistUi
import com.muratkirazkaya.meiro.ui.screens.QueueRow
import com.muratkirazkaya.meiro.ui.screens.SuggestionKind
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.ThemeChoice
import com.muratkirazkaya.meiro.ui.screens.TrackMenuActions
import com.muratkirazkaya.meiro.ui.screens.TrackMenuSheet
import com.muratkirazkaya.meiro.ui.screens.TrackMenuUi
import com.muratkirazkaya.meiro.ui.screens.UpNextActions
import com.muratkirazkaya.meiro.ui.screens.UpNextSheet
import com.muratkirazkaya.meiro.ui.screens.UpNextUi
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

private val Bars = SystemBars(36.dp, 16.dp)
private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExist() {
    val here = try { fetchSemanticsNode(); true } catch (e: AssertionError) { false }
    assertFalse("the node should not exist", here)
}
private fun mockJs() = File(Dirs.mock, "index.html").readText()

/** UX pass W5, rules that need no screen: list keys, the playing mark, the link index, the bar icons, the launch theme, the mock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class W5MappingTest {
    // ---- item 1: keys ----

    @Test fun aKeyThatShowsTwiceGetsAnOccurrenceCountAndKeepsItWhenOthersGo() {
        val keys = stableKeys(listOf("a", "b", "a", "c", "a")) { it }
        assertEquals(listOf("a#0", "b#0", "a#1", "c#0", "a#2"), keys)
        assertEquals("all different", keys.size, keys.toSet().size)
        // The row "c" has the same key whatever stands before it; the row "b" gone moves nobody else's key.
        val without = stableKeys(listOf("a", "a", "c", "a")) { it }
        assertEquals(keys[3], without[2])
        assertEquals("a#0", without[0]); assertEquals("a#1", without[1])
    }

    @Test fun twoSectionsOfOneListNeverMeet() {
        assertNotEquals(stableKeys(listOf("x"), "s/") { it }[0], stableKeys(listOf("x"), "p/") { it }[0])
        assertTrue(stableKeys(emptyList<String>()) { it }.isEmpty())
    }

    // ---- item 3: the link index ----

    private fun lib(vararg items: Item) = Library(id = "l", name = "L", createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, items = items.toList())
    private fun item(key: String, state: String) = Item(source = Source.YTM, key = key, title = key, artist = "A", state = state)

    @Test fun theListsAreReadOnceNoMatterHowManyRowsAsk() {
        val libs = (1..50).map { n -> lib(*(1..40).map { item("t$n-$it", LinkState.MATCHED) }.toTypedArray()) }
        var linkLookups = 0
        val index = LinkIndex({ libs }) { _, _ -> linkLookups++; null }
        assertEquals(0, index.builds)
        repeat(2000) { index.state(Source.YTM, "t${it % 50 + 1}-${it % 40 + 1}") }
        assertEquals("one scan of the lists for 2000 questions", 1, index.builds)
        assertEquals(2000, linkLookups)
    }

    @Test fun theLinksStoreAnswersFirstThenTheFirstListThatHoldsTheTrack() {
        val libs = listOf(lib(item("a", LinkState.OTHER), item("b", "")), lib(item("a", LinkState.MATCHED), item("b", LinkState.MATCHED)))
        val index = LinkIndex({ libs }) { _, key -> if (key == "z") LinkState.MATCHED else null }
        assertEquals(LinkState.MATCHED, index.state(Source.YTM, "z"))
        assertEquals("the first list holds a as other", LinkState.OTHER, index.state(Source.YTM, "a"))
        assertEquals("the first match is the answer even when its state is empty", "", index.state(Source.YTM, "b"))
        assertNull(index.state(Source.YTM, "nope"))
        assertEquals("no scan until a question needs one", 1, index.builds)
        val none = LinkIndex({ error("never read") }) { _, _ -> LinkState.MATCHED }
        assertEquals(LinkState.MATCHED, none.state("x", "y"))
        assertEquals(0, none.builds)
    }

    // ---- item 4: the playing row is marked without mapping again ----

    private fun row(key: String, now: Boolean = false, alt: String = "") = SongRowData(key, key, "", true, false, true, CoverSpec(null, 0), now = now, alt = alt)

    @Test fun markingNowTouchesOnlyTheRowsThatChange() {
        val rows = listOf(row("a"), row("b"), row("c"))
        val one = rows.markingNow("b")
        assertEquals(listOf(false, true, false), one.map { it.now })
        assertSame("the rows that do not change are the same objects", rows[0], one[0]); assertSame(rows[2], one[2])
        val moved = one.markingNow("c")
        assertEquals(listOf(false, false, true), moved.map { it.now })
        assertSame("nothing to change: the same list", moved, moved.markingNow("c"))
        assertSame(rows, rows.markingNow(null))
        assertSame(rows, rows.markingNow("zzz"))
        assertEquals(listOf(false, false, false), one.markingNow(null).map { it.now })
    }

    @Test fun aTrackThatPlaysFromItsOtherSourceStillMarksItsRow() {
        val rows = listOf(row("vid", alt = "https://soundcloud.com/a/b"), row("x"))
        assertEquals(true, rows.markingNow("https://soundcloud.com/a/b")[0].now)
        assertEquals(true, rows.markingNow("vid")[0].now)
    }

    @Test fun theMarkAgreesWithTheMappingsOwn() {
        // A list mapped for a playing track and the same list mapped for none and marked afterwards are the same rows.
        val l = lib(item("a", LinkState.MATCHED), item("b", LinkState.OTHER), item("c", ""))
        val direct = l.toPlaylistUi(null, "b").rows
        val marked = l.toPlaylistUi(null, null).rows.markingNow("b")
        assertEquals(direct, marked)
    }

    // ---- item 8: bar icons ----

    @Test fun theBarsIconsAreLightOverTheOpenPlayerAndFollowTheThemeElsewhere() {
        assertFalse("light theme, player closed: dark icons", lightBarIcons(false, 1f))
        assertFalse("less than half open: still the theme's", lightBarIcons(false, PLAYER_BARS_SWITCH))
        assertTrue("more than half open: light icons over the dark player", lightBarIcons(false, PLAYER_BARS_SWITCH - 0.01f))
        assertTrue(lightBarIcons(false, 0f))
        assertTrue("dark theme: always light", lightBarIcons(true, 1f))
        assertTrue(lightBarIcons(true, 0f))
    }

    // ---- item 9: the saved theme before the first frame ----

    @Test fun anExplicitChoiceHasItsOwnLaunchThemeAndSystemKeepsTheDayNightOne() {
        assertNull(ThemeBoot.launchTheme(ThemeChoice.System))
        assertEquals(com.muratkirazkaya.meiro.R.style.Theme_Meiro_Dark, ThemeBoot.launchTheme(ThemeChoice.Dark))
        assertEquals(com.muratkirazkaya.meiro.R.style.Theme_Meiro_Light, ThemeBoot.launchTheme(ThemeChoice.Light))
        assertTrue(ThemeBoot.isDark(ThemeChoice.Dark, systemDark = false)); assertFalse(ThemeBoot.isDark(ThemeChoice.Light, systemDark = true))
        assertTrue(ThemeBoot.isDark(ThemeChoice.System, true)); assertFalse(ThemeBoot.isDark(ThemeChoice.System, false))
    }

    @Test fun theSavedChoiceIsReadFromTheSettingsFile() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = ctx.getSharedPreferences("meiro-settings", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        assertEquals(ThemeChoice.System, ThemeBoot.saved(ctx))
        prefs.edit().putInt("theme", ThemeChoice.Dark.ordinal).commit()
        assertEquals(ThemeChoice.Dark, ThemeBoot.saved(ctx))
        prefs.edit().putInt("theme", 99).commit()
        assertEquals("a value of no choice is Sistem", ThemeChoice.System, ThemeBoot.saved(ctx))
    }

    /** An activity that applies the saved theme before it is made, as MainActivity does. */
    class BootActivity : ComponentActivity() {
        var choice = ThemeChoice.System
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            choice = ThemeBoot.beforeCreate(this)
            super.onCreate(savedInstanceState)
        }
    }

    private fun windowBackground(a: ComponentActivity): Int {
        val tv = android.util.TypedValue()
        assertTrue(a.theme.resolveAttribute(android.R.attr.windowBackground, tv, true))
        return if (tv.type in android.util.TypedValue.TYPE_FIRST_COLOR_INT..android.util.TypedValue.TYPE_LAST_COLOR_INT) tv.data
        else (a.getDrawable(tv.resourceId) as android.graphics.drawable.ColorDrawable).color
    }

    @Test fun aSavedDarkChoiceMakesTheWindowDarkBeforeAnythingIsComposedWhateverTheSystemSays() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = ctx.getSharedPreferences("meiro-settings", android.content.Context.MODE_PRIVATE)
        // Robolectric starts in the day configuration: the system's own surface is the light one.
        prefs.edit().clear().commit()
        val system = Robolectric.buildActivity(BootActivity::class.java).create().get()
        assertEquals("Sistem follows the system's day: the light surface", 0xFFF9F8FE.toInt(), windowBackground(system))
        prefs.edit().putInt("theme", ThemeChoice.Dark.ordinal).commit()
        val dark = Robolectric.buildActivity(BootActivity::class.java).create().get()
        assertEquals(ThemeChoice.Dark, dark.choice)
        assertEquals("Koyu: the dark surface in the window, in a light system", 0xFF131317.toInt(), windowBackground(dark))
        prefs.edit().putInt("theme", ThemeChoice.Light.ordinal).commit()
        assertEquals(0xFFF9F8FE.toInt(), windowBackground(Robolectric.buildActivity(BootActivity::class.java).create().get()))
        prefs.edit().clear().commit()
    }

    @Test fun theLaunchSurfacesAreTheTokensSurfaces() {
        val tokens = File(Dirs.mock, "tokens.json").readText()
        val light = Regex("\"light\"[\\s\\S]*?\"--surface\":\\s*\\{\\s*\"value\":\\s*\"(#[0-9a-fA-F]{6})\"").find(tokens)!!.groupValues[1]
        val dark = Regex("\"dark\"[\\s\\S]*?\"--surface\":\\s*\\{\\s*\"value\":\\s*\"(#[0-9a-fA-F]{6})\"").find(tokens)!!.groupValues[1]
        assertEquals("#f9f8fe", light.lowercase()); assertEquals("#131317", dark.lowercase())
        val xml = File(Dirs.mock.parentFile.parentFile.parentFile, "android/app/src/main/res/values/meiro_colors.xml").readText()
        assertTrue(xml.contains("meiro_surface_light\">$light") && xml.contains("meiro_surface_dark\">$dark"))
    }

    // ---- item 2: the mock ----

    @Test fun theMockHasTheQueuesWordsAndMoves() {
        val js = mockJs()
        assertTrue(js.contains("Kuyruktan çıkar</button>") && js.contains("case 'q-remove'"))
        assertTrue("the swipe's room says it", js.contains("'<span>' + I('del') + 'Kuyruktan çıkar</span>'"))
        assertTrue(js.contains(".row.lift{") && js.contains("function qPlace(g)") && js.contains("function qScroll(g)"))
        assertTrue("Geri al puts the track back at its place", js.contains("st.q.splice(Math.min(at, st.q.length), 0, id)"))
        assertFalse("the queue's rows may swipe now", js.contains("&& !row.querySelector('.drag')) g.row = row"))
    }
}

/** UX pass W5, driven: the queue's drag, swipe and menu; the list animations; what recomposes for the clock; the player kept composed; the bars. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W5ScreenTest {
    @get:Rule val rule = createComposeRule()

    private val haptics = RecordingHaptics()

    private fun content(block: @androidx.compose.runtime.Composable () -> Unit) {
        rule.setContent { CompositionLocalProvider(LocalHapticFeedback provides haptics) { MeiroTheme { block() } } }
        rule.waitForIdle()
    }

    private fun TouchInjectionScope.slow(from: Offset, by: Offset, steps: Int = 24, release: Boolean = true) {
        down(from); repeat(steps) { moveBy(Offset(by.x / steps, by.y / steps), delayMillis = 48) }; if (release) up()
    }

    /** With the clock held: lets the main looper run (state changes reach the composition) and moves the clock on, a frame at a time. */
    private fun run(ms: Long) {
        var t = 0L
        while (t < ms) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame(); t += 16 }
    }

    private val out = File(System.getProperty("roborazzi.output.dir") ?: "build/check/roborazzi").absoluteFile.parentFile.resolve("ux-w5-tests").also { it.mkdirs() }

    // ---- item 2: the queue ----

    /** The drag glyph of the n-th queue row: a touch on its middle is a touch on the handle. */
    private fun handle(n: Int) = rule.onNodeWithTag("q.song$n.drag", useUnmergedTree = true)
    private fun rowCentreY(n: Int) = handle(n).getBoundsInRoot().let { (it.top.value + it.bottom.value) / 2f }

    @Test fun theDragHandleIs48dpSquareAndTheGlyphStaysWhereTheMockDrawsIt() {
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(), LazyListState()) }
        val glyph = handle(2).getBoundsInRoot()
        assertEquals("the mock's glyph: 16dp from the row's edge, 24dp square", 16f, glyph.left.value, 0.6f)
        assertEquals(24f, (glyph.right - glyph.left).value, 0.6f)
        // The cover begins where the 48dp handle ends: 52dp (16 + 24 + 12), the mock's place; the handle starts at 4dp (16 - 12).
        val cover = rule.onNodeWithTag("q.song2.cover", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(52f, cover.left.value, 0.6f)
        assertEquals("a handle 48dp wide from 4dp to 52dp, the glyph in its middle", 4f + 12f, glyph.left.value, 0.6f)
    }

    @Test fun aTouchAnywhereOnTheHandlesFortyEightDpPicksTheRowUpAndNotBeyondIt() {
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(), LazyListState()) }
        val glyph = handle(2).getBoundsInRoot()
        val rowY = rowCentreY(2)
        fun picks(x: Float, dy: Float = 0f): Boolean {
            haptics.events.clear()
            rule.onRoot().performTouchInput { down(Offset(x, rowY + dy)); repeat(3) { moveBy(Offset(0f, 12f), delayMillis = 48) } }
            rule.waitForIdle()
            val picked = haptics.events.contains(Haptics.PickUp)
            rule.onRoot().performTouchInput { up() }
            rule.waitForIdle()
            return picked
        }
        assertTrue("on the glyph", picks(glyph.left.value + 12f))
        assertTrue("left of the glyph, inside the 48dp (6dp from the row's edge)", picks(6f))
        assertTrue("right of the glyph, inside the 48dp (50dp from the row's edge)", picks(50f))
        assertTrue("above the glyph, inside the 48dp tall area", picks(glyph.left.value + 12f, -22f))
        assertFalse("on the cover, past the handle (56dp)", picks(56f))
    }

    @Test fun rowsMakeRoomWhileDraggingAndTheHeldRowLifts() {
        val moves = mutableListOf<Pair<Int, Int>>()
        rule.mainClock.autoAdvance = false
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(onMove = { a, b -> moves += a to b }), LazyListState()) }
        fun top(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().top.value
        fun frames(ms: Long) { run(ms) }
        val rest2 = top("q.song2.title"); val rest3 = top("q.song3.title"); val rest4 = top("q.song4.title")
        val h = rest3 - rest2
        assertTrue("a row is about 64dp: $h", h in 60f..70f)
        val restHeight = rule.onNodeWithTag("q.song2.cover", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }.value
        handle(2).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 8f), delayMillis = 16) } // 80dp: the held row's middle is over the third queue row
        }
        frames(400)
        val held = top("q.held.title") - rest2
        assertTrue("the held row follows the finger (80dp, less the touch slop): $held", held in 55f..80f)
        assertEquals("the row it passed stepped up by one row", rest3 - h, top("q.song3.title"), 3f)
        assertEquals("the row after it stays", rest4, top("q.song4.title"), 1f)
        val liftedHeight = rule.onNodeWithTag("q.held.cover", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }.value
        assertTrue("lifted: 3% larger ($restHeight -> $liftedHeight)", liftedHeight > restHeight * 1.02f)
        rule.onRoot().performTouchInput { up() }
        frames(600)
        assertEquals("one move: the track at place 1 to place 2", listOf(1 to 2), moves)
        assertEquals("the pick-up and the slot it passed ticked", listOf(Haptics.PickUp, Haptics.Slot), haptics.events)
    }

    @Test fun movingBackUnderTheFingerGivesTheRoomBack() {
        rule.mainClock.autoAdvance = false
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(), LazyListState()) }
        fun top(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().top.value
        val rest3 = top("q.song3.title")
        handle(2).performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, 8f), delayMillis = 16) } }
        run(300)
        assertNotEquals(rest3, top("q.song3.title"), 1f)
        rule.onRoot().performTouchInput { repeat(10) { moveBy(Offset(0f, -8f), delayMillis = 16) } }
        run(300)
        assertEquals("back over its own place: nothing stepped aside", rest3, top("q.song3.title"), 2f)
        rule.onRoot().performTouchInput { up() }
        run(1200)
    }

    @Test fun nearTheEdgeTheListScrollsByItselfAndTheHeldRowStaysUnderTheFinger() {
        val rows = (0 until 40).map { QueueRow.Song(it, SongRowData("k$it", "Şarkı $it", "A", true, false, true, CoverSpec(null, it), now = it == 0)) }
        val ui = UpNextUi(true, "x", rows)
        val state = LazyListState()
        rule.mainClock.autoAdvance = false
        content { UpNextSheet(ui, true, Bars, UpNextActions(), state) }
        val first0 = state.firstVisibleItemIndex
        // Take the second row to the foot of the list (the sheet is 88% of 824dp high; its list ends near 725dp).
        handle(2).performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, 40f), delayMillis = 16) } }
        run(2000)
        assertTrue("the list scrolled by itself (${state.firstVisibleItemIndex} from $first0)", state.firstVisibleItemIndex > first0 + 3)
        // The row is in the hand wherever the list has gone: it is still under the finger at the foot of the list.
        val heldBottom = rule.onNodeWithTag("q.held.cover", useUnmergedTree = true).getBoundsInRoot().bottom.value
        assertTrue("the held row stayed near the foot of the list ($heldBottom)", heldBottom > 600f)
        rule.onRoot().performTouchInput { up() }
        run(1500)
    }

    @Test fun aSwipeLeftOnAQueueRowTakesItOutButNotTheOneThatPlays() {
        val removed = mutableListOf<Int>()
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(onRemove = { removed += it }), LazyListState()) }
        val y1 = rowCentreY(1); val y2 = rowCentreY(2)
        rule.onRoot().performTouchInput { slow(Offset(300f, y2), Offset(-260f, 0f)) }
        rule.waitForIdle()
        assertEquals(listOf(1), removed)
        assertEquals("a tick for the commit point", listOf(Haptics.Cross), haptics.events)
        rule.onRoot().performTouchInput { slow(Offset(300f, y1), Offset(-260f, 0f)) }
        rule.waitForIdle()
        assertEquals("the track that plays does not swipe away", listOf(1), removed)
    }

    @Test fun aShortSwipeOnAQueueRowRemovesNothing() {
        val removed = mutableListOf<Int>()
        content { UpNextSheet(MockUpNext, true, Bars, UpNextActions(onRemove = { removed += it }), LazyListState()) }
        val y2 = rowCentreY(2)
        rule.onRoot().performTouchInput { slow(Offset(300f, y2), Offset(-40f, 0f)) }
        rule.waitForIdle()
        assertTrue(removed.isEmpty())
    }

    @Test fun theTrackMenuOffersKuyruktanCikarOnlyFromAQueueRow() {
        val calls = mutableListOf<String>()
        var inQueue by mutableStateOf(false)
        content { TrackMenuSheet(TrackMenuUi("T", "A", CoverSpec(null, 1), inQueue = inQueue), Bars, TrackMenuActions(onQueueRemove = { calls += "remove" })) }
        rule.onNodeWithTag("menu.qremove", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnUiThread { inQueue = true }; rule.waitForIdle()
        rule.onNodeWithText("Kuyruktan çıkar", useUnmergedTree = true).performClick()
        assertEquals(listOf("remove"), calls)
    }

    // ---- item 1: a removal and its undo animate ----

    private fun row(key: String) = SongRowData(key, "Şarkı $key", "A · 3:00", true, false, true, CoverSpec(null, key.hashCode() % 360))
    private fun page(vararg keys: String) = PlaylistUi("L", CoverSpec(null, 1), "Meiro listesi", "YT 1", keys.map(::row))

    @Test fun aRemovedRowFadesAndTheRowsBelowGlideUpAndAnUndoBringsItBack() {
        var ui by mutableStateOf(page("a", "b", "c", "d"))
        rule.mainClock.autoAdvance = false
        content { PlaylistScreen(ui, true, {}, {}, {}, {}) }
        fun top(key: String) = rule.onNodeWithText("Şarkı $key", useUnmergedTree = true).getBoundsInRoot().top.value
        val rest = listOf("a", "b", "c", "d").associateWith { top(it) }
        rule.runOnUiThread { ui = page("a", "c", "d") }
        run(80)
        val mid = top("c")
        assertTrue("c is on its way up, not there yet ($mid between ${rest["c"]} and ${rest["b"]})", mid < rest["c"]!! && mid > rest["b"]!!)
        run(1500)
        assertEquals("c settled where b was", rest["b"]!!, top("c"), 1f)
        assertEquals(rest["c"]!!, top("d"), 1f)
        rule.onNodeWithText("Şarkı b", useUnmergedTree = true).assertDoesNotExist()
        // Geri al: b is back in its place and the rows below make room.
        rule.runOnUiThread { ui = page("a", "b", "c", "d") }
        run(80)
        assertTrue("c is on its way down", top("c") in (rest["b"]!! + 0.5f)..(rest["c"]!! - 0.5f))
        run(1500)
        assertEquals(rest["b"]!!, top("b"), 1f); assertEquals(rest["c"]!!, top("c"), 1f); assertEquals(rest["d"]!!, top("d"), 1f)
    }

    // ---- item 3 and 6: what recomposes for the clock ----

    private fun log(vararg lines: String) { File(out, "recomposition.txt").appendText(lines.joinToString("\n") + "\n") }

    private val queueItems = (1..12).map { QItem(source = Source.YTM, key = "v$it", title = "Şarkı $it", artist = "Sanatçı", duration = "3:00") }
    private val player = PlayerUi(
        queueItems[0], playing = true, positionMs = 0, durationMs = 262_000, loading = false, autoPlay = true,
        queue = QueueView(queueItems, 0, -1, emptySet(), QueueContext(name = "Gece Sürüşü")),
    )
    private val linkLookups = java.util.concurrent.atomic.AtomicInteger()
    private val linkOf: (String, String) -> String? = { _, _ -> linkLookups.incrementAndGet(); null }

    /** The old PlayerRoute: the clock read where the screens are built, the position copied into what they show, the mapping run each time. */
    @androidx.compose.runtime.Composable
    private fun OldPlayer(clock: State<Long>, tab: PlayerTab) {
        val position = clock.value
        val p = player.copy(positionMs = position)
        val ui = NowPlayingMapping.player(p, linkOf(p.item.provider(), p.item.key), null, liked = false)
        NowPlayingScreen(ui, Bars)
        UpNextSheet(NowPlayingMapping.upNext(p, linkOf), p.playing, Bars, tab = tab, lyrics = MockLyrics, positionMs = p.positionMs)
    }

    /** The new PlayerRoute: the clock handed down as a State and read only by the seek bar and the lyrics; the mapping remembered. */
    @androidx.compose.runtime.Composable
    private fun NewPlayer(clock: State<Long>, tab: PlayerTab) {
        val ui = remember(player) { NowPlayingMapping.player(player, linkOf(player.item.provider(), player.item.key), null, liked = false) }
        val upNext = remember(player) { NowPlayingMapping.upNext(player, linkOf) }
        NowPlayingScreen(ui, Bars, clock = clock)
        UpNextSheet(upNext, player.playing, Bars, tab = tab, lyrics = MockLyrics, clock = clock)
    }

    private fun ticks(clock: androidx.compose.runtime.MutableLongState, n: Int) {
        repeat(n) { rule.runOnUiThread { clock.longValue += 250 }; run(250) }
    }

    private fun measure(tab: PlayerTab, old: Boolean): Map<String, Int> {
        Recompositions.enabled = true; Recompositions.reset(); linkLookups.set(0)
        val clock = mutableLongStateOf(100_000L)
        rule.mainClock.autoAdvance = false
        content { if (old) OldPlayer(clock, tab) else NewPlayer(clock, tab) }
        run(500)
        Recompositions.reset()
        linkLookups.set(0)
        ticks(clock, 20)
        val counts = Recompositions.snapshot() + ("mapping link lookups" to linkLookups.get())
        Recompositions.enabled = false
        return counts
    }

    @Test fun theClockReachesOnlyTheSeekBarWhileTheQueueShows() {
        val before = measure(PlayerTab.UpNext, old = true)
        // A second composition in one test would add to the first rule's content: run the new wiring in its own test below.
        log("up-next tab, 20 clock ticks, old wiring (the clock read where the screens are built): $before")
        assertTrue("the old wiring recomposed the player screen on every tick: $before", (before["np.screen"] ?: 0) >= 20)
        assertTrue("and the queue sheet", (before["upnext.sheet"] ?: 0) >= 20)
        assertTrue("and every row of it, with a new mapping each time: $before", (before["row"] ?: 0) >= 20 * 8 && (before["mapping link lookups"] ?: 0) >= 20 * 12)
    }

    @Test fun theClockReachesOnlyTheSeekBarWhileTheQueueShowsNewWiring() {
        val after = measure(PlayerTab.UpNext, old = false)
        log("up-next tab, 20 clock ticks, new wiring (the clock handed down as a State): $after")
        assertEquals("the player screen does not follow the clock", 0, after["np.screen"] ?: 0)
        assertEquals("the queue sheet does not", 0, after["upnext.sheet"] ?: 0)
        assertEquals("the queue list does not", 0, after["upnext.queue"] ?: 0)
        assertEquals("no row", 0, after["row"] ?: 0)
        assertEquals("no cover", 0, after["cover"] ?: 0)
        assertEquals("the seek bar and its labels do", 20, after["np.seek"])
        assertEquals("the mapping is not run again", 0, after["mapping link lookups"])
    }

    @Test fun onTheLyricsTabTheClockReachesTheSeekBarAndTheLyricsAlone() {
        val after = measure(PlayerTab.Lyrics, old = false)
        log("lyrics tab, 20 clock ticks, new wiring: $after")
        assertEquals(0, after["np.screen"] ?: 0); assertEquals(0, after["upnext.sheet"] ?: 0); assertEquals(0, after["cover"] ?: 0)
        assertEquals(20, after["np.seek"]); assertTrue("the lyrics follow it: $after", (after["lyrics.tab"] ?: 0) >= 20)
    }

    @Test fun onTheLyricsTabTheOldWiringRecomposedEverything() {
        val before = measure(PlayerTab.Lyrics, old = true)
        log("lyrics tab, 20 clock ticks, old wiring: $before")
        assertTrue(before.toString(), (before["np.screen"] ?: 0) >= 20 && (before["upnext.sheet"] ?: 0) >= 20 && (before["lyrics.tab"] ?: 0) >= 20)
    }

    /** The equaliser as it was: the bar's height read where the bar is composed. */
    @androidx.compose.runtime.Composable
    private fun OldEqualiser() {
        RecompositionProbe("eq.old")
        val t = rememberInfiniteTransition(label = "eq")
        Row(Modifier.width(60.dp).height(40.dp), Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            for (i in 0..2) {
                val h by t.animateFloat(6f, 16f, infiniteRepeatable(tween(500, easing = LinearEasing), RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(i * 200)), label = "eq$i")
                Box(Modifier.width(3.dp).height(h.dp).clip(RoundedCornerShape(2.dp)).background(Color.White))
            }
        }
    }

    @Test fun theEqualiserBarsAnimateInTheLayerAndNotInTheComposition() {
        Recompositions.enabled = true; Recompositions.reset()
        rule.mainClock.autoAdvance = false
        content { SongRowNow() ; OldEqualiser() }
        run(100)
        Recompositions.reset()
        repeat(120) { run(16) } // about 2 s of frames
        val counts = Recompositions.snapshot()
        Recompositions.enabled = false
        log("equaliser, 2 s of frames: new (scaleY in the layer) eq=${counts["eq"] ?: 0}, old (height read in the composition) eq.old=${counts["eq.old"] ?: 0}, row=${counts["row"] ?: 0}")
        assertEquals("the new equaliser is not recomposed per frame", 0, counts["eq"] ?: 0)
        assertEquals("nor the row it is in", 0, counts["row"] ?: 0)
        assertTrue("the old one was: $counts", (counts["eq.old"] ?: 0) >= 60)
    }

    @androidx.compose.runtime.Composable
    private fun SongRowNow() {
        com.muratkirazkaya.meiro.ui.components.SongRow("song1", row("n").copy(now = true), playing = true, onClick = {})
    }

    /** The mini player's bar as it was: its length read where it is composed. */
    @androidx.compose.runtime.Composable
    private fun OldMiniBar(progress: State<Float>) {
        RecompositionProbe("mini.old")
        Box(Modifier.fillMaxWidth(progress.value.coerceIn(0f, 1f)).height(2.dp).background(Color.Red))
    }

    @Test fun theMiniPlayersBarMovesWithoutRecomposingIt() {
        Recompositions.enabled = true; Recompositions.reset()
        val progress = mutableFloatStateOf(0.1f)
        rule.mainClock.autoAdvance = false
        content {
            MiniPlayer(SampleMini, Modifier.fillMaxWidth(), liveProgress = progress)
            OldMiniBar(progress)
        }
        run(500)
        val fill = { rule.onNodeWithTag("mini.bar.fill", useUnmergedTree = true).getBoundsInRoot().let { it.right - it.left }.value }
        val w0 = fill()
        Recompositions.reset()
        repeat(20) { rule.runOnUiThread { progress.floatValue += 0.02f }; run(250) }
        val counts = Recompositions.snapshot()
        Recompositions.enabled = false
        log("mini player, 20 progress changes: mini=${counts["mini"] ?: 0}; the bar as it was (length read in the composition) mini.old=${counts["mini.old"] ?: 0}")
        assertEquals("the mini player is not recomposed for the bar", 0, counts["mini"] ?: 0)
        assertEquals("the old bar was, once per change", 20, counts["mini.old"] ?: 0)
        assertTrue("the bar grew from $w0 to ${fill()}", fill() > w0 + 20f)
    }

    // ---- item 4: building off the main thread ----

    @Test fun aPageIsBuiltOffTheMainThreadAndReplacedWhenAKeyChanges() {
        var version by mutableIntStateOf(1)
        val threads = java.util.concurrent.CopyOnWriteArrayList<String>()
        var shown: Built<Int>? = null
        content {
            val b = rememberBuilt(version) { threads += Thread.currentThread().name; version * 10 }
            SideEffect { shown = b }
        }
        rule.waitUntil(5000) { shown?.value == 10 }
        assertTrue("built on a worker: $threads", threads.none { it == Thread.currentThread().name })
        rule.runOnUiThread { version = 2 }; rule.waitForIdle()
        rule.waitUntil(5000) { shown?.value == 20 }
        assertEquals("the page shows the new rows after the change", 20, shown!!.value)
        assertEquals("one build for each version", 2, threads.size)
    }

    @Test fun theOldPageStaysUntilTheNewOneIsReadyAndNothingIsShownBeforeTheFirst() {
        var version by mutableIntStateOf(1)
        val gate = java.util.concurrent.CountDownLatch(1)
        val seen = mutableListOf<Int?>()
        content {
            val b = rememberBuilt(version) { if (version == 2) gate.await(5, java.util.concurrent.TimeUnit.SECONDS); version }
            SideEffect { seen += b?.value }
        }
        assertEquals("before the first build there is nothing", null, seen.first())
        rule.waitUntil(5000) { seen.lastOrNull() == 1 }
        rule.runOnUiThread { version = 2 }; rule.waitForIdle()
        assertEquals("while version 2 is being built the page of version 1 is still what shows", 1, seen.last())
        gate.countDown()
        rule.waitUntil(5000) { seen.lastOrNull() == 2 }
    }

    @Test fun aChangeOfThePlayingTrackDoesNotBuildThePageAgain() {
        var playing by mutableStateOf<String?>(null)
        var builds = 0
        var rows: List<SongRowData> = emptyList()
        content {
            val built = rememberBuilt("version-1") { builds++; listOf(row("a"), row("b")) }
            rows = remember(built, playing) { built?.value?.markingNow(playing).orEmpty() }
        }
        rule.waitUntil(5000) { rows.size == 2 }
        rule.runOnUiThread { playing = "b" }; rule.waitForIdle()
        assertEquals(listOf(false, true), rows.map { it.now })
        rule.runOnUiThread { playing = "a" }; rule.waitForIdle()
        assertEquals(listOf(true, false), rows.map { it.now })
        assertEquals("the playing mark did not map the page again", 1, builds)
    }

    @Test fun aSearchFiltersWhenTheTypingPausesAndAClearedFieldAtOnce() {
        var typed by mutableStateOf("")
        var shown = ""
        rule.mainClock.autoAdvance = false
        content { val d = rememberDebounced(typed); SideEffect { shown = d } }
        run(50)
        rule.runOnUiThread { typed = "k" }; run(50)
        rule.runOnUiThread { typed = "ka" }; run(100)
        assertEquals("still typing: the page has not filtered", "", shown)
        run(SEARCH_DEBOUNCE_MS + 50)
        assertEquals("ka", shown)
        rule.runOnUiThread { typed = "" }; run(48)
        assertEquals("clearing the field brings the whole list back at once", "", shown)
        assertEquals(150L, SEARCH_DEBOUNCE_MS)
    }

    // ---- item 7: the player stays composed ----

    @Test fun thePlayerKeptComposedStaysOffScreenOutOfTheSemanticsAndIsNotComposedAgainOnOpening() {
        val slide = PlayerSlide(1f)
        var open by mutableStateOf(false)
        var entered = 0; var left = 0
        rule.mainClock.autoAdvance = false
        content {
            Box(Modifier.fillMaxSize()) {
                PlayerPresence(slide, open, keep = true) {
                    DisposableEffect(Unit) { entered++; onDispose { left++ } }
                    Box(Modifier.fillMaxSize().testTag("player"))
                }
            }
        }
        run(500)
        assertEquals("never opened: not composed", 0, entered)
        rule.runOnUiThread { open = true }; run(1000)
        assertEquals(1, entered)
        rule.onNodeWithTag("player").assertExists()
        rule.runOnUiThread { open = false }; run(1500)
        assertEquals("closed: still composed", 0, left)
        assertEquals(1f, slide.closed, 0.01f)
        rule.onNodeWithTag("player").assertDoesNotExist() // out of the semantics tree (what an accessibility service reads)
        rule.runOnUiThread { open = true }; run(1000)
        assertEquals("opened again: not composed again", 1, entered)
        assertEquals(0, left)
        rule.onNodeWithTag("player").assertExists()
    }

    @Test fun withoutKeepThePlayerGoesWhenItCloses() {
        val slide = PlayerSlide(0f)
        var open by mutableStateOf(true)
        var left = 0
        rule.mainClock.autoAdvance = false
        content { PlayerPresence(slide, open) { DisposableEffect(Unit) { onDispose { left++ } }; Box(Modifier.fillMaxSize()) } }
        run(300)
        rule.runOnUiThread { open = false }; run(1500)
        assertEquals(1, left)
    }
}

/** The status and navigation bar icons switch as the player passes half open (an activity, to have a window to ask). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi", sdk = [34])
class W5BarsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun icons(): Pair<Boolean, Boolean> {
        val w = rule.activity.window
        val c = WindowCompat.getInsetsController(w, w.decorView)
        return c.isAppearanceLightStatusBars to c.isAppearanceLightNavigationBars
    }

    @Test fun inTheLightThemeBothBarsGoLightOverTheOpenPlayerAndBackWhenItCloses() {
        val slide = PlayerSlide(1f)
        rule.setContent { MeiroTheme(darkTheme = false) { PlayerSystemBars(slide, Meiro.dark) } }
        rule.waitForIdle()
        assertEquals("closed, light theme: dark icons on both", true to true, icons())
        rule.runOnUiThread { slide.closed = 0.6f }; rule.waitForIdle()
        assertEquals("less than half open: unchanged", true to true, icons())
        rule.runOnUiThread { slide.closed = 0.4f }; rule.waitForIdle()
        assertEquals("more than half open: light icons on the status bar and the navigation bar", false to false, icons())
        rule.runOnUiThread { slide.closed = 0f }; rule.waitForIdle()
        assertEquals(false to false, icons())
        rule.runOnUiThread { slide.closed = 0.7f }; rule.waitForIdle()
        assertEquals("closing: back to the theme's", true to true, icons())
    }

    @Test fun inTheDarkThemeTheyStayLight() {
        val slide = PlayerSlide(1f)
        rule.setContent { MeiroTheme(darkTheme = true) { PlayerSystemBars(slide, Meiro.dark) } }
        rule.waitForIdle()
        assertEquals(false to false, icons())
        rule.runOnUiThread { slide.closed = 0f }; rule.waitForIdle()
        assertEquals(false to false, icons())
    }
}

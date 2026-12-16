package com.muratkirazkaya.meiro.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.center
import androidx.compose.ui.test.down
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.geometry.Offset
import com.muratkirazkaya.meiro.ui.components.Haptics
import com.muratkirazkaya.meiro.ui.screens.PlaylistToolActions
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.PlaylistTools
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * W8b "Sırayı düzenle": the playlist page's edit mode drags rows with the same helper as the queue (the queue's own tests
 * are in W5ScreenTest and still run against it).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W8bScreenTest {
    @get:Rule val rule = createComposeRule()
    private val haptics = RecordingHaptics()

    private fun run(ms: Long) {
        var t = 0L
        while (t < ms) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeByFrame(); t += 16 }
    }

    private fun titles(order: List<Int>) = order.map { MockPlaylist.rows[it].title }

    @Test fun theHeroButtonOpensTheEditAndBittiClosesIt() {
        var edits = 0
        var editing by mutableStateOf(false)
        rule.setContent {
            MeiroTheme {
                PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, tools = PlaylistTools(editing = editing), toolActions = PlaylistToolActions(onEdit = { edits++; editing = !editing }))
            }
        }
        rule.waitForIdle()
        rule.onAllNodesWithTag("song1.drag", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("Ekleme sırası").assertExists()
        rule.onNodeWithTag("hero.editBtn", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        assertEquals(1, edits)
        rule.onNodeWithTag("song1.drag", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("song4.drag", useUnmergedTree = true).assertExists()
        rule.onAllNodesWithTag("tools.sort", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("Bitti").performClick()
        rule.waitForIdle()
        assertEquals(2, edits)
        rule.onAllNodesWithTag("song1.drag", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun aListThatCannotBeEditedHasNoEditButton() {
        rule.setContent { MeiroTheme { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, tools = PlaylistTools(canEdit = false)) } }
        rule.waitForIdle()
        rule.onAllNodesWithTag("hero.editBtn", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun draggingARowAsksForTheMoveAndTheRowsFollowIt() {
        rule.mainClock.autoAdvance = false
        val moves = mutableListOf<Pair<Int, Int>>()
        var order by mutableStateOf((0 until MockPlaylist.rows.size).toList())
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                MeiroTheme {
                    PlaylistScreen(
                        MockPlaylist.copy(rows = order.map { MockPlaylist.rows[it] }), true, {}, {}, {}, {},
                        tools = PlaylistTools(editing = true),
                        toolActions = PlaylistToolActions(onMove = { a, b -> moves += a to b; order = order.toMutableList().also { it.add(b, it.removeAt(a)) } }),
                    )
                }
            }
        }
        rule.waitForIdle()
        fun top(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().top.value
        val rest2 = top("song2.title"); val rest3 = top("song3.title")
        val row = rest3 - rest2
        // Pick up the second row by its handle and take it down over the fourth (two rows).
        rule.onNodeWithTag("song2.drag", useUnmergedTree = true).performTouchInput {
            down(center); repeat(14) { moveBy(Offset(0f, row * 2f / 14f + 0.5f), delayMillis = 16) }
        }
        run(300)
        assertEquals("the row it passed stepped up", rest2, top("song3.title"), 3f)
        assertTrue("the held row is drawn in the hand", top("held.title") > rest3)
        rule.onRoot().performTouchInput { up() }
        run(1500)
        assertEquals("one move: the second row to the fourth place", listOf(1 to 3), moves)
        assertEquals(titles(listOf(0, 2, 3, 1, 4, 5, 6)), order.map { MockPlaylist.rows[it].title })
        assertEquals("the pick-up ticked", Haptics.PickUp, haptics.events.first())
        assertTrue("and each slot it passed", haptics.events.count { it == Haptics.Slot } >= 2)
    }

    @Test fun aDragOutsideTheHandleLeavesTheRowAlone() {
        rule.mainClock.autoAdvance = false
        val moves = mutableListOf<Pair<Int, Int>>()
        rule.setContent {
            MeiroTheme { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, tools = PlaylistTools(editing = true), toolActions = PlaylistToolActions(onMove = { a, b -> moves += a to b })) }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("song2.title", useUnmergedTree = true).performTouchInput { down(center); repeat(10) { moveBy(Offset(0f, 12f), delayMillis = 16) }; up() }
        run(1000)
        assertTrue(moves.isEmpty())
    }
}

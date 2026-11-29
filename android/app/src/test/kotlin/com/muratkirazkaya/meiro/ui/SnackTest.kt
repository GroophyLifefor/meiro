package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.SnackHost
import com.muratkirazkaya.meiro.ui.components.SnackState
import com.muratkirazkaya.meiro.ui.components.SnackUndo
import com.muratkirazkaya.meiro.ui.components.snackMillis
import com.muratkirazkaya.meiro.ui.inv.inv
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

/** The snack: "Tamam" or "Geri al", 4 s or 2.6 s, the same message shown again starts over (findings B8-B10, B12). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class SnackTest {
    @get:Rule val rule = createComposeRule()

    @Test fun timesAreTheMocks() {
        assertEquals(4000L, snackMillis(true)); assertEquals(2600L, snackMillis(false))
        val js = File(com.muratkirazkaya.meiro.ui.compare.Dirs.mock, "index.html").readText()
        assertTrue(js.contains("undo ? 4000 : 2600"))
        assertTrue(js.contains("Geri al</button>") && js.contains("Tamam</button>"))
        assertTrue("the button is 48px tall in the mock", js.contains("min-height:48px"))
    }

    @Test fun showAgainWithTheSameMessageBumpsTheCounterSoTimerAndFadeStartOver() {
        val s = SnackState()
        s.show("Merhaba"); val first = s.seq
        s.show("Merhaba")
        assertEquals("Merhaba", s.message)
        assertTrue(s.seq > first)
        assertEquals(2600L, s.millis)
        s.show("Geri alınabilir", SnackUndo({}))
        assertEquals(4000L, s.millis)
    }

    @Test fun undoRunsAndIsNotSettledAndAnythingElseSettlesOnce() {
        val log = mutableListOf<String>()
        val s = SnackState()
        s.show("a", SnackUndo({ log += "run-a" }, { log += "settle-a" }))
        s.takeUndo()
        assertNull(s.message); assertEquals(listOf("run-a"), log)
        s.takeUndo() // nothing left to undo
        s.hide()
        assertEquals(listOf("run-a"), log)

        log.clear()
        s.show("b", SnackUndo({ log += "run-b" }, { log += "settle-b" }))
        s.hide() // Tamam, the timer, or the shell going away
        s.hide()
        assertEquals(listOf("settle-b"), log)

        log.clear()
        s.show("c", SnackUndo({ log += "run-c" }, { log += "settle-c" }))
        s.show("d") // another snack replaces it: its undo is gone, so the work it waited for is done
        assertEquals(listOf("settle-c"), log)
        s.show("e", SnackUndo({ log += "run-e" }, { log += "settle-e" }))
        s.show("e", SnackUndo({ log += "run-e2" }, { log += "settle-e2" })) // the same message again settles the first
        assertEquals(listOf("settle-c", "settle-e"), log)
        s.takeUndo()
        assertEquals(listOf("settle-c", "settle-e", "run-e2"), log)
    }

    @Test fun theButtonIsAtLeast48dpTallAndSaysTamamOrGeriAl() {
        var msg by mutableStateOf<String?>("Merhaba")
        var undo by mutableStateOf(false)
        var seq by mutableStateOf(0)
        var taps = 0
        rule.mainClock.autoAdvance = false
        rule.setContent { MeiroTheme { Box(Modifier.fillMaxSize()) { SnackHost(msg, undo, seq, { taps++ }, Modifier.inv("snack")) } } }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("snack").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Tamam").assertHeightIsAtLeast(48.dp)
        undo = true; msg = "Kuyruğun sonuna eklendi"; seq++
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Geri al").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, taps)
        assertTrue(rule.onAllNodesWithText("Tamam").fetchSemanticsNodes().isEmpty())
    }

    // The fade (and the 10dp rise) is one animation; the test reads its progress.
    @Test fun theSameMessageShownAgainFadesInFromTheStart() {
        var seq by mutableStateOf(0)
        val p = androidx.compose.animation.core.Animatable(0f)
        rule.mainClock.autoAdvance = false
        rule.setContent { MeiroTheme { Box(Modifier.fillMaxSize()) { SnackHost("Aynı", false, seq, {}, Modifier.inv("snack"), p) } } }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1f, p.value, 0f)
        seq++
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame(); rule.mainClock.advanceTimeByFrame()
        assertTrue("the fade started over: ${p.value}", p.value < 0.5f)
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1f, p.value, 0f)
    }
}

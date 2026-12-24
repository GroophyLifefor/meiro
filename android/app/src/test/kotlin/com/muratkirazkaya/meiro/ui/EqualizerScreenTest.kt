package com.muratkirazkaya.meiro.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.playback.Equalizer
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.compare.stressScreen
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.EqualizerActions
import com.muratkirazkaya.meiro.ui.screens.EqualizerScreen
import com.muratkirazkaya.meiro.ui.screens.EqualizerText
import com.muratkirazkaya.meiro.ui.screens.EqualizerUi
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val Bars = SystemBars(36.dp, 16.dp)
private val Bass = EqualizerUi(true, Equalizer.PRESETS[1].bands)

/** Mock screen `eq`, and what its controls do. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class EqualizerScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun check(theme: String) = checkScreen(rule, "eq", theme) { MeiroShell(Tab.Downloads, {}, Bars, SampleMini) { EqualizerScreen(Bass) } }
    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun page(start: EqualizerUi): () -> EqualizerUi {
        var ui by mutableStateOf(start)
        rule.setContent { MeiroTheme { EqualizerScreen(ui, EqualizerActions(onToggle = { ui = ui.copy(on = !ui.on) }, onBands = { ui = ui.copy(bands = it) })) } }
        return { rule.runOnIdle { ui } }
    }

    @Test fun aBandFollowsTheFingerAndSaysItsValue() {
        val ui = page(EqualizerUi(true))
        val band = rule.onNodeWithContentDescription("1 kHz")
        band.performTouchInput { click(Offset(width / 2f, height * .25f)) }
        assertEquals(6f, ui().bands[5])
        rule.onNodeWithText("1 kHz · +6 dB").assertExists()
        band.performTouchInput { swipe(Offset(width / 2f, height * .25f), Offset(width / 2f, height * 2f), 300) }
        assertEquals("dragged past the end it stops at the end", -12f, ui().bands[5])
        assertEquals("the others stay", List(9) { 0f }, ui().bands.filterIndexed { i, _ -> i != 5 })
        rule.onNodeWithContentDescription("62 Hz").performSemanticsAction(SemanticsActions.SetProgress) { it(3.3f) }
        assertEquals("in halves of a decibel", 3.5f, ui().bands[1])
    }

    @Test fun aReadyCurveSetsEveryBand() {
        val ui = page(EqualizerUi(true))
        rule.onNodeWithText("Rock").performClick()
        assertEquals("Rock", Equalizer.nameOf(ui().bands))
        rule.onNodeWithText("Düz").performClick()
        assertEquals(Equalizer.FLAT, ui().bands)
    }

    /** At this width the chips take a row less once none is chosen. */
    @Config(qualifiers = "w384dp-h824dp-mdpi")
    @Test fun aBandStaysUnderTheFinger() {
        val ui = page(Bass)
        val top = { rule.onNodeWithTag("band1", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top }
        val before = top()
        rule.onNodeWithContentDescription("1 kHz").performTouchInput { click(Offset(width / 2f, height * .25f)) }
        assertEquals("Kendi ayarın", Equalizer.nameOf(ui().bands))
        assertEquals(before, top())
    }

    @Test fun switchedOffNothingMovesAndTheCurveIsKept() {
        val ui = page(Bass)
        rule.onNodeWithText("Ekolayzırı kullan").performClick()
        assertEquals(false, ui().on)
        rule.onNodeWithText("Rock").performClick()
        rule.onNodeWithContentDescription("1 kHz").assertIsNotEnabled().performTouchInput { click(Offset(width / 2f, 2f)) }
        assertEquals(Bass.bands, ui().bands)
    }

    @Test fun theValuesAreWrittenInTurkish() {
        assertEquals(listOf("+7,5 dB", "-0,5 dB", "0 dB", "+12 dB"), listOf(7.5f, -.5f, 0f, 12f).map(EqualizerText::db))
        assertEquals(listOf("31 Hz", "16 kHz"), listOf(31, 16000).map(EqualizerText::hz))
    }

    private fun stress(theme: String, width: Int, font: Float) {
        val fails = stressScreen(rule, "eq-${width}dp-$font", "eq", theme, width, font) { MeiroShell(Tab.Home, {}, Bars, SampleMini) { EqualizerScreen(Bass) } }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
        val names = (1..10).map { rule.onNodeWithTag("band$it.name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        names.zipWithNext { a, b -> assertTrue("$a and $b stand apart", b.left - a.right >= 2) }
    }
    @Test fun dark320Font13() = stress("dark", 320, 1.3f)
    @Test fun light320() = stress("light", 320, 1f)
    @Test fun light411() = stress("light", 411, 1f)
}

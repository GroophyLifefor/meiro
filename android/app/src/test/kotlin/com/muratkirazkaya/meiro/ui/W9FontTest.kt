package com.muratkirazkaya.meiro.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.muratkirazkaya.meiro.ui.compare.Dirs
import com.muratkirazkaya.meiro.ui.compare.ElementCompare
import com.muratkirazkaya.meiro.ui.compare.KeyMap
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * W9 item 5: every main screen at font scale 2.0 (370 dp wide, both themes) has no text cut off (a text layout that
 * overflows, a text box a parent clips) and keeps the structural rules of the 1.3 stress renders (nothing leaves its
 * container or the screen, centring, row lines, no overlap). Renders go to build/check/stress/w9-<screen>-f2.0-<theme>.png.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W9FontTest(private val index: Int, private val dark: Boolean) {
    @get:Rule val rule = createComposeRule()

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{index}")
        fun cases(): List<Array<Any>> = W9Screens.indices.flatMap { i -> listOf(false, true).map { arrayOf<Any>(i, it) } }
    }

    @Test fun noTextIsCutAtFontScale2() {
        val s = W9Screens[index]
        val theme = if (dark) "dark" else "light"
        val (_, all) = renderW9(rule, s, 2.0f, dark)
        val out = File(Dirs.out, "stress").also { it.mkdirs() }
        rule.onRoot().captureRoboImage(File(out, "w9-${s.name}-f2.0-$theme.png").path)
        val rb = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val fails = w9ClippedText(s.name, all) + ElementCompare.stress(all, Rect(rb.left, rb.top, rb.right, rb.bottom), KeyMap.load(w9Keys(s.name))).map { "${s.name} STRUCT $it" }
        w9Save("font2-${s.name}-$theme.txt", fails)
        println("W9 font 2.0 ${s.name} $theme: ${fails.size}")
        assertTrue("font scale 2.0, ${s.name} $theme (${fails.size}):\n" + fails.joinToString("\n") { " - $it" }, fails.isEmpty())
    }
}

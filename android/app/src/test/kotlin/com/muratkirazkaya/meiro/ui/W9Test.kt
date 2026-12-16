package com.muratkirazkaya.meiro.ui

import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * W9 item 1 to 4 as a machine check: every main screen's semantics tree has no clickable node without a label, none whose
 * touch bounds are under 48 x 48 dp, no icon only button without a role and no progress bar that cannot be set.
 * The list of offenders is printed and written to build/check/ux-w9-audit/offenders.txt.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W9Test(private val index: Int) {
    @get:Rule val rule = createComposeRule()

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{index}")
        fun screens(): List<Array<Any>> = W9Screens.indices.map { arrayOf<Any>(it) }
    }

    @Test fun noOffendingClickable() {
        val s = W9Screens[index]
        val (merged, _) = renderW9(rule, s, 1f)
        w9Save("layout-small-${s.name}.txt", w9SmallLayout(s.name, merged, 1f))
        val found = w9Save("offenders-${s.name}.txt", w9Offenders(s.name, merged, 1f))
        println("W9 offenders ${s.name}: ${found.size}\n" + found.joinToString("\n"))
        assertTrue("W9 offenders on ${s.name} (${found.size}):\n" + found.joinToString("\n") { " - $it" }, found.isEmpty())
    }
}

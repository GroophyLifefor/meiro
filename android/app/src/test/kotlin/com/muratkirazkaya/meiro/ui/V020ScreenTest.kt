package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.compare.stressScreen
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.LibraryEmptyScreen
import com.muratkirazkaya.meiro.ui.screens.LibraryScreen
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.UPDATE_TEXT
import com.muratkirazkaya.meiro.ui.screens.UpdateBlockScreen
import com.muratkirazkaya.meiro.ui.screens.downloadPage
import com.muratkirazkaya.meiro.ui.screens.UpdateNoticeSheet
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val Bars = SystemBars(36.dp, 16.dp)
private const val LINE = "Listeler aktarılıyor · 3/12"

private val Screens: List<Pair<String, @Composable () -> Unit>> = listOf(
    "update" to { Box(Modifier.fillMaxSize()) { MeiroShell(Tab.Library, {}, Bars, SampleMini) { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true) }; UpdateNoticeSheet("0.2.0", Bars, {}) {} } },
    "block" to { UpdateBlockScreen("0.2.0", Bars) {} },
    "importing" to { MeiroShell(Tab.Library, {}, Bars, SampleMini) { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true, importing = LINE) } },
    "importing-empty" to { MeiroShell(Tab.Library, {}, Bars, SampleMini) { LibraryEmptyScreen(ytmTab = true, importing = LINE) } },
)

/** 0.2.0: the update notice, the block and the import's line, at both widths and font scales in both themes. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class V020ScreenTest(private val index: Int, private val theme: String, private val narrow: Boolean) {
    @get:Rule val rule = createComposeRule()

    @Test fun fitsItsScreen() {
        val (name, content) = Screens[index]
        val (w, fs) = if (narrow) 320 to 1.3f else 370 to 1f
        val fails = stressScreen(rule, "v020-$name-w$w", "library", theme, w, fs, content)
        assertTrue(fails.joinToString("\n") { " - $it" }, fails.isEmpty())
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}-{2}")
        fun all() = Screens.indices.flatMap { i -> listOf("light", "dark").flatMap { t -> listOf(false, true).map { arrayOf<Any>(i, t, it) } } }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class V020ControlsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun bothOpenTheDownloadPageAndOnlyTheNoticeCloses() {
        val done = mutableListOf<String>()
        val block = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            MeiroTheme {
                if (block.value) UpdateBlockScreen("0.2.0", Bars) { done += "block" } else UpdateNoticeSheet("0.2.0", Bars, { done += "later" }) { done += "get" }
            }
        }
        rule.onNodeWithTag("update.later", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("update.get", useUnmergedTree = true).performClick()
        block.value = true
        rule.waitForIdle()
        rule.onNodeWithTag("block.title", useUnmergedTree = true).assertTextEquals(UPDATE_TEXT)
        rule.onNodeWithTag("update.later", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("block.get", useUnmergedTree = true).performClick()
        assertEquals(listOf("later", "get", "block"), done)
        assertEquals("https://meiro.example/apps", downloadPage("https://meiro.example/"))
    }

    @Test fun theLineIsOnTheMeiroTabOnlyAndGoesWithTheImport() {
        val line = androidx.compose.runtime.mutableStateOf<String?>(LINE)
        val ytm = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { MeiroTheme { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true, ytmSelected = ytm.value, ytmRows = MockYtmRows, importing = line.value) } }
        rule.onNodeWithTag("importing", useUnmergedTree = true).assertTextEquals(LINE)
        ytm.value = true; rule.waitForIdle()
        rule.onNodeWithTag("importing", useUnmergedTree = true).assertDoesNotExist()
        ytm.value = false; line.value = null; rule.waitForIdle()
        rule.onNodeWithTag("importing", useUnmergedTree = true).assertDoesNotExist()
    }
}

/** The mock's `update`, `block` and `library-importing`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class V020CompareTest {
    @get:Rule val rule = createComposeRule()

    @Test fun updateLight() = checkScreen(rule, "update", "light") { Screens[0].second() }
    @Test fun updateDark() = checkScreen(rule, "update", "dark") { Screens[0].second() }
    @Test fun blockLight() = checkScreen(rule, "block", "light") { Screens[1].second() }
    @Test fun blockDark() = checkScreen(rule, "block", "dark") { Screens[1].second() }
    @Test fun importingLight() = checkScreen(rule, "library-importing", "light") { Screens[2].second() }
    @Test fun importingDark() = checkScreen(rule, "library-importing", "dark") { Screens[2].second() }
}

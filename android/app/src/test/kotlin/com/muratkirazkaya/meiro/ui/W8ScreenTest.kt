package com.muratkirazkaya.meiro.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.center
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.up
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.SnackHost
import com.muratkirazkaya.meiro.ui.components.SnackState
import com.muratkirazkaya.meiro.ui.components.SnackUndo
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.screens.AddToSheet
import com.muratkirazkaya.meiro.ui.screens.DownloadsActions
import com.muratkirazkaya.meiro.ui.screens.DownloadsScreen
import com.muratkirazkaya.meiro.ui.screens.FailedRowUi
import com.muratkirazkaya.meiro.ui.screens.LibrarySortSheet
import com.muratkirazkaya.meiro.ui.screens.LinkSheet
import com.muratkirazkaya.meiro.ui.screens.LinkSheetActions
import com.muratkirazkaya.meiro.ui.screens.ListMenuActions
import com.muratkirazkaya.meiro.ui.screens.ListMenuSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.ui.screens.NewListSheet
import com.muratkirazkaya.meiro.ui.screens.PendingRowUi
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** W8: the controls of the menus, downloads and settings (each test names the item of the spec it belongs to). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W8ScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun snackHost(s: SnackState) = rule.setContent {
        MeiroTheme(darkTheme = false) {
            Box(Modifier.fillMaxSize()) {
                SnackHost(
                    s.message, s.undo != null, s.seq, { if (s.undo != null) s.takeUndo() else s.hide() },
                    Modifier.align(Alignment.BottomCenter).padding12(), onDismiss = { s.hide() },
                )
            }
        }
    }

    private fun Modifier.padding12() = this.then(Modifier.padding(horizontal = 12.dp))

    private fun swipeAway(left: Boolean) {
        val log = mutableListOf<String>()
        val s = SnackState()
        snackHost(s)
        rule.runOnUiThread { s.show("Kuyruktan çıkarıldı", SnackUndo({ log += "undo" }, { log += "settle" })) }
        rule.waitForIdle()
        rule.onNodeWithText("Kuyruktan çıkarıldı").performTouchInput { if (left) swipeLeft() else swipeRight() }
        rule.waitForIdle()
        assertNull(s.message)
        assertEquals(listOf("settle"), log)
    }

    // Item 10: a snack swiped sideways goes, either way, and its undo is settled (the real work is done), not run.
    @Test fun aSnackSwipedLeftGoesAndItsUndoIsSettled() = swipeAway(true)
    @Test fun aSnackSwipedRightGoesAndItsUndoIsSettled() = swipeAway(false)

    @Test fun aShortSlowDragSpringsBackAndTheSnackStays() {
        val s = SnackState()
        snackHost(s)
        rule.runOnUiThread { s.show("Bir şey oldu") }
        rule.waitForIdle()
        rule.onNodeWithText("Bir şey oldu").performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(-40f, 0f), 400); advanceEventTime(600); up()
        }
        rule.waitForIdle()
        assertTrue(s.message == "Bir şey oldu")
    }

    private val bars = SystemBars(36.dp, 16.dp)
    private fun lists(n: Int, holds: Set<Int> = emptySet()) = (1..n).map { ListRowData("l$it", "Liste $it", "$it parça", CoverSpec(null, it * 20), holds = it in holds) }

    // Item 5: the add-to sheet
    @Test fun addToShowsRecentFirstAChecknAndTapsTheRow() {
        val picked = mutableListOf<String>()
        val all = lists(4, holds = setOf(2))
        rule.setContent { MeiroTheme(darkTheme = false) { AddToSheet(all, bars, {}, {}, { picked += it }, recent = listOf(all[2], all[1])) } }
        rule.onNodeWithText("Son kullanılan").assertIsDisplayed()
        rule.onNodeWithText("Tüm listeler").assertIsDisplayed()
        // The list that holds the track has a check (in the recent group and in the full list).
        rule.onAllNodesWithTag("addto.row2.check", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag("addto.recent2.check", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag("addto.row1.check", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("Liste 4").performClick()
        assertEquals(listOf("l4"), picked)
    }

    @Test fun addToHasNoRecentGroupBeforeAnythingWasAdded() {
        rule.setContent { MeiroTheme(darkTheme = false) { AddToSheet(lists(3), bars, {}, {}, {}) } }
        assertEquals(0, rule.onAllNodesWithText("Son kullanılan").fetchSemanticsNodes().size)
    }

    @Test fun addToFilterAppearsWithManyListsAndFilters() {
        rule.setContent { MeiroTheme(darkTheme = false) { AddToSheet(lists(12), bars, {}, {}, {}, filterable = true) } }
        rule.onNode(hasSetTextAction()).performTextInput("liste 11")
        rule.waitForIdle()
        rule.onNodeWithText("Liste 11").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Liste 3").fetchSemanticsNodes().size)
    }

    // Item 6: the name sheet
    @Test fun theNewListNameStartsSelectedSoTypingReplacesIt() {
        var name by androidx.compose.runtime.mutableStateOf("Listem #4")
        rule.setContent { MeiroTheme(darkTheme = false) { NewListSheet(name, { name = it }, {}, {}, bars) } }
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.onNode(hasSetTextAction()).performTextInput("Yaz")
        rule.waitForIdle()
        assertEquals("Yaz", name)
    }

    @Test fun aDuplicateNameShowsTheHintAndTheButtonDoesNothing() {
        var created = 0
        rule.setContent { MeiroTheme(darkTheme = false) { NewListSheet("Keşifler", {}, {}, { created++ }, bars, hint = ListNaming.DUPLICATE_HINT, enabled = false) } }
        rule.onNodeWithText("Bu adda bir liste var").assertIsDisplayed()
        rule.onNodeWithText("Oluştur").performClick()
        assertEquals(0, created)
    }

    @Test fun anEnabledNameCreates() {
        var created = 0
        rule.setContent { MeiroTheme(darkTheme = false) { NewListSheet("Keşifler", {}, {}, { created++ }, bars) } }
        rule.onNodeWithText("Oluştur").performClick()
        assertEquals(1, created)
    }

    // Item 7: the link sheet
    @Test fun theLinkButtonIsDimWithoutResultsAndTheClearButtonEmptiesTheField() {
        var linked = 0
        val queries = mutableListOf<String>()
        rule.setContent {
            MeiroTheme(darkTheme = false) {
                LinkSheet(MockLink.copy(rows = emptyList(), message = "yok"), bars, LinkSheetActions(onLink = { linked++ }, onQuery = { queries += it }))
            }
        }
        rule.onNodeWithText("Bağla").performClick()
        assertEquals(0, linked)
        rule.onNodeWithTag("link.field.clearBtn", useUnmergedTree = true).performClick()
        assertEquals(listOf(""), queries)
    }

    @Test fun theLinkButtonWorksWithResults() {
        var linked = 0
        rule.setContent { MeiroTheme(darkTheme = false) { LinkSheet(MockLink, bars, LinkSheetActions(onLink = { linked++ })) } }
        rule.onNodeWithText("Bağla").performClick()
        assertEquals(1, linked)
    }

    // Item 3: the downloads page
    @Test fun nowAndRetryAndTheSortButtonNamesItsOrder() {
        val calls = mutableListOf<String>()
        val ui = MockDownloads.copy(
            pending = listOf(PendingRowUi("b1", "Daily mix", "12 / 30 şarkı · Wi-Fi bekleniyor", 0.4f, CoverSpec(null, 270), waiting = true)),
            failed = listOf(FailedRowUi("ytm:x", "After Dark", "Mr.Kitty · indirilemedi", CoverSpec(null, 330))),
            sortLabel = "Sırala · ada göre",
        )
        rule.setContent {
            MeiroTheme(darkTheme = false) {
                DownloadsScreen(ui, false, DownloadsActions(onNow = { calls += "now:$it" }, onRetry = { calls += "retry:$it" }, onRetryAll = { calls += "all" }, onSort = { calls += "sort" }))
            }
        }
        rule.onNodeWithText("İndirilemedi").assertIsDisplayed()
        rule.onNodeWithText("Şimdi indir").performClick()
        rule.onNodeWithContentDescription("Tekrar dene").performClick()
        rule.onNodeWithText("Hepsini dene").performClick()
        rule.onNodeWithText("Sırala · ada göre").performClick()
        assertEquals(listOf("now:b1", "retry:0", "all", "sort"), calls)
    }

    @Test fun noNowButtonWhenTheRowIsNotWaiting() {
        val ui = MockDownloads.copy(pending = listOf(PendingRowUi("b1", "Daily mix", "12 / 30 şarkı", 0.4f, CoverSpec(null, 270))))
        rule.setContent { MeiroTheme(darkTheme = false) { DownloadsScreen(ui, false) } }
        assertEquals(0, rule.onAllNodesWithText("Şimdi indir").fetchSemanticsNodes().size)
    }

    // Item 4: the Library's order and the Daily mix's menu
    @Test fun theLibrarySortSheetMarksTheOrderInUseAndPicks() {
        val picked = mutableListOf<LibrarySort>()
        rule.setContent { MeiroTheme(darkTheme = false) { LibrarySortSheet(LibrarySort.Added, bars, {}, { picked += it }) } }
        rule.onAllNodesWithTag("libsort.added.check", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag("libsort.recent.check", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("Ad").performClick()
        assertEquals(listOf(LibrarySort.Name), picked)
    }

    @Test fun theMixMenuHasCopyDownloadAndQueueOnly() {
        val calls = mutableListOf<String>()
        rule.setContent { MeiroTheme(darkTheme = false) { ListMenuSheet(ListMenuUi(null, own = false, mix = true), bars, ListMenuActions(onQueue = { calls += "queue" })) } }
        rule.onNodeWithText("Meiro listesi olarak kopyala").assertIsDisplayed()
        rule.onNodeWithText("Hepsini indir").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Yeniden adlandır").fetchSemanticsNodes().size + rule.onAllNodesWithText("Listeyi sil").fetchSemanticsNodes().size)
        rule.onNodeWithText("Kuyruğa ekle").performClick()
        assertEquals(listOf("queue"), calls)
    }

    @Test fun anAllKeptListOffersToRemoveItsDownloads() {
        val calls = mutableListOf<String>()
        rule.setContent { MeiroTheme(darkTheme = false) { ListMenuSheet(ListMenuUi(2, own = true, allKept = true), bars, ListMenuActions(onRemoveDownloads = { calls += "rm" })) } }
        rule.onNodeWithText("İndirilenleri kaldır").performClick()
        assertEquals(listOf("rm"), calls)
    }

    // Item 4: Home's "Yeni çıkanlar · Tümü" page
    @Test fun theReleasesPageListsEveryReleaseAndOpensOne() {
        val opened = mutableListOf<String>()
        val rows = listOf(
            ListRowData("a1", "Random Access Memories", "Daft Punk · Albüm", CoverSpec(null, 36), com.muratkirazkaya.meiro.ui.components.Provider.Ytm),
            ListRowData("a2", "OutRun", "Kavinsky · Albüm", CoverSpec(null, 300), com.muratkirazkaya.meiro.ui.components.Provider.Ytm),
        )
        rule.setContent { MeiroTheme(darkTheme = false) { com.muratkirazkaya.meiro.ui.screens.ReleasesScreen(rows, {}, { opened += it }) } }
        rule.onNodeWithText("Yeni çıkanlar").assertIsDisplayed()
        rule.onNodeWithText("OutRun").performClick()
        assertEquals(listOf("a2"), opened)
        rule.onNodeWithText("YouTube Music'in senin için seçtiği yeni çıkanlar.").assertIsDisplayed()
    }
}

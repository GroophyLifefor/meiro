package com.muratkirazkaya.meiro.ui

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.components.TileData
import com.muratkirazkaya.meiro.ui.screens.DAYLIST_NOTE
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.ui.screens.HomeActions
import com.muratkirazkaya.meiro.ui.screens.HomeScreen
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.MixCover
import com.muratkirazkaya.meiro.ui.screens.MixScreen
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The server's Daylist, Haftalık Keşif and Yeni Çıkanlar Radarı on the phone (mock screens `home-lists`,
 * `home-lists-building`, `mix-daylist`): Home's "Senin için" shelf under the "Daily Mix" shelf, ready and while the
 * server makes them, and the Daylist's page, element by element against the mock in both themes; and the shelf's taps.
 */

/** The mock's `SLIST`: the server's three lists, each its name over its artists. */
val MockServerLists = listOf(
    TileData("dl", "Daylist · Akşam", "Gülay, Kavinsky ve Nilüfer", CoverSpec(null, 320, 80), Provider.Meiro),
    TileData("dw", "Haftalık Keşif", "Hidra, Justice ve Mr.Kitty", CoverSpec(null, 160, 80), Provider.Meiro),
    TileData("rr", "Yeni Çıkanlar Radarı", "Daft Punk, Milky Chance ve Anıl Kaya", CoverSpec(null, 40, 80), Provider.Meiro),
)

/** The mock's building shelf: the Daylist and Haftalık Keşif being made, the Radar of the week before. */
val MockServerListsBuilding = listOf(
    TileData(HomeMapping.BUILDING_KEY + "building:daylist", "Daylist", "Hazırlanıyor · 7/18", MixCover, Provider.Meiro),
    TileData(HomeMapping.BUILDING_KEY + "building:discover", "Haftalık Keşif", "Hazırlanıyor · 3/24", MixCover, Provider.Meiro),
    MockServerLists[2],
)

val MockHomeLists = MockHomeMixes.copy(listShelf = MockServerLists)
val MockHomeListsBuilding = MockHomeMixes.copy(listShelf = MockServerListsBuilding)

/** The mock's `mix-daylist`: the evening's Daylist with the server's reasons under the same six tracks as `mix`. */
val MockDaylist = MockMix.copy(
    title = "Daylist · Akşam",
    kind = "Gülay, Kavinsky ve Nilüfer · 30 parça",
    note = DAYLIST_NOTE,
    rows = MockMix.rows.zip(
        listOf(
            "akşamları sık dinliyorsun", "akşamları sık dinliyorsun", "Kavinsky dinleyenler bu sanatçıyı da dinliyor",
            "dinlediğin 2 şarkının yanında çıkıyor", "akşamları sık dinliyorsun", "dinlediğin sanatçıdan, son zamanlarda çalmadın",
        ),
    ) { r, why -> r.copy(why = why) },
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class HomeListsScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "home-lists", theme) {
        MeiroShell(Tab.Home, {}, SystemBars(36.dp, 16.dp), SampleMini) { HomeScreen(MockHomeLists, true, HomeActions()) }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class HomeListsBuildingScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "home-lists-building", theme) {
        MeiroShell(Tab.Home, {}, SystemBars(36.dp, 16.dp), SampleMini) { HomeScreen(MockHomeListsBuilding, true, HomeActions()) }
    }
}

/** As on `mix` and `mix-server`, the mock draws "İndirilenler" selected under the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class MixDaylistScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "mix-daylist", theme) {
        MeiroShell(Tab.Downloads, {}, SystemBars(36.dp, 16.dp), SampleMini) { MixScreen(MockDaylist, true, DetailActions()) }
    }
}

/** The shelf's behaviour: its own title under "Daily Mix", the server's numbers on a card being made, a ready card opens its list. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class ServerListShelfTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theShelfSitsUnderTheDailyMixShelfAndOpensItsLists() {
        val opened = mutableListOf<Int>()
        val mixes = mutableListOf<Int>()
        rule.setContent { MeiroTheme(darkTheme = false) { HomeScreen(MockHomeLists, false, HomeActions(onServerMix = { mixes += it }, onServerList = { opened += it })) } }
        rule.onNodeWithTag("slist.title", useUnmergedTree = true).assertTextEquals("Senin için")
        val dmix = rule.onNodeWithTag("dmix.title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val slist = rule.onNodeWithTag("slist.title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assert(slist.top > dmix.bottom) { "Senin için ($slist) is under Daily Mix ($dmix)" }
        rule.onNodeWithTag("slist2.meta", useUnmergedTree = true).assertTextEquals("Hidra, Justice ve Mr.Kitty")
        rule.onNodeWithText("Haftalık Keşif", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Daylist · Akşam", useUnmergedTree = true).performClick()
        assertEquals(listOf(1, 0), opened)
        assertEquals(emptyList<Int>(), mixes)
    }

    @Test fun aCardBeingMadeSaysTheServersCount() {
        rule.setContent { MeiroTheme(darkTheme = false) { HomeScreen(MockHomeListsBuilding, false, HomeActions()) } }
        rule.onNodeWithTag("slist1.meta", useUnmergedTree = true).assertTextEquals("Hazırlanıyor · 7/18")
        rule.onNodeWithTag("slist2.meta", useUnmergedTree = true).assertTextEquals("Hazırlanıyor · 3/24")
        rule.onNodeWithTag("slist3.title", useUnmergedTree = true).assertTextEquals("Yeni Çıkanlar Radarı")
    }

    @Test fun noCardHidesTheShelf() {
        rule.setContent { MeiroTheme(darkTheme = false) { HomeScreen(MockHomeMixes, false, HomeActions()) } }
        rule.onNodeWithTag("slist.title", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("dmix.title", useUnmergedTree = true).assertTextEquals("Daily Mix")
    }

    @Test fun theDaylistPageShowsItsNameReasonsAndNote() {
        rule.setContent { MeiroTheme(darkTheme = false) { MixScreen(MockDaylist, false, DetailActions()) } }
        rule.onNodeWithTag("hero.title", useUnmergedTree = true).assertTextEquals("Daylist · Akşam")
        rule.onNodeWithTag("song1.why", useUnmergedTree = true).assertTextEquals("akşamları sık dinliyorsun")
        rule.onNodeWithTag("note", useUnmergedTree = true).assertTextEquals(DAYLIST_NOTE)
    }
}

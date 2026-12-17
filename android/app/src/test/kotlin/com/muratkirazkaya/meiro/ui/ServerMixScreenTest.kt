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
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.ui.screens.HomeActions
import com.muratkirazkaya.meiro.ui.screens.HomeScreen
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.MixCover
import com.muratkirazkaya.meiro.ui.screens.MixScreen
import com.muratkirazkaya.meiro.ui.screens.SERVER_MIX_NOTE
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
 * The server's Daily Mixes on the phone (mock screens `home-mixes`, `home-mixes-building`, `mix-server`): Home's "Daily
 * Mix" shelf in place of the Daily mix card, ready and while the server makes them, and a server mix's page, element by
 * element against the mock in both themes; and the taps of the shelf.
 */

/** The mock's `SMIX`: three of the server's mixes, each "Daily Mix N" over its artists. */
val MockServerMixes = listOf(
    TileData("dm1", "Daily Mix 1", "Fikret Kızılok, Gülay ve Nilüfer", CoverSpec(null, 270, 80), Provider.Meiro),
    TileData("dm2", "Daily Mix 2", "Kavinsky, Daft Punk ve Justice", CoverSpec(null, 300, 80), Provider.Meiro),
    TileData("dm3", "Daily Mix 3", "Milky Chance, Hidra ve Anıl Kaya", CoverSpec(null, 200, 80), Provider.Meiro),
)

/** The card while the server makes the day's mixes, with the mock's numbers. */
val MockBuildingCard = TileData(HomeMapping.BUILDING_KEY, "Daily Mix", "Hazırlanıyor · 12/40", MixCover, Provider.Meiro)

val MockHomeMixes = MockHome.copy(mix = null, mixShelf = MockServerMixes)
val MockHomeBuilding = MockHome.copy(mix = null, mixShelf = listOf(MockBuildingCard))

/** The mock's `mix-server`: Daily Mix 1 with the server's reasons under the same six tracks as `mix`. */
val MockServerMix = MockMix.copy(
    title = "Daily Mix 1",
    kind = "Fikret Kızılok, Gülay ve Nilüfer · 30 parça",
    note = SERVER_MIX_NOTE,
    rows = MockMix.rows.zip(
        listOf(
            "dinlediğin sanatçıdan, son zamanlarda çalmadın", "dinlediğin 2 şarkının yanında çıkıyor",
            "Kavinsky dinleyenler bu sanatçıyı da dinliyor", "Fikret Kızılok dinleyenler bu sanatçıyı da dinliyor",
            "dinlediğin sanatçıdan, son zamanlarda çalmadın", "dinlediğin 2 şarkının yanında çıkıyor",
        ),
    ) { r, why -> r.copy(why = why) },
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class HomeMixesScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "home-mixes", theme) {
        MeiroShell(Tab.Home, {}, SystemBars(36.dp, 16.dp), SampleMini) { HomeScreen(MockHomeMixes, true, HomeActions()) }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class HomeMixesBuildingScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "home-mixes-building", theme) {
        MeiroShell(Tab.Home, {}, SystemBars(36.dp, 16.dp), SampleMini) { HomeScreen(MockHomeBuilding, true, HomeActions()) }
    }
}

/** As on `mix`, the mock draws "İndirilenler" selected under the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class MixServerScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "mix-server", theme) {
        MeiroShell(Tab.Downloads, {}, SystemBars(36.dp, 16.dp), SampleMini) { MixScreen(MockServerMix, true, DetailActions()) }
    }
}

/** The shelf's behaviour: the building card says the server's numbers, a ready card opens its mix, no Daily mix card beside it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class ServerMixShelfTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theBuildingCardShowsTheServersCount() {
        rule.setContent { MeiroTheme(darkTheme = false) { HomeScreen(MockHomeBuilding, false, HomeActions()) } }
        rule.onNodeWithTag("dmix.title", useUnmergedTree = true).assertTextEquals("Daily Mix")
        rule.onNodeWithTag("dmix1.title", useUnmergedTree = true).assertTextEquals("Daily Mix")
        rule.onNodeWithTag("dmix1.meta", useUnmergedTree = true).assertTextEquals("Hazırlanıyor · 12/40")
        rule.onNodeWithTag("dmix2.title", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Senin için", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun readyCardsCarryTheServersLineAndOpenTheirMix() {
        val opened = mutableListOf<Int>()
        rule.setContent { MeiroTheme(darkTheme = false) { HomeScreen(MockHomeMixes, false, HomeActions(onServerMix = { opened += it })) } }
        rule.onNodeWithTag("dmix1.title", useUnmergedTree = true).assertTextEquals("Daily Mix 1")
        rule.onNodeWithTag("dmix2.meta", useUnmergedTree = true).assertTextEquals("Kavinsky, Daft Punk ve Justice")
        rule.onNodeWithText("Daily Mix 2", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Daily Mix 1", useUnmergedTree = true).performClick()
        assertEquals(listOf(1, 0), opened)
        rule.onNodeWithTag("mix.playBtn", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun theServerMixPageShowsItsNameAndEachReason() {
        rule.setContent { MeiroTheme(darkTheme = false) { MixScreen(MockServerMix, false, DetailActions()) } }
        rule.onNodeWithTag("hero.title", useUnmergedTree = true).assertTextEquals("Daily Mix 1")
        rule.onNodeWithTag("song3.why", useUnmergedTree = true).assertTextEquals("Kavinsky dinleyenler bu sanatçıyı da dinliyor")
        rule.onNodeWithTag("note", useUnmergedTree = true).assertTextEquals(SERVER_MIX_NOTE)
    }
}

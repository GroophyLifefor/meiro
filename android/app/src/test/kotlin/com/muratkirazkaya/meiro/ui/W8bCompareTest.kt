package com.muratkirazkaya.meiro.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.screens.DownloadsScreen
import com.muratkirazkaya.meiro.ui.screens.FailedRowUi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.screens.LibraryScreen
import com.muratkirazkaya.meiro.ui.screens.LibrarySortSheet
import com.muratkirazkaya.meiro.ui.screens.ReleasesScreen
import com.muratkirazkaya.meiro.ui.screens.DetailActions
import com.muratkirazkaya.meiro.ui.screens.ListMenuSheet
import com.muratkirazkaya.meiro.ui.screens.ListMenuUi
import com.muratkirazkaya.meiro.ui.screens.MixScreen
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.PlaylistTools
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** W8b: the mock screens `pledit`, `releases`, `mixmenu`, `libsort` and `downloads-failed` against the mock element by element, light and dark. */

/** The mock's `pledit`: "Sırayı düzenle" open on the playlist page (a drag handle on every row, "Bitti" where the order button was). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class PleditScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "pledit", theme) {
        MeiroShell(Tab.Library, {}, SystemBars(36.dp, 16.dp), SampleMini) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, tools = PlaylistTools(editing = true)) }
    }
}

/** The mock's `downloads-failed`: the "İndirilemedi" section (a retry icon button and × on each row) between "İniyor" and "Şarkılar". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class DownloadsFailedScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "downloads-failed", theme) {
        MeiroShell(Tab.Downloads, {}, SystemBars(36.dp, 16.dp), SampleMini) { DownloadsScreen(MockDownloadsFailed, true) }
    }
}

val MockDownloadsFailed = MockDownloads.copy(
    failed = listOf(
        FailedRowUi("ytm:s9", "Son Arzum", "Nilüfer · indirilemedi", CoverSpec(null, 24)),
        FailedRowUi("ytm:s11", "Cesaretin Var mı Aşka", "Gülay · indirilemedi", CoverSpec(null, 170)),
    ),
)

/** The mock's `releases`: Home's "Yeni çıkanlar · Tümü" page. The mock's bar has Kütüphane selected here (the app keeps Ana sayfa, which the comparison cannot express). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class ReleasesScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "releases", theme) {
        MeiroShell(Tab.Library, {}, SystemBars(36.dp, 16.dp), SampleMini) { ReleasesScreen(MockReleases, {}, {}) }
    }
}

val MockReleases = listOf(
    ListRowData("r1", "Random Access Memories", "Daft Punk · Albüm", CoverSpec(null, 36), logo = Provider.Ytm),
    ListRowData("r2", "OutRun", "Kavinsky · Albüm", CoverSpec(null, 300), logo = Provider.Ytm),
    ListRowData("r3", "Time", "Mr.Kitty · Albüm", CoverSpec(null, 330), logo = Provider.Ytm),
)

/** The mock's `libsort`: the Library's order sheet over the Library page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class LibSortScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "libsort", theme) {
        Box(Modifier.fillMaxSize()) {
            MeiroShell(Tab.Library, {}, SystemBars(36.dp, 16.dp), SampleMini) { LibraryScreen(MockLibraryRows, {}, {}, ytmTab = true) }
            LibrarySortSheet(LibrarySort.Recent, SystemBars(36.dp, 16.dp), {}, {})
        }
    }
}

/** The mock's `mixmenu`: the Daily mix page's ⋮ menu (copy, download all, add to the queue) over the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class MixMenuScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun light() = check("light")
    @Test fun dark() = check("dark")

    private fun check(theme: String) = checkScreen(rule, "mixmenu", theme) {
        Box(Modifier.fillMaxSize()) {
            MeiroShell(Tab.Library, {}, SystemBars(36.dp, 16.dp), SampleMini) { MixScreen(MockMix, true, DetailActions()) }
            ListMenuSheet(ListMenuUi(null, own = false, mix = true), SystemBars(36.dp, 16.dp))
        }
    }
}

package com.muratkirazkaya.meiro.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.playback.RepeatMode
import com.muratkirazkaya.meiro.ui.components.MiniPlayer
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.NowPlayingActions
import com.muratkirazkaya.meiro.ui.screens.NowPlayingScreen
import com.muratkirazkaya.meiro.ui.screens.PlaylistScreen
import com.muratkirazkaya.meiro.ui.screens.PlaylistToolActions
import com.muratkirazkaya.meiro.ui.screens.PlaylistTools
import com.muratkirazkaya.meiro.ui.screens.SettingsActions
import com.muratkirazkaya.meiro.ui.screens.SettingsScreen
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.screens.UpNextActions
import com.muratkirazkaya.meiro.ui.screens.UpNextSheet
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val Bars9 = SystemBars(36.dp, 16.dp)

/** W9 items 1 to 3: what a screen reader finds and can do, through the real semantics tree. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W9ScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun cfg(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config

    @Test fun iconButtonsHaveTurkishDescriptionsRoleAndState() {
        rule.setContent { MeiroTheme { NowPlayingScreen(MockNp, Bars9) } }
        for ((tag, say) in listOf(
            "np.closeBtn" to "Oynatıcıyı küçült", "np.moreBtn" to "Diğer seçenekler", "np.likeBtn" to "Beğen", "np.shuffleBtn" to "Karıştır",
            "np.prevBtn" to "Önceki şarkı", "np.playBtn" to "Duraklat", "np.nextBtn" to "Sonraki şarkı", "np.repeatBtn" to "Tekrarla",
        )) {
            val c = cfg(tag)
            assertEquals("$tag description", listOf(say), c.getOrNull(SemanticsProperties.ContentDescription))
            assertEquals("$tag role", Role.Button, c.getOrNull(SemanticsProperties.Role))
        }
        assertEquals("Beğenildi", cfg("np.likeBtn").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("Kapalı", cfg("np.shuffleBtn").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("Kapalı", cfg("np.repeatBtn").getOrNull(SemanticsProperties.StateDescription))
    }

    @Test fun shuffleRepeatAndLikeStatesFollowThePlayer() {
        rule.setContent { MeiroTheme { NowPlayingScreen(MockNp.copy(shuffle = true, liked = false, repeat = RepeatMode.Track, playing = false), Bars9) } }
        assertEquals("Açık", cfg("np.shuffleBtn").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("Beğenilmedi", cfg("np.likeBtn").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("Tek şarkı", cfg("np.repeatBtn").getOrNull(SemanticsProperties.StateDescription))
        assertEquals(listOf("Çal"), cfg("np.playBtn").getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test fun miniPlayerOpensThePlayerThroughItsSemantics() {
        var opened = 0
        rule.setContent { MeiroTheme { MiniPlayer(SampleMini, onOpen = { opened++ }) } }
        val c = cfg("mini")
        assertEquals(listOf("Oynatıcıyı aç"), c.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("Oynatıcıyı aç", c.getOrNull(SemanticsActions.OnClick)?.label)
        rule.onNodeWithTag("mini", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, opened)
        // The play button stays a node of its own (the mini player does not merge its parts).
        assertNotNull(cfg("mini.playBtn").getOrNull(SemanticsActions.OnClick))
    }

    @Test fun theFullPlayersRootIsNotOneEmptyButton() {
        rule.setContent { MeiroTheme { NowPlayingScreen(MockNp, Bars9) } }
        val root = rule.onAllNodes(SemanticsMatcher("the player's root") { it.size.width == 370 && it.size.height == 824 && it.parent?.parent == null })
            .fetchSemanticsNodes().first()
        assertNull("the root takes no click", root.config.getOrNull(SemanticsActions.OnClick))
        assertTrue("the parts are reachable on their own", rule.onAllNodes(hasTestTag("np.playBtn")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun seekBarIsASliderThatCanBeSet() {
        val seeks = mutableListOf<Long>()
        rule.setContent { MeiroTheme { NowPlayingScreen(MockNp, Bars9, NowPlayingActions(onSeek = { seeks += it })) } }
        val node = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes().single()
        val info = node.config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(100_000f, info.current, 1f)
        assertEquals(0f..262_000f, info.range)
        assertEquals(listOf("Konum"), node.config.getOrNull(SemanticsProperties.ContentDescription))
        assertEquals("1:40 / 4:22", node.config.getOrNull(SemanticsProperties.StateDescription))
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(200_000f) }
        assertEquals(listOf(200_000L), seeks)
    }

    @Test fun queueRowsOfferMoveUpMoveDownAndRemove() {
        val moves = mutableListOf<Pair<Int, Int>>(); val removed = mutableListOf<Int>()
        rule.setContent { MeiroTheme { androidx.compose.foundation.layout.Box { UpNextSheet(MockUpNext, true, Bars9, UpNextActions(onMove = { a, b -> moves += a to b }, onRemove = { removed += it })) } } }
        val rows = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes()
            .map { it.config[SemanticsActions.CustomActions] }
        assertTrue("the queue's rows are there (${rows.size})", rows.size >= 4)
        fun actions(i: Int) = rows[i]
        // The playing row (the first) can go down but not up, and is not taken out; a later one has all three.
        assertEquals(listOf("Aşağı taşı"), actions(0).map { it.label })
        val a = actions(1)
        assertEquals(listOf("Yukarı taşı", "Aşağı taşı", "Kuyruktan çıkar"), a.map { it.label })
        a[0].action(); a[1].action(); a[2].action()
        // Queue places 1 (the second row): up swaps with place 0, down with place 2 (a heading between rows is no place), remove asks place 1.
        assertEquals(listOf(1 to 0, 1 to 2), moves)
        assertEquals(listOf(1), removed)
    }

    @Test fun theLastQueueRowCannotGoDown() {
        val songs = MockUpNext.rows.filterIsInstance<com.muratkirazkaya.meiro.ui.screens.QueueRow.Song>().take(3)
        rule.setContent { MeiroTheme { androidx.compose.foundation.layout.Box { UpNextSheet(MockUpNext.copy(rows = songs), true, Bars9) } } }
        val rows = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes().map { it.config[SemanticsActions.CustomActions].map { a -> a.label } }
        assertEquals(listOf(listOf("Aşağı taşı"), listOf("Yukarı taşı", "Aşağı taşı", "Kuyruktan çıkar"), listOf("Yukarı taşı", "Kuyruktan çıkar")), rows)
    }

    @Test fun playlistEditRowsOfferMoves() {
        val moves = mutableListOf<Pair<Int, Int>>()
        rule.setContent {
            MeiroTheme { MeiroShell(Tab.Library, {}, Bars9, null) { PlaylistScreen(MockPlaylist, true, {}, {}, {}, {}, tools = PlaylistTools(editing = true), toolActions = PlaylistToolActions(onMove = { a, b -> moves += a to b })) } }
        }
        val rows = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes().map { it.config[SemanticsActions.CustomActions] }
        val first = rows[0]
        assertEquals(listOf("Aşağı taşı"), first.map { it.label })
        first[0].action()
        val second = rows[1]
        assertEquals(listOf("Yukarı taşı", "Aşağı taşı"), second.map { it.label })
        second[0].action()
        assertEquals(listOf(0 to 1, 1 to 0), moves)
    }

    @Test fun aSwitchRowIsOneSwitchWithItsTitleAsLabel() {
        var loud = 0; var wall = 0
        val list = androidx.compose.foundation.lazy.LazyListState()
        rule.setContent { MeiroTheme { SettingsScreen(MockSettings.copy(wallpaperAvailable = false), SettingsActions(onLoudness = { loud++ }, onWallpaper = { wall++ }), list) } }
        rule.runOnIdle { kotlinx.coroutines.runBlocking { list.scrollToItem(12) } }
        val row = rule.onAllNodes(SemanticsMatcher("the loudness switch row") { it.config.getOrNull(SemanticsProperties.ToggleableState) != null && it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "Ses seviyesini dengele" } == true })
            .fetchSemanticsNodes().single()
        assertEquals(ToggleableState.On, row.config[SemanticsProperties.ToggleableState])
        assertEquals(Role.Switch, row.config[SemanticsProperties.Role])
        assertTrue("the row is bigger than the 52 x 32 switch", row.size.width > 300 && row.size.height >= 64)
        rule.onAllNodes(SemanticsMatcher("the loudness switch row") { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "Ses seviyesini dengele" } == true && it.config.getOrNull(SemanticsProperties.ToggleableState) != null })
            .onFirst().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, loud)
        // The wallpaper switch is disabled below Android 12: a screen reader hears it disabled and a click does nothing.
        rule.runOnIdle { kotlinx.coroutines.runBlocking { list.scrollToItem(4) } }
        val wallRow = rule.onAllNodes(SemanticsMatcher("the wallpaper row") { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "Duvar kağıdından renk" } == true && it.config.getOrNull(SemanticsProperties.ToggleableState) != null })
            .fetchSemanticsNodes().single()
        assertTrue(wallRow.config.contains(SemanticsProperties.Disabled))
        assertEquals(0, wall)
    }

    @Test fun theSliderCanBeSetThroughItsSemantics() {
        val values = mutableListOf<Float>(); var done = 0
        val state = androidx.compose.foundation.lazy.LazyListState()
        rule.setContent { MeiroTheme { SettingsScreen(MockSettings, SettingsActions(onExplore = { values += it }, onExploreDone = { done++ }), state) } }
        rule.runOnIdle { kotlinx.coroutines.runBlocking { state.scrollToItem(14) } }
        rule.waitForIdle()
        val n = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes().single()
        assertEquals(listOf("Yeni sanatçılar"), n.config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue("the slider is 48dp high to touch", n.size.height >= 48)
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(0.7f) }
        assertEquals(listOf(0.7f), values); assertEquals(1, done)
    }

    @Test fun tabsAndSegmentsSayWhichIsSelected() {
        rule.setContent { MeiroTheme { MeiroShell(Tab.Library, {}, Bars9, null) { SettingsScreen(MockSettings) } } }
        assertTrue(cfg("nav.library").getOrNull(SemanticsProperties.Selected) == true)
        assertTrue(cfg("nav.home").getOrNull(SemanticsProperties.Selected) == false)
        assertEquals(Role.Tab, cfg("nav.home").getOrNull(SemanticsProperties.Role))
        assertEquals(Role.RadioButton, cfg("theme.system").getOrNull(SemanticsProperties.Role))
        assertFalse(cfg("theme.dark").getOrNull(SemanticsProperties.Selected) == true)
    }
}

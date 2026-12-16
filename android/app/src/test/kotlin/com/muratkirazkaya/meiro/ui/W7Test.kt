package com.muratkirazkaya.meiro.ui

import android.content.Intent
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.muratkirazkaya.meiro.links.Link
import com.muratkirazkaya.meiro.links.LinkInbox
import com.muratkirazkaya.meiro.ui.components.ArtistRowData
import com.muratkirazkaya.meiro.ui.components.CoverSpec
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.SongRowData
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.SearchActions
import com.muratkirazkaya.meiro.ui.screens.SearchChip
import com.muratkirazkaya.meiro.ui.screens.SearchScreen
import com.muratkirazkaya.meiro.ui.screens.SearchUi
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** W7: the search page's controls (keyboard, Tümü, suggestions, Kütüphanende) and the intents of links and notifications. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class W7ScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(ui: SearchUi, actions: SearchActions, state: LazyListState = LazyListState()) = rule.setContent {
        MeiroTheme(darkTheme = false) { MeiroShell(Tab.Search, {}, SystemBars(36.dp, 16.dp), SampleMini) { SearchScreen(ui, true, actions, state) } }
    }

    private fun focusField() { rule.onNode(hasSetTextAction()).performClick(); rule.onNode(hasSetTextAction()).assertIsFocused() }

    @Test fun theKeyboardGoesAfterARecentSearchIsTapped() {
        val calls = mutableListOf<String>()
        show(MockSearch, SearchActions(onRecent = { calls += it }))
        focusField()
        rule.onNodeWithTag("recent1.label", useUnmergedTree = true).performClick()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(listOf("daft punk"), calls)
    }

    @Test fun theKeyboardGoesAfterASuggestionIsTapped() {
        val calls = mutableListOf<String>()
        show(MockSearchSuggest, SearchActions(onSuggestion = { calls += it }))
        focusField()
        rule.onNodeWithTag("suggest2.label", useUnmergedTree = true).performClick()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(listOf("daft punk get lucky"), calls)
    }

    @Test fun theKeyboardGoesAfterAResultIsTapped() {
        val calls = mutableListOf<String>()
        show(MockSearchDone, SearchActions(onSong = { calls += "song$it" }, onArtist = { calls += "artist$it" }))
        focusField()
        rule.onNodeWithTag("song1.title", useUnmergedTree = true).performClick()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        focusField()
        rule.onNodeWithTag("artist1.title", useUnmergedTree = true).performClick()
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
        assertEquals(listOf("song0", "artist0"), calls)
    }

    @Test fun theKeyboardGoesWhenTheListIsDragged() {
        show(MockSearchDone, SearchActions())
        focusField()
        rule.onNodeWithTag("song1.title", useUnmergedTree = true).performTouchInput { swipeUp() }
        rule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test fun aProgrammaticScrollKeepsTheKeyboard() {
        val state = LazyListState()
        show(MockSearchDone, SearchActions(), state)
        focusField()
        rule.runOnIdle { runBlocking { state.scrollBy(200f) } }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test fun tumuOpensTheMatchingChip() {
        val chips = mutableListOf<SearchChip>()
        show(MockSearchDone, SearchActions(onChip = { chips += it }))
        rule.onNodeWithTag("artists.allBtn").performClick()
        rule.onNodeWithTag("songs.allBtn").performClick()
        assertEquals(listOf(SearchChip.Artists, SearchChip.Songs), chips)
    }

    @Test fun tumuIsNotThereWhenNothingWasCutOff() {
        show(MockSearchDone.copy(moreArtists = false, moreSongs = false), SearchActions())
        rule.onNodeWithTag("artists.allBtn").assertDoesNotExist()
        rule.onNodeWithTag("songs.allBtn").assertDoesNotExist()
    }

    @Test fun kutuphanendeRowsReachTheirActions() {
        val calls = mutableListOf<String>()
        show(
            MockSearchLibrary,
            SearchActions(
                onLibraryList = { calls += "list$it" }, onLibraryListMore = { calls += "listmore$it" },
                onLibrarySong = { calls += "song$it" }, onLibrarySongMore = { calls += "songmore$it" },
            ),
        )
        rule.onNodeWithTag("liblist1.title", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("liblist1.moreBtn", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("libsong1.title", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("libsong1.moreBtn", useUnmergedTree = true).performClick()
        assertEquals(listOf("list0", "listmore0", "song0", "songmore0"), calls)
    }

    @Test fun theLoadingRowAndTheEmptyStateSayWhatTheyMean() {
        show(MockSearchLoading, SearchActions())
        rule.onNodeWithTag("sload.label", useUnmergedTree = true).assertTextEquals("YouTube Music aranıyor…")
    }

    @Test fun theEmptyStateNamesTheQuery() {
        show(MockSearchEmpty, SearchActions())
        rule.onNodeWithTag("empty.title", useUnmergedTree = true).assertTextEquals("“zxqv” için sonuç yok")
    }
}

/** W7 items 2 and 3 as intents: what the activity is started with, and what the notifications start. */
@RunWith(RobolectricTestRunner::class)
class W7IntentTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun aViewOfAWatchLinkIsATrackRequest() {
        val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(LinkInbox.Request.Open(Link.YtmTrack("dQw4w9WgXcQ")), LinkInbox.of(i))
    }

    @Test fun anUnknownLinkIsAnUnknownRequestNeverACrash() {
        assertEquals(LinkInbox.Request.Unknown, LinkInbox.of(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/@someone"))))
        assertEquals(LinkInbox.Request.Unknown, LinkInbox.of(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://soundcloud.com/someone"))))
        assertEquals(LinkInbox.Request.Unknown, LinkInbox.of(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "no address in here")))
        assertNull(LinkInbox.of(Intent(Intent.ACTION_VIEW))) // no address at all: nothing to open and nothing to say
    }

    @Test fun aSharedTextWithALinkIsARequest() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Şunu dinle https://soundcloud.com/anil/gece?si=1")
        assertEquals(LinkInbox.Request.Open(Link.ScTrack("https://soundcloud.com/anil/gece")), LinkInbox.of(i))
    }

    @Test fun aPlainLaunchIsNoRequest() {
        assertNull(LinkInbox.of(Intent(Intent.ACTION_MAIN)))
        assertNull(LinkInbox.of(null))
    }

    @Test fun anOfferedIntentIsMarkedUsed() {
        val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(LinkInbox.offer(i))
        assertNull("a rotation must not open it again", LinkInbox.of(i))
    }

    @Test fun theNotificationsStartTheirOwnPlaces() {
        val player = LinkInbox.showIntent(ctx, LinkInbox.PLAYER)
        val downloads = LinkInbox.showIntent(ctx, LinkInbox.DOWNLOADS)
        // Two PendingIntents (Android keeps one per action and code; with equal ones the second would rewrite the first).
        assertNotEquals(player, downloads)
        val pi = shadowOf(player).savedIntent
        assertEquals(LinkInbox.Request.Show(LinkInbox.PLAYER), LinkInbox.of(pi))
        assertEquals(LinkInbox.Request.Show(LinkInbox.DOWNLOADS), LinkInbox.of(shadowOf(downloads).savedIntent))
        assertNotNull(pi.component)
    }
}

/** W7 follow-up: a list page without a title of its own still names itself. */
class W7ListTitleTest {
    private fun page(title: String, vararg albums: String) = com.muratkirazkaya.meiro.youtube.BrowsePage(
        title, "", items = albums.mapIndexed { i, a -> com.muratkirazkaya.meiro.youtube.MusicItem(videoId = "v$i", id = "v$i", title = "t$i", album = a) },
    )

    @Test fun thePagesOwnTitleWins() = assertEquals("Liste", YtmMapping.asList("PL1", page("Liste", "A"), "Seed").name)
    @Test fun withoutOneTheSeedNamesIt() = assertEquals("Seed", YtmMapping.asList("OLAK5uy_x", page("", "A", "A"), "Seed").name)
    @Test fun withoutASeedTheAlbumOfAllTracksNamesIt() = assertEquals("Random Access Memories", YtmMapping.asList("OLAK5uy_x", page("", "Random Access Memories", "Random Access Memories")).name)
    @Test fun elseAPlainName() = assertEquals(YtmMapping.DEFAULT_LIST_TITLE, YtmMapping.asList("OLAK5uy_x", page("", "A", "B")).name)
}

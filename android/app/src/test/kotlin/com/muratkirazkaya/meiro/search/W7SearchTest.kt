package com.muratkirazkaya.meiro.search

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.ui.SearchMapping
import com.muratkirazkaya.meiro.ui.screens.SearchChip
import com.muratkirazkaya.meiro.youtube.MusicItem
import com.muratkirazkaya.meiro.youtube.SearchResult
import com.muratkirazkaya.meiro.youtube.YtmSearch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(name: String) = W7SearchTest::class.java.getResourceAsStream("/fixtures/$name")!!.readBytes().decodeToString()

private fun sc(title: String, artist: String, d: String) =
    MusicItem(source = Source.SOUNDCLOUD, id = title, url = "https://soundcloud.com/x/${title.lowercase().replace(' ', '-')}", title = title, subtitle = artist, artist = artist, artists = artist, duration = d)

private class Providers : SearchProviders {
    var ytmAnswer = CompletableDeferred<SearchResult>()
    var scAnswer = CompletableDeferred<List<MusicItem>>()
    val ytmCalls = mutableListOf<Pair<String, String>>()
    val suggestCalls = mutableListOf<String>()
    var suggestions = listOf("one", "two")
    override suspend fun ytm(query: String, params: String): SearchResult { ytmCalls += query to params; return ytmAnswer.await() }
    override suspend fun ytmMore(token: String) = SearchResult(emptyList())
    override suspend fun soundCloud(query: String): List<MusicItem> = scAnswer.await()
    override suspend fun suggest(query: String): List<String> { suggestCalls += query; return suggestions }
}

private class Recent(var saved: List<String> = emptyList()) : RecentStore {
    override fun load() = saved
    override fun save(queries: List<String>) { saved = queries }
}

/** W7 item 1: the search's loading, empty, suggestion, chip, Tümü, Kütüphanende and SoundCloud rules (controller and mapping). */
class W7SearchTest {
    private val p = Providers()
    private lateinit var ctl: SearchController

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        ctl = SearchController(this, p, Recent(), { emptyList() }, timeoutMs = 2_000, scTimeoutMs = 2_000, suggestDelayMs = 60)
        block()
        coroutineContext.cancelChildren()
    }

    private suspend fun settle() = delay(40)
    private val daft get() = YtmSearch.parseSearch(fixture("ytm_search_daft_punk.json"))

    @Test fun theLoadingRowShowsWhileYouTubeMusicIsPendingAndGoesWhenItAnswers() = test {
        ctl.submit("daft punk"); settle()
        var ui = SearchMapping.toUi(ctl.state.value)
        assertEquals(SearchMapping.LOADING_YTM, ui.loading)
        assertNull(ui.noResultsFor)
        p.ytmAnswer.complete(daft); settle()
        ui = SearchMapping.toUi(ctl.state.value)
        assertNull(ui.loading)
        assertTrue(ui.songs.isNotEmpty())
    }

    @Test fun nothingFoundIsTheEmptyStateOnlyOnceEveryoneAnswered() = test {
        ctl.submit("zxqv"); settle()
        p.ytmAnswer.complete(SearchResult(emptyList())); settle()
        // SoundCloud has not answered: still waiting, not empty.
        var ui = SearchMapping.toUi(ctl.state.value)
        assertEquals(SearchMapping.LOADING_SC, ui.loading)
        assertNull(ui.noResultsFor)
        p.scAnswer.complete(emptyList()); settle()
        ui = SearchMapping.toUi(ctl.state.value)
        assertNull(ui.loading)
        assertEquals("zxqv", ui.noResultsFor)
    }

    @Test fun soundCloudIsHeldUntilYouTubeMusicAnswersAndThenOnlyAppends() = test {
        ctl.submit("daft punk"); settle()
        // SoundCloud is first: nothing of it shows yet.
        p.scAnswer.complete(listOf(sc("Around the World (remix)", "DJ KB", "4:06"), sc("Starboy", "The Weeknd", "0:30")))
        settle()
        assertTrue(SearchMapping.toUi(ctl.state.value).songs.isEmpty())
        p.ytmAnswer.complete(daft); settle()
        val before = SearchMapping.toUi(ctl.state.value).songs.map { it.key }
        assertTrue(before.isNotEmpty())
        // The YouTube Music rows come first, in order, and SoundCloud's own tracks after the last of them.
        val ytmOnly = SearchMapping.songs(ctl.state.value.copy(sc = ProviderAnswer(done = true))).map { it.key() }
        assertEquals(ytmOnly, before.take(ytmOnly.size))
        assertEquals("Around the World (remix)", SearchMapping.songs(ctl.state.value).first { it.source == Source.SOUNDCLOUD }.title)
    }

    @Test fun rowsAlreadyShownKeepTheirPlacesWhenSoundCloudArrivesLast() = test {
        ctl.submit("daft punk"); settle()
        p.ytmAnswer.complete(daft); settle()
        val before = SearchMapping.toUi(ctl.state.value).songs.map { it.key }
        p.scAnswer.complete(listOf(sc("Around the World (remix)", "DJ KB", "4:06"), sc("Get Lucky", "Daft Punk", "4:08"))); settle()
        val after = SearchMapping.toUi(ctl.state.value).songs.map { it.key }
        assertEquals(before, after.take(before.size))
        assertTrue(after.size > before.size)
    }

    @Test fun suggestionsAreAskedOnceAfterThePauseAndGoWhenSearching() = test {
        ctl.setField("d"); delay(20); ctl.setField("da"); delay(20); ctl.setField("daf")
        assertEquals(emptyList<String>(), p.suggestCalls)
        delay(150)
        assertEquals(listOf("daf"), p.suggestCalls)
        assertEquals(listOf("one", "two"), SearchMapping.toUi(ctl.state.value).suggestions)
        ctl.submit("daf"); settle()
        assertEquals(emptyList<String>(), SearchMapping.toUi(ctl.state.value).suggestions)
        ctl.clear(); ctl.setField("x"); ctl.setField("")
        delay(150)
        assertEquals(listOf("daf"), p.suggestCalls) // an emptied field asks nothing
    }

    @Test fun aChipSearchesTheTextInTheFieldWhenItChanged() = test {
        ctl.submit("daft punk"); settle()
        p.ytmAnswer.complete(daft); settle()
        assertTrue(ctl.state.value.filters.isNotEmpty())
        p.ytmAnswer = CompletableDeferred()
        ctl.setField("kavinsky")
        ctl.selectChip(SearchChip.Songs); settle()
        assertEquals("kavinsky", ctl.state.value.submitted)
        assertEquals(SearchChip.Songs, ctl.state.value.chip)
        val last = p.ytmCalls.last()
        assertEquals("kavinsky", last.first)
        assertTrue("the Songs filter's params were sent", last.second.isNotEmpty())
        assertTrue(ctl.state.value.recent.contains("kavinsky"))
    }

    @Test fun aChipWithTheSameTextOnlyChangesTheFilter() = test {
        ctl.submit("daft punk"); settle()
        p.ytmAnswer.complete(daft); settle()
        val calls = p.ytmCalls.size
        ctl.selectChip(SearchChip.Albums); settle()
        assertEquals("daft punk", ctl.state.value.submitted)
        assertEquals(SearchChip.Albums, ctl.state.value.chip)
        assertTrue(p.ytmCalls.size >= calls)
    }

    @Test fun tumuShowsOnlyWhenHepsiCutSomethingOff() = test {
        ctl.submit("daft punk"); settle()
        p.ytmAnswer.complete(daft); p.scAnswer.complete(emptyList()); settle()
        var ui = SearchMapping.toUi(ctl.state.value)
        assertTrue(ui.moreSongs); assertTrue(ui.moreArtists)
        ctl.selectChip(SearchChip.Songs); settle()
        ui = SearchMapping.toUi(ctl.state.value)
        assertFalse(ui.moreSongs); assertFalse(ui.moreArtists)
    }

    @Test fun kutuphanendeFindsOwnListsAndTracksWithoutAccentsOrCase() {
        fun item(t: String, a: String, id: String) = Item(source = Source.YTM, key = id, title = t, artist = a)
        val libs = listOf(
            Library("1", "Gece Sürüşü", items = listOf(item("Nightcall", "Kavinsky", "a"), item("Şarkı Bir", "Sezen", "b"))),
            Library("2", "Keşifler", items = listOf(item("Nightcall", "Kavinsky", "a"), item("Gece Yarısı", "Anıl Kaya", "c"))),
            Library("3", "Eski", items = listOf(item("Zzz", "Yyy", "d"))),
        )
        val hits = SearchMapping.libraryHits("GECE", libs)
        assertEquals(listOf("Gece Sürüşü"), hits.lists.map { it.name })
        assertEquals(listOf("Gece Yarısı"), hits.songs.map { it.title })
        assertEquals(listOf("Şarkı Bir"), SearchMapping.libraryHits("sarki", libs).songs.map { it.title })
        assertEquals(listOf("Nightcall"), SearchMapping.libraryHits("kavinsky", libs).songs.map { it.title }) // once, though two lists hold it
        assertTrue(SearchMapping.libraryHits("  ", libs).empty)
        assertTrue(SearchMapping.libraryHits("zzzzzz", libs).empty)
    }

    @Test fun kutuphanendeComesWithTheResultsAndOnlyOnHepsi() = test {
        val libs = listOf(Library("1", "Gece Sürüşü"))
        ctl.submit("gece"); settle()
        p.ytmAnswer.complete(SearchResult(emptyList())); p.scAnswer.complete(emptyList()); settle()
        val hits = SearchMapping.libraryHits("gece", libs)
        var ui = SearchMapping.toUi(ctl.state.value, library = hits)
        assertEquals(listOf("Gece Sürüşü"), ui.libraryLists.map { it.name })
        assertNull("something is shown, so it is not the empty state", ui.noResultsFor)
        ctl.selectChip(SearchChip.Albums); settle()
        ui = SearchMapping.toUi(ctl.state.value, library = hits)
        assertTrue(ui.libraryLists.isEmpty())
    }

    @Test fun soundCloudRowsStayWhileTekrarDeneAsksYouTubeMusicAgain() = test {
        ctl.submit("hidra"); settle()
        p.ytmAnswer.completeExceptionally(java.io.IOException("down"))
        p.scAnswer.complete(listOf(sc("Gece Yarisi", "Anil Kaya", "3:41"))); settle()
        val before = SearchMapping.toUi(ctl.state.value)
        assertEquals(listOf("Gece Yarisi"), before.songs.map { it.title })
        p.ytmAnswer = CompletableDeferred()
        ctl.retryYtm(); settle()
        val during = SearchMapping.toUi(ctl.state.value)
        assertEquals("the SoundCloud rows stay", before.songs.map { it.key }, during.songs.map { it.key })
        assertEquals("the loading row comes below them", SearchMapping.LOADING_YTM, during.loading)
        assertNull(during.ytmError)
        p.ytmAnswer.complete(daft); settle()
        val after = SearchMapping.toUi(ctl.state.value)
        assertNull(after.loading)
        assertEquals(before.songs[0].key, after.songs.last { it.sc && !it.ytm }.key)
    }
}

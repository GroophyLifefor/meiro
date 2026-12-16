package com.muratkirazkaya.meiro.lyrics

import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.youtube.YtmLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX W3: the cleaner of YouTube's noise, the order lyrics are asked for in, and the background loads with their LRU. */
class TitleCleanerTest {
    @Test fun noiseGroupsAreTakenOffTheTitle() {
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (Official Video)"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky [Official Audio]"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (Lyrics)"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (Official Music Video) [HD]"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (Lyric Video)"))
        assertEquals("Song", TitleCleaner.title("Song (Remastered 2011)"))
        assertEquals("Şarkı", TitleCleaner.title("Şarkı (Resmi Klip)"))
        assertEquals("Şarkı", TitleCleaner.title("Şarkı (Şarkı Sözleri)"))
    }

    @Test fun trailingNoisePartsAreTakenOff() {
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky - Official Music Video"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky | Official Audio"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky - Lyrics"))
    }

    @Test fun guestCreditsAreTakenOffTheTitle() {
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky ft. Pharrell Williams"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (feat. Pharrell Williams)"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky [ft. Pharrell Williams & Nile Rodgers]"))
        assertEquals("Get Lucky", TitleCleaner.title("Get Lucky (Official Video) featuring Pharrell"))
    }

    @Test fun theArtistsNameBeforeTheDashGoesWhenTheChannelIsTheArtist() {
        assertEquals("Get Lucky", TitleCleaner.title("Daft Punk - Get Lucky (Official Video)", "Daft Punk"))
        assertEquals("Get Lucky", TitleCleaner.title("Daft Punk - Get Lucky", "Daft PunkVEVO"))
        assertEquals("Get Lucky", TitleCleaner.title("Daft Punk - Get Lucky", "Daft Punk - Topic"))
        // Another name before the dash is part of the title.
        assertEquals("Moon - Sun", TitleCleaner.title("Moon - Sun", "Daft Punk"))
        // No artist known: nothing is guessed.
        assertEquals("Daft Punk - Get Lucky", TitleCleaner.title("Daft Punk - Get Lucky"))
    }

    @Test fun otherVersionsKeepTheirName() {
        assertEquals("Instant Crush (Live at Wembley)", TitleCleaner.title("Instant Crush (Live at Wembley)"))
        assertEquals("Song (Acoustic)", TitleCleaner.title("Song (Acoustic)"))
        // A title that is only noise is not emptied.
        assertEquals("(Official Video)", TitleCleaner.title("(Official Video)"))
    }

    @Test fun channelNamesBecomePeople() {
        assertEquals("Daft Punk", TitleCleaner.artist("Daft Punk - Topic"))
        assertEquals("DaftPunk", TitleCleaner.artist("DaftPunkVEVO"))
        assertEquals("Daft Punk", TitleCleaner.artist("Daft Punk Official"))
        assertEquals("Daft Punk", TitleCleaner.artist("Daft Punk feat. Pharrell Williams"))
        assertEquals("Daft Punk", TitleCleaner.artist("Daft Punk, Pharrell Williams"))
        assertEquals("Daft Punk", TitleCleaner.artist("Daft Punk & Pharrell Williams"))
        assertEquals("Fikret Kızılok", TitleCleaner.artist("Fikret Kızılok"))
    }

    @Test fun queriesGoLinkedThenCleanedThenOriginalWithoutRepeats() {
        val item = QItem(Source.YTM, "k", "Daft Punk - Get Lucky (Official Video)", "Daft Punk - Topic", "4:08", album = "Random Access Memories")
        val q = TitleCleaner.queries(item, 248_000, "Get Lucky" to "Daft Punk")
        assertEquals(
            listOf(
                LrcQuery("Get Lucky", "Daft Punk", "Random Access Memories", 248_000),
                LrcQuery("Daft Punk - Get Lucky (Official Video)", "Daft Punk - Topic", "Random Access Memories", 248_000),
            ),
            q,
        )
        // Not linked: the cleaned name first, the row's own after; a clean row asks once.
        assertEquals(listOf("Get Lucky", "Daft Punk - Get Lucky (Official Video)"), TitleCleaner.queries(item, 0).map { it.title })
        assertEquals(1, TitleCleaner.queries(QItem(Source.YTM, "k", "Get Lucky", "Daft Punk"), 0).size)
    }
}

class LyricsLookupTest {
    private val noisy = QItem(Source.YTM, "vid", "Daft Punk - Get Lucky (Official Video) ft. Pharrell", "Daft PunkVEVO", "4:08", album = "Random Access Memories")
    private val none = YtmLyrics("", "", emptyList())
    private val found = LrcLyrics("plain", listOf(LyricLine(1_000, "a")))

    private fun finder(asked: MutableList<LrcQuery>, linked: Pair<String, String>? = null, answer: (LrcQuery) -> LrcLyrics?) =
        LyricsFinder({ none }, { asked += it; answer(it) }, linked = { linked })

    @Test fun aNoisyYoutubeTitleIsFoundThroughTheCleanedName() = runBlocking {
        val asked = ArrayList<LrcQuery>()
        val f = finder(asked) { q -> if (q.title == "Get Lucky" && q.artist == "Daft PunkVEVO".removeSuffix("VEVO")) found else null }.find(noisy, 248_000)
        assertEquals(1, f.synced.size)
        assertEquals("Source: LRCLIB", f.footer)
        // The cleaned name was the first it asked (nothing linked), with the album and the length, and it ended there.
        assertEquals(listOf(LrcQuery("Get Lucky", "Daft Punk", "Random Access Memories", 248_000)), asked)
    }

    @Test fun theMusicBrainzNameOfALinkedTrackIsAskedFirstAndEndsTheLookupWhenItAnswers() = runBlocking {
        val asked = ArrayList<LrcQuery>()
        val f = finder(asked, linked = "Get Lucky" to "Daft Punk") { found }.find(noisy, 248_000)
        assertEquals(1, f.synced.size)
        assertEquals(listOf("Get Lucky" to "Daft Punk"), asked.map { it.title to it.artist })
    }

    @Test fun whenTheLinkedNameFindsNothingTheCleanedAndThenTheRowsOwnAreAsked() = runBlocking {
        val asked = ArrayList<LrcQuery>()
        val f = finder(asked, linked = "Get Lucky (MB)" to "Daft Punk") { q -> if (q.title == noisy.title) found else null }.find(noisy, 0)
        assertEquals(1, f.synced.size)
        assertEquals(listOf("Get Lucky (MB)", "Get Lucky", noisy.title), asked.map { it.title })
        // The row's length stands in when the player has none yet.
        assertTrue(asked.all { it.durationMs == 248_000L })
    }

    @Test fun anErrorOfOneNameDoesNotStopTheNextAndNothingFoundAfterOneIsAFailure() = runBlocking {
        val asked = ArrayList<LrcQuery>()
        var n = 0
        val f = finder(asked) { if (n++ == 0) throw java.io.IOException("down") else found }.find(noisy, 1)
        assertEquals(1, f.synced.size)
        assertEquals(2, asked.size)
        try {
            finder(ArrayList()) { throw java.io.IOException("down") }.find(noisy, 1)
            org.junit.Assert.fail("no error")
        } catch (e: java.io.IOException) { assertEquals("down", e.message) }
    }

    // ---- the background loads ----

    private fun lyricsOf(id: String) = YtmLyrics("text of $id", "", emptyList())
    private fun tabs(scope: CoroutineScope, calls: MutableList<String> = ArrayList(), timeoutMs: Long = 5_000, gate: CompletableDeferred<Unit>? = null) =
        TrackTabs(scope, LyricsFinder({ id -> calls += id; gate?.await(); lyricsOf(id) }, { null }), { emptyList() }, timeoutMs)

    private suspend fun <T> until(get: () -> T?, ok: (T?) -> Boolean): T? {
        withTimeout(5_000) { while (!ok(get())) delay(5) }
        return get()
    }

    private fun track(n: Int) = QItem(Source.YTM, "t$n", "T$n", "A", "3:00")

    @Test fun twentyTracksAreKeptAndTheLeastRecentlyUsedGoesFirst() = runBlocking {
        val t = tabs(this)
        for (n in 1..25) {
            t.loadLyrics(track(n), 0)
            until({ t.lyrics.value }) { it?.first == "t$n" && it.second is LyricsState.Found }
        }
        assertEquals(20, t.keptKeys().size)
        assertEquals("t6", t.keptKeys().first())
        assertEquals("t25", t.keptKeys().last())
        // Showing an old one again makes it the newest.
        t.loadLyrics(track(6), 0)
        assertEquals("t6", t.keptKeys().last())
        assertEquals("t7", t.keptKeys().first())
    }

    @Test fun aKeptTrackShowsAtOnceAndIsNotAskedAgain() = runBlocking {
        val calls = ArrayList<String>()
        val t = tabs(this, calls)
        t.loadLyrics(track(1), 0)
        until({ t.lyrics.value }) { it?.second is LyricsState.Found }
        t.loadLyrics(track(2), 0)
        until({ t.lyrics.value }) { it?.first == "t2" && it.second is LyricsState.Found }
        t.loadLyrics(track(1), 0)
        // No wait at all: the state is already the lyrics of t1.
        assertEquals("t1", t.lyrics.value!!.first)
        assertTrue(t.lyrics.value!!.second is LyricsState.Found)
        assertEquals(listOf("t1", "t2"), calls)
    }

    @Test fun theNextTrackIsPrefetchedQuietlyAndLoadedOnceWhateverAsks() = runBlocking {
        val calls = ArrayList<String>()
        val gate = CompletableDeferred<Unit>()
        val t = tabs(this, calls, gate = gate)
        t.loadLyrics(track(1), 0)
        t.prefetchLyrics(track(2))
        t.prefetchLyrics(track(2)) // already on its way
        delay(30)
        // The shown state is the playing track's; the prefetched one does not take its place.
        assertEquals("t1", t.lyrics.value!!.first)
        gate.complete(Unit)
        until({ t.keptKeys() }) { it?.size == 2 }
        assertEquals("t1", t.lyrics.value!!.first)
        // Asked for once the player gets there: the kept answer, and the finder is not asked again.
        t.loadLyrics(track(2), 0)
        assertTrue(t.lyrics.value!!.second is LyricsState.Found)
        assertEquals(listOf("t1", "t2"), calls.sorted())
    }

    @Test fun aLookupThatTakesTooLongEndsAsFailedAndIsNotKept() = runBlocking {
        val t = TrackTabs(this, LyricsFinder({ delay(10_000); lyricsOf("x") }, { null }), { emptyList() }, timeoutMs = 60)
        t.loadLyrics(track(1), 0)
        assertEquals(LyricsState.Loading, t.lyrics.value!!.second)
        assertEquals(LyricsState.Failed, until({ t.lyrics.value }) { it?.second == LyricsState.Failed }!!.second)
        assertTrue(t.keptKeys().isEmpty())
        assertEquals("the lookup ends after 15 s", 15_000L, TrackTabs.LYRICS_TIMEOUT_MS)
        assertEquals(20, TrackTabs.LYRICS_KEPT)
    }
}

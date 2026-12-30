package com.muratkirazkaya.meiro.downloads

import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.Resolved
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The mixes' songs on the phone: fetched one by one, kept across a new mix, gone with the old one. */
class MixKeeperTest {
    private val server = MockWebServer()
    private lateinit var dir: File
    private lateinit var store: AudioCache

    private var songs: List<QItem>? = emptyList()
    private var on = true
    private var allowed = true
    private var busy = false
    private var playing: String? = null
    private var free = Long.MAX_VALUE
    private var clock = 1_000L
    private var error: String? = null
    private val asked = mutableListOf<String>()
    private val downloads = mutableSetOf<String>()
    private val refused = mutableSetOf<String>()
    private val forgotten = mutableListOf<String>()
    private val cache = HashMap<String, File>()

    @Before fun setUp() {
        dir = Files.createTempDirectory("meiro-mix").toFile()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.path in refused) MockResponse().setResponseCode(403) else MockResponse().setHeader("Content-Type", "audio/webm").setBody("sound")
        }
        store = AudioCache(File(dir, "mixes"), limitBytes = Long.MAX_VALUE, fetch = AudioFetch(), scope = CoroutineScope(Dispatchers.IO))
    }
    @After fun tearDown() { dir.deleteRecursively(); server.shutdown() }

    private fun song(k: String) = QItem(key = k, title = "T$k", artist = "A")
    private var quiet = 0L
    private val keeper by lazy { newKeeper() }
    private fun newKeeper() =
        MixKeeper(
            store, CoroutineScope(Dispatchers.IO), wanted = { songs }, fetching = { on }, allowed = { allowed }, busy = { busy },
            downloaded = { it.key in downloads }, cached = { cache[it.key] },
            resolve = { asked += it.key; error?.let { e -> throw java.io.IOException(e) }; Resolved(server.url("/${it.key}" + asked.count { k -> k == it.key }).toString(), 0, false) },
            forget = { forgotten += it.key },
            playing = { playing }, freeBytes = { free }, quietUntil = { quiet }, setQuietUntil = { quiet = it }, now = { clock }, pauseMs = 0,
        )
    private fun settle() = runBlocking { var n = 0; while (keeper.step()) check(++n < 100) }

    @Test fun aNewMixFetchesOnlyItsNewSongsAndDropsTheOldOnes() {
        songs = listOf(song("a"), song("b"), song("a"))
        settle()
        assertEquals(listOf("a", "b"), asked)
        assertEquals(MixesKept(2, 2), keeper.state.value)
        assertNotNull(store.get("a"))
        songs = listOf(song("b"), song("c"))
        settle()
        assertEquals(listOf("a", "b", "c"), asked)
        assertTrue(store.has("a"))
        clock += MixKeeper.GRACE_MS; settle()
        assertFalse(store.has("a")); assertTrue(store.has("b")); assertTrue(store.has("c"))
        assertEquals(setOf("b", "c"), store.metas().map { it.key }.toSet())
    }

    @Test fun theSongThatPlaysStaysUntilAnotherOneDoes() {
        songs = listOf(song("a")); settle()
        playing = "a"; songs = listOf(song("b")); settle(); clock += MixKeeper.GRACE_MS; settle()
        assertTrue(store.has("a"))
        playing = "b"; settle()
        assertFalse(store.has("a"))
    }

    @Test fun aSongThatComesBackIsNotFetchedAgain() {
        songs = listOf(song("a")); settle()
        songs = emptyList(); settle(); clock += MixKeeper.GRACE_MS - 1; settle()
        songs = listOf(song("a")); settle()
        songs = emptyList(); clock += 1; settle() // it left anew: its time starts over
        assertTrue(store.has("a")); assertEquals(1, asked.size)
    }

    @Test fun nothingIsThrownAwayWhileTheMixesAreNotKnown() {
        songs = listOf(song("a")); settle()
        songs = null; settle()
        assertTrue(store.has("a"))
    }

    @Test fun aSongThePhoneHasIsNotAskedFor() {
        cache["a"] = File(dir, "x.webm").apply { writeText("cached") }
        downloads += "b"
        allowed = false // a copy needs no network
        songs = listOf(song("a"), song("b")); settle()
        assertEquals(emptyList<String>(), asked)
        assertEquals("cached", store.get("a")!!.readText())
        assertEquals(MixesKept(2, 2), keeper.state.value)
    }

    @Test fun itWaitsForTheNetworkTheListenerAndRoom() {
        songs = listOf(song("a"))
        allowed = false; settle(); assertEquals(0, asked.size); allowed = true
        busy = true; settle(); assertEquals(0, asked.size); busy = false
        free = 100; settle(); assertEquals(0, asked.size); free = Long.MAX_VALUE
        settle(); assertEquals(listOf("a"), asked)
    }

    @Test fun switchedOffNothingIsAskedForAndWhatIsHereStays() {
        songs = listOf(song("a")); settle()
        on = false; songs = listOf(song("a"), song("b"), song("c"))
        cache["c"] = File(dir, "c.webm").apply { writeText("cached") }
        settle()
        assertEquals(listOf("a"), asked)
        assertTrue(store.has("a")); assertFalse(store.has("b")); assertTrue(store.has("c"))
        assertEquals(MixesKept(2, 3), keeper.state.value)
    }

    @Test fun theRobotCheckStopsItAcrossARestart() {
        songs = listOf(song("a"), song("b"))
        error = "Sign in to confirm you're not a bot"; settle()
        error = null
        val again = newKeeper()
        runBlocking { assertFalse(again.step()) }
        assertEquals(listOf("a"), asked)
        clock += MixKeeper.RETRY_AFTER_MS
        runBlocking { assertTrue(again.step()) }
        assertEquals(2, asked.size)
    }

    @Test fun aRefusedAddressIsFoundAgainOnce() {
        refused += listOf("/a1", "/b1", "/b2")
        songs = listOf(song("a"), song("b")); settle()
        assertEquals(listOf("a", "a", "b", "b"), asked)
        assertEquals(listOf("a", "b"), forgotten)
        assertTrue(store.has("a")); assertFalse(store.has("b"))
    }

    @Test fun theRobotCheckStopsItForHours() {
        songs = (1..9).map { song("s$it") }
        error = "Sign in to confirm you're not a bot"; settle()
        assertEquals(1, asked.size)
        clock += MixKeeper.RETRY_AFTER_MS - 1; settle(); assertEquals(1, asked.size)
        clock += 1; error = null; settle()
        assertEquals(9, store.count())
    }

    @Test fun aSongThatFailsDoesNotHoldUpTheOthersButFiveInARowDo() {
        songs = (1..9).map { song("s$it") }
        error = "Video unavailable"; settle()
        assertEquals(MixKeeper.MAX_FAILURES, asked.size)
        assertEquals(asked.size, asked.toSet().size)
    }
}

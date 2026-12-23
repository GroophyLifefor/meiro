package com.muratkirazkaya.meiro.youtube

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.LibraryStore
import com.muratkirazkaya.meiro.data.MemoryPersistence
import com.muratkirazkaya.meiro.data.RemoteItem
import com.muratkirazkaya.meiro.data.Source
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Duration

/** The lengths the lists' songs lack: the one request, the lists it fills, and when it stops (the desktop's lengths tests). */
class TrackLengthsTest {
    private val asked = mutableListOf<List<String>>()
    private var stopped = ""
    private var failure: Exception? = null
    private val persistence = MemoryPersistence()
    private val store = LibraryStore(persistence)
    private val lengths = TrackLengths(
        store, ask = { asked += it; failure?.let { e -> throw e }; (it - "bare").associateWith { "3:20" } },
        today = { "2026-12-24" }, stoppedOn = { stopped }, stop = { stopped = it },
    )

    private fun list(): String {
        val lib = store.create("Road trip")
        store.addItem(lib.id, Item(source = Source.YTM, key = "long", title = "Long", durationMs = 60_000))
        store.addItem(lib.id, Item(source = Source.YTM, key = "one", title = "One"))
        store.addItem(lib.id, Item(source = Source.YTM, key = "bare", title = "Bare"))
        store.addItem(lib.id, Item(source = Source.SOUNDCLOUD, key = "https://soundcloud.com/a/b", url = "https://soundcloud.com/a/b", title = "Cloud"))
        return lib.id
    }

    @Test fun fillsWhatIsMissingInOneRequestAndStampsNothing() = runBlocking {
        val id = list(); val before = store.get(id)!!.items.map { it.updatedAt }
        assertTrue(lengths.fill()); assertTrue(lengths.fill())
        assertEquals(listOf(listOf("one", "bare")), asked)
        val items = LibraryStore(persistence).get(id)!!.items
        assertEquals(listOf(60_000L, 200_000L, 0L, 0L), items.map { it.durationMs })
        assertEquals(before, items.map { it.updatedAt })
        store.addItem(id, Item(source = Source.YTM, key = "two", title = "Two"))
        assertTrue(lengths.fill())
        assertEquals("a song that joins later is asked about alone", listOf("two"), asked.last())
    }

    @Test fun manyAreAskedForInPartsOfTheMost() = runBlocking {
        val lib = store.create("Big")
        repeat(TrackLengths.MAX + 3) { store.addItem(lib.id, Item(source = Source.YTM, key = "v$it", title = "Song $it")) }
        assertTrue(lengths.fill())
        assertEquals(listOf(TrackLengths.MAX, 3), asked.map { it.size })
    }

    @Test fun aRefusalStopsItForTheDayAndAFailureIsTriedAgain() = runBlocking {
        list()
        failure = IOException("no network")
        assertFalse(lengths.fill()); assertEquals("", stopped)
        failure = YtmTurnedAway("429")
        assertTrue(lengths.fill()); assertEquals("2026-12-24", stopped)
        assertTrue(lengths.fill()); assertEquals(2, asked.size)
    }

    @Test fun aNewerRecordFromTheServerBringsALengthAndNeverReplacesOne() {
        val lib = store.create("List"); store.addItem(lib.id, Item(source = Source.YTM, key = "a", title = "A"))
        val at = store.get(lib.id)!!.items[0].updatedAt
        for ((i, ms) in listOf(180_000L, 5_000L).withIndex()) {
            store.applyRemoteItems(lib.id, listOf(RemoteItem(Item(source = Source.YTM, key = "a", title = "A", durationMs = ms, updatedAt = at.plus(Duration.ofHours(i + 1L))), position = 0)))
            assertEquals(180_000L, store.get(lib.id)!!.items[0].durationMs)
        }
    }

    @Test fun theRequestNamesEveryTrackAndReadsEveryRow() = runBlocking {
        val server = MockWebServer().apply {
            enqueue(MockResponse().setBody("""{"queueDatas":[
                {"content":{"playlistPanelVideoRenderer":{"videoId":"song","title":{"runs":[{"text":"Song"}]},"lengthText":{"runs":[{"text":"3:04"}]}}}},
                {"content":{"playlistPanelVideoWrapperRenderer":{"primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"clip","title":{"runs":[{"text":"Clip"}]},"lengthText":{"runs":[{"text":"1:02:03"}]}}}}}},
                {"content":{"playlistPanelVideoRenderer":{"videoId":"bare","title":{"runs":[{"text":"Bare"}]}}}}]}"""))
            enqueue(MockResponse().setResponseCode(429)); start()
        }
        try {
            val http = OkHttpClient.Builder().addInterceptor { ch -> ch.proceed(ch.request().newBuilder().url(server.url(ch.request().url.encodedPath)).build()) }.build()
            assertEquals(mapOf("song" to "3:04", "clip" to "1:02:03"), YtmClient(http = http).lengths(listOf("song", "clip", "bare")))
            val r = server.takeRequest(); val body = JSONObject(r.body.readUtf8())
            assertEquals("/youtubei/v1/music/get_queue", r.path); assertEquals(3, body.getJSONArray("videoIds").length()); assertFalse(body.has("isAudioOnly"))
            try { YtmClient(http = http).lengths(listOf("song")); fail() } catch (_: YtmTurnedAway) {}
        } finally { server.shutdown() }
    }
}

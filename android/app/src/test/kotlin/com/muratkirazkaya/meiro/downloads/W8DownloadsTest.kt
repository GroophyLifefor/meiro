package com.muratkirazkaya.meiro.downloads

import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.Resolved
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

/** W8 item 3: "Şimdi indir", "İndirilemedi" with "Tekrar dene", the summary when the queue ends, "Geri al" for a stop. */
class W8DownloadsTest {
    private lateinit var dir: File
    @Before fun setUp() { dir = Files.createTempDirectory("meiro-w8dl").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(k: String) = QItem(key = k, title = "T$k", artist = "A", duration = "2:00", thumbnail = "https://i/$k.jpg")
    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun cachedFile() = File(dir, "c.webm").apply { writeBytes(ByteArray(10) { it.toByte() }) }

    @Test fun nowStartsAWaitingBatchOnMobileDataOnce() = runBlocking {
        val store = DownloadStore(File(dir, "dl"))
        val cached = cachedFile()
        val ended = CompletableDeferred<Pair<Int, Int>>()
        val d = Downloader(store, scope(), resolve = { error("cached") }, fetch = AudioFetch(), cached = { cached },
            allowed = { false }, recheckMs = 20, onQueueEnded = { done, failed -> ended.complete(done to failed) })
        d.download(listOf(item("a"), item("b")), "L")
        delay(200)
        val row = d.state.value.single()
        assertTrue(row.waitingWifi); assertTrue(store.list().isEmpty())
        // "Şimdi indir": no Wi-Fi, and the tracks go.
        d.startNow(row.id)
        assertEquals(2 to 0, withTimeout(5_000) { ended.await() })
        assertEquals(2, store.list().size)
    }

    @Test fun aFailedTrackStaysInTheFailedListUntilItIsRetriedAndKept() = runBlocking {
        val store = DownloadStore(File(dir, "dl"))
        val cached = cachedFile()
        val broken = AtomicBoolean(true)
        val ends = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, Int>>()
        val d = Downloader(store, scope(), resolve = { error("kaynak yok") }, fetch = AudioFetch(),
            cached = { if (broken.get()) null else cached }, onQueueEnded = { done, failed -> ends += done to failed })
        d.download(listOf(item("a")), null)
        withTimeout(5_000) { while (d.failed.value.isEmpty()) delay(10) }
        val f = d.failed.value.single()
        assertEquals("a", f.item.key); assertTrue(f.reason.contains("kaynak yok"))
        assertTrue(store.list().isEmpty())
        withTimeout(5_000) { while (ends.isEmpty()) delay(10) }
        assertEquals(0 to 1, ends.first())
        // "Tekrar dene": it goes back in the queue; kept, it leaves the failed list.
        broken.set(false)
        assertEquals(1, d.retry(f.item).started)
        withTimeout(5_000) { while (store.list().isEmpty()) delay(10) }
        withTimeout(5_000) { while (d.failed.value.isNotEmpty()) delay(10) }
        assertEquals(listOf("a"), store.list().map { it.key })
        assertEquals(2, ends.size.coerceAtLeast(2)); assertEquals(1 to 0, withTimeout(5_000) { while (ends.size < 2) delay(10); ends[1] })
    }

    @Test fun aFailedRowCanBeDismissedAndRetryAllAsksForEveryOne() = runBlocking {
        val store = DownloadStore(File(dir, "dl"))
        val d = Downloader(store, scope(), resolve = { error("yok") }, fetch = AudioFetch())
        d.download(listOf(item("a"), item("b"), item("c")), "L")
        withTimeout(5_000) { while (d.failed.value.size < 3) delay(10) }
        d.dismissFailed(item("b"))
        assertEquals(listOf("a", "c"), d.failed.value.map { it.item.key }.sorted())
        assertEquals(2, d.retryAll().started)
        try { withTimeout(5_000) { while (d.failed.value.size < 2 || d.state.value.isNotEmpty()) delay(10) } } catch (e: Exception) { throw AssertionError("failed=${d.failed.value.map { it.item.key }} state=${d.state.value}", e) }
        assertEquals(listOf("a", "c"), d.failed.value.map { it.item.key }.sorted())
    }

    @Test fun stoppingABatchGivesBackWhatWasLeftSoGeriAlCanAskAgain() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val store = DownloadStore(File(dir, "dl"))
        val d = Downloader(store, scope(), resolve = { gate.await(); Resolved("http://127.0.0.1:1/x", 0, false) }, fetch = AudioFetch())
        d.download(listOf(item("a"), item("b"), item("c")), "Liste", "https://i/cover.jpg")
        withTimeout(5_000) { while (d.state.value.firstOrNull()?.running != 2) delay(10) }
        val stopped = d.cancelAll()
        assertEquals(1, stopped.size)
        assertEquals("Liste", stopped[0].name); assertEquals("https://i/cover.jpg", stopped[0].cover)
        assertEquals(listOf("a", "b", "c"), stopped[0].items.map { it.key }.sorted())
        assertTrue(d.state.value.isEmpty())
        // "Geri al" asks for the same tracks again.
        val again = d.download(stopped[0].items, stopped[0].name, stopped[0].cover)
        assertEquals(3, again.started)
        assertNull(d.cancel("nobody"))
        d.cancelAll().size
        Unit
    }

    @Test fun aTrackOnItsWayHasAPercentAndABatchToStop() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val d = Downloader(DownloadStore(File(dir, "dl")), scope(), resolve = { gate.await(); Resolved("http://127.0.0.1:1/x", 0, false) }, fetch = AudioFetch())
        d.download(listOf(item("a")), null)
        withTimeout(5_000) { while (d.percentOf(item("a")) == null) delay(10) }
        assertEquals(0, d.percentOf(item("a")))
        val batch = d.batchOf(item("a"))
        assertNotNull(batch)
        assertNull(d.percentOf(item("zzz"))); assertNull(d.batchOf(item("zzz")))
        d.cancel(batch!!)
        assertFalse(d.pending(item("a")))
    }
}

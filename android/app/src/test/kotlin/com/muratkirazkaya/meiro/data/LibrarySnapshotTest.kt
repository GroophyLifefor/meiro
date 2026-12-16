package com.muratkirazkaya.meiro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** UX pass W5 item 5: the UI reads the lists from an immutable snapshot and never waits for a write. */
class LibrarySnapshotTest {
    /** A persistence whose list write waits until [release] is opened (a big library's rewrite taking its time). */
    private class SlowWrites : Persistence by MemoryPersistence() {
        val inWrite = CountDownLatch(1)
        val release = CountDownLatch(1)
        val writes = AtomicInteger()
        @Volatile var last = LibraryFile()
        @Volatile var slow = false
        override fun saveLibraries(file: LibraryFile) {
            if (slow) { inWrite.countDown(); assertTrue("released in time", release.await(20, TimeUnit.SECONDS)) }
            last = file
            writes.incrementAndGet()
        }
        override fun loadLibraries() = LibraryFile()
    }

    private fun ytm(key: String) = Item(source = Source.YTM, key = key, title = key, artist = "A")

    @Test fun readsDoNotWaitForAWriteInProgress() {
        val p = SlowWrites()
        val s = LibraryStore(p)
        val lib = s.create("Liste")
        p.slow = true
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writer = pool.submit(java.util.concurrent.Callable { s.addItem(lib.id, ytm("one")) })
            assertTrue("the write is under way", p.inWrite.await(10, TimeUnit.SECONDS))
            // While it is, every read answers at once (a locked store would wait for the write, which waits for us).
            val reader = pool.submit<List<Library>> { s.list() }
            val seen = reader.get(5, TimeUnit.SECONDS)
            assertEquals(1, seen.size)
            assertEquals("the reader already sees the change the write is for", 1, seen[0].items.size)
            assertEquals(1, pool.submit<Library?> { s.get(lib.id) }.get(5, TimeUnit.SECONDS)!!.items.size)
            assertTrue(pool.submit<List<DeletedList>> { s.deleted() }.get(5, TimeUnit.SECONDS).isEmpty())
            assertFalse("the write has not finished", writer.isDone)
            p.release.countDown()
            assertTrue(writer.get(10, TimeUnit.SECONDS))
            assertEquals("the change was written", 1, p.last.libraries[0].items.size)
        } finally { p.release.countDown(); pool.shutdownNow() }
    }

    @Test fun aSnapshotIsNotChangedByLaterChanges() {
        val s = LibraryStore(MemoryPersistence())
        val lib = s.create("Liste")
        s.addItem(lib.id, ytm("a"))
        val before = s.list()
        val itemsBefore = before[0].items
        s.addItem(lib.id, ytm("b")); s.rename(lib.id, "Yeni ad"); s.removeItem(lib.id, "a")
        assertEquals("Liste", before[0].name)
        assertEquals(listOf("a"), itemsBefore.map { it.key })
        assertEquals(listOf("b"), s.get(lib.id)!!.items.map { it.key })
        assertEquals("Yeni ad", s.get(lib.id)!!.name)
    }

    @Test fun readersDuringManySavesAlwaysSeeWholeLists() {
        val s = LibraryStore(MemoryPersistence())
        val lib = s.create("Liste")
        val stop = AtomicBoolean(false)
        val bad = AtomicInteger()
        val reads = AtomicInteger()
        val pool = Executors.newFixedThreadPool(5)
        try {
            // Four readers: the list's tracks are always 0..n-1 in order (a change adds one at a time, never a half), and never fewer than last time.
            val readers = (1..4).map {
                pool.submit {
                    var last = 0
                    while (!stop.get()) {
                        val items = s.get(lib.id)?.items ?: run { bad.incrementAndGet(); return@submit }
                        if (items.size < last || items.indices.any { items[it].key != "t$it" }) bad.incrementAndGet()
                        last = items.size
                        reads.incrementAndGet()
                    }
                }
            }
            val writer = pool.submit { for (i in 0 until 400) s.addItem(lib.id, ytm("t$i")) }
            writer.get(60, TimeUnit.SECONDS)
            stop.set(true)
            readers.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals("no reader saw a torn or a shrinking list", 0, bad.get())
            assertTrue("the readers ran", reads.get() > 0)
            assertEquals(400, s.get(lib.id)!!.items.size)
        } finally { stop.set(true); pool.shutdownNow() }
    }

    @Test fun twoWritersEachChangeIsKeptAndWritten() {
        val p = MemoryPersistence()
        val s = LibraryStore(p)
        val a = s.create("A"); val b = s.create("B")
        val pool = Executors.newFixedThreadPool(2)
        try {
            val f1 = pool.submit { for (i in 0 until 150) s.addItem(a.id, ytm("a$i")) }
            val f2 = pool.submit { for (i in 0 until 150) s.addItem(b.id, ytm("b$i")) }
            f1.get(60, TimeUnit.SECONDS); f2.get(60, TimeUnit.SECONDS)
        } finally { pool.shutdownNow() }
        assertEquals(150, s.get(a.id)!!.items.size); assertEquals(150, s.get(b.id)!!.items.size)
        // What was written is what is read: the last write holds both lists in full.
        assertEquals(listOf(150, 150), p.libraries.libraries.map { it.items.size })
        assertEquals("a store opened on the file reads the same lists", 2, LibraryStore(p).list().size)
    }

    @Test fun theVersionStillMovesOnEveryChangeAfterTheWrite() {
        val s = LibraryStore(MemoryPersistence())
        val v0 = s.version.value
        val lib = s.create("L")
        assertEquals(v0 + 1, s.version.value)
        s.addItem(lib.id, ytm("x"))
        assertEquals(v0 + 2, s.version.value)
    }
}

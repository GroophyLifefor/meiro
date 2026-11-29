package com.muratkirazkaya.meiro.downloads

import com.muratkirazkaya.meiro.data.Source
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

/** "İndirildi · kaldır" with a "Geri al": the file goes only when the snack closes; an app that dies leaves it kept. */
class DownloadUndoTest {
    private lateinit var dir: File
    @Before fun setUp() { dir = Files.createTempDirectory("meiro-dl-undo").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun store(): DownloadStore = DownloadStore(dir) { 1000 }
    private fun addWithFile(s: DownloadStore, key: String): File {
        val name = DownloadStore.fileName(Source.YTM, key, ".webm")
        val f = File(dir, name).also { it.writeBytes(ByteArray(10) { 1 }) }
        s.add(DownloadItem(source = Source.YTM, key = key, title = "T $key", artist = "A", sizeBytes = 10, downloadedAt = 1, file = name))
        return f
    }

    @Test fun hiddenLeavesEveryViewButNotTheDisk() {
        val s = store(); val f = addWithFile(s, "a"); addWithFile(s, "b")
        assertTrue(s.hide(Source.YTM, "a"))
        assertEquals(listOf("b"), s.list().map { it.key })
        assertEquals(setOf("ytm:b"), s.keys.value)
        assertNull(s.get(Source.YTM, "a")); assertNull(s.file(Source.YTM, "a"))
        assertEquals(10L to 1, s.usage())
        assertTrue("the file is still there", f.exists())
        assertTrue("and in the removals list nothing was written", s.removedList().isEmpty())
    }

    @Test fun undoBringsItBack() {
        val s = store(); val f = addWithFile(s, "a")
        s.hide(Source.YTM, "a")
        s.unhide(Source.YTM, "a")
        assertNotNull(s.get(Source.YTM, "a")); assertEquals(setOf("ytm:a"), s.keys.value)
        assertTrue(f.exists())
    }

    @Test fun theSnackClosingFinishesTheRemoval() {
        val s = store(); val f = addWithFile(s, "a")
        s.hide(Source.YTM, "a")
        assertNotNull("remove still finds the hidden record", s.remove(Source.YTM, "a"))
        assertFalse(f.exists())
        assertEquals(listOf("a"), s.removedList().map { it.key })
        assertTrue(s.keys.value.isEmpty())
    }

    @Test fun anAppThatDiesWhileTheSnackIsUpStillHasTheDownload() {
        val s = store(); val f = addWithFile(s, "a")
        s.hide(Source.YTM, "a")
        val again = store() // a new process reads the index from disk
        assertNotNull(again.get(Source.YTM, "a")); assertEquals(setOf("ytm:a"), again.keys.value)
        assertTrue(f.exists())
    }

    @Test fun hidingATrackThatIsNotDownloadedDoesNothing() {
        assertFalse(store().hide(Source.YTM, "nope"))
    }

    @Test fun otherChangesWhileHiddenKeepItOutOfSightAndOnDisk() {
        val s = store(); addWithFile(s, "a"); addWithFile(s, "b")
        s.hide(Source.YTM, "a")
        s.touch(Source.YTM, "b") // rewrites the index
        assertEquals(listOf("b"), s.list().map { it.key })
        assertEquals(setOf("a", "b"), store().list().map { it.key }.toSet())
    }
}

package com.muratkirazkaya.meiro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** The snack's "Geri al" for "Listeden çıkar": the track goes back to the place it had. */
class LibraryUndoTest {
    private fun ytm(key: String) = Item(source = Source.YTM, key = key, title = key, artist = "Artist")
    private fun keys(s: LibraryStore, id: String) = s.get(id)!!.items.map { it.key }

    @Test fun removeGivesBackTheTrackAndItsPlaceAndInsertPutsItThere() {
        val s = LibraryStore(); val lib = s.create("L")
        for (k in listOf("a", "b", "c", "d")) s.addItem(lib.id, ytm(k))
        val taken = s.removeItem(lib.id, "b")
        assertEquals(1, taken.position); assertEquals("b", taken.item.key)
        assertEquals(listOf("a", "c", "d"), keys(s, lib.id))
        assertTrue(s.insertItem(lib.id, taken.item, taken.position))
        assertEquals(listOf("a", "b", "c", "d"), keys(s, lib.id))
        val last = s.removeItem(lib.id, "d")
        assertTrue(s.insertItem(lib.id, last.item, last.position))
        assertEquals(listOf("a", "b", "c", "d"), keys(s, lib.id))
        val first = s.removeItem(lib.id, "a")
        assertEquals(0, first.position)
        assertTrue(s.insertItem(lib.id, first.item, first.position))
        assertEquals("a", keys(s, lib.id).first())
    }

    @Test fun theRemovalLeftNoTombstoneAfterTheUndoAndTheTrackIsNewerThanIt() {
        val clock = ManualClock()
        val s = LibraryStore(clock = clock); val lib = s.create("L")
        s.addItem(lib.id, ytm("a")); s.addItem(lib.id, ytm("b"))
        val taken = s.removeItem(lib.id, "a")
        assertEquals(1, s.get(lib.id)!!.removed.size)
        clock.advance(Duration.ofSeconds(2))
        assertTrue(s.insertItem(lib.id, taken.item, taken.position))
        val after = s.get(lib.id)!!
        assertEquals("no tombstone: the server is told the track is there", 0, after.removed.size)
        assertEquals(clock.now(), after.items.first { it.key == "a" }.updatedAt)
    }

    @Test fun anInsertIntoAListThatHoldsTheTrackOrIsGoneDoesNothing() {
        val s = LibraryStore(); val lib = s.create("L")
        s.addItem(lib.id, ytm("a")); s.addItem(lib.id, ytm("b"))
        val taken = s.removeItem(lib.id, "a")
        s.addItem(lib.id, ytm("a")) // added again meanwhile
        assertFalse(s.insertItem(lib.id, taken.item, taken.position))
        assertEquals(listOf("b", "a"), keys(s, lib.id))
        s.delete(lib.id)
        assertFalse(s.insertItem(lib.id, taken.item, 0))
    }

    @Test fun aPositionPastTheEndIsKeptInsideTheList() {
        val s = LibraryStore(); val lib = s.create("L")
        s.addItem(lib.id, ytm("a")); s.addItem(lib.id, ytm("b"))
        assertTrue(s.insertItem(lib.id, ytm("z"), 99))
        assertEquals(listOf("a", "b", "z"), keys(s, lib.id))
    }
}

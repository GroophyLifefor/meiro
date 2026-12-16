package com.muratkirazkaya.meiro.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The snack's "Geri al" for the queue: "Sıradaki olarak çal", "Kuyruğa ekle" and "Temizle". */
class QueueUndoTest {
    private fun ids(q: Queue) = q.items.map { it.key }
    private fun queue(vararg ids: String, at: Int = 0, generated: List<String> = emptyList()): Queue {
        val q = Queue()
        val chosen = ids.map { QItem(key = it) }
        q.replace(chosen[at], chosen, at, QueueContext(name = "Test"))
        if (generated.isNotEmpty()) q.appendGenerated(generated.map { QItem(key = it) })
        return q
    }

    @Test fun undoingAnAddTakesExactlyThatEntryOut() {
        val q = queue("a", "b", "c")
        val before = ids(q)
        val end = q.insert(QItem(key = "x"), false, true)
        val next = q.insert(QItem(key = "y"), true, true)
        assertEquals(listOf("a", "y", "b", "c", "x"), ids(q))
        assertTrue(q.undoAdd(next))
        assertEquals(listOf("a", "b", "c", "x"), ids(q)); assertEquals("", q.playNext)
        assertTrue(q.undoAdd(end))
        assertEquals(before, ids(q))
        assertFalse("the entry is gone: nothing to take back twice", q.undoAdd(end))
    }

    @Test fun theSameTrackAddedTwiceTakesOnlyTheEntryUndone() {
        val q = queue("a", "b")
        val first = q.insert(QItem(key = "x"), false, true)
        val second = q.insert(QItem(key = "x"), false, true)
        assertEquals(listOf("a", "b", "x", "x"), ids(q))
        assertTrue(q.undoAdd(second))
        assertEquals(listOf("a", "b", "x"), ids(q))
        // The entry list shifted under the first one (a track before it was dropped): it is found by its key.
        assertTrue(q.undoAdd(first))
        assertEquals(listOf("a", "b"), ids(q))
    }

    @Test fun anEntryThatHasBegunToPlayIsNotTakenOut() {
        val q = queue("a", "b")
        val add = q.insert(QItem(key = "x"), true, true) // a x b
        q.moveTo(1)
        assertFalse(q.undoAdd(add))
        assertEquals(listOf("a", "x", "b"), ids(q))
        q.moveTo(2)
        assertFalse("already played", q.undoAdd(add))
    }

    @Test fun undoingPlayNextPutsTheEarlierPlayNextMarkBack() {
        val q = queue("a", "b", "c")
        q.insert(QItem(key = "p"), true, true) // p is next
        val add = q.insert(QItem(key = "q"), true, true) // q is next now, p after it
        assertEquals("q", q.playNext)
        assertTrue(q.undoAdd(add))
        assertEquals("p", q.playNext)
        assertEquals("p", q.at(q.next(true, RepeatMode.Off)!!).key)
    }

    @Test fun undoingAnAddKeepsTheGeneratedBoundaryWhereItWas() {
        // Auto-play off: a track to play next placed among the generated ones moves the boundary past it; undo moves it back.
        val q = queue("a", "b", generated = listOf("r1", "r2", "r3"))
        q.moveTo(2) // r1 is playing, r2 r3 follow
        assertEquals(2, q.recStart)
        val add = q.insert(QItem(key = "n"), true, false)
        assertEquals(listOf("a", "b", "r1", "n", "r2", "r3"), ids(q)); assertEquals(4, q.recStart)
        assertTrue(q.undoAdd(add))
        assertEquals(listOf("a", "b", "r1", "r2", "r3"), ids(q)); assertEquals(2, q.recStart)
        // An add before the boundary shifts and unshifts it.
        val q2 = queue("a", "b", generated = listOf("r1"))
        val add2 = q2.insert(QItem(key = "x"), false, true)
        assertEquals(3, q2.recStart)
        assertTrue(q2.undoAdd(add2)); assertEquals(2, q2.recStart); assertEquals(listOf("a", "b", "r1"), ids(q2))
    }

    @Test fun clearThenUndoPutsTheUpcomingListBack() {
        val q = queue("a", "b", "c", at = 0, generated = listOf("r1", "r2"))
        q.insert(QItem(key = "n"), true, true)
        val before = ids(q); val recBefore = q.recStart; val nextBefore = q.playNext
        val cleared = q.takeUpcoming()!!
        assertEquals(listOf("a"), ids(q)); assertEquals(-1, q.recStart)
        assertTrue(q.restoreUpcoming(cleared))
        assertEquals(before, ids(q)); assertEquals(recBefore, q.recStart); assertEquals(nextBefore, q.playNext)
        assertEquals(setOf("r1", "r2"), q.generated)
        assertEquals(2, q.rows() - q.items.size + 1) // the divider is back
    }

    @Test fun clearOfAnEmptyUpcomingListGivesNothingToUndo() {
        val q = queue("a")
        assertEquals(null, q.takeUpcoming())
    }

    @Test fun undoAfterTheQueueGainedTracksKeepsTheChosenOnesAndDropsNewGeneratedOnes() {
        val q = queue("a", "b", "c", generated = listOf("r1"))
        val cleared = q.takeUpcoming()!!
        q.insert(QItem(key = "mine"), false, true) // chosen since the clear
        q.appendGenerated(listOf(QItem(key = "fresh"))) // auto-play refilled
        assertTrue(q.restoreUpcoming(cleared))
        assertEquals(listOf("a", "b", "c", "mine", "r1"), ids(q))
        assertEquals(4, q.recStart); assertEquals(setOf("r1"), q.generated)
    }

    @Test fun undoAfterAnotherTrackBeganPlayingDoesNothing() {
        val q = queue("a", "b")
        val cleared = q.takeUpcoming()!!
        q.replace(QItem(key = "z"), listOf(QItem(key = "z")), 0, QueueContext(name = "Other"))
        assertFalse(q.restoreUpcoming(cleared))
        assertEquals(listOf("z"), ids(q))
    }
}

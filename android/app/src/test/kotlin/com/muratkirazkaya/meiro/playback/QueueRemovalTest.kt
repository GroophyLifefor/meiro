package com.muratkirazkaya.meiro.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX pass W5 item 2: a track taken out of the queue (swipe or "Kuyruktan çıkar") goes back where it stood with "Geri al". */
class QueueRemovalTest {
    private fun ids(q: Queue) = q.items.map { it.key }
    private fun queue(vararg ids: String, at: Int = 0): Queue {
        val q = Queue()
        val items = ids.map { QItem(key = it) }
        q.replace(items[at], items, at, QueueContext(name = "L"))
        return q
    }

    @Test fun takenOutAndPutBackAtThePlaceItHad() {
        val q = queue("a", "b", "c", "d")
        val r = q.take(2, "c")!!
        assertEquals(listOf("a", "b", "d"), ids(q))
        assertTrue(q.putBack(r))
        assertEquals(listOf("a", "b", "c", "d"), ids(q))
        assertEquals("a", q.current()!!.key)
    }

    @Test fun theTrackPlayingAndThePlayedOnesAreNotTaken() {
        val q = queue("a", "b", "c", at = 1)
        assertNull(q.take(1, "b")); assertNull(q.take(0, "a"))
        assertEquals(listOf("a", "b", "c"), ids(q))
        assertNull("a key that is not there", q.take(2, "zzz"))
    }

    @Test fun aQueueThatMovedUnderTheFingerFindsTheTrackByItsKey() {
        val q = queue("a", "b", "c", "d")
        q.insert(QItem(key = "n"), true, true) // a n b c d
        val r = q.take(2, "c")!! // place 2 now holds "b"; the key says c, which is at 3
        assertEquals(3, r.index)
        assertEquals(listOf("a", "n", "b", "d"), ids(q))
    }

    @Test fun theIndexAndThePlaceOfTheCurrentTrackFollow() {
        val q = queue("a", "b", "c", "d", at = 1)
        val r = q.take(3, "d")!!
        assertEquals("b", q.current()!!.key); assertEquals(1, q.index)
        // The queue went on to the next track meanwhile: the track comes back after the one playing, not before it.
        q.moveTo(2)
        assertEquals("c", q.current()!!.key)
        assertTrue(q.putBack(r))
        assertEquals(listOf("a", "b", "c", "d"), ids(q))
        assertEquals(2, q.index)
    }

    @Test fun aTrackThatCameBackByItselfIsNotAddedTwice() {
        val q = queue("a", "b", "c")
        val r = q.take(1, "b")!!
        q.insert(QItem(key = "b"), false, true)
        assertFalse(q.putBack(r))
        assertEquals(listOf("a", "c", "b"), ids(q))
    }

    @Test fun thePlayNextMarkComesBackWithTheTrack() {
        val q = queue("a", "b", "c")
        q.insert(QItem(key = "p"), true, true) // a p b c
        assertEquals("p", q.playNext)
        val r = q.take(1, "p")!!
        assertEquals("", q.playNext)
        assertTrue(q.putBack(r))
        assertEquals("p", q.playNext)
        assertEquals(listOf("a", "p", "b", "c"), ids(q))
    }

    @Test fun aGeneratedTrackGoesBackAmongTheGeneratedAndTheBoundaryFollows() {
        val q = queue("a", "b")
        q.appendGenerated(listOf(QItem(key = "g1"), QItem(key = "g2"), QItem(key = "g3")))
        assertEquals(2, q.recStart)
        val r = q.take(3, "g2")!!
        assertEquals(listOf("a", "b", "g1", "g3"), ids(q)); assertEquals(2, q.recStart)
        assertTrue(r.generated)
        assertTrue(q.putBack(r))
        assertEquals(listOf("a", "b", "g1", "g2", "g3"), ids(q)); assertEquals(2, q.recStart)
        assertTrue("g2" in q.generated)
    }

    @Test fun takingTheFirstGeneratedTrackMovesTheBoundaryAndBackPutsItBack() {
        val q = queue("a", "b")
        q.appendGenerated(listOf(QItem(key = "g1"), QItem(key = "g2")))
        val r = q.take(2, "g1")!!
        assertEquals(2, q.recStart)
        assertTrue(q.putBack(r))
        assertEquals(listOf("a", "b", "g1", "g2"), ids(q)); assertEquals(2, q.recStart)
    }

    @Test fun aChosenTrackBeforeTheGeneratedOnesKeepsTheBoundaryRight() {
        val q = queue("a", "b", "c")
        q.appendGenerated(listOf(QItem(key = "g1")))
        assertEquals(3, q.recStart)
        val r = q.take(1, "b")!!
        assertEquals(2, q.recStart)
        assertTrue(q.putBack(r))
        assertEquals(listOf("a", "b", "c", "g1"), ids(q)); assertEquals(3, q.recStart)
        assertNotNull(q.current())
    }
}

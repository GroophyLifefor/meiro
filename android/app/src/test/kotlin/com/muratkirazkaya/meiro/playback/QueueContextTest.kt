package com.muratkirazkaya.meiro.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX W3: where a queue came from, kept with the queue (`QueueStore`) and compared by kind and id. */
class QueueContextTest {
    private fun item(n: Int) = QItem(key = "k$n", title = "T$n", artist = "A", album = "Al", albumId = "MPREb_$n", artistId = "UC$n")

    private fun snapshot(ctx: QueueContext) = QueueSnapshot(
        items = listOf(item(1), item(2)), index = 1, positionMs = 12_000, shuffle = true, repeat = RepeatMode.Queue, context = ctx,
    )

    @Test fun everyKindSurvivesTheSavedQueue() {
        val all = listOf(
            QueueContext.playlist("p1", "Gece Sürüşü"), QueueContext.ytmList("PLabc", "Hareketli"), QueueContext.album("MPREb_K8", "Random Access Memories"),
            QueueContext.artist("UCRr", "Daft Punk"), QueueContext.mbArtist("mbid-1", "Daft Punk"), QueueContext.mix("mix1"),
            QueueContext.search("daft punk"), QueueContext.history(), QueueContext.downloads(), QueueContext.home(), QueueContext.related(), QueueContext.queue(), QueueContext.link("Kuyruk"),
        )
        assertEquals(ContextKind.entries.size - 1, all.map { it.kind }.toSet().size) // every kind but None
        for (c in all) {
            val back = QueueJson.decode(QueueJson.encode(snapshot(c)))!!
            assertEquals(c, back.context)
        }
    }

    @Test fun theIdsOfTheTracksSurviveToo() {
        val back = QueueJson.decode(QueueJson.encode(snapshot(QueueContext.album("MPREb_1", "Al"))))!!
        assertEquals(listOf("MPREb_1", "MPREb_2"), back.items.map { it.albumId })
        assertEquals(listOf("UC1", "UC2"), back.items.map { it.artistId })
        assertEquals("Al", back.items[0].album)
    }

    @Test fun aFileOfAnEarlierBuildStillReadsWithItsNameAndNoIds() {
        val old = """{"v":1,"items":[{"source":"ytm","key":"a","title":"A","artist":"B","album":"X"}],"index":0,"positionMs":5,"shuffle":false,"repeat":"Off","source":"Gece Sürüşü"}"""
        val s = QueueJson.decode(old)!!
        assertEquals(QueueContext(ContextKind.None, "", "Gece Sürüşü"), s.context)
        assertFalse("a name alone opens no page", s.context.opensPage)
        assertEquals("", s.items[0].albumId)
        assertEquals("", s.items[0].artistId)
        assertNotNull(s.items[0])
    }

    @Test fun aContextIsTheSameListByKindAndIdNotByName() {
        val a = QueueContext.playlist("p1", "Gece Sürüşü")
        assertTrue(a.matches(QueueContext.playlist("p1", "Renamed")))
        assertFalse(a.matches(QueueContext.playlist("p2", "Gece Sürüşü")))
        assertFalse(a.matches(QueueContext.album("p1", "Gece Sürüşü")))
        assertTrue(QueueContext.history().matches(QueueContext.history()))
        assertFalse("nothing matches no context", QueueContext.NONE.matches(QueueContext.NONE))
        assertTrue(QueueContext.search("q").matches(QueueContext.search("q")))
        assertFalse(QueueContext.search("q").matches(QueueContext.search("r")))
    }

    @Test fun onlyThePlacesOfTheirOwnOpenAPage() {
        assertTrue(QueueContext.playlist("p", "x").opensPage && QueueContext.album("a", "x").opensPage && QueueContext.history().opensPage)
        assertFalse(QueueContext.related().opensPage)
        assertFalse(QueueContext.queue().opensPage)
        assertFalse(QueueContext.NONE.opensPage)
        assertTrue(QueueContext.NONE.isEmpty)
    }

    @Test fun theQueueKeepsTheContextItWasMadeFrom() {
        val q = Queue()
        val tracks = listOf(item(1), item(2), item(3))
        val c = QueueContext.album("MPREb_9", "Al")
        q.replace(tracks[1], tracks, 1, c)
        assertEquals(c, q.context)
        q.load(tracks, 2, QueueContext.mix("m"), -1, emptySet(), "", emptyList())
        assertEquals(QueueContext.mix("m"), q.context)
    }
}

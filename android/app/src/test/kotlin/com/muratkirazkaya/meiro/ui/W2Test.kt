package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.playback.PlayerUi
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.QueueView
import com.muratkirazkaya.meiro.ui.screens.QueueRow
import com.muratkirazkaya.meiro.ui.screens.SeekHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX pass W2: the up-next list shows what plays and what follows, and the seek knob's hold. */
class W2Test {
    private fun t(n: Int) = QItem(key = "t$n", title = "T$n", artist = "A", duration = "3:00")
    private fun ui(items: List<QItem>, index: Int, recStart: Int = -1) = PlayerUi(
        items[index], true, 0, 180_000, false, null, QueueView(items, index, recStart), false,
    )

    @Test fun upNextHoldsOnlyTheTrackPlayingAndWhatFollows() {
        val items = (1..6).map { t(it) }
        val u = NowPlayingMapping.upNext(ui(items, 3), { _, _ -> null })
        val songs = u.rows.filterIsInstance<QueueRow.Song>()
        assertEquals(listOf("t4", "t5", "t6"), songs.map { it.row.key })
        // The rows keep their places in the whole queue, so a tap or a drag still names the right track.
        assertEquals(listOf(3, 4, 5), songs.map { it.index })
        assertTrue(songs.first().row.now)
        assertEquals("2 sırada", u.sourceLine)
    }

    @Test fun upNextOfTheFirstTrackIsTheWholeQueue() {
        val items = (1..3).map { t(it) }
        assertEquals(3, NowPlayingMapping.upNext(ui(items, 0), { _, _ -> null }).rows.filterIsInstance<QueueRow.Song>().size)
    }

    @Test fun generatedHeadingsStillComeBeforeTheirRun() {
        val items = (1..5).map { t(it) }
        val u = NowPlayingMapping.upNext(ui(items, 1, recStart = 3), { _, _ -> null })
        assertEquals(listOf("Song", "Song", "Label", "Song", "Song"), u.rows.map { it::class.simpleName })
    }

    @Test fun theKnobLetsGoNearTheTargetOrAfterOneSecond() {
        assertFalse(SeekHold.released(60_000, 20_000, 100))
        assertTrue(SeekHold.released(60_000, 59_500, 100))
        assertTrue(SeekHold.released(60_000, 60_900, 100))
        assertFalse(SeekHold.released(60_000, 61_100, 999))
        assertTrue(SeekHold.released(60_000, 20_000, 1000))
    }
}

package com.muratkirazkaya.meiro.sync

import com.muratkirazkaya.meiro.data.MemoryPersistence
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Contract sections 4 and 5: the signals, their own queue, the dislikes going out and coming back. */
class SignalsTest {
    private val server = FakeMeiroServer().start()
    @After fun tearDown() = server.stop()

    private fun dislike(title: String, artist: String, undo: Boolean = false) =
        ListenerSignal(kind = if (undo) SignalKind.UNDISLIKE else SignalKind.DISLIKE, track = Track(title = title, artist = artist))

    @Test fun signalsWaitThroughARestartAndGoOnce() {
        val disk = MemoryPersistence()
        Device(server, persistence = disk, signedIn = false).engine.signal(ListenerSignal(kind = SignalKind.SEARCH, text = "duman"))
        val d = Device(server, persistence = disk)
        assertEquals("signals are not counted as records that wait", 0, d.outbox.pending())
        d.syncBoth(); d.syncBoth()
        val s = server.signals.single()
        assertEquals("search" to "duman", s.kind to s.text)
        assertEquals("laptop", s.device)
        assertTrue(d.outbox.signals().isEmpty())
    }

    @Test fun aPlayCarriesHowItEndedAndWhereItBegan() {
        val d = Device(server)
        d.engine.beginPlay(com.muratkirazkaya.meiro.data.HistoryEntry(eventId = Ids.newId(), source = "ytm", videoId = "v", title = "S", artist = "A", playedAt = Instant.now()))
        d.engine.finishPlay(d.historyIds().single(), 1000, false, PlayHow(EndReason.NEXT, Origin(OriginKind.MIX, "daily-mix-1"), automatic = false))
        d.playAt(Ids.newId(), Instant.now())
        d.syncBoth()
        val (told, plain) = server.sentEvents
        assertEquals(Triple("next", Origin("mix", "daily-mix-1"), false), Triple(told.endReason, told.origin, told.automatic))
        assertFalse("what is not known is left out", SyncJson.encodeToString(Event.serializer(), plain).let { "end_reason" in it || "origin" in it || "automatic" in it })
    }

    @Test fun dislikesReachTheOtherDeviceAndAreTakenBackThere() {
        val a = Device(server); val b = Device(server, name = "phone")
        a.dislikes.addTrack("Yolla", "Bir Sanatçı"); a.engine.signal(dislike("Yolla", "Bir Sanatçı"))
        a.syncBoth(); b.syncBoth()
        assertTrue(b.dislikes.snapshot().bans("Yolla", "Bir Sanatçı"))
        b.dislikes.removeTrack("Yolla", "Bir Sanatçı"); b.engine.signal(dislike("Yolla", "Bir Sanatçı", undo = true))
        b.syncBoth(); a.syncBoth()
        assertTrue(a.dislikes.snapshot().isEmpty())
    }

    @Test fun aDislikeThatWaitsIsNotUndoneByTheServersState() {
        val d = Device(server)
        d.dislikes.addArtist("Bir Sanatçı"); d.engine.signal(ListenerSignal(kind = SignalKind.DISLIKE_ARTIST, artist = "Bir Sanatçı"))
        server.refuse = { path, _ -> if (path.endsWith("/sync/signals")) 500 else 0 }
        d.syncBoth()
        kotlinx.coroutines.runBlocking { d.engine.pullDislikes(); d.engine.settled() }
        assertTrue(d.dislikes.snapshot().bans("x", "Bir Sanatçı"))
    }

    @Test fun anOlderServerTakesTheRestAndTheSignalsWait() {
        server.older = true
        val d = Device(server)
        d.dislikes.addTrack("Yolla", "Bir Sanatçı"); d.engine.signal(dislike("Yolla", "Bir Sanatçı"))
        val id = Ids.newId(); d.playAt(id, Instant.now())
        d.syncBoth()
        assertEquals(listOf(id), server.playIds())
        assertEquals("", d.engine.lastError)
        assertEquals(1, d.outbox.signals().size)
        assertFalse(d.dislikes.snapshot().isEmpty())
        server.older = false
        d.syncBoth()
        assertEquals("dislike", server.signals.single().kind)
    }

    @Test fun clearingTheHistoryLetsGoOfTheWaitingSignalsButTheDislikes() {
        val d = Device(server, signedIn = false)
        d.engine.signal(ListenerSignal(kind = SignalKind.SEARCH, text = "duman"), dislike("Yolla", "Bir Sanatçı"))
        d.engine.clearHistory()
        assertEquals(listOf("dislike"), d.outbox.signals().map { it.kind })
    }

    @Test fun aLongWaitKeepsTheNewestAndEveryDislike() {
        val o = Outbox()
        o.addSignals(listOf(dislike("Yolla", "B")))
        o.addSignals((0 until Outbox.MAX_SIGNALS + 10).map { ListenerSignal(clientSignalId = "$it", kind = SignalKind.SEARCH, text = "$it") })
        assertEquals(Outbox.MAX_SIGNALS, o.signals().size)
        assertEquals("dislike", o.signals().first().kind)
        assertEquals("${Outbox.MAX_SIGNALS + 9}", o.signals().last().text)
    }
}

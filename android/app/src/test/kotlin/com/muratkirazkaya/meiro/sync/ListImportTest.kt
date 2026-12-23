package com.muratkirazkaya.meiro.sync

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.MemoryPersistence
import com.muratkirazkaya.meiro.data.Persistence
import com.muratkirazkaya.meiro.youtube.YtmException
import com.muratkirazkaya.meiro.youtube.YtmTurnedAway
import com.muratkirazkaya.meiro.youtube.YtmUnauthorized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contract section 6: the YouTube Music lists come over by themselves. Every playlist and song here is made up. */
class ListImportTest {
    private val server = FakeMeiroServer().start().also { it.page = 500 }
    @After fun tearDown() = server.stop()

    /** A YouTube Music library of made-up playlists, [size] songs a page. */
    private class Library(vararg lists: Pair<String, List<String>>, val size: Int = 2) : ImportPages {
        val lists = linkedMapOf(*lists)
        val asked = mutableListOf<String>()
        var fail: (String) -> Exception? = { null }
        var before: suspend (String) -> Unit = {}
        private suspend fun ask(what: String) { asked += what; before(what); fail(what)?.let { throw it } }
        override suspend fun library(token: String): ImportEntries {
            ask("library$token")
            val all = lists.keys.filter { it != "LM" }.map { ImportEntry(it, "Liste $it") }
            // Two pages: the first list, then the others.
            return if (token.isEmpty()) ImportEntries(listOf(ImportEntry("LM", "Liked Music")) + all.take(1), if (all.size > 1) listOf("+") else emptyList()) else ImportEntries(all.drop(1))
        }
        override suspend fun songs(id: String, token: String): ImportSongs {
            ask("$id$token")
            val at = token.removePrefix("+").ifEmpty { "0" }.toInt()
            val songs = lists[id].orEmpty()
            val next = at + size
            return ImportSongs(
                songs.drop(at).take(size).map { Item(source = "ytm", key = it, title = "Song $it", artist = if (it == "noartist") "" else "Artist") },
                if (next < songs.size) "+$next" else "", if (at == 0) songs.size else null,
            )
        }
    }

    private inner class Phone(val library: Library, account: Boolean = true, name: String = "phone", persistence: Persistence = MemoryPersistence()) {
        val d = Device(server, persistence = persistence, name = name, signedIn = account)
        var now = 0L
        var day = "2026-12-23"
        var stopped = ""
        var slept = 0
        val states = mutableListOf<ImportState>()
        val import = ListImport(
            d.scope, { library },
            { if (d.engine.token.isEmpty()) null else ImportAccount(MeiroClient(d.engine.settings.syncUrl, d.engine.token), d.engine.settings.syncEmail) },
            d.libraries, persistence, YtmPacer(10_000) { assertEquals(10_000L, it); slept++ },
            sync = { d.engine.settled(); d.engine.syncNow(); d.engine.settled(); d.engine.pullChanges(); d.engine.settled(); d.engine.lastError.isEmpty() && d.engine.token.isNotEmpty() },
            today = { day }, stoppedOn = { stopped }, stop = { stopped = it }, deviceName = name, nowMs = { now },
        )
        fun run(force: Boolean = false) = runBlocking {
            if (force) import.signedIn() else { now += ListImport.ASK_EVERY_MS; import.request("test") }
            import.settle()
        }
        fun songs(id: String) = d.libraries.imported(id)?.items?.map { it.key }
    }

    private fun nextDay() { server.importedToday = false }
    private val email = "me@example.com"

    @Test fun theIdentityIsTheContracts() {
        assertEquals("a3687fe5-32c4-5f60-a356-a7f27d3e01f5", Ids.importedListId("listener@example.com", "LM"))
        assertEquals("a3687fe5-32c4-5f60-a356-a7f27d3e01f5", Ids.importedListId("  Listener@Example.com ", "LM"))
        assertEquals("8947be6d-c400-599b-8ff7-a140d7e4be1b", Ids.importedListId("listener@example.com", "PLabc"))
    }

    @Test fun everyListComesOverPacedAndReachesTheAccount() {
        val p = Phone(Library("LM" to listOf("a", "b", "c"), "PL1" to listOf("x", "noartist"), "PL2" to listOf("y"), "SE" to listOf("pod")))
        p.run(force = true)
        assertEquals(listOf("a", "b", "c"), p.songs("LM"))
        assertEquals("Beğenilenler", p.d.libraries.imported("LM")!!.name)
        assertEquals(listOf("x", "noartist"), p.songs("PL1"))
        assertNull("podcasts are no songs", p.songs("SE"))
        assertEquals("one pause before each page", p.library.asked.size, p.slept)
        val lib = server.library(Ids.importedListId(email, "PL1"))!!
        assertEquals(Triple("custom", "ytm", "PL1"), Triple(lib.kind, lib.provider, lib.providerId))
        assertEquals(setOf("a", "b", "c"), server.seen["LM"])
        assertEquals(3, server.counts["LM"])
        assertTrue(server.importedToday)
        assertFalse("an imported list is the listener's own", p.d.libraries.imported("LM")!!.serverMade)
        assertTrue("bringing over is no listener's doing", server.signals.isEmpty())
        assertNull(p.import.state.value.line)
    }

    @Test fun theLineSaysHowFarItIs() {
        assertEquals("Listeler aktarılıyor · 3/12", ImportState(true, 3, 12).line)
        assertEquals("Listeler aktarılıyor", ImportState(true).line)
        assertNull(ImportState(false, 3, 12).line)
        val lib = Library("LM" to listOf("a"), "PL1" to listOf("x"))
        val p = Phone(lib)
        val lines = mutableListOf<String?>()
        lib.before = { lines += p.import.state.value.line }
        p.run(force = true)
        assertEquals(listOf("Listeler aktarılıyor", "Listeler aktarılıyor · 0/2", "Listeler aktarılıyor · 1/2"), lines)
        nextDay(); lines.clear(); lib.lists["PL1"] = listOf("x", "z"); lib.lists["PL2"] = listOf("y")
        p.run()
        assertEquals("a later day says nothing until something new comes over", listOf(null, null, null, null, "Listeler aktarılıyor · 2/3"), lines)
    }

    @Test fun aSecondDeviceTakesTurnsAndMakesNothingTwice() {
        val lib = Library("LM" to listOf("a", "b"), "PL1" to listOf("x"))
        val a = Phone(lib); val b = Phone(lib, name = "tablet")
        a.run(force = true)
        lib.asked.clear()
        b.run()
        assertTrue("the day's import was made", lib.asked.isEmpty())
        assertEquals(listOf("a", "b"), b.songs("LM"))
        nextDay(); lib.lists["LM"] = listOf("n1", "n2", "a", "b"); lib.lists["PL1"] = listOf("x", "z")
        b.run()
        assertEquals("new liked songs go to the top", listOf("n1", "n2", "a", "b"), b.songs("LM"))
        assertEquals("new playlist songs go to the end", listOf("x", "z"), b.songs("PL1"))
        a.d.syncBoth()
        assertEquals(listOf("n1", "n2", "a", "b"), a.songs("LM"))
        assertEquals(1, a.d.libraries.list().count { it.origin.providerId == "LM" })
        // A device that signs in now reads the same order.
        val c = Device(server, name = "new"); c.syncBoth()
        assertEquals(listOf("n1", "n2", "a", "b"), c.libraries.imported("LM")!!.items.map { it.key })
    }

    @Test fun twoDevicesAtOnceGiveOneTheTurn() {
        val lib = Library("LM" to listOf("a"))
        val a = Phone(lib); val b = Phone(lib) // two phones of one model
        lib.before = { if (it == "LM") { lib.before = {}; b.import.signedIn(); b.import.settle() } }
        a.run(force = true)
        assertEquals("only one of them read the library", 1, lib.asked.count { it == "library" })
        b.d.syncBoth()
        assertEquals(listOf("a"), b.songs("LM"))
    }

    @Test fun whatTheListenerRemovedRenamedOrDeletedStaysThatWay() {
        val lib = Library("LM" to listOf("a", "b"), "PL1" to listOf("x"), "PL2" to listOf("y"))
        val a = Phone(lib); val b = Phone(lib, name = "tablet")
        a.run(force = true); b.d.syncBoth()
        a.d.libraries.removeItem(a.d.libraries.imported("LM")!!.id, "a")
        a.d.libraries.rename(a.d.libraries.imported("PL1")!!.id, "Yol")
        a.d.libraries.delete(a.d.libraries.imported("PL2")!!.id)
        a.d.syncBoth(); b.d.syncBoth()
        nextDay(); lib.lists["LM"] = listOf("c", "a", "b"); lib.lists["PL1"] = listOf("x", "z"); lib.lists["PL2"] = listOf("y", "y2")
        b.run(); a.d.syncBoth()
        for (p in listOf(a, b)) {
            assertEquals(listOf("c", "b"), p.songs("LM"))
            assertEquals("Yol", p.d.libraries.imported("PL1")!!.name)
            assertEquals(listOf("x", "z"), p.songs("PL1"))
            assertNull(p.songs("PL2"))
        }
    }

    @Test fun aListThatDidNotGrowIsReadOnePageOnly() {
        val lib = Library("LM" to listOf("a", "b", "c", "d", "e"))
        val p = Phone(lib); p.run(force = true)
        nextDay(); lib.asked.clear()
        p.run()
        assertEquals(listOf("library", "LM"), lib.asked)
        nextDay(); lib.asked.clear(); lib.lists["LM"] = listOf("a", "b", "c", "d", "e", "f")
        p.run()
        assertEquals(listOf("library", "LM", "LM+2", "LM+4"), lib.asked)
    }

    @Test fun youTubeTurningThePhoneAwayEndsItUntilTomorrow() {
        for (e in listOf(YtmTurnedAway("youtube: browse answered HTTP 429"), YtmUnauthorized("youtube: browse answered HTTP 403", 403))) {
            val lib = Library("LM" to (1..9).map { "s$it" }, "PL1" to listOf("x"))
            val p = Phone(lib, account = false)
            lib.fail = { if (it == "LM+4") e else null }
            p.run(force = true)
            assertEquals("no page after the refusal", "LM+4", lib.asked.last())
            assertEquals(p.day, p.stopped)
            lib.fail = { null }; lib.asked.clear()
            p.run(); assertTrue(lib.asked.isEmpty())
            p.day = "2026-12-24"; p.run()
            assertEquals((1..9).map { "s$it" }, p.songs("LM"))
            assertEquals(listOf("x"), p.songs("PL1"))
        }
    }

    @Test fun aProcessThatDiesInTheMiddleIsTakenUpWithNothingLostOrTwice() {
        val all = (1..30).map { "s$it" }
        val lib = Library("LM" to all)
        val disk = MemoryPersistence()
        val first = Phone(lib, persistence = disk)
        val there = CompletableDeferred<Unit>()
        lib.before = { if (it == "LM+14") { there.complete(Unit); CompletableDeferred<Unit>().await() } }
        first.import.signedIn()
        runBlocking { there.await() }
        first.import.reset() // the process is gone: 7 pages were in the list, 5 of them told to the server
        assertEquals(14, first.songs("LM")!!.size)
        assertEquals(10, server.seen["LM"]!!.size)
        assertEquals("not taken for a whole read", 0, server.counts["LM"])
        first.d.libraries.removeItem(first.d.libraries.imported("LM")!!.id, "s13")
        lib.before = {}
        val again = Phone(lib, persistence = disk)
        again.run() // the same device holds the lease still, and the sign-in's import has not ended
        assertEquals(all - "s13", again.songs("LM"))
        assertEquals(30, server.counts["LM"])
        assertTrue(server.importedToday)
    }

    @Test fun anOlderServerIsAskedAndLeftAlone() {
        server.older = true
        val lib = Library("LM" to listOf("a"))
        val p = Phone(lib)
        p.run(force = true)
        assertTrue(lib.asked.isEmpty())
        assertTrue(p.d.libraries.list().isEmpty())
        server.older = false
        p.run()
        assertEquals("the sign-in's import is still owed", listOf("a"), p.songs("LM"))
    }

    @Test fun withoutAnAccountItIsKeptOnThePhoneAndJoinsTheAccountLater() {
        val lib = Library("LM" to listOf("a", "b", "c"), "PL1" to listOf("x"))
        val p = Phone(lib, account = false)
        p.run(force = true)
        p.d.libraries.removeItem(p.d.libraries.imported("LM")!!.id, "b")
        lib.asked.clear(); p.run()
        assertTrue("once a day", lib.asked.isEmpty())
        p.day = "2026-12-24"; lib.lists["LM"] = listOf("n", "a", "b", "c"); p.run()
        assertEquals(listOf("n", "a", "c"), p.songs("LM"))
        assertEquals(0, server.requests)

        runBlocking { p.d.engine.setSyncUrl(server.url); p.d.engine.signIn(email, "pw"); p.d.engine.settled() }
        p.import.reset(); p.run()
        assertEquals(1, p.d.libraries.list().count { it.origin.providerId == "LM" })
        assertEquals(Ids.importedListId(email, "LM"), p.d.libraries.imported("LM")!!.serverId)
        assertTrue("what was seen here is the account's now", "b" in server.seen["LM"]!!)
        val other = Device(server, name = "other"); other.syncBoth()
        assertEquals(listOf("n", "a", "c"), other.libraries.imported("LM")!!.items.map { it.key })
    }

    @Test fun onePlaylistThatCannotBeReadDoesNotHoldTheOthersBack() {
        val lib = Library("LM" to listOf("a"), "PL1" to listOf("x"), "PL2" to listOf("y"))
        lib.fail = { if (it == "PL1") YtmException("youtube: browse answered HTTP 404") else null }
        val p = Phone(lib); p.run(force = true)
        assertNull(p.songs("PL1"))
        assertEquals(listOf("y"), p.songs("PL2"))
    }

    @Test fun theMixesAndTheImportNeverReadAtOnce() = runBlocking {
        val pacer = YtmPacer(1)
        var inside = 0; var most = 0
        val jobs = (1..6).map { launch(kotlinx.coroutines.Dispatchers.IO) { pacer.page { inside++; most = maxOf(most, inside); kotlinx.coroutines.delay(3); inside-- } } }
        jobs.forEach { it.join() }
        assertEquals(1, most)
    }
}

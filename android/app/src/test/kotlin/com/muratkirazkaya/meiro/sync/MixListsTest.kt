package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Meiro server that makes the Daylist, Haftalık Keşif and Yeni Çıkanlar Radarı too, as meiro-server 87b64c6's
 * handlers_mixes.go answers: asked with `tz`, it says where each of the four lists stands in `lists` (the three others
 * `waiting` until the Daily Mixes are ready, then opened with their own tasks); asked without, it answers as an older
 * server, with no `lists`. A lease hands out only the kinds it is told (`kinds`, or related, search and artist without
 * it), the Daily Mixes' tasks first. An answer's progress is of its task's own list. [newDaylist] opens the next time of
 * day's Daylist with fresh tasks.
 */
class FakeListServer : Dispatcher() {
    class Task(val id: String, val list: String, val kind: String, val arg: String, var state: String = "pending")

    val web = MockWebServer()
    val url: String get() = web.url("/").toString().trimEnd('/')
    val tasks = CopyOnWriteArrayList<Task>()
    val gets = CopyOnWriteArrayList<Pair<String?, String?>>() // day, tz
    val kinds = CopyOnWriteArrayList<String?>()
    val answered = CopyOnWriteArrayList<String>()
    var opened = false
    var daylistPeriod = "2026-12-17T17"
    private val others = listOf(MixListKind.DAYLIST, MixListKind.DISCOVER, MixListKind.RADAR)
    /** The tasks each list gets once the Daily Mixes are ready. */
    var listTasks: Map<String, List<Pair<String, String>>> = mapOf(
        MixListKind.DAYLIST to listOf("related" to "v1", "artist" to "UC1"),
        MixListKind.DISCOVER to listOf("search" to "q1"),
        MixListKind.RADAR to listOf("releases" to "UC2", "album" to "MPREb_1"),
    )

    fun start(vararg daily: Pair<String, String>): FakeListServer {
        daily.forEachIndexed { i, (k, a) -> tasks += Task("d$i", MixListKind.DAILY, k, a) }
        web.dispatcher = this; web.start(); return this
    }

    fun stop() = web.shutdown()

    /** The next time of day: the Daylist is made again, the other lists stay as they are. */
    fun newDaylist(period: String) {
        daylistPeriod = period
        tasks.removeAll { it.list == MixListKind.DAYLIST }
        listTasks.getValue(MixListKind.DAYLIST).forEachIndexed { i, (k, a) -> tasks += Task("daylist-$period-$i", MixListKind.DAYLIST, k, a) }
    }

    private fun of(list: String) = tasks.filter { it.list == list }
    private fun done(list: String) = of(list).count { it.state == "done" }
    private fun status(list: String) = when {
        list != MixListKind.DAILY && !opened -> "waiting"
        done(list) == of(list).size -> "ready"
        else -> "building"
    }
    private fun mixes(list: String) = when {
        status(list) != "ready" -> "[]"
        list == MixListKind.DAILY -> """[{"id":"m1","name":"Daily Mix 1","subtitle":"A, B ve C"}]"""
        else -> """[{"id":"$list-id","name":"$list","subtitle":"X ve Y"}]"""
    }
    private fun json(s: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(s)

    private fun open() {
        if (opened || status(MixListKind.DAILY) != "ready") return
        opened = true
        for (l in others) listTasks.getValue(l).forEachIndexed { i, (k, a) -> tasks += Task("$l-$i", l, k, a) }
    }

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path!!.substringBefore('?')
        val url = request.requestUrl!!
        return when {
            request.method == "GET" && path == "/api/v1/mixes" -> {
                val tz = url.queryParameter("tz")
                gets += url.queryParameter("day") to tz
                if (tz != null) open()
                val d = MixListKind.DAILY
                val top = """"day":"${url.queryParameter("day")}","status":"${status(d)}","stage":"seeds","done":${done(d)},"total":${of(d).size},"mixes":${mixes(d)}"""
                if (tz == null) return json("{$top}")
                val lists = (listOf(d) + others).joinToString(",") { l ->
                    val period = if (l == MixListKind.DAYLIST) daylistPeriod else "2026-12-17"
                    """{"list":"$l","period":"${if (status(l) == "waiting") "" else period}","status":"${status(l)}","stage":"","done":${done(l)},"total":${of(l).size},"mixes":${mixes(l)}}"""
                }
                json("{$top,\"lists\":[$lists]}")
            }
            request.method == "POST" && path == "/api/v1/mixes/tasks/lease" -> {
                val k = url.queryParameter("kinds")
                kinds += k
                val allowed = k?.split(",") ?: listOf("related", "search", "artist")
                val n = url.queryParameter("limit")!!.toInt()
                val order = listOf(MixListKind.DAILY) + others
                val out = tasks.filter { it.state == "pending" && it.kind in allowed }.sortedBy { order.indexOf(it.list) }.take(n)
                out.forEach { it.state = "leased" }
                json(out.joinToString(",", "[", "]") { """{"id":"${it.id}","kind":"${it.kind}","arg":"${it.arg}"}""" })
            }
            request.method == "POST" && path.startsWith("/api/v1/mixes/tasks/") -> {
                val t = tasks.firstOrNull { it.id == path.removePrefix("/api/v1/mixes/tasks/") } ?: return json("""{"error":"gorev bulunamadi"}""", 404)
                t.state = "done"
                answered += t.id
                json("""{"status":"${status(t.list)}","stage":"","done":${done(t.list)},"total":${of(t.list).size}}""")
            }
            else -> json("""{"error":"yok"}""", 404)
        }
    }
}

class MixListClientTest {
    private val servers = mutableListOf<FakeListServer>()
    @After fun tearDown() { servers.forEach { it.stop() } }

    @Test fun fetchMixesSendsTheTimeZoneAndReadsEveryList() = runBlocking {
        val s = FakeListServer().start("related" to "v0").also { servers += it }
        val c = MeiroClient(s.url, "TOKEN")
        val m = c.fetchMixes("2026-12-17", "America/New_York")
        assertEquals("2026-12-17" to "America/New_York", s.gets.single())
        assertEquals(listOf("daily", "daylist", "discover", "radar"), m.lists.map { it.list })
        assertEquals(listOf("building", "waiting", "waiting", "waiting"), m.lists.map { it.status })
        assertTrue(m.building())
        // Without a time zone it asks as an older phone did, and the answer has no lists.
        assertTrue(c.fetchMixes("2026-12-17").lists.isEmpty())
        assertEquals(null, s.gets.last().second)
    }

    @Test fun theLeaseNamesEveryKindThisPhoneCanFetch() = runBlocking {
        val s = FakeListServer().start("related" to "v0").also { servers += it }
        MeiroClient(s.url, "TOKEN").leaseMixTasks(2)
        assertEquals("related,search,artist,releases,album", s.kinds.single())
    }

    @Test fun buildingIsAnyListBeingMade() {
        val l = { st: String -> MixList(list = "radar", status = st) }
        assertFalse(Mixes(status = "ready", lists = listOf(l("ready"), l("waiting"))).building())
        assertTrue(Mixes(status = "ready", lists = listOf(l("ready"), l("building"))).building())
        assertTrue(Mixes(status = "building").building())
        assertFalse(Mixes(status = "ready").building())
    }

    @Test fun theTimeZoneIsTheRegionsNameOrTheFallback() {
        assertEquals("Europe/Istanbul", MixWorker.zoneName(ZoneId.of("Europe/Istanbul")))
        assertEquals("America/New_York", MixWorker.zoneName(ZoneId.of("America/New_York")))
        assertEquals("UTC", MixWorker.zoneName(ZoneId.of("UTC")))
        // A bare offset has no IANA name the server can read.
        assertEquals(MixWorker.FALLBACK_TZ, MixWorker.zoneName(ZoneOffset.ofHours(3)))
        assertEquals(MixWorker.FALLBACK_TZ, MixWorker.zoneName(ZoneId.of("GMT+03:00")))
    }

    @Test fun theProviderIdsAreTheServers() {
        assertEquals("daylist", MixListKind.providerId(MixListKind.DAYLIST))
        assertEquals("discover-weekly", MixListKind.providerId(MixListKind.DISCOVER))
        assertEquals("release-radar", MixListKind.providerId(MixListKind.RADAR))
        assertEquals("", MixListKind.providerId(MixListKind.DAILY))
    }
}

class MixListWorkerTest {
    private val servers = mutableListOf<FakeListServer>()
    @After fun tearDown() { servers.forEach { it.stop() } }

    private class Rig(s: FakeListServer, val tz: String = "Europe/Istanbul") {
        val pages = FakePages()
        var now = 1_000_000L
        var readies = 0
        val worker = MixWorker(
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            client = { MeiroClient(s.url, "TOKEN") },
            pages = pages, today = { "2026-12-17" }, tz = { tz }, pauseMs = 1500, sleep = {}, nowMs = { now },
            onReady = { readies++ },
        ).also { w -> w.setVisible(true) }
        fun run(): Boolean = worker.refresh("test").also { runBlocking { worker.settle() } }
        val state get() = worker.state.value
    }

    @Test fun theRunGoesOnUntilEveryListIsReadyAndFetchesTheNewKinds() {
        val s = FakeListServer().start("related" to "v0", "search" to "q0", "artist" to "UC0").also { servers += it }
        val r = Rig(s)
        assertTrue(r.run())
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals(listOf("ready", "ready", "ready", "ready"), r.state.lists.map { it.status })
        assertEquals("", r.state.error)
        // Every task of every list was answered: the Daily Mixes' first.
        assertEquals(listOf("d0", "d1", "d2"), s.answered.take(3))
        assertEquals(s.tasks.map { it.id }.toSet(), s.answered.toSet())
        // releases is the artist's page, album the album's.
        assertTrue("${r.pages.asked}", "artist:UC2" in r.pages.asked && "album:MPREb_1" in r.pages.asked)
        // Each ask names the time zone, every lease the kinds.
        assertTrue(s.gets.all { it.second == "Europe/Istanbul" })
        assertTrue(s.kinds.all { it == "related,search,artist,releases,album" })
        // The lists are read again after each batch of two: 3 + 5 tasks are 2 + 3 batches, after the first ask.
        assertTrue("${s.gets.size} asks", s.gets.size >= 1 + 2 + 3)
        // The sync is asked as the Daily Mixes turn ready while the other lists are made, and once at the end.
        assertTrue("${r.readies} pulls", r.readies >= 2)
    }

    @Test fun onceAllAreReadyItAsksAgainOnlyAfterHalfAnHourAndFollowsTheTimeOfDay() {
        val s = FakeListServer().start("related" to "v0").also { servers += it }
        val r = Rig(s)
        r.run()
        val asks = s.gets.size
        assertFalse("ready and asked just now", r.run())
        r.now += MixWorker.RECHECK_EVERY_MS - 1
        assertFalse(r.run())
        assertEquals(asks, s.gets.size)
        // Half an hour on, the next time of day has begun: a new Daylist is made, the others stay.
        s.newDaylist("2026-12-17T22")
        r.now += 1
        assertTrue(r.run())
        assertEquals(listOf("ready", "ready", "ready", "ready"), r.state.lists.map { it.status })
        assertEquals("2026-12-17T22", r.state.list(MixListKind.DAYLIST)?.period)
        assertTrue(s.answered.any { it.startsWith("daylist-2026-12-17T22") })
    }

    @Test fun anOlderServerWithoutListsIsDoneOnceReady() {
        val s = FakeListServer().start("related" to "v0").also { servers += it }
        // A phone that cannot name its zone asks without one: the server answers as an older one does.
        val r = Rig(s, tz = "")
        r.run()
        assertEquals(MixStatus.READY, r.state.status)
        assertTrue(r.state.lists.isEmpty())
        assertTrue(s.gets.all { it.second == null })
        r.now += MixWorker.RECHECK_EVERY_MS * 3
        assertFalse("no lists: nothing to follow", r.run())
        assertEquals(1, r.readies)
    }

    @Test fun aRadarAlbumTaskIsLeasedToThisPhone() = runBlocking {
        // The server leaves releases and album to phones that name them in the lease; this one does.
        val s = FakeListServer().start().also { servers += it }
        s.tasks += FakeListServer.Task("r1", MixListKind.RADAR, "album", "MPREb_9")
        val c = MeiroClient(s.url, "TOKEN")
        assertEquals(listOf(MixTask("r1", "album", "MPREb_9")), c.leaseMixTasks(2))
    }
}

package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream

/**
 * A Meiro server's mix endpoints as meiro-server's handlers_mixes.go answers them: the day's state, leases of the
 * pending tasks (each task once), answers read gunzipped and counted, ready once every task is closed. [code] can make
 * the server refuse the answer to a task, [down] makes every call a 503 and [ended] a 401.
 */
class FakeMixServer : Dispatcher() {
    class Task(val id: String, val kind: String, val arg: String, var state: String = "pending")
    class Answer(val id: String, val body: String, val gzip: Boolean)

    val web = MockWebServer()
    val url: String get() = web.url("/").toString().trimEnd('/')
    val tasks = mutableListOf<Task>()
    val answers = CopyOnWriteArrayList<Answer>()
    val leases = CopyOnWriteArrayList<String>()
    val days = CopyOnWriteArrayList<String>()
    val auth = CopyOnWriteArrayList<String?>()
    /** Leases that answer no task before the tasks are handed out (another device holds them). */
    var emptyLeases = 0
    /** Leased tasks no one answered are leased again once none waits (the real server's 60 s lease running out). */
    var leasesExpire = false
    var code: (Task) -> Int = { 0 }
    var down = false
    var ended = false
    var mixes = """[{"id":"m1","name":"Daily Mix 1","subtitle":"A, B ve C"},{"id":"m2","name":"Daily Mix 2","subtitle":"D ve E"}]"""
    var failed = false

    fun start(vararg t: Triple<String, String, String>): FakeMixServer {
        t.forEach { tasks += Task(it.first, it.second, it.third) }
        web.dispatcher = this; web.start(); return this
    }

    fun stop() = web.shutdown()

    private fun done() = tasks.count { it.state == "done" || it.state == "failed" }
    private fun status() = when { failed -> "failed"; done() == tasks.size -> "ready"; else -> "building" }
    private fun json(s: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(s)

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        auth += request.getHeader("Authorization")
        if (ended) return json("""{"error":"oturum gecersiz"}""", 401)
        if (down) return json("""{"error":"sunucu hatasi"}""", 503)
        val path = request.path!!.substringBefore('?')
        val url = request.requestUrl!!
        return when {
            request.method == "GET" && path == "/api/v1/mixes" -> {
                days += url.queryParameter("day")
                val s = status()
                json("""{"day":"${url.queryParameter("day")}","status":"$s","stage":"seeds","done":${done()},"total":${tasks.size},"mixes":${if (s == "ready") mixes else "[]"}}""")
            }
            request.method == "POST" && path == "/api/v1/mixes/tasks/lease" -> {
                leases += url.queryParameter("limit")
                if (emptyLeases > 0) { emptyLeases--; return json("[]") }
                val n = url.queryParameter("limit")!!.toInt()
                val out = tasks.filter { it.state == "pending" }.ifEmpty { if (leasesExpire) tasks.filter { it.state == "leased" } else emptyList() }.take(n)
                out.forEach { it.state = "leased" }
                json(out.joinToString(",", "[", "]") { """{"id":"${it.id}","kind":"${it.kind}","arg":"${it.arg}"}""" })
            }
            request.method == "POST" && path.startsWith("/api/v1/mixes/tasks/") -> {
                val t = tasks.firstOrNull { it.id == path.removePrefix("/api/v1/mixes/tasks/") } ?: return json("""{"error":"gorev bulunamadi"}""", 404)
                val gz = request.getHeader("Content-Encoding") == "gzip"
                val raw = request.body.readByteArray()
                val body = if (gz) GZIPInputStream(raw.inputStream()).readBytes().decodeToString() else raw.decodeToString()
                answers += Answer(t.id, body, gz)
                val forced = code(t)
                t.state = if (body.startsWith("{\"error\"")) "failed" else "done"
                if (forced != 0) return json("""{"error":"yanit okunamadi"}""", forced)
                json("""{"status":"${status()}","stage":"seeds","done":${done()},"total":${tasks.size}}""")
            }
            else -> json("""{"error":"yok"}""", 404)
        }
    }
}

/** YouTube Music pages made up from the task: "related:<id>", "search:<q>", "artist:<id>", "album:<id>"; [fail] makes some throw. */
class FakePages(var error: () -> IOException = { IOException("youtube: browse answered HTTP 500") }, var fail: (String) -> Boolean = { false }) : MixPages {
    val asked = CopyOnWriteArrayList<String>()
    private fun page(s: String): String { asked += s; if (fail(s)) throw error(); return """{"page":"$s"}""" }
    override suspend fun related(videoId: String) = page("related:$videoId")
    override suspend fun search(query: String) = page("search:$query")
    override suspend fun artist(browseId: String) = page("artist:$browseId")
    override suspend fun album(browseId: String) = page("album:$browseId")
}

class MixClientTest {
    private val servers = mutableListOf<FakeMixServer>()
    @After fun tearDown() { servers.forEach { it.stop() } }
    private fun server(vararg t: Triple<String, String, String>) = FakeMixServer().start(*t).also { servers += it }

    @Test fun fetchMixesSendsTheLocalDayAndReadsTheState() = runBlocking {
        val s = server(Triple("t1", "related", "v1"))
        val m = MeiroClient(s.url, "TOKEN").fetchMixes("2026-12-17")
        assertEquals(listOf("2026-12-17"), s.days)
        assertEquals("Bearer TOKEN", s.auth.single())
        assertEquals(MixStatus.BUILDING, m.status)
        assertEquals(0 to 1, m.done to m.total)
        assertTrue(m.mixes.isEmpty())
    }

    @Test fun leaseAsksForTheLimitAndGetsEachTaskOnce() = runBlocking {
        val s = server(Triple("t1", "related", "v1"), Triple("t2", "search", "a b"), Triple("t3", "artist", "UC1"))
        val c = MeiroClient(s.url, "TOKEN")
        assertEquals(listOf(MixTask("t1", "related", "v1"), MixTask("t2", "search", "a b")), c.leaseMixTasks(2))
        assertEquals(listOf(MixTask("t3", "artist", "UC1")), c.leaseMixTasks(2))
        assertEquals(emptyList<MixTask>(), c.leaseMixTasks(2))
        assertEquals(listOf("2", "2", "2"), s.leases)
    }

    @Test fun anAnswerGoesGzippedAsItCameAndAFailureAsAnError() = runBlocking {
        val s = server(Triple("t1", "related", "v1"), Triple("t2", "search", "q"))
        val c = MeiroClient(s.url, "TOKEN")
        val raw = """{"contents":{"x":"ğüşıöç ${"y".repeat(5000)}"}}"""
        val p = c.answerMixTask("t1", raw.toByteArray())
        assertEquals(MixProgress("building", "seeds", 1, 2), p)
        assertTrue(s.answers[0].gzip)
        assertEquals(raw, s.answers[0].body)
        val f = c.failMixTask("t2", "youtube: browse answered HTTP 500")
        assertEquals(MixStatus.READY, f.status)
        assertFalse(s.answers[1].gzip)
        assertEquals("""{"error":"youtube: browse answered HTTP 500"}""", s.answers[1].body)
        val ready = c.fetchMixes("2026-12-17")
        assertEquals(listOf(Mix("m1", "Daily Mix 1", "A, B ve C"), Mix("m2", "Daily Mix 2", "D ve E")), ready.mixes)
    }

    @Test fun aRefusalIsAnApiExceptionWithItsStatus() = runBlocking {
        val s = server(Triple("t1", "related", "v1"))
        s.code = { 422 }
        val e = runCatching { MeiroClient(s.url, "TOKEN").answerMixTask("t1", "{}".toByteArray()) }.exceptionOrNull()
        assertTrue("$e", e is ApiException && e.status == 422 && e.serverMessage == "yanit okunamadi")
    }
}

class MixWorkerTest {
    private val servers = mutableListOf<FakeMixServer>()
    @After fun tearDown() { servers.forEach { it.stop() } }
    private fun server(vararg t: Triple<String, String, String>) = FakeMixServer().start(*t).also { servers += it }
    private fun tasks(n: Int) = (1..n).map { i -> Triple("t$i", listOf("related", "search", "artist")[i % 3], "a$i") }.toTypedArray()

    private class Rig(s: FakeMixServer, val pages: FakePages = FakePages(), var day: String = "2026-12-17", var session: Boolean = true) {
        val slept = CopyOnWriteArrayList<Long>()
        var now = 1_000_000L
        var readies = 0
        val ended = CopyOnWriteArrayList<Throwable>()
        var stopped = ""
        val worker = MixWorker(
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            client = { if (session) MeiroClient(s.url, "TOKEN") else null },
            pages = pages, today = { day }, pauseMs = 1500, sleep = { slept += it }, nowMs = { now },
            onReady = { readies++ }, onSessionEnded = { ended += it },
            stoppedOn = { stopped }, stop = { stopped = it },
        ).also { w -> w.setVisible(true) }
        fun run(reason: String = "test"): Boolean = worker.refresh(reason).also { runBlocking { worker.settle() } }
        val state get() = worker.state.value
    }

    @Test fun leasesTwoAtATimePausesBeforeEachPageAndAnswersUntilReady() {
        val s = server(*tasks(5))
        val r = Rig(s)
        val counts = CopyOnWriteArrayList<Int>()
        val watch = CoroutineScope(Dispatchers.IO).launchWatching(r.worker) { counts += it.done }
        assertTrue(r.run())
        watch.cancel()
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals(5 to 5, r.state.done to r.state.total)
        assertEquals(listOf("Daily Mix 1", "Daily Mix 2"), r.state.mixes.map { it.name })
        assertEquals("", r.state.error)
        assertEquals(1, r.readies)
        // Two at a time: three leases for five tasks, every one asking for two.
        assertEquals(listOf("2", "2", "2"), s.leases)
        // Each task's page, as the pages gave it, gzipped, in the order leased.
        assertEquals((1..5).map { "t$it" }, s.answers.map { it.id })
        assertTrue(s.answers.all { it.gzip })
        assertEquals(r.pages.asked.map { """{"page":"$it"}""" }, s.answers.map { it.body })
        assertEquals(listOf("search:a1", "artist:a2", "related:a3", "search:a4", "artist:a5"), r.pages.asked)
        // The app's pause before every page, and no other wait.
        assertEquals(List(5) { 1500L }, r.slept)
        assertTrue("the count only goes up: $counts", counts.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(s.auth.all { it == "Bearer TOKEN" })
    }

    @Test fun noFreeTaskWaitsAndAsksAgain() {
        val s = server(*tasks(1)).also { it.emptyLeases = 2 }
        val r = Rig(s)
        assertTrue(r.run())
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals(listOf(MixWorker.POLL_EVERY_MS, MixWorker.POLL_EVERY_MS, 1500L), r.slept)
        assertEquals(4, s.days.size) // the first ask, one after each empty lease, and the mixes once ready
    }

    @Test fun anAnswerTheServerTurnsDownDoesNotStopTheRun() {
        val s = server(*tasks(3)).also { srv -> srv.code = { if (it.id == "t2") 422 else 0 } }
        val r = Rig(s)
        r.run()
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals(3, s.answers.size)
        assertEquals("", r.state.error)
    }

    @Test fun aFailedPageIsToldToTheServerAndOneSuccessResetsTheCount() {
        var n = 0
        val s = server(*tasks(5))
        val r = Rig(s, FakePages { n++ % 2 == 0 }) // fail, ok, fail, ok, fail: never three in a row
        r.run()
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals(listOf(true, false, true, false, true), s.answers.map { it.body.startsWith("{\"error\"") })
        assertEquals("""{"error":"youtube: browse answered HTTP 500"}""", s.answers[0].body)
    }

    @Test fun threeFailedPagesInARowStopTheRunInTurkishAndItIsTakenUpLater() {
        // The task leased beside the third failure is never answered: the server leases it again later.
        val s = server(*tasks(6)).also { it.leasesExpire = true }
        val pages = FakePages { true }
        val r = Rig(s, pages)
        r.run()
        assertEquals(3, pages.asked.size)
        assertEquals(MixStatus.BUILDING, r.state.status)
        assertEquals("YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek.", r.state.error)
        assertEquals(r.now + MixWorker.RETRY_AFTER_MS, r.state.retryAtMs)
        assertEquals(0, r.readies)
        // Not again before the wait is over.
        assertFalse(r.run())
        r.now += MixWorker.RETRY_AFTER_MS
        pages.fail = { false }
        assertTrue(r.run())
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals("", r.state.error)
    }

    @Test fun youTubeTurningThePhoneAwayStopsTheMixesForTheDay() {
        val s = server(*tasks(6)).also { it.leasesExpire = true }
        val pages = FakePages(error = { com.muratkirazkaya.meiro.youtube.YtmTurnedAway("youtube: browse answered HTTP 429") }) { true }
        val r = Rig(s, pages)
        r.run()
        assertEquals("one refusal is enough", 1, pages.asked.size)
        assertEquals("YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek.", r.state.error)
        assertEquals(r.day, r.stopped)
        // Later that day the server is asked, YouTube is not, even after a restart.
        pages.fail = { false }
        r.now += MixWorker.RETRY_AFTER_MS
        assertTrue(r.run())
        r.worker.reset()
        assertTrue(r.run())
        assertEquals(1, pages.asked.size)
        assertEquals("YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek.", r.state.error)
        // The next day the run goes on.
        r.day = "2026-12-18"
        r.now += MixWorker.RETRY_AFTER_MS
        assertTrue(r.run())
        assertEquals(MixStatus.READY, r.state.status)
        assertEquals("", r.state.error)
    }

    @Test fun aServerOutOfReachStopsTheRunWithItsOwnLine() {
        val s = server(*tasks(2)).also { it.down = true }
        val r = Rig(s)
        r.run()
        assertEquals("Sunucuya ulaşılamadı, biraz sonra yeniden denenecek.", r.state.error)
        assertTrue(r.state.retryAtMs > r.now)
    }

    @Test fun theServersOwnFailureSaysTheMixesCouldNotBeMade() {
        val s = server(*tasks(1)).also { it.failed = true }
        val r = Rig(s)
        r.run()
        assertEquals(MixStatus.FAILED, r.state.status)
        assertEquals(MixWorker.FAILED_MESSAGE, r.state.error)
        assertFalse(r.run())
    }

    @Test fun anEndedSessionIsHandedToTheEngineAndForgotten() {
        val s = server(*tasks(2)).also { it.ended = true }
        val r = Rig(s)
        r.run()
        assertEquals(1, r.ended.size)
        assertTrue(sessionEnded(r.ended.single()))
        assertEquals(MixState(), r.state)
    }

    @Test fun oneWorkerNoSessionNotWhileHiddenAndNotOnceReady() {
        val s = server(*tasks(2))
        val r = Rig(s)
        r.session = false
        assertFalse(r.worker.refresh("no session"))
        r.session = true
        r.worker.setVisible(false)
        assertFalse(r.worker.refresh("hidden"))
        r.worker.setVisible(true)
        // A page that never comes back keeps the first run busy: a second does not start beside it.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : MixPages {
            override suspend fun related(videoId: String): String { gate.await(); return "{}" }
            override suspend fun search(query: String): String { gate.await(); return "{}" }
            override suspend fun artist(browseId: String): String { gate.await(); return "{}" }
            override suspend fun album(browseId: String): String { gate.await(); return "{}" }
        }
        s.leasesExpire = true
        val w = MixWorker(CoroutineScope(SupervisorJob() + Dispatchers.IO), { MeiroClient(s.url, "TOKEN") }, slow, { "2026-12-17" }, 0).also { it.setVisible(true) }
        assertTrue(w.refresh("first"))
        assertFalse(w.refresh("second"))
        assertTrue(w.busy)
        // The app leaves the screen: the run stops at once, with no error, and is taken up when it is back.
        w.setVisible(false)
        runBlocking { w.settle() }
        assertFalse(w.busy)
        assertEquals("", w.state.value.error)
        gate.complete(Unit)
        w.setVisible(true)
        assertTrue(w.refresh("back"))
        runBlocking { w.settle() }
        assertEquals(MixStatus.READY, w.state.value.status)
        assertFalse(w.refresh("ready"))
    }

    /** The app leaves the screen while music plays: the run goes on, survives a short pause and ends a while after the music. */
    @Test fun musicKeepsTheRunGoingWithTheAppOffTheScreen() = kotlinx.coroutines.test.runTest {
        val s = server(*tasks(2)).also { it.leasesExpire = true }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : MixPages {
            override suspend fun related(videoId: String): String { gate.await(); return "{}" }
            override suspend fun search(query: String): String { gate.await(); return "{}" }
            override suspend fun artist(browseId: String): String { gate.await(); return "{}" }
            override suspend fun album(browseId: String): String { gate.await(); return "{}" }
        }
        val w = MixWorker(CoroutineScope(SupervisorJob() + Dispatchers.IO), { MeiroClient(s.url, "TOKEN") }, slow, { "2026-12-17" }, 0)
        val music = kotlinx.coroutines.flow.MutableStateFlow(false)
        backgroundScope.launch { w.followPlayback(music) }
        fun after(ms: Long) { testScheduler.advanceTimeBy(ms); testScheduler.runCurrent() }
        after(1); assertFalse(w.busy)
        // Playing with the app not on the screen starts a run by itself, and leaving the screen does not end it.
        music.value = true; after(1); assertTrue(w.busy)
        w.setVisible(true); w.setVisible(false); assertTrue(w.busy)
        music.value = false; after(MixWorker.PAUSE_GRACE_MS - 1_000); assertTrue("a short pause", w.busy)
        music.value = true; after(MixWorker.PAUSE_GRACE_MS * 2); assertTrue("the music went on", w.busy)
        music.value = false; after(MixWorker.PAUSE_GRACE_MS + 1)
        w.settle(); assertFalse("the music ended", w.busy); assertFalse(w.refresh("hidden"))
        // The music ending does not stop a run the listener can see.
        w.setVisible(true); assertTrue(w.refresh("home"))
        music.value = true; after(1); music.value = false; after(MixWorker.PAUSE_GRACE_MS + 1)
        assertTrue(w.busy)
        gate.complete(Unit); w.settle()
        assertEquals(MixStatus.READY, w.state.value.status)
    }

    @Test fun aNewDayAsksAgain() {
        val s = server(*tasks(1))
        val r = Rig(s)
        r.run()
        assertEquals(MixStatus.READY, r.state.status)
        assertFalse(r.run())
        r.day = "2026-12-18"
        assertTrue(r.run())
        assertEquals("2026-12-18", r.state.day)
        assertEquals(listOf("2026-12-17", "2026-12-17", "2026-12-18"), s.days)
    }

    @Test fun messagesAreTurkish() {
        assertEquals("YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek.", MixWorker.message(MixYouTubeException()))
        assertEquals("Sunucuya ulaşılamadı, biraz sonra yeniden denenecek.", MixWorker.message(IOException("x")))
        assertEquals("Sunucuya ulaşılamadı, biraz sonra yeniden denenecek.", MixWorker.message(ApiException(502, "")))
        assertEquals("Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek.", MixWorker.message(ApiException(400, "x")))
        assertEquals("Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek.", MixWorker.message(MixTimeoutException(30)))
    }
}

/** Collects every state [w] passes through until cancelled. */
private fun CoroutineScope.launchWatching(w: MixWorker, each: (MixState) -> Unit) = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
    w.state.collect { each(it) }
}

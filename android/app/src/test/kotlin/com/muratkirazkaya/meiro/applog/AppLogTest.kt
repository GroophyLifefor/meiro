package com.muratkirazkaya.meiro.applog

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class AppLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun secretsAreTakenOut() {
        val cases = listOf(
            "Cookie: SID=abc; HSID=def" to "Cookie: <redacted>",
            "set-cookie: LOGIN_INFO=xyz" to "set-cookie: <redacted>",
            "Authorization: Bearer abc.def" to "Authorization: <redacted>",
            "Proxy-Authorization=Basic Zm9v next" to "Proxy-Authorization=<redacted>",
            "jar has __Secure-3PSID=g.a000x; and SAPISID=qwe/12 end" to "jar has __Secure-3PSID=<redacted>; and SAPISID=<redacted> end",
            "__Secure-1PSIDTS=sidts-Cj x" to "__Secure-1PSIDTS=<redacted> x",
            "sent Bearer eyJhbGci.x-y_z now" to "sent Bearer <redacted> now",
            "SAPISIDHASH 1700_abcdef x" to "SAPISIDHASH <redacted> x",
            "access_token=abc&x=1" to "access_token=<redacted>&x=1",
            "password: hunter2, api-key = K9" to "password: <redacted>, api-key = <redacted>",
            "GET https://rr3---sn-x.googlevideo.com/videoplayback?expire=1&ip=1.2.3.4&sig=AJ failed" to "GET https://rr3---sn-x.googlevideo.com/<redacted> failed",
            "https://manifest.googlevideo.com/api/manifest/hls/expire/17/ip/1.2.3.4/sig/AB" to "https://manifest.googlevideo.com/<redacted>",
            "sign-in: server=https://x.test email=ada.l+m@example.co.uk" to "sign-in: server=https://x.test email=<redacted>",
            "u=ada%40example.com" to "u=<redacted>",
            "ömer@örnek.com.tr yok" to "<redacted> yok",
            "u=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback%3Fsig%3DA" to "u=https%3A%2F%2Frr1.googlevideo.com%2F<redacted>",
            "https://cf-media.sndcdn.com/a.128.mp3?Policy=x&Signature=y" to "https://cf-media.sndcdn.com/<redacted>",
        )
        for ((line, want) in cases) assertEquals(want, Redact.line(line))
        val json = Redact.line("""{"token":"abc def","password": "hunter2","ok":1}""")
        assertFalse(json, json.contains("abc") || json.contains("def") || json.contains("hunter2")); assertTrue(json, json.contains("\"ok\":1"))
    }

    @Test fun ordinaryLinesStayAsTheyAre() {
        for (l in listOf("resolve: ytm:dQw4w9WgXcQ in 812 ms", "sync: 3 pushed, next 120", "play: \"Şarkı @ Konser\" by Sanatçı", "https://music.youtube.com/watch?v=abc", "at a.b.C\$D.run(X.kt:12)", "tokens left"))
            assertEquals(l, Redact.line(l))
    }

    @Test fun itStartsOverAtTheCapAndKeepsThreeOlderOnes() {
        val f = LogFile(tmp.root, maxBytes = 200, keep = 3) { "HEAD" }
        for (i in 1..60) f.append("line %02d ".format(i) + "x".repeat(40))
        assertEquals(setOf("meiro.log", "meiro.log.1", "meiro.log.2", "meiro.log.3"), tmp.root.list()!!.toSet())
        for (x in tmp.root.listFiles()!!) { assertTrue("${x.name} ${x.length()}", x.length() <= 200); assertTrue(x.readText().startsWith("HEAD\n")) }
        val numbers = Regex("line (\\d+)").findAll(String(f.readAll()!!)).map { it.groupValues[1].toInt() }.toList()
        assertEquals("the oldest first, the newest kept", (numbers.first()..60).toList(), numbers)
    }

    @Test fun everyStartOfTheAppWritesItsHeader() {
        LogFile(tmp.root) { "HEAD 1" }.apply { start(); append("a") }
        LogFile(tmp.root) { "HEAD 2" }.apply { start(); append("b") }
        assertEquals("HEAD 1\na\nHEAD 2\nb\n", File(tmp.root, "meiro.log").readText())
    }

    @Test fun aFolderThatCannotBeWrittenTakesNothingDown() {
        val f = LogFile(File(tmp.newFile("file"), "logs")) { "HEAD" }
        f.start(); f.append("x")
        assertNull(f.readAll())
    }

    @Test fun manyThreadsLoseNoLineAndTheCallerIsNotTheWriter() {
        val log = AppLogger(LogFile(tmp.root) { "HEAD" })
        (1..8).map { t -> thread { repeat(200) { log.log('I', "t$t", "n$it password=x") } } }.forEach { it.join() }
        val lines = String(log.readAll()!!).trim().lines()
        assertEquals(1 + 8 * 200, lines.size)
        for (t in 1..8) assertEquals((0 until 200).toList(), lines.filter { " t$t: " in it }.map { it.substringAfter(": n").substringBefore(' ').toInt() })
        assertTrue(lines[1], Regex("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3} I t\\d: n\\d+ password=<redacted>").matches(lines[1]))
    }

    /** The disk stands still (its lock is held): callers go on at once, what does not fit is counted. */
    @Test fun aStuckDiskNeverHoldsTheCaller() {
        val file = LogFile(tmp.root) { "HEAD" }
        val log = AppLogger(file, queueSize = 10); log.flush()
        val held = CountDownLatch(1); val go = CountDownLatch(1)
        val t = thread { synchronized(file) { held.countDown(); go.await() } }
        held.await()
        val before = System.nanoTime()
        repeat(1000) { log.log('I', "t", "n$it") }
        val ms = (System.nanoTime() - before) / 1_000_000
        go.countDown(); t.join()
        assertTrue("$ms ms", ms < 1000)
        log.flush(); log.log('I', "t", "after")
        val text = String(log.readAll()!!)
        assertTrue(text, text.contains("lines were dropped")); assertTrue(text.contains("t: after"))
    }

    @Test fun aCrashIsWrittenWithItsStackBeforeTheHandlerThatWasThere() {
        val old = Thread.getDefaultUncaughtExceptionHandler()
        try {
            val file = LogFile(tmp.root) { "HEAD" }
            var seen: Pair<Throwable, String>? = null
            Thread.setDefaultUncaughtExceptionHandler { _, e -> seen = e to File(tmp.root, "meiro.log").readText() }
            val log = AppLogger(file).also { it.recordCrashes() }
            log.log('I', "t", "the line before")
            val boom = IllegalStateException("boom token=abc", RuntimeException("the cause"))
            thread(name = "worker") { throw boom }.join()
            val (e, text) = seen!!
            assertSame(boom, e)
            assertTrue(text, text.contains("the line before") && text.contains("E crash: uncaught exception in worker"))
            assertTrue(text, text.contains("IllegalStateException: boom token=<redacted>") && text.contains("at com.muratkirazkaya.meiro.applog.AppLogTest") && text.contains("Caused by: java.lang.RuntimeException: the cause"))
        } finally { Thread.setDefaultUncaughtExceptionHandler(old) }
    }
}

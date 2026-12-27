package com.muratkirazkaya.meiro.sync

import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Contract section 3 (the version check) and the sign-in answers of section 1. */
class AppUpdateTest {
    /** The phone's storage of the check, which outlives the process. */
    private class Disk { var kept: AppVersions? = null; var closedOn = "" }

    private var day = "2026-12-23"
    private var now = 1_000L
    private fun check(disk: Disk, installed: String = "0.2.0", ask: suspend () -> AppVersions) = UpdateCheck(
        installed, ask, { disk.kept }, { disk.kept = it }, { disk.closedOn }, { disk.closedOn = it }, { day }, { now },
    )
    private val offline: suspend () -> AppVersions = { throw IOException("no network") }

    @Test fun versionsAreComparedAsNumbersPartByPart() {
        assertTrue(Versions.older("0.2.0", "0.10.0")) // not as text
        assertTrue(Versions.older("0.2.9", "0.2.10"))
        assertTrue(Versions.older("0.9.9", "1.0.0"))
        assertFalse(Versions.older("0.2.0", "0.2.0"))
        assertFalse(Versions.older("1.0.0", "0.9.9"))
        for (bad in listOf("", "0.3", "0.3.0.1", "v0.3.0", "0.3.x", "0..3", "-1.0.0", "99999999999999999999.0.0")) {
            assertFalse("\"$bad\" blocked", Versions.older("0.2.0", bad))
            assertFalse("installed \"$bad\" blocked", Versions.older(bad, "9.9.9"))
        }
        assertEquals(UpdateNeed.Hard, Versions.need("0.2.0", AppVersions("0.4.0", "0.3.0")))
        assertEquals(UpdateNeed.Soft, Versions.need("0.2.0", AppVersions("0.3.0", "")))
        assertEquals(UpdateNeed.None, Versions.need("0.2.0", AppVersions("0.2.0", "")))
    }

    @Test fun theNoticeClosesForTheDayAndComesBackTheNext() = runBlocking {
        val disk = Disk()
        val a = check(disk) { AppVersions("0.3.0", "") }
        assertEquals("nothing before the answer", UpdateNeed.None, a.need.value)
        a.refresh(); assertEquals(UpdateNeed.Soft, a.need.value)
        a.dismiss(); assertEquals(UpdateNeed.None, a.need.value)
        val sameDay = check(disk) { AppVersions("0.3.0", "") }
        sameDay.refresh(); assertEquals(UpdateNeed.None, sameDay.need.value)
        day = "2026-12-24"
        val next = check(disk) { AppVersions("0.3.0", "") }
        next.refresh(); assertEquals(UpdateNeed.Soft, next.need.value)
    }

    @Test fun aBlockHoldsOfflineOnlyForAVersionStillOlder() = runBlocking {
        val disk = Disk()
        val a = check(disk) { AppVersions("", "0.3.0") }
        a.refresh(); assertEquals(UpdateNeed.Hard, a.need.value)
        a.dismiss(); assertEquals("a block cannot be closed", UpdateNeed.Hard, a.need.value)
        val again = check(disk, ask = offline)
        assertEquals("blocked from the first frame", UpdateNeed.Hard, again.need.value)
        again.refresh(); assertEquals(UpdateNeed.Hard, again.need.value)
        // The new version is installed and starts offline: the kept answer no longer blocks it.
        val updated = check(disk, installed = "0.3.0", ask = offline)
        updated.refresh(); assertEquals(UpdateNeed.None, updated.need.value)
        // The server let the old version in again.
        val lifted = check(disk) { AppVersions("", "") }
        assertEquals(UpdateNeed.Hard, lifted.need.value)
        lifted.refresh(); assertEquals(UpdateNeed.None, lifted.need.value)
    }

    @Test fun noAnswerLocksNobody() = runBlocking {
        for (ask in listOf(offline, { throw ApiException(404, "") }, { throw ApiException(500, "") }, { AppVersions("abc", "newest") })) {
            val disk = Disk()
            val c = check(disk, ask = ask)
            c.refresh(); assertEquals(UpdateNeed.None, c.need.value)
        }
        // A soft version kept from before shows nothing until the server is asked.
        val c = check(Disk().also { it.kept = AppVersions("0.3.0", "") }, ask = offline)
        c.refresh(); assertEquals(UpdateNeed.None, c.need.value)
    }

    @Test fun anAnsweredCheckIsNotRepeatedWithinTheHourAndAFailedOneIs() = runBlocking {
        var asked = 0; var up = false
        val c = check(Disk()) { asked++; if (up) AppVersions() else throw IOException("down") }
        c.refresh(); up = true; c.refresh(); assertEquals(2, asked)
        c.refresh(); assertEquals(2, asked)
        now += UpdateCheck.EVERY_MS
        c.refresh(); assertEquals(3, asked)
    }

    /** Android refuses a network read on the main thread, and the body can come after the headers. */
    @Test fun theAnswerIsReadOffTheCallersThread() {
        val web = MockWebServer(); web.start()
        try {
            web.enqueue(MockResponse().setBody("""{"soft":"0.3.0","hard":""}"""))
            var reader: Thread? = null
            val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                val r = chain.proceed(chain.request())
                val source = object : okio.ForwardingSource(r.body.source()) {
                    override fun read(sink: okio.Buffer, byteCount: Long): Long { reader = Thread.currentThread(); return super.read(sink, byteCount) }
                }
                r.newBuilder().body(source.buffer().asResponseBody(r.body.contentType(), r.body.contentLength())).build()
            }.build()
            val caller = Thread.currentThread()
            runBlocking { MeiroClient(web.url("/").toString(), "", http).appVersions() }
            org.junit.Assert.assertNotNull(reader)
            org.junit.Assert.assertNotSame(caller, reader)
        } finally { web.shutdown() }
    }

    @Test fun theServerIsAskedWithoutAnAccount() = runBlocking {
        val web = MockWebServer(); web.start()
        try {
            web.enqueue(MockResponse().setBody("""{"soft":"0.3.0","hard":""}"""))
            assertEquals(AppVersions("0.3.0", ""), MeiroClient(web.url("/").toString()).appVersions())
            val r = web.takeRequest()
            assertEquals("GET /api/v1/app-version?platform=android", "${r.method} ${r.path}")
            assertNull(r.getHeader("Authorization"))
        } finally { web.shutdown() }
    }

    @Test fun aSignInSaysWhyItWasRefused() = runBlocking {
        for ((status, text) in listOf(
            401 to "E-posta ya da şifre yanlış", 403 to "Hesabın devre dışı. Murat'tan iste.", 429 to "Çok fazla deneme. Biraz sonra yeniden dene.",
        )) {
            val web = MockWebServer(); web.start()
            try {
                web.enqueue(MockResponse().setResponseCode(status).setHeader("Retry-After", "60").setBody("""{"error":"x"}"""))
                val d = Device(signedIn = false, url = web.url("/").toString())
                d.engine.setSyncUrl(web.url("/").toString())
                d.engine.signIn("me@example.com", "secret")
                assertEquals(text, d.engine.lastError)
                assertFalse("a refused sign in is not an ended session", d.engine.expired)
                assertEquals("", d.engine.token)
            } finally { web.shutdown() }
        }
    }
}

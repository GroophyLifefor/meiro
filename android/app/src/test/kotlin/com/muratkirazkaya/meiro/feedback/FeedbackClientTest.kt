package com.muratkirazkaya.meiro.feedback

import com.muratkirazkaya.meiro.sync.ApiException
import com.muratkirazkaya.meiro.sync.FeedbackPost
import com.muratkirazkaya.meiro.sync.MeiroClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

/** `POST /api/v1/feedback` as docs/api-feedback.md (meiro-server) wants it. */
class FeedbackClientTest {
    @get:Rule val tmp = TemporaryFolder()
    private val web = MockWebServer().apply { start() }
    @After fun tearDown() = web.shutdown()

    private class Part(val headers: String, val body: ByteArray) {
        val name = Regex("name=\"([^\"]*)\"").find(headers)!!.groupValues[1]
        val text get() = String(body)
    }

    private fun parts(r: RecordedRequest): List<Part> {
        val boundary = r.getHeader("Content-Type")!!.substringAfter("boundary=")
        // Latin-1 keeps every byte as one character.
        return r.body.readString(Charsets.ISO_8859_1).split("--$boundary").drop(1).dropLast(1).map {
            val (h, b) = it.removePrefix("\r\n").removeSuffix("\r\n").split("\r\n\r\n", limit = 2); Part(h, b.toByteArray(Charsets.ISO_8859_1))
        }
    }

    private fun post(images: Int = 0, logs: ByteArray? = null) = FeedbackPost(
        "3f0e8a52-0000-4000-8000-000000000001", "Şarkı sona gidiyor", "0.3.0", "Pixel 9", "Android 16",
        (1..images).map { i -> tmp.newFile("i$i.jpg").apply { writeBytes(byteArrayOf(-1, -40, i.toByte())) } }, logs,
    )
    private fun client() = MeiroClient(web.url("/").toString(), "TOKEN")

    @Test fun everyPartGoesAsTheContractNamesIt() = runBlocking {
        web.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"x"}"""))
        val log = "one\ntwo\n".toByteArray()
        client().sendFeedback(post(3, LogPack.pack(log)))
        val r = web.takeRequest()
        assertEquals("POST /api/v1/feedback", "${r.method} ${r.path}"); assertEquals("Bearer TOKEN", r.getHeader("Authorization"))
        assertTrue(r.getHeader("Content-Type")!!.startsWith("multipart/form-data;"))
        val p = parts(r)
        assertEquals(listOf("id", "text", "platform", "app_version", "device", "os", "image", "image", "image", "logs"), p.map { it.name })
        assertEquals(listOf("3f0e8a52-0000-4000-8000-000000000001", "Şarkı sona gidiyor", "android", "0.3.0", "Pixel 9", "Android 16"), p.take(6).map { it.text })
        val images = p.filter { it.name == "image" }
        assertEquals(listOf<Byte>(1, 2, 3), images.map { it.body[2] })
        assertTrue(images.all { "Content-Type: image/jpeg" in it.headers && "filename=" in it.headers })
        assertTrue(p.last().headers, "filename=" in p.last().headers)
        assertArrayEquals(log, GZIPInputStream(ByteArrayInputStream(p.last().body)).readBytes())
    }

    @Test fun withoutPicturesOrALogThosePartsAreNotThere() = runBlocking {
        web.enqueue(MockResponse().setBody("""{"id":"x"}""")) // 200: the server had it already
        client().sendFeedback(post())
        assertEquals(listOf("id", "text", "platform", "app_version", "device", "os"), parts(web.takeRequest()).map { it.name })
    }

    @Test fun theAnswersBecomeTheirTurkishText() = runBlocking {
        suspend fun answer(code: Int, images: Int = 0, retryAfter: String? = null): FeedbackError {
            web.enqueue(MockResponse().setResponseCode(code).setBody("""{"error":"no"}""").apply { retryAfter?.let { setHeader("Retry-After", it) } })
            try { client().sendFeedback(post()) } catch (e: ApiException) { assertEquals(code, e.status); return FeedbackError.of(e, images) }
            throw AssertionError("$code was taken as sent")
        }
        assertEquals(FeedbackError.REFUSED, answer(400).text)
        assertTrue(answer(401).let { it.signIn && it.text == FeedbackError.SESSION })
        assertEquals(FeedbackError.DISABLED, answer(403).text)
        assertEquals(FeedbackError.OLD_SERVER, answer(404).text)
        assertEquals(FeedbackError.TOO_LARGE, answer(413).text)
        assertEquals(FeedbackError.TOO_LARGE_IMAGES, FeedbackError.of(ApiException(413, ""), 2).text)
        assertEquals(FeedbackError.SERVER, answer(503).text)
        assertTrue(answer(429, retryAfter = "7201").text.contains("3 saat sonra")); assertTrue(answer(429, retryAfter = "61").text.contains("2 dakika sonra"))
        assertTrue(answer(429).text.contains("Yarın yeniden dene"))
        assertEquals("Gönderilemedi, sunucuya ulaşılamadı. Yazdıkların duruyor.", FeedbackError.of(IOException("x"), 0).text)
    }

    @Test fun theLogIsCutFromItsOldestLines() {
        val rnd = java.util.Random(1)
        val lines = (0 until 5000).map { i -> "%05d ".format(i) + (1..60).map { 'a' + rnd.nextInt(26) }.joinToString("") }
        val log = (lines.joinToString("\n") + "\n").toByteArray()
        fun unpack(b: ByteArray) = String(GZIPInputStream(ByteArrayInputStream(b)).readBytes()).trimEnd().lines()
        assertEquals(lines, unpack(LogPack.pack(log)!!))
        val packed = LogPack.pack(log, maxPacked = 50_000)!!
        assertTrue("${packed.size}", packed.size in 30_000..50_000)
        val kept = unpack(packed)
        assertEquals("whole lines, up to the newest", lines.takeLast(kept.size), kept)
        val plain = LogPack.pack(log, maxPlain = 10_000)!!
        assertEquals(lines.takeLast(unpack(plain).size), unpack(plain)); assertTrue(GZIPInputStream(ByteArrayInputStream(plain)).readBytes().size <= 10_000)
        assertNull(LogPack.pack(ByteArray(0)))
    }
}

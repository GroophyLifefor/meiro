package com.muratkirazkaya.meiro.feedback

import com.muratkirazkaya.meiro.sync.ApiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** The draft behind the page: what it takes, what it keeps, how it is sent. */
class FeedbackTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Default)
    @After fun tearDown() = scope.cancel()
    private val dir get() = File(tmp.root, "feedback")
    private var n = 0

    /** A source named "bad…" cannot be read. */
    private fun make(shrink: suspend (String, File) -> Boolean = { s, f -> !s.startsWith("bad") && f.apply { writeText(s) }.isFile }, post: suspend (FeedbackState) -> Unit = {}) =
        Feedback(dir, scope, shrink, post) { "id-${++n}" }
    private suspend fun Feedback<String>.until(p: (FeedbackState) -> Boolean) = withTimeout(5000) { state.first(p) }
    private suspend fun Feedback<String>.event() = withTimeout(5000) { events.first() }
    private suspend fun saved(p: (String) -> Boolean) = withTimeout(5000) { while (!p(try { File(dir, "draft.json").readText() } catch (_: IOException) { "" })) kotlinx.coroutines.delay(5) }

    @Test fun aFailureKeepsEverythingAndTheRetryHasTheSameId() = runBlocking {
        val sent = mutableListOf<FeedbackState>()
        val f = make { sent += it; if (sent.size < 3) throw if (sent.size == 1) IOException("no net") else ApiException(503, "") }
        f.write("bozuk"); f.add(listOf("a", "b")); f.until { it.images.size == 2 && !it.adding }
        f.send(); val failed = f.until { it.error != null }
        assertEquals(FeedbackError.UNREACHABLE, failed.error!!.text); assertFalse(failed.sending); assertTrue(failed.canSend)
        f.send(); f.until { it.error?.text == FeedbackError.SERVER }
        val files = f.state.value.images
        f.send(); assertEquals(FeedbackEvent.Sent, f.event())
        assertEquals(listOf("id-1", "id-1", "id-1"), sent.map { it.id }); assertEquals(1, sent.map { it.text to it.images }.toSet().size)
        val s = f.state.value
        assertTrue("a new draft: $s", s.id == "id-2" && s.text == "" && s.images.isEmpty() && s.error == null && !s.sending)
        assertTrue(files.none { it.exists() })
        saved { "id-2" in it && "bozuk" !in it }
    }

    @Test fun itIsNotSentTwiceAtOnceNorEmptyAndStandsStillMeanwhile() = runBlocking {
        var posts = 0; val gate = CompletableDeferred<Unit>()
        val f = make { posts++; gate.await() }
        f.send(); f.write("  \n "); f.send(); assertFalse(f.state.value.sending)
        f.write("x"); f.add(listOf("a")); f.until { it.images.size == 1 && !it.adding }
        f.send(); f.send(); assertTrue(f.state.value.sending)
        assertEquals("what is typed meanwhile is not taken", "x", f.write("xy")); f.add(listOf("b")); f.remove(f.state.value.images[0])
        assertEquals(1, f.state.value.images.size); assertFalse(f.state.value.adding)
        gate.complete(Unit); f.until { it.id == "id-2" }
        assertEquals(1, posts)
    }

    @Test fun neverMoreThanThreePictures() = runBlocking {
        val f = make()
        f.add(listOf("a", "b", "c", "d", "e"))
        assertEquals(FeedbackEvent.Notice("En fazla 3 görsel eklenebilir"), f.event())
        assertEquals(listOf("a", "b", "c"), f.until { !it.adding }.images.map { it.readText() })
        f.add(listOf("f")); assertEquals(3, f.state.value.images.size); assertFalse(f.state.value.adding)
        val b = f.state.value.images[1]; f.remove(b)
        assertEquals(listOf("a", "c"), f.state.value.images.map { it.readText() }); assertEquals(1, f.state.value.freePlaces)
        withTimeout(5000) { while (b.exists()) kotlinx.coroutines.delay(5) }
    }

    @Test fun aPictureThatCannotBeReadIsRefusedWithAWord() = runBlocking {
        val f = make()
        f.add(listOf("bad")); assertEquals(FeedbackEvent.Notice("Bu görsel okunamadı, eklenmedi"), f.event())
        f.add(listOf("bad1", "ok", "bad2")); assertEquals(FeedbackEvent.Notice("2 görsel okunamadı, eklenmedi"), f.event())
        assertEquals(listOf("ok"), f.state.value.images.map { it.readText() })
    }

    @Test fun theDraftOutlivesTheProcess() = runBlocking {
        val f = make { throw IOException() }
        f.write("yarım kaldı"); f.add(listOf("a", "b")); f.until { it.images.size == 2 && !it.adding }
        f.send(); f.until { it.error != null }
        saved { "yarım kaldı" in it && Regex("\\.jpg").findAll(it).count() == 2 }
        File(dir, "left.jpg").writeText("half made")
        val again = make().state.value
        assertEquals("id-1", again.id); assertEquals("yarım kaldı", again.text); assertEquals(listOf("a", "b"), again.images.map { it.readText() })
        assertFalse(again.sending); assertFalse(File(dir, "left.jpg").exists())
    }

    @Test fun aBrokenDraftFileIsANewDraft() {
        dir.mkdirs(); File(dir, "draft.json").writeText("{")
        assertEquals(FeedbackState("id-1"), make().state.value)
    }

    @Test fun theTextStopsAtFiveThousand() = runBlocking {
        val f = make()
        assertEquals(5000, f.write("a".repeat(5000)).length)
        assertEquals("no half of a pair", 4999, f.write("a".repeat(4999) + "😀").length)
        assertEquals(FeedbackEvent.Notice("En fazla 5000 karakter yazılabilir"), f.event())
    }

    @Test fun anEndedSessionIsOverAfterSigningIn() = runBlocking {
        val f = make { throw ApiException(401, "") }
        f.write("x"); f.send(); assertTrue(f.until { it.error != null }.error!!.signIn)
        f.signedIn(); assertNull(f.state.value.error); assertEquals("x", f.state.value.text)
    }
}

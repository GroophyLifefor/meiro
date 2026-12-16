package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** W8 item 1: a list action returns after its local write; the push to the server goes on after it. */
class ListPushTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test fun requestReturnsWhileThePushIsStillRunning() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ran = CopyOnWriteArrayList<String>()
        val p = ListPush(scope) { what -> gate.await(); ran += what }
        val t0 = System.nanoTime()
        val job = p.request("add")
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("request took $ms ms", ms < 200)
        assertFalse(job.isCompleted); assertTrue(ran.isEmpty())
        gate.complete(Unit)
        withTimeout(5000) { p.idle() }
        assertEquals(listOf("add"), ran.toList())
    }

    @Test fun aPushAskedForWhileOneWaitsForItsTurnIsTheSamePush() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val ran = CopyOnWriteArrayList<String>()
        val p = ListPush(scope) { what -> if (what == "first") gate.await(); ran += what }
        p.request("first")
        Thread.sleep(100) // the first is running and holds the turn
        p.request("second")
        p.request("third") // joins the second, which is waiting
        gate.complete(Unit)
        withTimeout(5000) { p.idle() }
        assertEquals(listOf("first", "second"), ran.toList())
    }

    @Test fun aFailedPushIsLoggedAndTheNextOneStillRuns() = runBlocking {
        val log = CopyOnWriteArrayList<String>()
        val ran = CopyOnWriteArrayList<String>()
        val p = ListPush(scope, { log += it }) { what -> if (what == "bad") error("boom"); ran += what }
        p.request("bad"); withTimeout(5000) { p.idle() }
        p.request("good"); withTimeout(5000) { p.idle() }
        assertEquals(listOf("good"), ran.toList())
        assertTrue(log.any { "bad push failed" in it })
    }
}

package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sending the lists' changes to the server in the background (W8 item 1). A list action writes locally and returns; the
 * push ([push]: queue the snapshot in the outbox and sync) runs on [scope] one at a time. A push asked for while another
 * one is still waiting for its turn is the same push (the snapshot is taken when it runs, so it carries both changes).
 */
class ListPush(private val scope: CoroutineScope, private val log: (String) -> Unit = {}, private val push: suspend (what: String) -> Unit) {
    private val turn = Mutex()
    private val waiting = AtomicBoolean(false)
    private val jobs = ConcurrentLinkedQueue<Job>()
    @Volatile private var last: Job? = null

    /** Asks for a push and returns at once; [what] names the change in the log. */
    fun request(what: String): Job {
        if (!waiting.compareAndSet(false, true)) { log("list: $what joins the push that is waiting"); return last ?: Job().also { it.complete() } }
        val job = scope.launch {
            turn.withLock {
                waiting.set(false)
                try { push(what) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { log("list: $what push failed: $e") }
            }
        }
        last = job
        jobs.add(job)
        job.invokeOnCompletion { jobs.remove(job) }
        return job
    }

    /** Waits until every push asked for so far is done (a test, or leaving the app). */
    // ArrayList copies in one step; toList() asks the size first and fails when the last push ends in between.
    suspend fun idle() { ArrayList(jobs).joinAll() }
}

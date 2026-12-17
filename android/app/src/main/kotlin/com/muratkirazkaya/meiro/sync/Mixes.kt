package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import java.io.IOException

// With a Meiro account the Daily Mixes are made by the server, so every device of the account shows the same ones
// (the desktop's dailymixes.go and internal/sync/mixes.go). The server never asks YouTube itself: it gives the
// devices the pages it needs as tasks, two at a time; the phone fetches each with its own YouTube Music client, paced
// like its other requests, and sends the response back as it came. The mixes then arrive as lists through the sync,
// marked as the server's (provider "meiro"). A phone without an account keeps making its own Daily mix.

/** The provider the server names the lists it makes itself with, the Daily Mixes ("daily-mix-1" and on). */
const val MIX_PROVIDER = "meiro"

/** The states of a day's mixes. */
object MixStatus {
    const val BUILDING = "building"
    const val READY = "ready"
    const val FAILED = "failed"
}

/** The kinds of task: the related tab of a song (arg: its video id), a search (the query), an artist's page (its browse id). */
object MixTaskKind {
    const val RELATED = "related"
    const val SEARCH = "search"
    const val ARTIST = "artist"
}

/** One of the day's mixes: its list's server identity, its name and the line under it ("A, B ve C"). */
@Serializable
data class Mix(val id: String = "", val name: String = "", val subtitle: String = "")

/** A day's mixes (`GET /api/v1/mixes`): done of total tasks are finished; [mixes] is filled once they are ready. */
@Serializable
data class Mixes(
    val day: String = "",
    val status: String = "",
    val stage: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val mixes: List<Mix> = emptyList(),
)

/** A page the server asks this device to fetch. */
@Serializable
data class MixTask(val id: String = "", val kind: String = "", val arg: String = "")

/** Where the day's mixes stand after an answer. */
@Serializable
data class MixProgress(val status: String = "", val stage: String = "", val done: Int = 0, val total: Int = 0)

@Serializable
internal data class MixFailure(val error: String)

/** The YouTube Music requests a task asks for, each returning the response as it came. */
interface MixPages {
    suspend fun related(videoId: String): String
    suspend fun search(query: String): String
    suspend fun artist(browseId: String): String
}

/**
 * What the phone knows of the day's server-made mixes: [day] (the local date) and the server's last word on it
 * ([status], [done] of [total], the [mixes] once ready), and why the last run stopped ([error], Turkish, shown on
 * Home's card) with the time the worker may try again.
 */
data class MixState(
    val day: String = "",
    val status: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val mixes: List<Mix> = emptyList(),
    val error: String = "",
    val retryAtMs: Long = 0,
) {
    val building: Boolean get() = status == MixStatus.BUILDING
}

/** A run stopped because YouTube Music kept failing the mix's requests. */
class MixYouTubeException : IOException("YouTube Music did not answer the mix's requests")

/** A run took longer than its limit. */
class MixTimeoutException(minutes: Long) : IOException("the mix's run took longer than $minutes min")

/**
 * The one worker that makes the server's Daily Mixes on this phone (`refreshMixes`, `buildMixes`). It asks for the
 * day's mixes and, while the server makes them, leases its tasks [LEASE] at a time, fetches each page through [pages]
 * after a pause of [pauseMs], sends the answer, and asks again until they are ready. It runs only while the app is
 * visible ([setVisible]), never twice at once, not once today's are ready, and not for [RETRY_AFTER_MS] after a run
 * stopped on an error: [FAILURES_IN_A_ROW] YouTube requests failing one after another, the server out of reach, or the
 * server's own failure.
 */
class MixWorker(
    private val scope: CoroutineScope,
    /** The signed-in account's client; null without a session. */
    private val client: () -> MeiroClient?,
    private val pages: MixPages,
    /** The local date, YYYY-MM-DD. */
    private val today: () -> String,
    private val pauseMs: Long,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /** The mixes are ready: the sync brings their lists. */
    private val onReady: suspend () -> Unit = {},
    /** A call answered 401: the session ended. */
    private val onSessionEnded: (Throwable) -> Unit = {},
    private val log: (String) -> Unit = {},
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    private val _state = MutableStateFlow(MixState())
    val state: StateFlow<MixState> = _state

    private var job: Job? = null
    private var visible = false

    /** Whether a run is on its way. */
    val busy: Boolean @Synchronized get() = job?.isActive == true

    /** The app came to the front ([on]) or left it: a run never goes on while the app cannot be seen. */
    @Synchronized fun setVisible(on: Boolean) {
        visible = on
        if (!on) stopRun()
    }

    /**
     * Asks for today's mixes and, while the server makes them, does the fetching it asks for. Does nothing while the app
     * is not visible, without a session, while a run is on its way, once today's are ready, and until the retry time
     * after a run stopped on an error. Says whether a run started.
     */
    @Synchronized fun refresh(reason: String): Boolean {
        if (!visible || job?.isActive == true) return false
        val c = client() ?: return false
        val s = _state.value
        val day = today()
        if (s.day == day && s.status == MixStatus.READY) return false
        if (nowMs() < s.retryAtMs) return false
        if (s.day != day) _state.value = MixState(day = day)
        log("mixes ($reason): asking for $day")
        job = scope.launch { finish(day, runCatchingRun(c, day)) }
        return true
    }

    /** Tests: waits for the run on its way, if any, to end. */
    internal suspend fun settle() { synchronized(this) { job }?.join() }

    /** Ends the run and forgets what it knew, as the session ends. */
    @Synchronized fun reset() {
        stopRun()
        _state.value = MixState()
    }

    private fun stopRun() { job?.cancel(); job = null }

    private suspend fun runCatchingRun(c: MeiroClient, day: String): Result<Mixes> = try {
        Result.success(withTimeout(timeoutMs) { build(c, day) })
    } catch (e: TimeoutCancellationException) {
        Result.failure(MixTimeoutException(timeoutMs / 60_000))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun finish(day: String, r: Result<Mixes>) {
        val e = r.exceptionOrNull()
        if (e != null) {
            log("mixes: stopped: $e")
            if (sessionEnded(e)) { onSessionEnded(e); reset(); return }
            _state.update { if (it.day == day) it.copy(error = message(e), retryAtMs = nowMs() + RETRY_AFTER_MS) else it }
            return
        }
        val m = r.getOrThrow()
        log("mixes: ${m.status}, ${m.done}/${m.total}, ${m.mixes.size} mixes")
        _state.update {
            if (it.day != day) return@update it
            val failed = m.status == MixStatus.FAILED
            it.copy(
                status = m.status, done = m.done, total = m.total, mixes = m.mixes,
                error = if (failed) FAILED_MESSAGE else "", retryAtMs = if (failed) nowMs() + RETRY_AFTER_MS else 0,
            )
        }
        if (m.status == MixStatus.READY) onReady()
    }

    private fun report(day: String, status: String, done: Int, total: Int) {
        _state.update { if (it.day == day) it.copy(status = status, done = done, total = total, error = "") else it }
    }

    /** One run (`buildMixes`): ask, then lease, fetch and answer until the server is no longer building. */
    internal suspend fun build(c: MeiroClient, day: String): Mixes {
        var s = c.fetchMixes(day)
        report(day, s.status, s.done, s.total)
        var failures = 0
        while (s.status == MixStatus.BUILDING) {
            val tasks = c.leaseMixTasks(LEASE)
            if (tasks.isEmpty()) {
                // Another device holds them, or the server is between stages.
                sleep(POLL_EVERY_MS)
                s = c.fetchMixes(day)
                report(day, s.status, s.done, s.total)
                continue
            }
            for (t in tasks) {
                sleep(pauseMs)
                val raw = try {
                    fetch(t)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("mixes: ${t.kind} \"${t.arg}\": $e")
                    failures++
                    answer(c, t) { c.failMixTask(t.id, (e.message ?: e.javaClass.simpleName).lineSequence().first().take(200)) }
                        ?.let { s = s.with(it); report(day, s.status, s.done, s.total) }
                    if (failures >= FAILURES_IN_A_ROW) throw MixYouTubeException()
                    continue
                }
                failures = 0
                answer(c, t) { c.answerMixTask(t.id, raw.toByteArray(Charsets.UTF_8)) }
                    ?.let { s = s.with(it); report(day, s.status, s.done, s.total) }
            }
        }
        // The last answer says ready; the mixes themselves come with the day's state.
        if (s.status == MixStatus.READY && s.mixes.isEmpty()) s = c.fetchMixes(day)
        return s
    }

    /**
     * Sends one answer. The server turning it down without the run being wrong (it could not read it, the task closed
     * meanwhile, or is gone) is logged and the run goes on; anything else, the session ending included, ends the run.
     */
    private suspend fun answer(c: MeiroClient, t: MixTask, send: suspend () -> MixProgress): MixProgress? = try {
        send()
    } catch (e: ApiException) {
        if (e.status in 400..499 && e.status != 401) { log("mixes: answering ${t.id}: $e"); null } else throw e
    }

    private suspend fun fetch(t: MixTask): String = when (t.kind) {
        MixTaskKind.RELATED -> pages.related(t.arg)
        MixTaskKind.SEARCH -> pages.search(t.arg)
        MixTaskKind.ARTIST -> pages.artist(t.arg)
        else -> throw IOException("unknown task kind \"${t.kind}\"")
    }

    private fun Mixes.with(p: MixProgress) = copy(status = p.status, stage = p.stage, done = p.done, total = p.total)

    companion object {
        /** How many tasks are leased at a time. */
        const val LEASE = 2
        /** How long the worker waits before asking again when no task is free. */
        const val POLL_EVERY_MS = 3_000L
        /** How long the app leaves the server and YouTube alone after a run stopped on an error. */
        const val RETRY_AFTER_MS = 10 * 60_000L
        /** How many YouTube requests may fail one after another before the run stops. */
        const val FAILURES_IN_A_ROW = 3
        /** One run's limit; a run cut off by it is taken up again later. */
        const val TIMEOUT_MS = 30 * 60_000L

        const val FAILED_MESSAGE = "Bugünün mix'leri hazırlanamadı."

        /** Why the mixes stopped, in one Turkish line (`mixMessage`). */
        fun message(e: Throwable): String = when {
            e is MixYouTubeException -> "YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek."
            e is MixTimeoutException -> "Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek."
            isRetryable(e) -> "Sunucuya ulaşılamadı, biraz sonra yeniden denenecek."
            else -> "Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek."
        }
    }
}

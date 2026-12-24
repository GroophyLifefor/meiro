package com.muratkirazkaya.meiro.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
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
//
// A server that makes more than the Daily Mixes is asked with the phone's time zone, and then makes a Daylist for the
// time of day, a Haftalık Keşif and a Yeni Çıkanlar Radarı for the week, once the Daily Mixes are ready, by the same
// tasks. Each is one list, shown on Home in its own shelf "Senin için". A server without them behaves as before.

/** The provider the server names the lists it makes itself with, the Daily Mixes ("daily-mix-1" and on). */
const val MIX_PROVIDER = "meiro"

/** The states of a day's mixes. */
object MixStatus {
    const val BUILDING = "building"
    const val READY = "ready"
    const val FAILED = "failed"
    /** A list the server has not started yet: the lists other than the Daily Mixes wait for those. */
    const val WAITING = "waiting"
}

/**
 * The lists the server makes, as [Mixes.lists] names them. The Daily Mixes are several lists ("daily-mix-N"); each of
 * the others is one, under the provider id [providerId] gives.
 */
object MixListKind {
    const val DAILY = "daily"
    const val DAYLIST = "daylist"
    const val DISCOVER = "discover"
    const val RADAR = "radar"

    /** The lists other than the Daily Mixes in the order Home shows them, with the name a card has while one is made. */
    val HOME = listOf(DAYLIST to "Daylist", DISCOVER to "Haftalık Keşif", RADAR to "Yeni Çıkanlar Radarı")

    /** The provider id of the one list [list] writes (`MixListProviderID`), "" for the Daily Mixes. */
    fun providerId(list: String): String = when (list) {
        DAYLIST -> "daylist"
        DISCOVER -> "discover-weekly"
        RADAR -> "release-radar"
        else -> ""
    }

    /** The provider id of a Daily Mix starts so ("daily-mix-3"). */
    const val DAILY_PREFIX = "daily-mix-"
}

/**
 * The kinds of task: the related tab of a song (arg: its video id), a search (the query), an artist's page (its browse
 * id). Releases is an artist's page too, read by the server for the latest releases, and album an album's page (its
 * browse id, `MPREb_...`).
 */
object MixTaskKind {
    const val RELATED = "related"
    const val SEARCH = "search"
    const val ARTIST = "artist"
    const val RELEASES = "releases"
    const val ALBUM = "album"

    /** The kinds this phone leases: a server leaves a kind it is not told about to the devices that know it. */
    val LEASED = listOf(RELATED, SEARCH, ARTIST, RELEASES, ALBUM)
}

/** One of the day's mixes: its list's server identity, its name and the line under it ("A, B ve C"). */
@Serializable
data class Mix(val id: String = "", val name: String = "", val subtitle: String = "")

/**
 * A day's mixes (`GET /api/v1/mixes`): done of total tasks are finished; [mixes] is filled once they are ready. [lists],
 * from a server that makes more than the Daily Mixes and only when asked with a time zone, is where each of its lists
 * stands (`daily`, `daylist`, `discover`, `radar`).
 */
@Serializable
data class Mixes(
    val day: String = "",
    val status: String = "",
    val stage: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val mixes: List<Mix> = emptyList(),
    val lists: List<MixList> = emptyList(),
) {
    /** The server is still making the Daily Mixes or any other of its lists. */
    fun building(): Boolean = status == MixStatus.BUILDING || lists.any { it.status == MixStatus.BUILDING }
}

/** Where one of the server's lists stands for its period: the day, the time of day for the Daylist, or the week. */
@Serializable
data class MixList(
    val list: String = "",
    val period: String = "",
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
    suspend fun album(browseId: String): String
}

/**
 * What the phone knows of the day's server-made mixes: [day] (the local date) and the server's last word on it
 * ([status], [done] of [total], the [mixes] once ready), and why the last run stopped ([error], Turkish, shown on
 * Home's card) with the time the worker may try again. [lists] is where each of the server's lists stands, from a
 * server that makes more than the Daily Mixes, and [checkedAtMs] when it was last asked.
 */
data class MixState(
    val day: String = "",
    val status: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val mixes: List<Mix> = emptyList(),
    val error: String = "",
    val retryAtMs: Long = 0,
    val lists: List<MixList> = emptyList(),
    val checkedAtMs: Long = 0,
) {
    val building: Boolean get() = status == MixStatus.BUILDING

    /** Where [list] stands, or null when the server did not say (an older server, or another day). */
    fun list(list: String): MixList? = lists.firstOrNull { it.list == list }
}

/** One background page of YouTube at a time, each after a pause, whichever worker asks for it. */
class YtmPacer(private val pauseMs: Long, private val sleep: suspend (Long) -> Unit = { delay(it) }) {
    private val turn = kotlinx.coroutines.sync.Mutex()
    suspend fun <T> page(read: suspend () -> T): T {
        turn.lock()
        try { sleep(pauseMs); return read() } finally { turn.unlock() }
    }
}

/** A run stopped because YouTube Music kept failing the mix's requests. */
class MixYouTubeException : IOException("YouTube Music did not answer the mix's requests")

/** YouTube turns the phone's requests away (`errMixTurnedAway`): no more are made for the mixes that day. */
class MixTurnedAwayException : IOException("YouTube is turning the mix's requests away")

/** A run took longer than its limit. */
class MixTimeoutException(minutes: Long) : IOException("the mix's run took longer than $minutes min")

/**
 * The one worker that makes the server's Daily Mixes on this phone (`refreshMixes`, `buildMixes`). It asks for the
 * day's mixes and, while the server makes them, leases its tasks [LEASE] at a time, fetches each page through [pages]
 * after a pause of [pauseMs], sends the answer, and asks again until they are ready. It runs only while the app is
 * visible ([setVisible]) or music plays ([followPlayback]), never twice at once, not once today's are ready, and not for [RETRY_AFTER_MS] after a run
 * stopped on an error: [FAILURES_IN_A_ROW] YouTube requests failing one after another, the server out of reach, or the
 * server's own failure. Asked with the time zone [tz], a server that makes more lists says where each stands: the run
 * then goes on while any of them is made, reads them again after each batch of answers, and once all are ready a
 * refresh asks again after [RECHECK_EVERY_MS], so the Daylist follows the time of day and a new week is seen.
 *
 * When YouTube turns a request away as a robot's, the day is kept with [stop] and no page is fetched on it again; the
 * server is still asked, as another device may have made the mixes.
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
    /** The mixes, or one of the other lists, are ready: the sync brings their lists. */
    private val onReady: suspend () -> Unit = {},
    /** A call answered 401: the session ended. */
    private val onSessionEnded: (Throwable) -> Unit = {},
    private val log: (String) -> Unit = {},
    private val timeoutMs: Long = TIMEOUT_MS,
    /** The phone's IANA time zone ("Europe/Istanbul"); "" asks as an older phone did, for the Daily Mixes only. */
    private val tz: () -> String = { "" },
    /** The day YouTube turned the phone away on, kept over a restart; [stop] writes it. */
    private val stoppedOn: () -> String = { "" },
    private val stop: (String) -> Unit = {},
    /** The pages' pace, shared with the import of the YouTube Music lists. */
    private val pacer: YtmPacer = YtmPacer(pauseMs, sleep),
) {
    private val _state = MutableStateFlow(MixState())
    val state: StateFlow<MixState> = _state

    private var job: Job? = null
    private var visible = false
    private var playing = false

    /** Whether a run is on its way. */
    val busy: Boolean @Synchronized get() = job?.isActive == true

    /** The app came to the front ([on]) or left it: a run goes on without being seen only while music plays. */
    @Synchronized fun setVisible(on: Boolean) {
        visible = on
        if (!visible && !playing) stopRun()
    }

    @Synchronized private fun setPlaying(on: Boolean) {
        playing = on
        if (!visible && !playing) stopRun()
    }

    /**
     * Goes on with the mixes behind the other apps and a dark screen while music plays: Android keeps the app awake then.
     * [music] says whether it does. A pause ends it only after [PAUSE_GRACE_MS], so a short one cuts no page off.
     */
    suspend fun followPlayback(music: Flow<Boolean>) = music.distinctUntilChanged().collectLatest { on ->
        if (!on) { if (playing) delay(PAUSE_GRACE_MS); setPlaying(false); return@collectLatest }
        setPlaying(true)
        while (true) { refresh("playing"); delay(ASK_WHILE_PLAYING_MS) }
    }

    /**
     * Asks for today's mixes and, while the server makes them, does the fetching it asks for. Does nothing while the app
     * is neither visible nor playing, without a session, while a run is on its way, once today's are ready (with the server's other
     * lists: until [RECHECK_EVERY_MS] after they were last asked), and until the retry time after a run stopped on an
     * error. Says whether a run started.
     */
    @Synchronized fun refresh(reason: String): Boolean {
        if ((!visible && !playing) || job?.isActive == true) return false
        val c = client() ?: return false
        val s = _state.value
        val day = today()
        if (s.day == day && s.status == MixStatus.READY && (s.lists.isEmpty() || nowMs() - s.checkedAtMs < RECHECK_EVERY_MS)) return false
        if (nowMs() < s.retryAtMs) return false
        if (s.day != day) _state.value = MixState(day = day)
        _state.update { it.copy(checkedAtMs = nowMs()) }
        val zone = tz()
        log("mixes ($reason): asking for $day${if (zone.isNotEmpty()) " in $zone" else ""}")
        job = scope.launch { finish(day, runCatchingRun(c, day, zone)) }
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

    private suspend fun runCatchingRun(c: MeiroClient, day: String, zone: String): Result<Mixes> = try {
        Result.success(withTimeout(timeoutMs) { build(c, day, zone) })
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
            if (e is MixTurnedAwayException) stop(day)
            _state.update { if (it.day == day) it.copy(error = message(e), retryAtMs = nowMs() + RETRY_AFTER_MS) else it }
            return
        }
        val m = r.getOrThrow()
        log("mixes: ${m.status}, ${m.done}/${m.total}, ${m.mixes.size} mixes" + m.lists.joinToString("") { ", ${it.list} ${it.status} ${it.done}/${it.total}" })
        _state.update {
            if (it.day != day) return@update it
            val failed = m.status == MixStatus.FAILED
            it.copy(
                status = m.status, done = m.done, total = m.total, mixes = m.mixes, lists = m.lists,
                error = if (failed) FAILED_MESSAGE else "", retryAtMs = if (failed) nowMs() + RETRY_AFTER_MS else 0,
            )
        }
        if (m.status == MixStatus.READY) onReady()
    }

    /**
     * Shows the server's latest word on the run's day. A list (or the Daily Mixes) that was being made and is ready now
     * is brought by the sync at once, while the run goes on with the others.
     */
    private suspend fun report(day: String, s: Mixes) {
        var readyNow = false
        _state.update {
            if (it.day != day) return@update it
            readyNow = (it.status == MixStatus.BUILDING && s.status == MixStatus.READY) ||
                s.lists.any { l -> l.status == MixStatus.READY && it.list(l.list)?.status == MixStatus.BUILDING }
            it.copy(status = s.status, done = s.done, total = s.total, lists = s.lists, error = "")
        }
        if (readyNow && s.building()) onReady()
    }

    /**
     * One run (`buildMixes`): ask, then lease, fetch and answer until the server is no longer making any of its lists.
     * An answer's progress is of its task's own list, which it does not name: with [Mixes.lists] the lists are read
     * again after each batch instead.
     */
    internal suspend fun build(c: MeiroClient, day: String, zone: String = ""): Mixes {
        var s = c.fetchMixes(day, zone)
        report(day, s)
        var failures = 0
        while (s.building()) {
            if (stoppedOn() == day) throw MixTurnedAwayException()
            val tasks = c.leaseMixTasks(LEASE)
            if (tasks.isEmpty()) {
                // Another device holds them, or the server is between stages.
                sleep(POLL_EVERY_MS)
                s = c.fetchMixes(day, zone)
                report(day, s)
                continue
            }
            for (t in tasks) {
                val raw = try {
                    pacer.page { fetch(t) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("mixes: ${t.kind} \"${t.arg}\": $e")
                    failures++
                    answer(c, t) { c.failMixTask(t.id, (e.message ?: e.javaClass.simpleName).lineSequence().first().take(200)) }
                        ?.let { if (s.lists.isEmpty()) { s = s.with(it); report(day, s) } }
                    if (e is com.muratkirazkaya.meiro.youtube.YtmTurnedAway) throw MixTurnedAwayException()
                    if (failures >= FAILURES_IN_A_ROW) throw MixYouTubeException()
                    continue
                }
                failures = 0
                answer(c, t) { c.answerMixTask(t.id, raw.toByteArray(Charsets.UTF_8)) }
                    ?.let { if (s.lists.isEmpty()) { s = s.with(it); report(day, s) } }
            }
            if (s.lists.isNotEmpty()) {
                s = c.fetchMixes(day, zone)
                report(day, s)
            }
        }
        // The last answer says ready; the mixes themselves come with the day's state.
        if (s.status == MixStatus.READY && s.mixes.isEmpty() && s.lists.isEmpty()) s = c.fetchMixes(day, zone)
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
        // Both are the artist's page: the server reads the latest releases from the same response.
        MixTaskKind.ARTIST, MixTaskKind.RELEASES -> pages.artist(t.arg)
        MixTaskKind.ALBUM -> pages.album(t.arg)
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
        /** The wait before each page (`pauseMixPage`). */
        const val PAUSE_PAGE_MS = 10_000L
        /** One run's limit (a first day's lists take about 25 min of fetching); a run cut off by it is taken up again later. */
        const val TIMEOUT_MS = 60 * 60_000L
        /** How often a phone whose lists are all ready asks again: the Daylist of the next time of day, a new week. */
        const val RECHECK_EVERY_MS = 30 * 60_000L

        /** How often the lists are looked at while music plays, as Home does while it shows. */
        const val ASK_WHILE_PLAYING_MS = 60_000L
        const val PAUSE_GRACE_MS = 30_000L

        const val FAILED_MESSAGE = "Bugünün mix'leri hazırlanamadı."

        /** The time zone sent when the phone's has no IANA name (`mixFallbackTZ`). */
        const val FALLBACK_TZ = "Europe/Istanbul"

        /**
         * The IANA name of [zone] for the server (`localTZ`): a region ("Europe/Istanbul", "UTC") as it is; a bare offset
         * ("+03:00", "GMT+03:00"), which the server cannot read, is [FALLBACK_TZ].
         */
        fun zoneName(zone: java.time.ZoneId): String =
            zone.id.takeIf { zone !is java.time.ZoneOffset && ':' !in it && it.isNotBlank() } ?: FALLBACK_TZ

        /** Why the mixes stopped, in one Turkish line (`mixMessage`). */
        fun message(e: Throwable): String = when {
            e is MixTurnedAwayException -> "YouTube bugünlük istekleri durdurdu, yarın yeniden denenecek."
            e is MixYouTubeException -> "YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek."
            e is MixTimeoutException -> "Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek."
            isRetryable(e) -> "Sunucuya ulaşılamadı, biraz sonra yeniden denenecek."
            else -> "Mix'ler şu an hazırlanamıyor, biraz sonra yeniden denenecek."
        }
    }
}

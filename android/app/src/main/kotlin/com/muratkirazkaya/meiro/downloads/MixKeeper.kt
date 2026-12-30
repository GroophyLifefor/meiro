package com.muratkirazkaya.meiro.downloads

import com.muratkirazkaya.meiro.playback.PlayError
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.playback.Resolved
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** How many of the mixes' songs are on the phone, of how many. */
data class MixesKept(val kept: Int = 0, val total: Int = 0)

/**
 * Keeps the songs of the mixes on the phone, so they play without a network and start at once. [wanted] is what the
 * mixes hold now, null while that is not known (nothing is thrown away then). A song that left them all goes after
 * [GRACE_MS], as one that only moves to another mix can be in none for a moment; only the new ones are fetched,
 * and only when [fetching] is on: it is off unless chosen, as every song is a request to YouTube. One song at a time with [pauseMs] between two that ask YouTube, never while [busy] (the listener
 * waits for a song), and not before [allowed] says the network may be used. A song that failed is left alone for
 * [RETRY_AFTER_MS]; on YouTube's robot check, or when [MAX_FAILURES] songs in a row fail, everything is, across
 * restarts too ([quietUntil], [setQuietUntil]): Android starts the app anew several times an hour.
 */
class MixKeeper(
    /** The kept files: a cache without a limit, emptied only by [wanted]. */
    val store: AudioCache,
    private val scope: CoroutineScope,
    private val wanted: () -> List<QItem>?,
    /** The songs' setting: off, YouTube is asked for none. What is here stays, and a song the playback cache holds is still copied. */
    private val fetching: () -> Boolean,
    private val allowed: () -> Boolean,
    private val busy: () -> Boolean,
    /** The song is kept as a download already. */
    private val downloaded: (QItem) -> Boolean,
    /** The song's file in the playback cache, copied instead of asking for it again. */
    private val cached: (QItem) -> File?,
    private val resolve: suspend (QItem) -> Resolved,
    /** Drops the URL [resolve] remembers of a song, one YouTube refused. */
    private val forget: (QItem) -> Unit,
    /** The key of the song that plays: its file stays until another one plays. */
    private val playing: () -> String?,
    private val freeBytes: () -> Long,
    private val quietUntil: () -> Long,
    private val setQuietUntil: (Long) -> Unit,
    private val onKept: (QItem) -> Unit = {},
    private val log: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val pauseMs: Long = PAUSE_MS,
    private val recheckMs: Long = RECHECK_MS,
) {
    private val pokes = Channel<Unit>(Channel.CONFLATED)
    private val retryAt = HashMap<String, Long>()
    /** When a kept song was first seen in no mix. */
    private val leftAt = HashMap<String, Long>()
    private var failures = 0
    private val _state = MutableStateFlow(MixesKept())
    val state: StateFlow<MixesKept> = _state

    /** Starts to follow the mixes; [poke] tells it that they, the setting or the network changed. */
    fun start(): Job = scope.launch {
        while (true) {
            val more = try { step() } catch (e: CancellationException) { throw e } catch (e: Exception) { log("mixes: keeping stopped: $e"); false }
            if (more) continue
            withTimeoutOrNull(recheckMs) { pokes.receive() }
        }
    }

    fun poke() { pokes.trySend(Unit) }

    /** Brings the files in line with the mixes and fetches at most one song. Says whether to go on at once. */
    internal suspend fun step(): Boolean {
        val list = wanted()?.filter { it.key.isNotEmpty() }?.distinctBy { it.key } ?: return false
        val t = now()
        val stay = list.mapTo(HashSet()) { it.key }
        leftAt.keys.removeAll(stay)
        for (m in store.metas()) if (m.key !in stay && t - leftAt.getOrPut(m.key) { t } < GRACE_MS) stay += m.key
        playing()?.let(stay::add)
        store.retain(stay)
        leftAt.keys.retainAll(stay)
        val missing = store.missing(list).filterNot(downloaded)
        _state.value = MixesKept(list.size - missing.size, list.size)
        for (item in missing) {
            val hit = cached(item) ?: continue
            if (freeBytes() < MIN_FREE_BYTES) return false
            store.keep(item, hit)
            onKept(item)
            return true
        }
        if (!fetching() || t < quietUntil() || !allowed() || busy() || freeBytes() < MIN_FREE_BYTES) return false
        val next = missing.firstOrNull { (retryAt[it.key] ?: 0L) <= t } ?: return false
        fetch(next)
        delay(pauseMs)
        return true
    }

    private suspend fun fetch(item: QItem) {
        try {
            withTimeout(Downloader.TIMEOUT_MS) {
                try {
                    val r = resolve(item)
                    store.save(item, r.url, r.hls)
                } catch (e: FetchException) {
                    if (!e.refused) throw e
                    forget(item)
                    val r = resolve(item)
                    store.save(item, r.url, r.hls)
                }
            }
            failures = 0
            onKept(item)
        } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            log("mixes: ${item.provider()}:${item.key} could not be kept: ${e.message ?: e}")
            retryAt[item.key] = now() + RETRY_AFTER_MS
            if (PlayError.isBotCheck(e.message.orEmpty()) || ++failures >= MAX_FAILURES) {
                failures = 0
                setQuietUntil(now() + RETRY_AFTER_MS)
                log("mixes: no more songs are asked for until later")
            }
        }
    }

    companion object {
        /** Between two songs that ask YouTube: a day's mixes come in over an hour or two, not in a burst. */
        const val PAUSE_MS = 20_000L
        const val RECHECK_MS = 30_000L
        const val RETRY_AFTER_MS = 6L * 60 * 60 * 1000
        const val MAX_FAILURES = 5
        const val GRACE_MS = 10L * 60 * 1000
        /** The phone keeps this much free, whatever the mixes hold. */
        const val MIN_FREE_BYTES = 1L shl 30
    }
}

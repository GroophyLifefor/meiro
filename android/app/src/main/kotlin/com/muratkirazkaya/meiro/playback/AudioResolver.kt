package com.muratkirazkaya.meiro.playback

import android.content.Context
import com.muratkirazkaya.meiro.applog.Log
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.firstUrlLine
import com.muratkirazkaya.meiro.lastErrorLine
import com.muratkirazkaya.meiro.parseSoundCloudJson
import com.muratkirazkaya.meiro.soundCloudArgs
import com.muratkirazkaya.meiro.ytmArgs
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * A resolved track: a direct audio URL, its length (0 unknown) and whether it is an HLS manifest. [local] is a file on
 * the phone (a download or the playback cache), which needs no network and never goes stale.
 */
data class Resolved(val url: String, val durationMs: Long, val hls: Boolean, val local: Boolean = false)

/** What the engine needs of a resolver: the audio of a track, what is already known of it, and forgetting it. */
interface TrackResolver {
    suspend fun get(item: QItem): Resolved
    fun cached(item: QItem): Resolved?
    fun forget(item: QItem)

    /** Forgets every URL: they are bound to the address that asked, and the network changed. */
    fun forgetAll()
}

/** A resolve that failed; [message] is the raw reason (yt-dlp's last ERROR line), for [PlayError.message]. */
class ResolveException(message: String) : Exception(message)

/**
 * Finds the direct audio URL of a track with yt-dlp (youtubedl-android), behind one [UrlCache] per provider as on the
 * desktop (`streamsFor`): YouTube Music resolves anonymously, visionos client alone first and the default client set
 * if that fails (`ytdlp.Resolve`); SoundCloud resolves the page URL to JSON (`ResolveSoundCloud`). Each resolve is
 * bounded by 90 s.
 */
class AudioResolver(
    private val context: Context, scope: CoroutineScope, private val log: (String) -> Unit = { Log.i(TAG, it) },
    /** `findAudio`'s first two places: the downloaded file, then the playback cache's (M5). */
    private val local: (QItem) -> java.io.File? = { null },
    /** Whether a streamed YouTube Music track is resolved in the low format now (mobile data and "Mobil veride ses kalitesi" on). */
    private val lowQuality: () -> Boolean = { false },
    /**
     * Keep YouTube's URLs until shortly before they expire (about five hours) instead of 30 minutes, so a song heard
     * again starts at once and asks YouTube nothing. Only for an owner that calls [forgetAll] when the network changes.
     */
    longLived: Boolean = false,
) : TrackResolver {
    private val pids = AtomicLong()

    private val ytmLimit = if (longLived) LONG_LIVED_LIMIT else UrlCache.LIMIT
    private val ytmUntil: (Resolved) -> Long? = { if (longLived) usableUntilMs(it.url) else null }
    private val ytm = UrlCache(scope, limit = ytmLimit, usableUntil = ytmUntil) { id -> resolveYtm(id, false) }
    private val ytmLow = UrlCache(scope, limit = ytmLimit, usableUntil = ytmUntil) { id -> resolveYtm(id, true) }
    private val sc = UrlCache<Resolved>(scope) { url -> resolveSoundCloud(url) }

    /** A stream follows the network it starts on; a download or a cache copy always takes the best ([network]). */
    private fun cacheFor(item: QItem) = if (item.provider() == Source.SOUNDCLOUD) sc else if (lowQuality()) ytmLow else ytm

    /** `findAudio`: the downloaded file, then the playback cache, then a resolve over the network. */
    override suspend fun get(item: QItem): Resolved = localFile(item) ?: cacheFor(item).get(item.key)

    /** Only the network (a download or the cache's copy needs the stream URL, never the local file). */
    suspend fun network(item: QItem): Resolved = (if (item.provider() == Source.SOUNDCLOUD) sc else ytm).get(item.key)

    /** The URL already in the cache or a local file, if any (no resolve is started). */
    override fun cached(item: QItem): Resolved? = localFile(item) ?: cacheFor(item).cached(item.key)

    private fun localFile(item: QItem): Resolved? {
        val f = try { local(item) } catch (e: Exception) { null } ?: return null
        return Resolved(android.net.Uri.fromFile(f).toString(), item.durationMs(), false, local = true)
    }

    /** Drops a track's URL so the next [get] resolves again (it stopped working, or the network changed). */
    override fun forget(item: QItem) { if (item.provider() == Source.SOUNDCLOUD) sc.forget(item.key) else { ytm.forget(item.key); ytmLow.forget(item.key) } }

    override fun forgetAll() { ytm.clear(); ytmLow.clear(); sc.clear() }

    /** yt-dlp is set up once per process, shared with the SoundCloud search ([YtdlpSetup]). */
    private suspend fun ensureInit() = YtdlpSetup.ensure(context, log)

    private suspend fun resolveYtm(id: String, low: Boolean): Resolved {
        ensureInit()
        val t0 = System.nanoTime()
        val url = try {
            run(ytmArgs(id, true, low), "ytm-v")
        } catch (e: ResolveException) {
            // Another set of clients asks the same YouTube from the same address, and only adds requests.
            if (PlayError.isBotCheck(e.message.orEmpty())) throw e
            log("resolve: js-less failed for ytm:$id, retrying with the solver: ${e.message}")
            run(ytmArgs(id, false, low), "ytm-d")
        }
        val r = Resolved(url, durationMsFromUrl(url), false)
        log("resolve: ytm:$id quality=${if (low) "low (abr<=75)" else "high"} ok in ${(System.nanoTime() - t0) / 1_000_000} ms duration=${r.durationMs} ms ${urlShape(url)}")
        return r
    }

    private suspend fun resolveSoundCloud(page: String): Resolved {
        ensureInit()
        val t0 = System.nanoTime()
        val out = runRaw(soundCloudArgs(page), "sc")
        val info = try { parseSoundCloudJson(out) } catch (e: Exception) { throw ResolveException("could not resolve the audio") }
        val r = Resolved(info.url, ((info.durationSec ?: 0.0) * 1000).toLong(), info.hls)
        log("resolve: sc:$page ok in ${(System.nanoTime() - t0) / 1_000_000} ms duration=${r.durationMs} ms hls=${r.hls}")
        return r
    }

    private suspend fun run(args: List<String>, tag: String): String =
        firstUrlLine(runRaw(args, tag)) ?: throw ResolveException("could not resolve the audio")

    /** Runs yt-dlp and returns stdout; on failure the reason is the last `ERROR:` line of stderr. */
    private suspend fun runRaw(args: List<String>, tag: String): String {
        val pid = "$tag-${pids.incrementAndGet()}"
        val req = YoutubeDLRequest(emptyList()).apply { addCommands(args) }
        return withContext(Dispatchers.IO) {
            // A watchdog ends the process at the resolve timeout: a blocked execute cannot be cancelled otherwise.
            val dog = launch { delay(UrlCache.RESOLVE_TIMEOUT_MS - 2_000); YoutubeDL.getInstance().destroyProcessById(pid) }
            try {
                YoutubeDL.getInstance().execute(req, pid, null).out
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                throw ResolveException(lastErrorLine(msg) ?: msg.lineSequence().lastOrNull { it.isNotBlank() } ?: e.toString())
            } finally {
                dog.cancel()
            }
        }
    }

    companion object {
        const val TAG = "MeiroPlay"
        const val LONG_LIVED_LIMIT = 64

        /** The non-secret shape of a media URL for the log: the client, itag and the address family it was issued for. */
        fun urlShape(url: String): String {
            val q = url.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val ip = q["ip"].orEmpty().replace("%3A", ":")
            return "[client=${q["c"]} itag=${q["itag"]} ip=${if (ip.contains(':')) "v6" else if (ip.isEmpty()) "none" else "v4"} host=${url.substringAfter("://").substringBefore('/')}]"
        }
    }
}

package com.muratkirazkaya.meiro.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.muratkirazkaya.meiro.applog.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.sync.EndReason
import com.muratkirazkaya.meiro.sync.OriginKind
import kotlin.random.Random

/** What the UI shows of playback: the mini player, the full player and its up-next list. */
data class PlayerUi(
    val item: QItem,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val loading: Boolean,
    /** The reason the track did not play ([PlayError.turkish]); null when it plays. */
    val error: String? = null,
    val queue: QueueView = QueueView(),
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val autoPlay: Boolean = false,
    /** The audio has been looked for longer than [PlaybackEngine.PREP_VEIL_MS]: only then the player shows its veil and rings. */
    val prep: Boolean = false,
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * The queue as the up-next list shows it: every track, the place of the one playing, where the generated tracks start
 * (-1: none), which of those are Meiro's own suggestions, the list it plays from, and why recommendations failed.
 */
data class QueueView(
    val items: List<QItem> = emptyList(),
    val index: Int = 0,
    val recStart: Int = -1,
    val suggested: Set<String> = emptySet(),
    val context: QueueContext = QueueContext.NONE,
    val upNextError: String = "",
) {
    /** How many chosen tracks follow the one playing (the generated ones not counted). */
    val chosenAfter: Int get() = ((if (recStart >= 0) recStart else items.size) - index - 1).coerceAtLeast(0)
}

/**
 * The playback engine (the desktop's `stream.go` and the playback parts of `playback.go`): owns the queue and drives one
 * ExoPlayer that holds the track playing, and for the last 20 s of it the track after it. Everything runs on the main
 * thread; resolving runs in [resolver]'s own coroutines.
 *
 * - A track is found through the URL cache ([AudioResolver]); when audio starts the next track is resolved in the
 *   background (`warmNext`), and 20 s before the end it is handed to the player so the two join without a gap
 *   (`preloadLead`, `syncPreload`).
 * - A stream that breaks (HTTP 403 from an expired URL, a dropped network, the default network changing) is found
 *   again, up to 3 times in a row, and resumes where it was (`recoverStream`).
 * - A track the resolver cannot find is skipped, up to 3 in a row (`skipUnplayable`).
 * - Each play is recorded through [PlayRecorder]: begun when audio starts, filed when it ends.
 */
/** What the app does once a track's audio plays (`audioStarted`): touches its download, or caches the stream. */
fun interface AudioHooks {
    fun started(item: QItem, r: Resolved)
}

@OptIn(UnstableApi::class)
class PlaybackEngine(
    private val context: Context,
    val player: Player,
    private val resolver: TrackResolver,
    store: PlayStore,
    device: String,
    private val scope: CoroutineScope,
    private val publishTo: (PlayerUi?) -> Unit,
    private val log: (String) -> Unit = { Log.i(AudioResolver.TAG, it) },
    newId: () -> String = { com.muratkirazkaya.meiro.sync.Ids.newId() },
    upNextSource: UpNextSource? = null,
    suggestions: () -> List<QItem> = { emptyList() },
    /** Auto-play as the settings hold it, and where a change is kept (`settings.AutoPlay`, on by default). */
    autoPlayInitially: Boolean = true,
    private val saveAutoPlay: (Boolean) -> Unit = {},
    /** What happens once a track's audio plays (M5): a downloaded track is marked as listened, a streamed one cached. */
    private val audio: AudioHooks? = null,
    /** `networkOnline`, asked only after a resolve failed. */
    private val reachable: suspend () -> Boolean = { true },
    /** A notice for the listener (the desktop's `a.notice`): a track passed over because it did not play. */
    private val notice: (String) -> Unit = {},
    /** Where the queue is kept for the next run (null: nowhere), and the thread it is written on. */
    private val queueStore: QueueStore? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** The queue's shuffle draws from this (tests pass a seeded one). */
    private val random: Random = Random.Default,
    /** The session's view of the track or of the next/previous commands changed: the service tells its controllers. */
    private val onSession: () -> Unit = {},
    /** Where the tracks were left (Home's "Kaldığın yerden"); null: nowhere. */
    private val resumePoints: ResumePoints? = null,
    /** "Ses seviyesini dengele": whether it is on, and where a track's loudness comes from (null: nowhere). */
    private val normalize: () -> Boolean = { false },
    private val loudness: LoudnessSource? = null,
) {
    val queue = Queue(random)
    var repeat = RepeatMode.Off; private set
    /** Shuffle (`a.shuffle`): the queue was arranged behind the track playing, and is put back when turned off. */
    var shuffle = false; private set
    /** Generated tracks follow the chosen ones (`settings.AutoPlay`). */
    var autoPlay = autoPlayInitially; private set
    private val upNext = UpNext(scope, upNextSource, suggestions, log)
    private val upNextAvailable = upNextSource != null

    private val recorder = PlayRecorder(store, device, newId)

    var current: QItem? = null; private set
    private var totalMs = 0L
    private var generation = 0
    private var loading = false
    /** What the listener wants: playing or paused. It survives loading, so a pause during the prep is still a pause after it. */
    private var playIntent = false
    /** Where the track will start (a seek while its audio is found, or the place a restored queue was left at); null: its start. */
    private var pending: Long? = null
    /** A source switch: the old audio of the same track plays on until the new one is ready. */
    private var holdOld = false
    private var loadingSince = 0L
    private var lastSessionSig: List<Any?> = emptyList()
    private var lastSaveSig: List<Any?> = emptyList()
    private var lastSaveAt = 0L
    private val saves = Channel<QueueSnapshot>(Channel.CONFLATED)
    private var errorText: String? = null
    private var awaitingAudio = false
    private var startJob: Job? = null
    private var startedAt = 0L
    /** The track starting, or playing, began by itself after the one before; and whether one waited for up next will. */
    private var startsAuto = false
    private var waitingAuto = false
    /** Where the current track's audio comes from (a local file or a stream URL), once found. */
    private var resolvedNow: Resolved? = null

    private var skipped = 0
    private var recoveries = 0
    private var recoveredFrom = 0L

    private var preloadedKey: String? = null
    private var preloadedDurationMs = 0L
    private var preloadFailed = ""
    private var preloadJob: Job? = null
    private var preloadFor = ""

    private var lastNetwork: Network? = null
    private val main = Handler(Looper.getMainLooper())
    private val net = context.getSystemService(ConnectivityManager::class.java)
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { onNetwork(network) }
    }
    private var released = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) readLength()
            if (state == Player.STATE_ENDED && !loading && current != null) trackEnded()
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && awaitingAudio) audioStarted()
            if (!isPlaying) recorder.breakWatch()
            publish()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // While the audio is found the player is held paused by the engine, so its own changes mean nothing, except
            // the system's (headphones out, focus gone): those are the listener's own decision to stop.
            val system = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
            if (!loading || (holdOld && system)) playIntent = playWhenReady
            publish()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) { publish() }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            // A seek jumps the position: what it jumps over was not heard.
            if (reason == Player.DISCONTINUITY_REASON_SEEK) recorder.breakWatch()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val key = preloadedKey ?: return
            if (mediaItem?.mediaId != key || player.currentMediaItemIndex != 1) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                followed(auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val raw = rawError(error)
            if (current == null) return
            if (atTrackEnd()) { log("stream broke off at the end of ${current?.key}, counting it as the end"); trackEnded(); return }
            if (!recover(raw)) { fail(current!!, "playback failed", raw); skipUnplayable(current!!) }
        }
    }

    /**
     * Headphones pulled out while the audio is found: the player is held paused then, so ExoPlayer cannot say it; the
     * track must still come up paused (a source switch keeps playing in ExoPlayer, which handles it itself).
     */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (loading && !holdOld && playIntent) { log("headphones out while preparing, staying paused"); playIntent = false; publish() }
        }
    }

    init {
        player.addListener(listener)
        runCatching { net?.registerDefaultNetworkCallback(netCallback, main) }
        runCatching { androidx.core.content.ContextCompat.registerReceiver(context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_EXPORTED) } // a protected system broadcast: only the system can send it
            .onFailure { log("noisy receiver: $it") }
        if (queueStore != null) scope.launch(io) { for (s in saves) queueStore.save(s) }
        scope.launch { while (isActive) { tick(); delay(Watch.POLL_MS) } }
    }

    // ---- commands ------------------------------------------------------------------------------------------

    /**
     * Plays [items] from [index]: the queue becomes exactly these tracks (`playTracks`). With [shuffled] ("Karıştır") it
     * starts at a random track of the list in its own order and turns shuffle mode on, so the list order is kept for
     * turning it off again.
     */
    fun playQueue(items: List<QItem>, index: Int = 0, context: QueueContext = QueueContext.NONE, shuffled: Boolean = false, startAtMs: Long = 0) =
        playQueue(items, index, context, shuffled, startAtMs, emptyMap())

    private fun playQueue(items: List<QItem>, index: Int, context: QueueContext, shuffled: Boolean, startAtMs: Long, joined: Map<String, String>) {
        if (items.isEmpty()) return
        if (shuffled) shuffle = true
        val i = if (shuffled) random.nextInt(items.size) else index.coerceIn(0, items.size - 1)
        queue.replace(items[i], items, i, context, joined)
        upNext.suggested.clear()
        upNext.reset(if (items[i].provider() == Source.YTM) items[i].key else "")
        if (shuffle) queue.shuffleQueue()
        log("queue: ${items.size} tracks from \"${context.name}\" (${context.kind} ${context.id}), started at ${if (shuffled) "random place $i of the list" else "place $i"}, shuffle ${if (shuffle) "on" else "off"}")
        skipped = 0
        if (startAtMs > 0 && !shuffled) log("resume: ${items[i].key} from ${startAtMs} ms")
        startTrack(queue.at(queue.index), EndReason.PICKED, startAt = startAtMs.takeIf { it > 0 && !shuffled })
    }

    /**
     * A tap on a row of the up-next list (`playFrom` with the queue's own tracks): the queue is played again from that
     * track, so the tracks generated so far become chosen ones and auto-play starts over from it. A tap on the track
     * playing does nothing.
     */
    fun playFromQueue(index: Int) {
        if (index !in 0 until queue.size || (index == queue.index && current != null)) return
        // The generated tracks become chosen ones, but where they came from stays with them.
        val joined = queue.items.mapNotNull { i -> queue.joinedAs(i).takeIf { it.isNotEmpty() }?.let { i.queueKey() to it } }.toMap()
        playQueue(queue.items.toList(), index, queue.context, false, 0, joined)
    }

    /** `setShuffle`: arranges the queue behind the track playing, or puts it back in the order it had. */
    fun setShuffle(on: Boolean) {
        if (shuffle == on) return
        shuffle = on
        if (on) queue.shuffleQueue() else queue.restoreQueue()
        queueChanged()
    }

    /** `cycleRepeat`: off, the queue, the track, and off again. */
    fun cycleRepeat() {
        repeat = repeat.next()
        queueChanged()
    }

    /** `setAutoPlay`: whether generated tracks can follow the chosen queue; kept for the next run. */
    fun setAutoPlay(enabled: Boolean) {
        if (autoPlay == enabled) return
        autoPlay = enabled
        saveAutoPlay(enabled)
        if (enabled) {
            upNext.restart(current?.takeIf { it.provider() == Source.YTM }?.key.orEmpty())
            queue.regenerate()
            ensureUpNext()
        } else upNext.cancel()
        publish()
    }

    /** `moveQueue` for one track: the track at [from] ends up at place [to] of the queue. */
    fun moveQueueItem(from: Int, to: Int) {
        if (from !in 0 until queue.size || to !in 0 until queue.size || from == to) return
        val before = if (to > from) to + 1 else to
        if (queue.moveRows(listOf(queue.rowOf(from)), queue.rowOf(before))) queueChanged()
    }

    /**
     * `enqueue`: adds a chosen track without changing the one playing, after it ([playNext]) or at the end of the chosen
     * tracks (ahead of the generated ones). With nothing playing it plays the track alone, as a queue of the [ContextKind.Queue] kind.
     */
    fun enqueue(item: QItem, playNext: Boolean): QueueAdd? {
        if (item.queueKey().isEmpty()) return null
        if (current == null || queue.size == 0) { playQueue(listOf(item), 0, QueueContext.queue()); return null }
        val held = queue.find(item.queueKey()) >= 0
        val add = queue.insert(item, playNext, autoPlay)
        if (!held) queue.joined[item.queueKey()] = OriginKind.QUEUE
        log("queue: ${if (playNext) "next" else "end"} ${item.provider()}:${item.key}, ${queue.size} tracks")
        queueChanged()
        return add
    }

    /** The snack's "Geri al" after [enqueue]: takes exactly that entry out again. */
    fun undoEnqueue(add: QueueAdd) {
        if (queue.undoAdd(add)) { log("queue: undo add ${add.key}, ${queue.size} tracks"); queueChanged() }
    }

    /** Takes the track [key] at place [index] out of the queue (a swipe or "Kuyruktan çıkar"); returns what [restoreQueueItem] needs, null when nothing was removed. */
    fun removeQueueItem(index: Int, key: String): QueueRemoval? {
        val r = queue.take(index, key) ?: return null
        log("queue: removed ${r.item.provider()}:${r.item.key} at ${r.index}, ${queue.size} tracks")
        queueChanged()
        return r
    }

    /** The snack's "Geri al" after [removeQueueItem]: the track comes back where it stood. */
    fun restoreQueueItem(r: QueueRemoval) {
        if (queue.putBack(r)) { log("queue: restored ${r.item.provider()}:${r.item.key}, ${queue.size} tracks"); queueChanged() }
    }

    /** `clearUpcoming`: drops every track after the one playing, the generated ones included. Returns what it dropped (null: nothing). */
    fun clearUpcoming(): ClearedUpcoming? {
        val cleared = queue.takeUpcoming()?.copy(suggested = upNext.suggested.toSet()) ?: return null
        upNext.suggested.clear()
        queueChanged()
        return cleared
    }

    /** The snack's "Geri al" after [clearUpcoming]: the dropped tracks come back behind the track still playing. */
    fun restoreUpcoming(cleared: ClearedUpcoming) {
        if (!queue.restoreUpcoming(cleared)) return
        log("queue: undo clear, ${queue.size} tracks")
        upNext.suggested.addAll(cleared.suggested)
        queueChanged()
    }

    /**
     * `chooseSource` for the track playing: it plays on from [source] at the place it had reached, when the track is
     * held there. Reports whether anything changed.
     */
    fun switchSource(source: String): Boolean {
        val c = current ?: return false
        if (c.provider() == source) return false
        val key = c.refFor(source) ?: return false
        val updated = c.copy(source = source, key = key, refs = c.refs + (c.provider() to c.key))
        queue.replaceAt(queue.index, updated)
        log("source: ${c.provider()}:${c.key} -> $source:$key at ${positionNow()} ms")
        startTrack(updated, EndReason.PICKED, sameTrack = true)
        return true
    }

    /** `queueChanged`: what plays next may be another track now. */
    private fun queueChanged() {
        warmNext()
        ensureUpNext()
        publish()
    }

    private fun ensureUpNext() {
        upNext.ensure(autoPlay, queue, current) { continuation, failed ->
            if (!failed) warmNext() // a generated track can be the one that plays next
            if (!upNext.waiting) { publish(); return@ensure }
            when {
                failed -> { upNext.waiting = false; stopAtQueueEnd() }
                queue.next(autoPlay, repeat) != null -> { upNext.waiting = false; advance(waitingAuto) }
                continuation.isNotEmpty() -> ensureUpNext() // the list had more to pull
                else -> { upNext.waiting = false; stopAtQueueEnd() } // a fresh request found nothing to follow the queue
            }
        }
    }

    /** `advance`: the next track, or (auto-play on) a wait at the end of the queue for what YouTube Music follows it with. */
    private fun advance(automatic: Boolean) {
        val n = queue.next(autoPlay, repeat)
        if (n != null) { skipped = 0; startTrack(queue.moveTo(n), EndReason.NEXT, automatic = automatic); return }
        if (autoPlay && upNextAvailable && current?.provider() == Source.YTM) {
            upNext.waiting = true; waitingAuto = automatic
            startJob?.cancel(); generation++
            loading = false; awaitingAudio = false; holdOld = false; pending = null
            player.stop(); player.clearMediaItems()
            log("queue ended, waiting for up next")
            ensureUpNext()
            publish()
            return
        }
        stopAtQueueEnd()
    }

    fun play() {
        val c = current ?: return
        if (loading) {
            // The audio is on its way: only the wish changes, the track starts as the wish is when it is found.
            playIntent = true
            if (holdOld) player.play()
        } else if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
            skipped = 0; startTrack(c, EndReason.STOPPED, startAt = pending)
            return
        } else { playIntent = true; player.play() }
        publish()
    }

    fun pause() { leaveCurrent(); playIntent = false; player.pause(); publish() }

    /** Notes where the track playing is, for "Kaldığın yerden": at a pause, when it is left, and with the queue's own saves. */
    private fun leaveCurrent(sync: Boolean = false) {
        val rp = resumePoints ?: return
        val c = current ?: return
        if (loading && pending == null) return
        val key = "${c.provider()}:${c.queueKey()}"
        val pos = positionNow(); val total = totalMs; val ctx = queue.context
        if (sync) rp.leave(key, pos, total, ctx) else scope.launch(io) { rp.leave(key, pos, total, ctx) }
    }

    /** What the play button shows: playing, and not held back by a call or another app's sound (`playbackSuppressionReason`). */
    private fun shownPlaying() = playIntent && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE

    fun togglePlay() { if (shownPlaying()) pause() else play() }

    /** The next track of the queue, or the end of it (`advance`, chosen by the listener). */
    fun next() {
        val n = queue.next(autoPlay, repeat)
        if (n == null) { recorder.finish(false, EndReason.NEXT); advance(automatic = false); return }
        skipped = 0
        val item = queue.at(n)
        if (preloadedKey == item.queueKey() && player.mediaItemCount == 2) {
            startedAt = SystemClock.elapsedRealtime()
            log("next: ${item.key} was handed to the player ahead of time")
            player.seekToNextMediaItem() // followed() runs from the transition
            return
        }
        startTrack(queue.moveTo(n), EndReason.NEXT)
    }

    /** Restarts the track, or plays the one before it when the track has only just started (`previous`). */
    fun previous() {
        if (current == null) return
        if (queue.index == 0 || positionNow() > 3000) { seekTo(0); return }
        skipped = 0
        startTrack(queue.moveTo(queue.index - 1), EndReason.PREVIOUS)
    }

    fun seekTo(ms: Long) {
        if (current == null) return
        recorder.breakWatch()
        val at = ms.coerceAtLeast(0)
        if (offPlayer()) {
            // The track is not in the player yet (its audio is found, or a restored queue waits for play): the seek is kept
            // and the track starts there.
            pending = at
            if (holdOld) player.seekTo(at)
            publish()
        } else player.seekTo(at)
    }

    /** The track playing is not what the player holds: its audio is being found, or nothing was loaded yet. */
    private fun offPlayer() = loading || player.mediaItemCount == 0

    /** Where the track is: the pending start while it is off the player, else the player's position. */
    private fun positionNow(): Long = if (offPlayer()) (pending ?: 0L) else player.currentPosition

    fun hasNext(): Boolean = current != null && queue.next(autoPlay, repeat) != null
    fun hasPrevious(): Boolean = current != null

    fun isPlayIntent() = playIntent

    /** Files the play in progress as not finished (quitting, `main.go`), and lets the engine go. */
    fun release() {
        if (released) return
        released = true
        recorder.finish(false, EndReason.STOPPED)
        leaveCurrent(sync = true)
        if (current != null) queueStore?.save(snapshot()) // the last word, written here: the scope is going away
        startJob?.cancel(); preloadJob?.cancel()
        runCatching { context.unregisterReceiver(noisy) }
        saves.close()
        player.removeListener(listener)
        runCatching { net?.unregisterNetworkCallback(netCallback) }
        publishTo(null)
    }

    /** Debug only: damages the current stream URL so the server answers 403, to exercise [recover]. */
    internal fun debugBreakStream() {
        val c = current ?: return
        val r = resolver.cached(c) ?: return
        val bad = r.url.replace(Regex("expire=\\d+"), "expire=1").let { if (it == r.url) "$it&meiro_break=1" else it }
        val at = player.currentPosition
        log("debug: current stream URL damaged at ${at} ms")
        player.setMediaItem(mediaItem(c, r.copy(url = bad)), at)
        player.prepare(); player.play()
    }

    // ---- starting tracks -----------------------------------------------------------------------------------

    /**
     * Finds [item]'s audio and plays it from [startAt]. [sameTrack] is a provider switch of the track playing: its play
     * goes on (not filed, not begun again). [leaving] is why the play before it ends ([EndReason]), [automatic] whether
     * the track starts by itself after it.
     */
    private fun startTrack(item: QItem, leaving: String, startAt: Long? = null, sameTrack: Boolean = false, automatic: Boolean = false) {
        if (!sameTrack && current != null && current?.queueKey() != item.queueKey()) leaveCurrent()
        if (!sameTrack) { recorder.finish(false, leaving); startsAuto = automatic } // a skip, or a new track: the play before it is filed as not finished
        val gen = ++generation
        upNext.waiting = false
        current = item; totalMs = item.durationMs(); loading = true
        loadingSince = SystemClock.elapsedRealtime(); pending = startAt; holdOld = sameTrack
        // A new track is asked for to play; a source switch keeps what the listener wanted of the track.
        if (!sameTrack) playIntent = true
        errorText = null; recoveries = 0; awaitingAudio = !sameTrack
        startedAt = loadingSince
        removePreloaded(); preloadFailed = ""
        startJob?.cancel()
        // The old track must not go on under the new title: it stops at once, and the session shows the new track now.
        if (!sameTrack) {
            if (player.playWhenReady) log("start: old audio paused at once, ${item.provider()}:${item.key} is being found")
            player.pause()
        }
        val hit = resolver.cached(item) != null
        item.thumbnail.takeIf { it.isNotBlank() }?.let { t -> CoverUrl.hiRes(t).let { hi -> log("cover: player size ${if (hi != t) "$t -> $hi" else hi}") } }
        publish()
        main.postDelayed({ if (gen == generation && loading) publish() }, PREP_VEIL_MS)
        resolvedNow = null
        startJob = scope.launch {
            val r = try { resolver.get(item) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                // `findAudio`: a resolve that failed with no network behind it is the offline error.
                val raw = if (!reachable()) OFFLINE_ERROR else e.message ?: e.toString()
                if (gen == generation) { fail(item, "resolve failed", raw); skipUnplayable(item) }
                return@launch
            }
            if (gen != generation) return@launch
            if (r.durationMs > 0) totalMs = r.durationMs
            resolvedNow = r
            log("start: ${item.provider()}:${item.key} resolved in ${SystemClock.elapsedRealtime() - startedAt} ms (cache hit=$hit${if (r.local) ", local file" else ""})")
            // The start is read now, not when the switch was asked for: the old audio went on playing meanwhile.
            val at = pending ?: if (sameTrack) player.currentPosition else 0L
            pending = null; holdOld = false
            player.setMediaItem(mediaItem(item, r), at)
            player.prepare()
            loading = false
            player.playWhenReady = playIntent
            log("start: ${item.key} handed to the player at $at ms, ${if (playIntent) "playing" else "paused (the listener paused while it was prepared)"}")
            publish()
        }
        ensureUpNext()
    }

    /** A song kept without its length (some lists name none) has it in its file: the player knows it once it is open. */
    private fun readLength() {
        if (totalMs <= 0 && !loading && player.duration > 0) totalMs = player.duration
    }

    /** The first moment audio plays for a track: the play is recorded and the next track readied (`audioStarted`). */
    private fun audioStarted() {
        val item = current ?: return
        awaitingAudio = false
        skipped = 0
        readLength()
        log("start: ${item.key} audio playing ${SystemClock.elapsedRealtime() - startedAt} ms after the request")
        recorder.begin(item, item.durationMs().takeIf { it > 0 } ?: totalMs, PlayStart(queue.context, queue.joinedAs(item), startsAuto))
        resolvedNow?.let { r -> try { audio?.started(item, r) } catch (e: Exception) { log("audio hook: $e") } }
        applyLoudness(item)
        warmNext()
    }

    /**
     * The player's volume for [item] while "Ses seviyesini dengele" is on: YouTube's loudness for the track turns it down
     * ("loudness: ... gain -3.2 dB" in the log); off, or unknown, the volume is 1. Called when audio starts and when the
     * setting changes.
     */
    fun applyLoudness(item: QItem? = current) {
        if (item == null) return
        if (!normalize() || loudness == null) { if (player.volume != 1f) { player.volume = 1f; log("loudness: off, volume 1") }; return }
        scope.launch {
            val db = try { loudness.loudnessDb(item) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { log("loudness: ${item.key} unknown ($e)"); null }
            if (current?.key != item.key) return@launch
            val v = Loudness.volumeFor(db)
            player.volume = v
            log("loudness: ${item.key} loudnessDb=${db ?: "unknown"} gain -${"%.1f".format(Loudness.cutDb(v))} dB volume=${"%.3f".format(v)}")
        }
    }

    /** Resolves the next track's URL while this one plays, so the play that follows skips yt-dlp (`warmNext`). */
    private fun warmNext() {
        val next = following() ?: return
        if (resolver.cached(next) != null) { log("warm: ${next.key} already resolved"); return }
        val t0 = SystemClock.elapsedRealtime()
        scope.launch {
            try {
                resolver.get(next)
                log("warm: next ${next.provider()}:${next.key} resolved in ${SystemClock.elapsedRealtime() - t0} ms")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                log("warm: could not resolve next ${next.key}: ${e.message}")
            }
        }
    }

    /** The track that plays after this one; a repeated track is not preloaded (it restarts). */
    private fun following(): QItem? {
        if (current == null || repeat == RepeatMode.Track) return null
        val i = queue.next(autoPlay, repeat) ?: return null
        return queue.at(i)
    }

    private fun mediaItem(item: QItem, r: Resolved): MediaItem {
        val b = MediaItem.Builder().setMediaId(item.queueKey()).setUri(r.url).setMediaMetadata(metadata(item))
        if (r.hls) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        return b.build()
    }

    // ---- preloading ----------------------------------------------------------------------------------------

    private fun removePreloaded() {
        preloadJob?.cancel(); preloadedKey = null; preloadFor = ""
        if (player.mediaItemCount > 1) player.removeMediaItems(1, player.mediaItemCount)
    }

    /** Keeps the player's second item the track that follows, and hands it over once this track is near its end. */
    private fun syncPreload(pos: Long) {
        val next = following()
        val held = preloadedKey
        if (held != null && (next == null || held != next.queueKey())) removePreloaded()
        if (next == null || loading || preloadJob?.isActive == true || preloadFailed == next.queueKey() ||
            preloadedKey == next.queueKey() || totalMs <= 0 || !player.isPlaying || player.mediaItemCount != 1 ||
            totalMs - pos > PRELOAD_LEAD_MS
        ) return
        val gen = generation
        preloadFor = next.queueKey()
        preloadJob = scope.launch {
            try {
                val r = resolver.get(next)
                if (gen != generation || following()?.queueKey() != next.queueKey() || player.mediaItemCount != 1) return@launch
                player.addMediaItem(mediaItem(next, r))
                preloadedKey = next.queueKey(); preloadedDurationMs = r.durationMs
                log("preload: ${next.provider()}:${next.key} handed to the player ${(totalMs - player.currentPosition) / 1000} s before the end")
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                log("preload: could not load ${next.key}: ${e.message}")
                preloadFailed = next.queueKey()
            }
        }
    }

    /** The player took over with the preloaded track (the old one ended, or the listener skipped to it). */
    private fun followed(auto: Boolean) {
        val key = preloadedKey ?: return
        preloadedKey = null; preloadFor = ""
        if (auto) startedAt = SystemClock.elapsedRealtime()
        recorder.finish(auto, if (auto) EndReason.FINISHED else EndReason.NEXT) // reached its end, or skipped
        startsAuto = auto
        player.removeMediaItem(0)
        val i = queue.next(autoPlay, repeat)
        if (i == null || queue.at(i).queueKey() != key) { // the queue changed since the player took it
            if (i != null) startTrack(queue.moveTo(i), EndReason.NEXT, automatic = auto) else stopAtQueueEnd()
            return
        }
        val item = queue.moveTo(i)
        generation++
        current = item; loading = false; holdOld = false; pending = null; playIntent = true; errorText = null; recoveries = 0; skipped = 0
        totalMs = preloadedDurationMs.takeIf { it > 0 } ?: item.durationMs()
        awaitingAudio = true
        log("followed: ${item.provider()}:${item.key} took over${if (auto) " at the end of the last" else " on a skip"}, ${SystemClock.elapsedRealtime() - startedAt} ms after the request")
        if (player.isPlaying) audioStarted()
        ensureUpNext()
        publish()
    }

    // ---- ending, failing, recovering -----------------------------------------------------------------------

    /** The track reached its end: file it as completed before the next one starts (`trackEnded`). */
    private fun trackEnded() {
        recorder.finish(true)
        val c = current ?: return
        if (repeat == RepeatMode.Track) { skipped = 0; startTrack(c, EndReason.FINISHED, automatic = true); return }
        advance(automatic = true)
    }

    private fun stopAtQueueEnd() {
        upNext.waiting = false
        startJob?.cancel(); generation++
        loading = false; playIntent = false; awaitingAudio = false; holdOld = false; pending = null
        player.stop(); player.clearMediaItems()
        log("queue ended")
        publish()
    }

    private fun fail(item: QItem, what: String, raw: String) {
        log("$what ${item.provider()}:${item.key}: $raw")
        errorText = PlayError.turkish(raw)
        botCheck = PlayError.isBotCheck(raw)
        loading = false; playIntent = false; holdOld = false; pending = null
        player.stop(); player.clearMediaItems()
        recorder.finish(false, EndReason.ERROR)
        publish()
    }

    /** The last failure was YouTube's robot check. */
    private var botCheck = false

    /**
     * Moves on after [item] did not play, unless 3 tracks were passed over already or nothing follows
     * (`skipUnplayable`). On YouTube's robot check it stays: every track after it would be asked for in vain.
     */
    private fun skipUnplayable(item: QItem) {
        if (current?.queueKey() != item.queueKey() || skipped >= MAX_SKIPS || botCheck) return
        val n = queue.next(autoPlay, repeat) ?: return
        skipped++
        log("skipped ${item.title.ifEmpty { item.key }}: ${errorText?.trimEnd('.')}")
        // The desktop's "Skipped T: reason" toast, in the mock's words (`playerr`).
        notice(skipNotice(item.title.ifEmpty { item.key }, errorText.orEmpty()))
        startTrack(queue.moveTo(n), EndReason.ERROR, automatic = true)
    }

    /** The current track's stream broke off near its end: what is left is shorter than finding it again (`atTrackEnd`). */
    private fun atTrackEnd(): Boolean = totalMs > 0 && player.playWhenReady && totalMs - player.currentPosition <= END_OF_TRACK_LEAD_MS

    /**
     * Picks the current track up where its stream broke off (`recoverStream`): resolves it again, which the URL cache
     * must not answer from memory, and plays from the position reached, keeping pause state. Reports false when the 3
     * tries are used up, and at once on YouTube's robot check. [counted] is false for a network change, which is no
     * failure.
     */
    private fun recover(failure: String, counted: Boolean = true): Boolean {
        val item = current ?: return false
        if (PlayError.isBotCheck(failure)) return false
        if (counted) {
            if (recoveries >= MAX_RECOVERIES) return false
            recoveries++
            if (recoveries == 1) recoveredFrom = player.currentPosition
        }
        val attempt = recoveries.coerceAtLeast(1)
        val at = player.currentPosition
        val paused = !player.playWhenReady
        log("recover: stream broke off ${item.provider()}:${item.key} at=${at} ms attempt=$attempt/$MAX_RECOVERIES: $failure")
        val gen = ++generation
        loading = true; loadingSince = SystemClock.elapsedRealtime(); holdOld = false; pending = at
        removePreloaded()
        startJob?.cancel()
        main.postDelayed({ if (gen == generation && loading) publish() }, PREP_VEIL_MS)
        val t0 = SystemClock.elapsedRealtime()
        startJob = scope.launch {
            delay(attempt * RECOVERY_BACKOFF_MS)
            resolver.forget(item)
            val r = try { resolver.get(item) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                if (gen == generation) {
                    log("recover: failed ${item.key}: ${e.message}")
                    if (!recover(e.message ?: e.toString())) { fail(item, "recovery failed", e.message ?: e.toString()); skipUnplayable(item) }
                }
                return@launch
            }
            if (gen != generation) return@launch
            if (r.durationMs > 0) totalMs = r.durationMs
            resolvedNow = r
            val from = pending ?: at
            pending = null
            player.setMediaItem(mediaItem(item, r), from)
            player.prepare()
            loading = false
            // The wish as it stands now: a pause during the second try is kept, a pause before it too.
            playIntent = playIntent && !paused
            player.playWhenReady = playIntent
            log("recover: ${item.key} resolved again in ${SystemClock.elapsedRealtime() - t0} ms, resuming at $from ms")
            publish()
        }
        return true
    }

    /** The default network changed: an audio URL is bound to the IP that asked for it, so it is resolved again. */
    private fun onNetwork(network: Network) {
        val before = lastNetwork
        lastNetwork = network
        if (before == null || before == network) return
        resolver.forgetAll()
        val item = current ?: return
        // A downloaded or cached file does not care which network is up.
        if (resolvedNow?.local == true) return
        log("network changed: ${before} -> $network")
        if (!loading && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED) {
            recover("network changed", counted = false)
        }
    }

    // ---- polling and state ---------------------------------------------------------------------------------

    private fun tick() {
        if (current == null) return
        val pos = player.currentPosition
        if (loading || !player.isPlaying || player.playbackState == Player.STATE_BUFFERING) recorder.breakWatch()
        else recorder.observe(SystemClock.elapsedRealtime(), pos)
        if (recoveries > 0 && pos > recoveredFrom + RECOVERY_HEALTHY_MS) recoveries = 0
        if (player.isPlaying) { syncPreload(pos); ensureUpNext() }
        if (!loading && SystemClock.elapsedRealtime() - lastSaveAt >= SAVE_EVERY_MS) persist()
        publish(pos)
    }

    private fun publish(pos: Long = player.currentPosition) {
        val c = current
        publishTo(
            if (c == null) null
            else PlayerUi(
                c, shownPlaying(), (if (offPlayer()) pending ?: 0L else pos).coerceAtLeast(0), totalMs, loading, errorText,
                QueueView(queue.items.toList(), queue.index, queue.recStart, upNext.suggested.toSet(), queue.context, upNext.error),
                shuffle, repeat, autoPlay,
                prep = loading && SystemClock.elapsedRealtime() - loadingSince >= PREP_VEIL_MS,
            ),
        )
        // The session (notification, lock screen) follows the track and the next/previous commands at once.
        val sig = listOf(c?.key, loading, c != null && hasNext(), c != null)
        if (sig != lastSessionSig) { lastSessionSig = sig; onSession() }
        val save = listOf(c?.key, queue.size, queue.index, queue.recStart, shuffle, repeat, playIntent)
        if (c != null && save != lastSaveSig) { lastSaveSig = save; persist() }
    }

    /** What the session shows of the track while its audio is found and the player still holds the old one; null otherwise. */
    fun sessionMetadata(): MediaMetadata? = if (loading) current?.let { metadata(it) } else null

    // ---- the queue across process death --------------------------------------------------------------------

    private fun snapshot(): QueueSnapshot {
        val pos = if (offPlayer()) pending ?: 0L else player.currentPosition
        return QueueSnapshot(
            queue.items.toList(), queue.index, pos.coerceAtLeast(0), shuffle, repeat, queue.context, queue.recStart,
            queue.generated.toSet(), upNext.suggested.toSet(), queue.playNext, queue.keptOrder(), queue.joined.toMap(),
        )
    }

    /** Hands the saved queue to the writer (the latest wins); it is written off the main thread. */
    private fun persist() {
        if (queueStore == null || released || current == null) return
        lastSaveAt = SystemClock.elapsedRealtime()
        saves.trySend(snapshot())
        if (playIntent) leaveCurrent()
    }

    /**
     * A cold start: the queue the last run left, with the track that was playing shown paused where it stopped. Nothing
     * is resolved until the listener presses play. Does nothing when something already plays or is shown.
     */
    fun restore(s: QueueSnapshot?) {
        if (s == null || current != null || s.items.isEmpty()) return
        queue.load(s.items, s.index, s.context, s.recStart, s.generated, s.playNext, s.kept, s.joined)
        shuffle = s.shuffle; repeat = s.repeat
        upNext.suggested.addAll(s.suggested)
        val item = queue.at(queue.index)
        upNext.reset(if (item.provider() == Source.YTM) item.key else "")
        current = item; totalMs = item.durationMs(); pending = s.positionMs; playIntent = false
        log("restore: ${queue.size} tracks, ${item.provider()}:${item.key} paused at ${s.positionMs} ms")
        publish()
    }

    private fun rawError(e: PlaybackException): String {
        var t: Throwable? = e
        while (t != null) {
            if (t is HttpDataSource.InvalidResponseCodeException) return "HTTP error ${t.responseCode} (${e.errorCodeName})"
            t = t.cause
        }
        return "${e.errorCodeName}: ${e.cause?.message ?: e.message}"
    }

    companion object {
        /** `findAudio`'s error when the resolve failed and the network is not there either. */
        const val OFFLINE_ERROR = "offline: this track is not downloaded"
        const val PRELOAD_LEAD_MS = 20_000L
        const val MAX_RECOVERIES = 3
        const val RECOVERY_BACKOFF_MS = 500L
        const val RECOVERY_HEALTHY_MS = 10_000L
        const val END_OF_TRACK_LEAD_MS = 3_000L
        const val MAX_SKIPS = 3
        /** The veil, the rings and "Hazırlanıyor…" wait this long: a found URL (most plays) never flashes them. */
        const val PREP_VEIL_MS = 400L
        const val SAVE_EVERY_MS = 5_000L

        /**
         * What the media notification and the lock screen show of a track (the mock's `lock`): its title, its artist and
         * its picture (the session's bitmap loader fetches it; a YouTube video thumbnail loses its black bars there).
         */
        fun metadata(item: QItem): MediaMetadata = MediaMetadata.Builder()
            .setTitle(item.title.ifEmpty { item.key })
            .setArtist(item.artist.ifEmpty { null })
            .apply { item.thumbnail.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { setArtworkUri(android.net.Uri.parse(CoverUrl.hiRes(it))) } }
            .build()

        /** The snack for a track passed over: "“Yolla” geçildi: Bu şarkı artık yok" (the mock's `play` of a track that cannot play). */
        fun skipNotice(title: String, reason: String) = "\u201C$title\u201D geçildi: ${reason.trimEnd('.')}"
    }
}

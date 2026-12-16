package com.muratkirazkaya.meiro.playback

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The process-wide handle on playback for the UI: the state the mini player shows, and commands that start the
 * service when it is not running. The service owns the engine; this only reaches it.
 */
object PlaybackHost {
    private val _ui = MutableStateFlow<PlayerUi?>(null)
    /** What is playing, or null when the queue is empty (the mini player is hidden). */
    val ui: StateFlow<PlayerUi?> = _ui

    // The player's clock moves every 250 ms; a screen that only needs to know what plays must not redraw for it.
    // [core] is [ui] with the position zeroed (it changes only when something else does), [position] and [progress]
    // are the clock alone, read by the seek bar, the lyrics and the mini player's bar.
    private val _core = MutableStateFlow<PlayerUi?>(null)
    val core: StateFlow<PlayerUi?> = _core
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress
    private fun setUi(state: PlayerUi?) {
        _core.value = state?.copy(positionMs = 0)
        _position.value = state?.positionMs ?: 0L
        _progress.value = state?.progress ?: 0f
        _ui.value = state
    }

    private val engineFlow = MutableStateFlow<PlaybackEngine?>(null)
    private var controller: MediaController? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal fun publish(state: PlayerUi?) { setUi(state) }

    private val _notices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** What playback has to tell the listener once (a track passed over because it did not play): shown as a snack. */
    val notices: kotlinx.coroutines.flow.SharedFlow<String> = _notices
    internal fun notice(message: String) { _notices.tryEmit(message) }
    internal fun attach(e: PlaybackEngine) { engineFlow.value = e }
    internal fun detach(e: PlaybackEngine?) {
        if (e != null && engineFlow.value === e) { engineFlow.value = null; setUi(null); controller?.release(); controller = null }
    }

    /**
     * Runs [block] on the engine, starting the service first if needed. A [MediaController] is what starts it: binding
     * through the controller lets Media3 move the service to the foreground itself once playback begins.
     */
    fun withEngine(context: Context, block: (PlaybackEngine) -> Unit) {
        scope.launch {
            val have = engineFlow.value
            if (have != null) { block(have); return@launch }
            connect(context.applicationContext)
            block(engineFlow.filterNotNull().first())
        }
    }

    private suspend fun connect(app: Context) {
        if (controller != null) return
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        controller = suspendCancellableCoroutine { cont ->
            val f = MediaController.Builder(app, token).buildAsync()
            f.addListener({ cont.resumeWith(runCatching { f.get() }) }, ContextCompat.getMainExecutor(app))
        }
    }

    fun playQueue(context: Context, items: List<QItem>, index: Int = 0, from: QueueContext = QueueContext.NONE, shuffled: Boolean = false, startAtMs: Long = 0) =
        withEngine(context) { it.playQueue(items, index, from, shuffled, startAtMs) }

    fun togglePlay(context: Context) = withEngine(context) { it.togglePlay() }
    fun next(context: Context) = withEngine(context) { it.next() }
    fun previous(context: Context) = withEngine(context) { it.previous() }
    fun pause(context: Context) = withEngine(context) { it.pause() }
    fun seekTo(context: Context, ms: Long) = withEngine(context) { it.seekTo(ms) }
    fun setShuffle(context: Context, on: Boolean) = withEngine(context) { it.setShuffle(on) }
    fun cycleRepeat(context: Context) = withEngine(context) { it.cycleRepeat() }
    fun setAutoPlay(context: Context, on: Boolean) = withEngine(context) { it.setAutoPlay(on) }
    fun playFromQueue(context: Context, index: Int) = withEngine(context) { it.playFromQueue(index) }
    fun moveQueueItem(context: Context, from: Int, to: Int) = withEngine(context) { it.moveQueueItem(from, to) }
    /** "Temizle" of the queue; [onCleared] gets what it dropped (null: nothing followed), for [restoreUpcoming]. */
    fun removeQueueItem(context: Context, index: Int, key: String, onRemoved: (QueueRemoval?) -> Unit = {}) = withEngine(context) { onRemoved(it.removeQueueItem(index, key)) }
    fun restoreQueueItem(context: Context, removal: QueueRemoval) = withEngine(context) { it.restoreQueueItem(removal) }
    fun clearUpcoming(context: Context, onCleared: (ClearedUpcoming?) -> Unit = {}) = withEngine(context) { onCleared(it.clearUpcoming()) }
    fun restoreUpcoming(context: Context, cleared: ClearedUpcoming) = withEngine(context) { it.restoreUpcoming(cleared) }
    /**
     * "Sıradaki olarak çal" ([playNext]) and "Kuyruğa ekle" of the track menu (`enqueue`). [onAdded] gets what was added
     * to the queue, for [undoEnqueue]; null when nothing was playing and the track began to play on its own.
     */
    fun enqueue(context: Context, item: QItem, playNext: Boolean, onAdded: (QueueAdd?) -> Unit = {}) = withEngine(context) { onAdded(it.enqueue(item, playNext)) }
    fun undoEnqueue(context: Context, add: QueueAdd) = withEngine(context) { it.undoEnqueue(add) }
    /** Switches the track playing to [source]; [onSwitched] gets the key it had before, when it switched. */
    fun switchSource(context: Context, source: String, onSwitched: (oldKey: String) -> Unit = {}) = withEngine(context) { e ->
        val old = e.current?.key.orEmpty()
        if (e.switchSource(source)) onSwitched(old)
    }
    internal fun debugBreak(context: Context) = withEngine(context) { it.debugBreakStream() }
}

package com.muratkirazkaya.meiro.playback

import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.muratkirazkaya.meiro.data.HistoryEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import kotlin.random.Random

/** A player that does nothing but keep what the engine asks of it (ExoPlayer needs codecs and a network). */
class FakePlayer(looper: Looper) : SimpleBasePlayer(looper) {
    var items: List<MediaItem> = emptyList()
    var ready = false
    var pbState = Player.STATE_IDLE
    var positionMs = 0L
    var suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE
    var volumeNow = 1f
    val commands = mutableListOf<String>()
    fun refresh() = invalidateState()

    override fun getState(): State = State.Builder()
        .setAvailableCommands(
            Player.Commands.Builder().addAll(
                Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SET_VOLUME, Player.COMMAND_GET_VOLUME,
            ).build(),
        )
        .setPlayWhenReady(ready, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackState(pbState)
        .setPlaybackSuppressionReason(suppression)
        .setVolume(volumeNow)
        .setPlaylist(items.mapIndexed { i, m -> MediaItemData.Builder("${m.mediaId}#$i").setMediaItem(m).setDurationUs(200_000_000L).build() })
        .setCurrentMediaItemIndex(0)
        .setContentPositionMs(positionMs)
        .build()

    override fun handleSetVolume(volume: Float): ListenableFuture<*> { volumeNow = volume; return Futures.immediateVoidFuture() }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> { commands += "playWhenReady=$playWhenReady"; ready = playWhenReady; return done() }
    override fun handlePrepare(): ListenableFuture<*> { commands += "prepare"; pbState = Player.STATE_READY; return done() }
    override fun handleStop(): ListenableFuture<*> { commands += "stop"; pbState = Player.STATE_IDLE; return done() }
    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        commands += "set ${mediaItems.first().mediaId} at $startPositionMs"
        items = mediaItems; positionMs = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs; pbState = Player.STATE_IDLE
        return done()
    }
    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        items = items.filterIndexed { i, _ -> i < fromIndex || i >= toIndex }
        if (items.isEmpty()) pbState = Player.STATE_IDLE
        return done()
    }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> { commands += "seek $positionMs"; this.positionMs = positionMs; return done() }
}

/** The engine's playback rules against a fake player and a resolver the test answers by hand. */
@RunWith(RobolectricTestRunner::class)
class PlaybackEngineTest {
    private class Gate(val result: Resolved?) { val d = CompletableDeferred<Resolved>() }

    private class FakeResolver : TrackResolver {
        val gates = HashMap<String, CompletableDeferred<Resolved>>()
        override suspend fun get(item: QItem): Resolved = gates.getOrPut(item.key) { CompletableDeferred() }.await()
        override fun cached(item: QItem): Resolved? = null
        override fun forget(item: QItem) {}
        override fun forgetAll() {}
        fun refuse(key: String, why: String) { gates.getOrPut(key) { CompletableDeferred() }.completeExceptionally(ResolveException(why)) }
        fun answer(key: String, durationMs: Long = 200_000) { gates.getOrPut(key) { CompletableDeferred() }.complete(Resolved("https://audio.test/$key", durationMs, false)) }
    }

    private class MemoryStore : QueueStore {
        var saved: QueueSnapshot? = null
        var writes = 0
        override fun load() = saved
        override fun save(snapshot: QueueSnapshot) { saved = snapshot; writes++ }
    }

    private val looper get() = Looper.getMainLooper()
    private lateinit var scope: CoroutineScope
    private lateinit var player: FakePlayer
    private lateinit var resolver: FakeResolver
    private val ui = ArrayList<PlayerUi?>()
    private val logs = ArrayList<String>()
    private val ended = ArrayList<Triple<String, String, Boolean>>()
    private var sessionChanges = 0
    private lateinit var engine: PlaybackEngine
    private val store = MemoryStore()

    private fun t(n: Int) = QItem(key = "t$n", title = "Track $n", artist = "A", duration = "3:20", thumbnail = "https://lh3.googleusercontent.com/x=w226-h226-l90-rj")
    private val tracks get() = (1..5).map { t(it) }
    private val last get() = ui.last()!!

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        player = FakePlayer(looper)
        resolver = FakeResolver()
        engine = PlaybackEngine(
            ApplicationProvider.getApplicationContext(), player, resolver,
            object : PlayStore { override fun begin(entry: HistoryEntry) {} override fun finish(eventId: String, playedMs: Long, completed: Boolean, reason: String, start: PlayStart) { ended += Triple(reason, start.joined, start.automatic) } },
            "test", scope, { ui += it }, log = { logs += it }, newId = { "id" },
            queueStore = store, io = Dispatchers.Main.immediate, random = Random(7), onSession = { sessionChanges++ },
        )
    }

    @After fun tearDown() { engine.release(); scope.cancel() }

    private fun idle(ms: Long = 0) { if (ms > 0) shadowOf(looper).idleFor(Duration.ofMillis(ms)) else shadowOf(looper).idle() }

    /** A download whose record names no length (the bar stayed at its start): the file's own length is shown. */
    @Test fun aSongWithoutALengthTakesItFromItsFile() {
        engine.playQueue(listOf(t(1).copy(duration = ""), t(2)), 0, QueueContext(name = "L"))
        resolver.answer("t1", durationMs = 0); idle()
        player.positionMs = 50_000; player.pbState = Player.STATE_READY; player.refresh(); idle(1_000)
        assertEquals(200_000L, last.durationMs)
        // A length that is known stays.
        engine.next(); resolver.answer("t2", durationMs = 190_000); idle(1_000)
        assertEquals(190_000L, last.durationMs)
    }

    @Test fun skippingStopsTheOldAudioAtOnceAndNamesTheNewTrackAtOnce() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        resolver.answer("t1"); idle()
        player.positionMs = 50_000; player.pbState = Player.STATE_READY; player.refresh()
        assertTrue(player.ready)
        engine.next()
        idle()
        // The second track is still being found: the first must already be silent, and the title is the second's.
        assertFalse("old audio keeps playing under the new title", player.ready)
        assertEquals("t2", last.item.key)
        assertTrue(last.loading)
        assertEquals("Track 2", engine.sessionMetadata()?.title.toString())
        assertTrue("the session was told about the new track", sessionChanges >= 2)
        resolver.answer("t2"); idle()
        assertTrue(player.ready)
        assertEquals("t2", player.items.first().mediaId)
    }

    @Test fun youTubesRobotCheckStopsTheQueueInsteadOfAskingForEveryTrack() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        resolver.refuse("t1", "ERROR: [youtube] t1: Sign in to confirm you\u2019re not a bot"); idle(5_000)
        assertEquals("t1", last.item.key)
        assertEquals(setOf("t1"), resolver.gates.keys)
        assertEquals("YouTube bu şarkıyı çalmadan önce giriş istiyor.", last.error)
        // Any other failure still moves on, also right after one.
        engine.next(); idle()
        resolver.refuse("t2", "ERROR: [youtube] t2: Video unavailable"); idle(5_000)
        assertEquals("t3", last.item.key)
    }

    @Test fun aPauseDuringPrepStaysPausedAfterTheResolve() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        engine.pause()
        idle()
        assertFalse(last.playing)
        resolver.answer("t1"); idle()
        assertFalse("the track started although the listener paused it while it was found", player.ready)
        assertFalse(last.playing)
        assertEquals(1, player.items.size)
        // And a play after it plays.
        engine.play(); idle()
        assertTrue(player.ready)
    }

    @Test fun aPlayAfterAPauseDuringPrepPlays() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        engine.pause(); engine.play(); idle()
        assertTrue(last.playing)
        resolver.answer("t1"); idle()
        assertTrue(player.ready)
    }

    @Test fun headphonesOutDuringPrepStayPaused() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        idle()
        assertTrue(last.playing)
        org.robolectric.RuntimeEnvironment.getApplication().sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        idle()
        assertFalse("logs=$logs", last.playing)
        resolver.answer("t1"); idle()
        assertFalse(player.ready)
    }

    @Test fun aSeekDuringPrepStartsTheTrackThere() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        engine.seekTo(42_000)
        idle()
        assertEquals(42_000L, last.positionMs)
        resolver.answer("t1"); idle()
        assertTrue(player.commands.any { it == "set t1 at 42000" })
        assertTrue(player.ready)
    }

    @Test fun previousDuringPrepDoesNotLookAtTheOldItemsPosition() {
        engine.playQueue(tracks, 2, QueueContext(name = "L"))
        resolver.answer("t3"); idle()
        player.positionMs = 90_000; player.pbState = Player.STATE_READY; player.refresh()
        engine.next() // t4 is being found while the old item still sits at 90 s
        idle()
        engine.previous()
        idle()
        // Not "restart the track (the old item is past 3 s)": the queue goes back to the track before t4, which is t3.
        assertEquals("t3", last.item.key)
    }

    @Test fun theVeilComesOnlyAfter400Ms() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        idle()
        assertTrue(last.loading)
        assertFalse("shown at once", last.prep)
        idle(300); assertFalse(last.prep)
        idle(150); assertTrue(last.prep)
        resolver.answer("t1"); idle()
        assertFalse(last.prep)
    }

    @Test fun aQuickResolveNeverShowsTheVeil() {
        resolver.answer("t1")
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        idle(1000)
        assertTrue(ui.none { it?.prep == true })
    }

    @Test fun shufflePlayStartsAtARandomTrackInListOrderAndTurnsShuffleOn() {
        val list = (1..20).map { t(it) }
        engine.playQueue(list, 0, QueueContext(name = "L"), shuffled = true)
        idle()
        assertTrue(engine.shuffle)
        assertTrue(last.shuffle)
        // The track playing is first of the arranged queue; the rest holds every other track.
        assertEquals(20, engine.queue.size)
        assertEquals(list.map { it.key }.toSet(), engine.queue.items.map { it.key }.toSet())
        assertEquals(0, engine.queue.index)
        assertTrue("the arranged queue is not the list order", engine.queue.items.map { it.key } != list.map { it.key })
        // Shuffle off puts the list order back, with the track playing where it is in the list.
        val playing = engine.current!!.key
        engine.setShuffle(false)
        assertEquals(list.map { it.key }, engine.queue.items.map { it.key })
        assertEquals(playing, engine.queue.items[engine.queue.index].key)
    }

    @Test fun twoShufflePlaysCanStartAtDifferentTracks() {
        val list = (1..30).map { t(it) }
        val starts = HashSet<String>()
        repeat(6) { engine.playQueue(list, 0, QueueContext(name = "L"), shuffled = true); starts += engine.current!!.key }
        assertTrue("always the same first track: $starts", starts.size > 1)
    }

    @Test fun aSourceSwitchReadsThePositionWhenTheNewAudioIsSet() {
        val both = t(1).copy(source = "ytm", refs = mapOf("sc" to "https://soundcloud.com/a/b"), sources = listOf("ytm", "sc"))
        engine.playQueue(listOf(both), 0, QueueContext(name = "L"))
        resolver.answer("t1"); idle()
        player.positionMs = 10_000; player.pbState = Player.STATE_READY; player.refresh()
        assertTrue(engine.switchSource("sc"))
        idle()
        // The old audio goes on while the other provider is found, so seconds pass before it is ready.
        assertTrue("the old audio of the same track keeps playing", player.ready)
        player.positionMs = 14_000; player.refresh()
        resolver.answer("https://soundcloud.com/a/b"); idle()
        assertTrue("it should resume near 14 s, not 10 s: ${player.commands}", player.commands.any { it == "set https://soundcloud.com/a/b at 14000" })
    }

    @Test fun suppressionShowsPlayWhilePhoneRings() {
        engine.playQueue(tracks, 0, QueueContext(name = "L"))
        resolver.answer("t1"); idle()
        player.pbState = Player.STATE_READY; player.refresh()
        assertTrue(last.playing)
        player.suppression = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS; player.refresh(); idle()
        assertFalse("the button shows pause while a call holds the audio", last.playing)
        player.suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE; player.refresh(); idle()
        assertTrue(last.playing)
    }

    @Test fun theSessionIsToldWhenTheQueueGainsANext() {
        engine.playQueue(listOf(t(1)), 0, QueueContext(name = "L"))
        idle()
        val before = sessionChanges
        assertFalse(engine.hasNext())
        engine.enqueue(t(2), false)
        idle()
        assertTrue(engine.hasNext())
        assertTrue("no refresh after the queue changed", sessionChanges > before)
    }

    @Test fun theQueueIsKeptAndComesBackPausedAtItsPosition() {
        engine.playQueue(tracks, 1, QueueContext(name = "Gece"))
        resolver.answer("t2"); idle()
        player.positionMs = 61_000; player.pbState = Player.STATE_READY; player.refresh()
        engine.pause(); idle()
        val saved = store.saved
        assertNotNull(saved)
        assertEquals(1, saved!!.index)
        assertEquals(61_000L, saved.positionMs)
        assertEquals(5, saved.items.size)
        engine.release()
        // A new process: the saved queue is restored, nothing plays, nothing is resolved.
        val player2 = FakePlayer(looper)
        val ui2 = ArrayList<PlayerUi?>()
        val e2 = PlaybackEngine(
            ApplicationProvider.getApplicationContext(), player2, resolver,
            object : PlayStore { override fun begin(entry: HistoryEntry) {} override fun finish(eventId: String, playedMs: Long, completed: Boolean, reason: String, start: PlayStart) {} },
            "test", scope, { ui2 += it }, log = {}, newId = { "id" }, queueStore = MemoryStore(), io = Dispatchers.Main.immediate,
        )
        e2.restore(store.load())
        idle()
        val u = ui2.last()!!
        assertEquals("t2", u.item.key)
        assertFalse(u.playing)
        assertEquals(61_000L, u.positionMs)
        assertEquals("Gece", u.queue.context.name)
        assertEquals(5, u.queue.items.size)
        assertTrue(player2.items.isEmpty())
        // Play starts the track at the saved position.
        e2.play(); resolver.answer("t2"); idle()
        assertTrue(player2.commands.any { it == "set t2 at 61000" })
        assertTrue(player2.ready)
        e2.release()
    }

    @Test fun shuffleModeAndItsListOrderSurviveARestart() {
        val list = (1..8).map { t(it) }
        engine.playQueue(list, 0, QueueContext(name = "L"), shuffled = true); idle()
        engine.cycleRepeat()
        val saved = QueueJson.decode(QueueJson.encode(store.saved!!))!!
        assertTrue(saved.shuffle)
        assertEquals(RepeatMode.Queue, saved.repeat)
        assertEquals(list.map { it.key }, saved.kept.map { it.key })
        val q = Queue()
        q.load(saved.items, saved.index, saved.context, saved.recStart, saved.generated, saved.playNext, saved.kept)
        q.restoreQueue()
        assertEquals(list.map { it.key }, q.items.map { it.key })
    }

    @Test fun anEmptyOrBrokenFileRestoresNothing() {
        assertNull(QueueJson.decode(""))
        assertNull(QueueJson.decode("{"))
        assertNull(QueueJson.decode("{\"items\":[]}"))
        engine.restore(null)
        assertTrue(ui.isEmpty() || ui.last() == null)
    }

    // W8 item 4: "Ses seviyesini dengele": the loud track is played quieter by what YouTube states, and the log says by how much.
    @Test fun aLoudTrackIsPlayedQuieterWhileNormalisingIsOn() {
        var on = true
        val e = PlaybackEngine(
            ApplicationProvider.getApplicationContext(), player, resolver,
            object : PlayStore { override fun begin(entry: HistoryEntry) {} override fun finish(eventId: String, playedMs: Long, completed: Boolean, reason: String, start: PlayStart) {} },
            "test", scope, { ui += it }, log = { logs += it }, newId = { "id" }, queueStore = MemoryStore(), io = Dispatchers.Main.immediate,
            normalize = { on }, loudness = LoudnessSource { item -> if (item.key == "t1") 6f else null },
        )
        e.playQueue(tracks, 0, QueueContext(name = "L"))
        resolver.answer("t1"); idle()
        player.pbState = Player.STATE_READY; player.ready = true; player.refresh(); idle()
        assertEquals(Loudness.volumeFor(6f), player.volumeNow, 0.001f)
        assertTrue(logs.toString(), logs.any { it.startsWith("loudness: t1 loudnessDb=6.0 gain -6.0 dB volume=0.501") })
        // Off, the volume goes back to 1 at once.
        on = false
        e.applyLoudness(); idle()
        assertEquals(1f, player.volumeNow, 0f)
        assertTrue(logs.toString(), logs.any { it.startsWith("loudness: off, volume 1") })
        e.release()
    }

    private fun hear(key: String) {
        resolver.answer(key); idle()
        player.pbState = Player.STATE_READY; player.refresh(); idle()
    }

    // Contract section 4: why each play ended, how the song came to be played, and whether it began by itself.
    @Test fun eachPlaySaysHowItEndedAndHowItBegan() {
        engine.playQueue(tracks, 0, QueueContext(ContextKind.Album, "MPRE1", "Albüm")); hear("t1")
        engine.next(); hear("t2")
        engine.previous(); hear("t1")
        engine.enqueue(t(9), playNext = true); idle()
        player.pbState = Player.STATE_ENDED; player.refresh(); idle(); hear("t9") // its end: the one put next by hand
        engine.playFromQueue(3); hear("t3")
        engine.release()
        assertEquals(
            listOf(
                Triple("next", "", false), Triple("previous", "", false), Triple("finished", "", false),
                Triple("picked", "queue", true), Triple("stopped", "", false),
            ),
            ended,
        )
    }

    @Test fun aSongPutInTheQueueByHandStaysOneThroughARestart() {
        engine.playQueue(tracks, 0, QueueContext(ContextKind.Album, "MPRE1", "Albüm")); idle()
        engine.enqueue(t(9), playNext = false); idle()
        val saved = QueueJson.decode(QueueJson.encode(store.saved!!))!!
        assertEquals(mapOf(t(9).queueKey() to "queue"), saved.joined)
    }
}

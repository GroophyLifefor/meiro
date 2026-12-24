package com.muratkirazkaya.meiro.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.muratkirazkaya.meiro.CHROME_UA
import com.muratkirazkaya.meiro.MainActivity
import com.muratkirazkaya.meiro.MeiroApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The app's playback service: a Media3 [MediaSessionService] around one ExoPlayer (HLS included), which gives the
 * media notification, the lock screen controls, audio focus and the pause when headphones are pulled out. The
 * queue lives in [PlaybackEngine]; the session's player is a [ForwardingPlayer] that sends next/previous to the
 * engine, because ExoPlayer itself holds only the track playing and the one preloaded after it.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var exo: ExoPlayer? = null
    @Volatile private var engine: PlaybackEngine? = null
    private var queuePlayer: QueuePlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(CHROME_UA)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val player = ExoPlayer.Builder(this, EqualizedRenderers(this))
            // DefaultDataSource reads downloaded and cached files (file://) as well as the network.
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo = player
        // The notification and the lock screen open the full player (the shell reads the request; see LinkInbox).
        val open = com.muratkirazkaya.meiro.links.LinkInbox.showIntent(this, com.muratkirazkaya.meiro.links.LinkInbox.PLAYER)
        // The notification's small icon, which the lock screen's media controls show for the app (the mock's Meiro mark).
        setMediaNotificationProvider(androidx.media3.session.DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(com.muratkirazkaya.meiro.R.drawable.ic_notification_meiro) })
        val qp = QueuePlayer(player)
        queuePlayer = qp
        session = MediaSession.Builder(this, qp).setSessionActivity(open)
            .setBitmapLoader(androidx.media3.session.CacheBitmapLoader(TrimmedArtLoader(androidx.media3.datasource.DataSourceBitmapLoader(this))))
            .build()
        scope.launch {
            val container = (application as MeiroApplication).container()
            val store = FileQueueStore(queueFile(this@PlaybackService))
            val e = PlaybackEngine(
                this@PlaybackService, player, AudioResolver(this@PlaybackService, scope, local = container::localAudio, lowQuality = container::lowQualityNow, longLived = true),
                container.playStore(), container.engine.deviceName, scope, PlaybackHost::publish,
                upNextSource = container.upNextSource, suggestions = container::suggestionPicks,
                autoPlayInitially = container.autoPlay(), saveAutoPlay = container::saveAutoPlay,
                audio = container.audioHooks, reachable = { com.muratkirazkaya.meiro.downloads.Online.reachable() },
                notice = PlaybackHost::notice,
                queueStore = store,
                onSession = { queuePlayer?.refresh() },
                resumePoints = ResumePoints.of(ResumePoints.file(this@PlaybackService)),
                normalize = container::loudnessOn, loudness = container.loudnessSource,
            )
            engine = e
            // The last run's queue shows in the mini player, paused (nothing is resolved until play).
            e.restore(store.load())
            PlaybackHost.attach(e)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        PlaybackHost.detach(engine)
        engine?.release(); engine = null
        session?.release(); session = null
        exo?.release(); exo = null
        scope.cancel()
        super.onDestroy()
    }

    /** The lock screen's picture: a YouTube video thumbnail (4:3 with black bars) loses its bars, as the app's covers do. */
    private class TrimmedArtLoader(private val inner: androidx.media3.common.util.BitmapLoader) : androidx.media3.common.util.BitmapLoader by inner {
        override fun loadBitmap(uri: android.net.Uri): com.google.common.util.concurrent.ListenableFuture<android.graphics.Bitmap> =
            com.google.common.util.concurrent.Futures.transform(
                inner.loadBitmap(uri),
                { b -> if (b != null && com.muratkirazkaya.meiro.ui.components.isVideoThumbnail(uri.toString())) trim(b) else b },
                com.google.common.util.concurrent.MoreExecutors.directExecutor(),
            )

        private fun trim(b: android.graphics.Bitmap): android.graphics.Bitmap {
            val (top, bottom) = com.muratkirazkaya.meiro.ui.components.LetterboxTrim.darkBands(b)
            val h = b.height - top - bottom
            return if ((top == 0 && bottom == 0) || h <= 0) b else android.graphics.Bitmap.createBitmap(b, 0, top, b.width, h)
        }
    }

    /**
     * What the system's controls see: a player with a next and a previous track whenever the queue has them, and the
     * track the engine is loading as soon as it is chosen (ExoPlayer still holds the old item until the audio is found).
     */
    private inner class QueuePlayer(p: Player) : ForwardingPlayer(p) {
        private val listeners = java.util.concurrent.CopyOnWriteArraySet<Player.Listener>()
        override fun addListener(listener: Player.Listener) { listeners.add(listener); super.addListener(listener) }
        override fun removeListener(listener: Player.Listener) { listeners.remove(listener); super.removeListener(listener) }

        override fun getMediaMetadata(): MediaMetadata = engine?.sessionMetadata() ?: super.getMediaMetadata()

        /** Tells the session that the commands or the metadata it reads from this player changed (the player itself cannot know). */
        fun refresh() {
            val commands = availableCommands
            val metadata = mediaMetadata
            for (l in listeners) { l.onAvailableCommandsChanged(commands); l.onMediaMetadataChanged(metadata) }
        }

        override fun getAvailableCommands(): Player.Commands {
            val e = engine ?: return super.getAvailableCommands()
            val b = super.getAvailableCommands().buildUpon()
            if (e.hasNext()) b.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) else b.removeAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            if (e.hasPrevious()) b.addAll(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            return b.build()
        }

        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
        override fun hasNextMediaItem(): Boolean = engine?.hasNext() ?: super.hasNextMediaItem()
        override fun hasPreviousMediaItem(): Boolean = engine?.hasPrevious() ?: super.hasPreviousMediaItem()
        override fun seekToNext() { engine?.next() ?: super.seekToNext() }
        override fun seekToNextMediaItem() { engine?.next() ?: super.seekToNextMediaItem() }
        override fun seekToPrevious() { engine?.previous() ?: super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { engine?.previous() ?: super.seekToPreviousMediaItem() }
        override fun play() { engine?.play() ?: super.play() }
        override fun pause() { engine?.pause() ?: super.pause() }
    }

    companion object {
        /** The saved queue's file (`QueueStore`), and whether a cold start has anything to show. */
        fun queueFile(context: android.content.Context) = java.io.File(context.filesDir, "queue.json")
    }
}

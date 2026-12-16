package com.muratkirazkaya.meiro.links

import android.content.Intent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * The links the activity was started with (W7): a VIEW of a YouTube, YouTube Music or SoundCloud address, or a SEND of text
 * that holds one. They wait here until the shell is on screen (a cold start goes through the sign-in screen first), then
 * the shell opens the page or plays the track; a link Meiro cannot open arrives as [Request.Unknown] and gets a snack.
 */
object LinkInbox {
    sealed interface Request {
        data class Open(val link: Link) : Request
        data object Unknown : Request
        /** A notification's tap: the full player ([PLAYER]) or İndirilenler ([DOWNLOADS]). */
        data class Show(val where: String) : Request
    }

    const val ACTION_SHOW = "com.muratkirazkaya.meiro.SHOW"
    private const val EXTRA_WHERE = "where"
    const val PLAYER = "player"
    const val DOWNLOADS = "downloads"

    /**
     * What a notification starts: the app at [where]. An own action and its own request code per place, so the media
     * notification's and the download notification's PendingIntents are two (Android keeps one per action and code).
     */
    fun showIntent(context: android.content.Context, where: String): android.app.PendingIntent {
        val i = Intent(context, com.muratkirazkaya.meiro.MainActivity::class.java).setAction(ACTION_SHOW).putExtra(EXTRA_WHERE, where)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return android.app.PendingIntent.getActivity(
            context, if (where == PLAYER) 21 else 22, i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private val channel = Channel<Request>(Channel.UNLIMITED)
    val requests = channel.receiveAsFlow()

    /** The request an intent makes, or null for an intent that is no link (a plain launch, the notification's). */
    fun of(intent: Intent?): Request? {
        intent ?: return null
        if (intent.action == ACTION_SHOW) return intent.getStringExtra(EXTRA_WHERE)?.let { Request.Show(it) }
        val link = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { Link.parse(it) ?: return Request.Unknown } ?: return null
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
                Link.fromText(text) ?: return Request.Unknown
            }
            else -> return null
        }
        return Request.Open(link)
    }

    /** Queues the intent's request; true when it made one. The intent is marked as used so a rotation does not open it again. */
    fun offer(intent: Intent?): Boolean {
        val r = of(intent) ?: return false
        channel.trySend(r)
        intent?.action = Intent.ACTION_MAIN
        intent?.data = null
        intent?.removeExtra(Intent.EXTRA_TEXT)
        intent?.removeExtra(EXTRA_WHERE)
        return true
    }
}

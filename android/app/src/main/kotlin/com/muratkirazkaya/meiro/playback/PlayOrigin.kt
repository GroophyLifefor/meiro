package com.muratkirazkaya.meiro.playback

import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.sync.Origin
import com.muratkirazkaya.meiro.sync.OriginKind
import com.muratkirazkaya.meiro.sync.libraryServerId

/**
 * What the engine knows of how a play began: the queue's list, whether the song came into the queue another way
 * ([joined]: [OriginKind.QUEUE] by hand, [OriginKind.RADIO] generated after it), and whether it began by itself.
 */
data class PlayStart(val context: QueueContext = QueueContext.NONE, val joined: String = "", val automatic: Boolean = false)

/** The play's origin as the server keeps it, null when nothing is known of it. [list] finds a list by its local id. */
fun PlayStart.origin(list: (String) -> Library?): Origin? {
    if (joined.isNotEmpty()) return Origin(joined)
    val name = context.name.take(MAX_ORIGIN_NAME)
    return when (context.kind) {
        ContextKind.None -> null
        ContextKind.Playlist, ContextKind.Mix -> {
            val lib = list(context.id)
            when {
                lib != null && lib.serverMade -> Origin(OriginKind.MIX, lib.origin.providerId, name)
                context.kind == ContextKind.Mix -> Origin(OriginKind.MIX, OWN_MIX_ID, name) // the phone's own Daily mix
                else -> Origin(OriginKind.LIST, libraryServerId(context.id, lib?.serverId.orEmpty()), name)
            }
        }
        ContextKind.YtmList -> Origin(OriginKind.PLAYLIST, context.id, name)
        ContextKind.Album -> Origin(OriginKind.ALBUM, context.id, name)
        ContextKind.Artist, ContextKind.MbArtist -> Origin(OriginKind.ARTIST, context.id, name)
        ContextKind.Search -> Origin(OriginKind.SEARCH, name = context.id.take(MAX_ORIGIN_NAME)) // the query, not the line shown
        ContextKind.History -> Origin(OriginKind.HISTORY)
        ContextKind.Downloads -> Origin(OriginKind.DOWNLOADS)
        ContextKind.Home -> Origin(OriginKind.HOME)
        ContextKind.Related -> Origin(OriginKind.RELATED)
        ContextKind.Queue -> Origin(OriginKind.QUEUE)
        ContextKind.Link -> Origin(OriginKind.LINK, name = name)
    }
}

private const val MAX_ORIGIN_NAME = 200
private const val OWN_MIX_ID = "daily-mix"

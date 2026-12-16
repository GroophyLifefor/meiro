package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.playback.ContextKind
import com.muratkirazkaya.meiro.playback.QueueContext
import com.muratkirazkaya.meiro.ui.components.ListRowData
import com.muratkirazkaya.meiro.ui.components.TileData

/**
 * The queue's context as the lists and tiles name themselves: a Meiro list or the Daily mix by its id, a YouTube Music
 * list as `ytm:pl:<id>`, a saved album as `ytm:al:<id>`. "" for a context that is no row of the Library or Home.
 */
fun QueueContext.rowKey(): String = when (kind) {
    ContextKind.Playlist, ContextKind.Mix -> id
    ContextKind.YtmList -> YtmMapping.PLAYLIST_PREFIX + id
    ContextKind.Album -> YtmMapping.ALBUM_PREFIX + id
    else -> ""
}

/** The rows with the one the queue plays from marked ([ListRowData.now]); the rows themselves when nothing matches. */
fun List<ListRowData>.markingPlaying(context: QueueContext?): List<ListRowData> {
    val key = context?.rowKey().orEmpty()
    if (key.isEmpty() || none { it.id == key }) return this
    return map { if (it.id == key) it.copy(now = true) else it }
}

/** The tiles with the one the queue plays from marked ([TileData.now]). */
fun List<TileData>.markingTilesPlaying(context: QueueContext?): List<TileData> {
    val key = context?.rowKey().orEmpty()
    if (key.isEmpty() || none { it.key == key }) return this
    return map { if (it.key == key) it.copy(now = true) else it }
}

/** Whether the queue plays from the list [context] names: the page of that list shows pause while it plays. */
fun QueueContext?.isPlayingFrom(page: QueueContext): Boolean = this != null && matches(page)

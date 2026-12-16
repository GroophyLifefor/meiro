package com.muratkirazkaya.meiro.playback

import com.muratkirazkaya.meiro.data.Source

enum class Kind { Track, Video }

/**
 * A track in the queue (the parts of the desktop's `youtube.MusicItem` playback uses). [key] is the video ID for
 * YouTube Music and the page URL for SoundCloud (`streamKey`); [duration] is the row's own text ("3:17").
 */
data class QItem(
    val source: String = Source.YTM,
    val key: String = "",
    val title: String = "",
    val artist: String = "",
    val duration: String = "",
    val thumbnail: String = "",
    val kind: Kind = Kind.Track,
    /** The providers the track is available from (the row's source icons); empty means only [source]. */
    val sources: List<String> = emptyList(),
    /** The track's key at each provider it is held by ([Source] to video ID or page URL), so it can switch providers. */
    val refs: Map<String, String> = emptyMap(),
    /** Why Meiro suggests the track (a Daily mix pick's reason) when the queue gained it as a suggestion; else "". */
    val why: String = "",
    /** The album the row names, when it names one (LRCLIB's exact lookup takes it); "" otherwise. */
    val album: String = "",
    /** YouTube Music's browse id of that album (`MPREb_...`), "" when the row does not carry it: "Albüme git" goes there without a search. */
    val albumId: String = "",
    /** The browse id of the first artist the row credits (`UC...`), "" when unknown: "Sanatçıya git" goes there without a search. */
    val artistId: String = "",
) {
    /** The queue's identity of a track (`Key()`): empty names no track. */
    fun queueKey(): String = key

    /** The provider the track plays from (`resolveSource`): YouTube Music unless it says otherwise. */
    fun provider(): String = source.ifEmpty { Source.YTM }

    fun durationMs(): Long = parseDurationMs(duration)

    /** The key the track has at [src] (`RefFor`): its own for the provider it plays from, else a known ref, else null. */
    fun refFor(src: String): String? = if (src == provider()) key else refs[src]?.takeIf { it.isNotEmpty() }

    /** The providers the track is held by: [sources], the refs and the one it plays from. */
    fun providers(): Set<String> = (sources + refs.keys + provider()).toSet()

    companion object {
        /** `ytm:<videoId>` or `sc:<page url>` (the debug entry form), optionally `|title|artist|m:ss|cover url`. */
        fun parse(spec: String): QItem? {
            val parts = spec.split('|')
            val head = parts[0].trim()
            val (source, key) = when {
                head.startsWith("ytm:") -> Source.YTM to head.removePrefix("ytm:")
                head.startsWith("sc:") -> Source.SOUNDCLOUD to head.removePrefix("sc:")
                else -> return null
            }
            if (key.isEmpty()) return null
            return QItem(source, key, parts.getOrNull(1).orEmpty(), parts.getOrNull(2).orEmpty(), parts.getOrNull(3).orEmpty(), thumbnail = parts.getOrNull(4).orEmpty())
        }
    }
}

/** `playback.go` parseDuration: "3:42" or "1:02:03", 0 for anything else. */
fun parseDurationMs(text: String): Long {
    val parts = text.trim().split(":")
    if (parts.size < 2 || parts.size > 3) return 0
    var total = 0L
    for (p in parts) {
        val v = p.toIntOrNull() ?: return 0
        if (v < 0) return 0
        total = total * 60 + v
    }
    return total * 1000
}

/** `playback.go` clock: a position as "3:42" or "1:02:03". */
fun clockText(ms: Long): String {
    val total = (maxOf(ms, 0) / 1000).toInt()
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

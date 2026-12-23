package com.muratkirazkaya.meiro.playback

/** Port of `internal/ytdlp` `durationOf`: the `dur` query parameter of a media URL, in seconds (float), 0 if absent. */
/**
 * Until when a media URL is reused, in epoch milliseconds: an hour before the `expire` it carries, so a long track
 * started late still plays to its end. Null when the URL does not say.
 */
fun usableUntilMs(url: String): Long? =
    url.substringAfter('?', "").split('&').firstOrNull { it.startsWith("expire=") }
        ?.substringAfter('=')?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 - URL_EXPIRY_MARGIN_MS }

const val URL_EXPIRY_MARGIN_MS = 60 * 60 * 1000L

fun durationMsFromUrl(url: String): Long {
    val q = url.substringAfter('?', "")
    if (q.isEmpty()) return 0
    for (pair in q.split('&')) {
        val k = pair.substringBefore('=')
        if (k == "dur") return ((pair.substringAfter('=', "").toDoubleOrNull() ?: return 0) * 1000).toLong().coerceAtLeast(0)
    }
    return 0
}

package com.muratkirazkaya.meiro.links

import java.net.URI
import java.net.URLDecoder

/**
 * What a link or a shared text opens (W7): a track to play, or a page. Pure, so the JVM tests read it: [parse] answers
 * null for anything Meiro cannot open (an unknown youtube.com page, a SoundCloud profile, text with no link), and the app
 * says so in a snack instead of failing.
 */
sealed interface Link {
    /** A YouTube Music (or YouTube) video: it plays. */
    data class YtmTrack(val videoId: String) : Link
    /** A SoundCloud track page: it plays. */
    data class ScTrack(val url: String) : Link
    /** A SoundCloud set: its tracks are read and the first plays. */
    data class ScSet(val url: String) : Link
    data class YtmList(val id: String) : Link
    data class Album(val id: String) : Link
    data class Artist(val id: String) : Link

    companion object {
        /** The hosts of YouTube's own site; only their watch pages are Meiro's. */
        private val YOUTUBE = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
        private val SOUNDCLOUD = setOf("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com")

        /** SoundCloud's first path parts that are its own pages, not a user's name. */
        private val SC_RESERVED = setOf(
            "discover", "stream", "you", "upload", "search", "charts", "pages", "settings", "messages", "notifications", "feed", "mobile", "people", "terms-of-use",
        )

        /** SoundCloud's second path parts that are a user's tabs, not a track. */
        private val SC_TABS = setOf("tracks", "albums", "popular-tracks", "reposts", "likes", "following", "followers", "comments", "spotlight")

        /** The link of the first web address in [text] (what a share sends: "Title https://..."), or null. */
        fun fromText(text: String): Link? {
            val url = Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';') ?: return null
            return parse(url)
        }

        fun parse(url: String): Link? {
            val uri = try { URI(url.trim()) } catch (_: Exception) { return null }
            if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
            val host = uri.host?.lowercase() ?: return null
            val parts = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }.map { decode(it) }
            val query = query(uri.rawQuery)
            return when {
                host == "youtu.be" -> parts.firstOrNull()?.takeIf { validVideo(it) }?.let { YtmTrack(it) }
                host == "music.youtube.com" -> music(parts, query)
                host in YOUTUBE -> if (parts.firstOrNull() == "watch") query["v"]?.takeIf { validVideo(it) }?.let { YtmTrack(it) } else null
                host in SOUNDCLOUD -> soundcloud(parts, "https://soundcloud.com/" + parts.joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") })
                else -> null
            }
        }

        private fun music(parts: List<String>, query: Map<String, String>): Link? = when (parts.firstOrNull()) {
            "watch" -> query["v"]?.takeIf { validVideo(it) }?.let { YtmTrack(it) }
            "playlist" -> query["list"]?.takeIf { it.isNotBlank() }?.let { YtmList(it) }
            "browse", "channel" -> parts.getOrNull(1)?.let { id ->
                when {
                    id.startsWith("MPREb") -> Album(id)
                    id.startsWith("UC") || id.startsWith("MPLA") -> Artist(id)
                    id.startsWith("VL") -> YtmList(id.removePrefix("VL"))
                    else -> null
                }
            }
            else -> null
        }

        private fun soundcloud(parts: List<String>, canonical: String): Link? {
            if (parts.size < 2 || parts[0] in SC_RESERVED) return null
            if (parts[1] == "sets") return if (parts.size >= 3) ScSet(canonical) else null
            if (parts[1] in SC_TABS) return null
            return if (parts.size == 2) ScTrack(canonical) else null
        }

        private fun validVideo(id: String) = id.length in 6..20 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        private fun decode(s: String) = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { s }

        private fun query(raw: String?): Map<String, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            val m = LinkedHashMap<String, String>()
            for (kv in raw.split('&')) {
                val i = kv.indexOf('=')
                val k = if (i < 0) kv else kv.substring(0, i)
                val v = if (i < 0) "" else kv.substring(i + 1)
                if (k.isNotEmpty() && k !in m) m[k] = try { URLDecoder.decode(v, "UTF-8") } catch (_: Exception) { v }
            }
            return m
        }
    }
}

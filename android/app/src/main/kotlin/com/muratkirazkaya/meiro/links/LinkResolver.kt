package com.muratkirazkaya.meiro.links

import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.playback.QItem
import com.muratkirazkaya.meiro.youtube.MusicItem
import com.muratkirazkaya.meiro.youtube.YtmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * The tracks a track or set link plays (W7): the title and artist of a YouTube Music video come from its `next` page, a
 * SoundCloud track's from SoundCloud's oEmbed answer, a set's tracks from yt-dlp's listing. A link whose details cannot be
 * read still plays: its row says what the address says.
 */
class LinkResolver(
    private val ytm: YtmClient,
    private val soundCloudSet: suspend (String) -> List<MusicItem>,
    private val toQItem: (MusicItem) -> QItem,
    private val http: OkHttpClient = YtmClient.defaultHttp(),
    private val log: (String) -> Unit = {},
) {
    /** The queue a track or set link plays; empty when nothing could be found for it. */
    suspend fun tracks(link: Link): List<QItem> = when (link) {
        is Link.YtmTrack -> listOf(ytmTrack(link.videoId))
        is Link.ScTrack -> listOf(scTrack(link.url))
        is Link.ScSet -> try { withTimeout(SET_TIMEOUT_MS) { soundCloudSet(link.url) }.filter { it.isTrack() }.map(toQItem) } catch (e: kotlinx.coroutines.CancellationException) {
            if (e is kotlinx.coroutines.TimeoutCancellationException) emptyList() else throw e
        } catch (e: Exception) { log("link: set ${link.url} failed: ${e.message}"); emptyList() }
        else -> emptyList()
    }

    private suspend fun ytmTrack(id: String): QItem {
        val found = try {
            withTimeout(TRACK_TIMEOUT_MS) { ytm.upNext(id).items.firstOrNull { it.videoId == id } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (e is kotlinx.coroutines.TimeoutCancellationException) null else throw e
        } catch (e: Exception) { log("link: details of $id failed: ${e.message}"); null }
        return found?.let(toQItem) ?: QItem(source = Source.YTM, key = id, title = "YouTube Music parçası", sources = listOf(Source.YTM), refs = mapOf(Source.YTM to id))
    }

    private suspend fun scTrack(url: String): QItem {
        val meta = try { withTimeout(TRACK_TIMEOUT_MS) { oembed(url) } } catch (e: kotlinx.coroutines.CancellationException) {
            if (e is kotlinx.coroutines.TimeoutCancellationException) null else throw e
        } catch (e: Exception) { log("link: oembed $url failed: ${e.message}"); null }
        val slug = url.removePrefix("https://soundcloud.com/").split('/')
        val title = meta?.first ?: slug.getOrNull(1).orEmpty().replace('-', ' ').replaceFirstChar { it.uppercase() }
        val artist = meta?.second ?: slug.getOrNull(0).orEmpty()
        return QItem(source = Source.SOUNDCLOUD, key = url, title = title, artist = artist, thumbnail = meta?.third.orEmpty(), sources = listOf(Source.SOUNDCLOUD), refs = mapOf(Source.SOUNDCLOUD to url))
    }

    /** SoundCloud's oEmbed: the title ("Track by Artist" without its tail), the artist and the picture. */
    private suspend fun oembed(url: String): Triple<String, String, String>? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://soundcloud.com/oembed?format=json&url=" + java.net.URLEncoder.encode(url, "UTF-8")).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val o = JSONObject(r.body?.string().orEmpty())
            val artist = o.optString("author_name")
            val title = o.optString("title").removeSuffix(" by $artist").ifEmpty { return@use null }
            Triple(title, artist, o.optString("thumbnail_url"))
        }
    }

    companion object {
        const val TRACK_TIMEOUT_MS = 8_000L
        const val SET_TIMEOUT_MS = 60_000L
    }
}

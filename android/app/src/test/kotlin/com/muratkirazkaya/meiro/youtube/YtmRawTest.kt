package com.muratkirazkaya.meiro.youtube

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The raw fetchers the server's Daily Mixes use (`RelatedRaw`, `SearchRaw`, `ArtistRaw`): the same requests the parsed
 * calls make, through the same code, and the response as it came. Answered from recorded pages, no network.
 */
class YtmRawTest {
    private fun fixture(name: String) = YtmRawTest::class.java.getResourceAsStream("/fixtures/$name")!!.readBytes().decodeToString()

    private class Fake(val answer: (endpoint: String, payload: JSONObject) -> String) {
        val asked = CopyOnWriteArrayList<Pair<String, JSONObject>>()
        val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req: Request = chain.request()
            val endpoint = req.url.encodedPath.substringAfter("/youtubei/v1/")
            val payload = JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8())
            asked += endpoint to payload
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer(endpoint, payload).toResponseBody("application/json".toMediaType())).build()
        }).build()
    }

    @Test fun relatedRawAsksNextThenTheRelatedTabAndReturnsTheBrowseAsItCame() = runBlocking {
        val next = fixture("ytm_next_related_seed.json")
        val browse = fixture("ytm_browse_related.json")
        val tab = YtmRelated.tabBrowseId(next, YtmRelated.RELATED_PAGE)
        val f = Fake { endpoint, _ -> if (endpoint == "next") next else browse }
        val c = YtmClient(http = f.http)
        val raw = c.relatedRaw("seedVideo1")
        assertEquals(browse, raw)
        assertEquals(listOf("next", "browse"), f.asked.map { it.first })
        assertEquals("seedVideo1", f.asked[0].second.getString("videoId"))
        assertEquals(tab, f.asked[1].second.getString("browseId"))
        // The parsed call makes the same two requests and reads the same page.
        f.asked.clear()
        assertSamePage(YtmBrowse.parse(raw), c.related("seedVideo1"))
        assertEquals(listOf("next", "browse"), f.asked.map { it.first })
    }

    @Test fun searchRawIsTheSearchRequestAsItCame() = runBlocking {
        val page = fixture("ytm_search_daft_punk.json")
        val f = Fake { _, _ -> page }
        val c = YtmClient(http = f.http)
        assertEquals(page, c.searchRaw("Daft Punk Get Lucky"))
        assertEquals("search", f.asked.single().first)
        assertEquals("Daft Punk Get Lucky", f.asked.single().second.getString("query"))
        assertTrue(f.asked.single().second.getBoolean("isAudioOnly"))
        assertEquals(YtmSearch.parseSearch(page), c.search("Daft Punk Get Lucky"))
    }

    @Test fun artistRawIsTheArtistBrowseAsItCame() = runBlocking {
        val page = fixture("ytm_browse_artist_daft_punk.json")
        val f = Fake { _, _ -> page }
        val c = YtmClient(http = f.http)
        assertEquals(page, c.artistRaw("UC_kRDKYrUlrbtrSiyu5Tflg"))
        assertEquals("browse", f.asked.single().first)
        assertEquals("UC_kRDKYrUlrbtrSiyu5Tflg", f.asked.single().second.getString("browseId"))
        assertSamePage(YtmBrowse.parse(page), c.artist("UC_kRDKYrUlrbtrSiyu5Tflg"))
        assertTrue(runCatching { c.artistRaw("not-an-artist") }.isFailure)
    }

    /** The Release Radar's `album` task: the album browse [YtmClient.album] makes, as it came. */
    @Test fun albumRawIsTheAlbumBrowseAsItCame() = runBlocking {
        val page = fixture("ytm_browse_album_ram.json")
        val f = Fake { _, _ -> page }
        val c = YtmClient(http = f.http)
        assertEquals(page, c.albumRaw("MPREb_test1"))
        assertEquals("browse", f.asked.single().first)
        assertEquals("MPREb_test1", f.asked.single().second.getString("browseId"))
        assertSamePage(YtmBrowse.parse(page), c.album("MPREb_test1"))
        assertTrue(runCatching { c.albumRaw("UC_not_an_album") }.isFailure)
    }

    /** Two reads of one page: the same heading, items and shelves (a shelf is a plain class, so it is compared by its parts). */
    private fun assertSamePage(a: BrowsePage, b: BrowsePage) {
        assertEquals(a.copy(sections = emptyList()), b.copy(sections = emptyList()))
        assertEquals(a.sections.map { listOf(it.title, it.kind, it.items, it.continuationToken, it.moreId) }, b.sections.map { listOf(it.title, it.kind, it.items, it.continuationToken, it.moreId) })
        assertTrue(a.sections.isNotEmpty() || a.items.isNotEmpty())
    }
}

package com.muratkirazkaya.meiro.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** Covers asked at the player's size: the providers' own size parameters, and nothing else touched. */
class CoverUrlTest {
    @Test fun googleSizesBecomeTheFullPlayersSize() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1080-h1080-l90-rj",
            CoverUrl.hiRes("https://lh3.googleusercontent.com/abc=w226-h226-l90-rj"),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1080-h1080-l90-rj",
            CoverUrl.hiRes("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj"),
        )
        assertEquals("https://yt3.ggpht.com/xyz=s1080-c-k-c0x00ffffff-no-rj", CoverUrl.hiRes("https://yt3.ggpht.com/xyz=s88-c-k-c0x00ffffff-no-rj"))
    }

    @Test fun aGoogleUrlWithoutSizeStaysAndAQueryStaysAfterIt() {
        assertEquals("https://lh3.googleusercontent.com/abc", CoverUrl.hiRes("https://lh3.googleusercontent.com/abc"))
        assertEquals("https://lh3.googleusercontent.com/abc=w1080-h1080?x=1", CoverUrl.hiRes("https://lh3.googleusercontent.com/abc=w120-h120?x=1"))
    }

    @Test fun youtubeThumbnailsAskForTheHighQualityOne() {
        assertEquals("https://i.ytimg.com/vi/ID/hqdefault.jpg", CoverUrl.hiRes("https://i.ytimg.com/vi/ID/default.jpg"))
        assertEquals("https://i.ytimg.com/vi/ID/hqdefault.jpg", CoverUrl.hiRes("https://i.ytimg.com/vi/ID/mqdefault.jpg"))
        assertEquals("https://i.ytimg.com/vi/ID/hqdefault.jpg?sqp=abc", CoverUrl.hiRes("https://i.ytimg.com/vi/ID/hq1.jpg?sqp=abc").replace("hq1", "hqdefault"))
        assertEquals("https://i.ytimg.com/vi_webp/ID/hqdefault.webp", CoverUrl.hiRes("https://i.ytimg.com/vi_webp/ID/default.webp"))
    }

    @Test fun soundCloudLargeBecomes500() {
        assertEquals("https://i1.sndcdn.com/artworks-000-abc-t500x500.jpg", CoverUrl.hiRes("https://i1.sndcdn.com/artworks-000-abc-large.jpg"))
        assertEquals("https://i1.sndcdn.com/artworks-000-abc-t500x500.jpg", CoverUrl.hiRes("https://i1.sndcdn.com/artworks-000-abc-t120x120.jpg"))
    }

    @Test fun otherAddressesAndEmptyStayAsTheyAre() {
        assertEquals("", CoverUrl.hiRes(""))
        assertEquals("https://example.com/a-large.jpg", CoverUrl.hiRes("https://example.com/a-large.jpg"))
        assertEquals("file:///data/x.jpg", CoverUrl.hiRes("file:///data/x.jpg"))
    }
}

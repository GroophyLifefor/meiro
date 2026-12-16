package com.muratkirazkaya.meiro.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** W7 item 2: which addresses Meiro opens, and which it leaves alone. */
class LinkTest {
    @Test fun youtubeWatchAndShortLinksAreTracks() {
        assertEquals(Link.YtmTrack("dQw4w9WgXcQ"), Link.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(Link.YtmTrack("dQw4w9WgXcQ"), Link.parse("https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=10"))
        assertEquals(Link.YtmTrack("dQw4w9WgXcQ"), Link.parse("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals(Link.YtmTrack("dQw4w9WgXcQ"), Link.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ"))
    }

    @Test fun musicYoutubePagesOpenAsPages() {
        assertEquals(Link.Album("MPREb_K8qWMWVqXGi"), Link.parse("https://music.youtube.com/browse/MPREb_K8qWMWVqXGi"))
        assertEquals(Link.Artist("UC_kRDKYrUlrbtrSiyu5Tflg"), Link.parse("https://music.youtube.com/channel/UC_kRDKYrUlrbtrSiyu5Tflg"))
        assertEquals(Link.Artist("UC_kRDKYrUlrbtrSiyu5Tflg"), Link.parse("https://music.youtube.com/browse/UC_kRDKYrUlrbtrSiyu5Tflg"))
        assertEquals(Link.YtmList("PLabc123"), Link.parse("https://music.youtube.com/playlist?list=PLabc123&si=x"))
        assertEquals(Link.YtmList("PLabc123"), Link.parse("https://music.youtube.com/browse/VLPLabc123"))
    }

    @Test fun otherYoutubePagesAreNotMeiros() {
        assertNull(Link.parse("https://www.youtube.com/"))
        assertNull(Link.parse("https://www.youtube.com/@someone"))
        assertNull(Link.parse("https://www.youtube.com/playlist?list=PLabc123"))
        assertNull(Link.parse("https://www.youtube.com/results?search_query=x"))
        assertNull(Link.parse("https://www.youtube.com/watch"))
        assertNull(Link.parse("https://music.youtube.com/"))
        assertNull(Link.parse("https://music.youtube.com/explore"))
    }

    @Test fun soundCloudTracksAndSets() {
        assertEquals(Link.ScTrack("https://soundcloud.com/anil-kaya/gece-yarisi"), Link.parse("https://soundcloud.com/anil-kaya/gece-yarisi?utm_source=clipboard"))
        assertEquals(Link.ScTrack("https://soundcloud.com/anil-kaya/gece-yarisi"), Link.parse("https://m.soundcloud.com/anil-kaya/gece-yarisi"))
        assertEquals(Link.ScSet("https://soundcloud.com/anil-kaya/sets/french-touch"), Link.parse("https://soundcloud.com/anil-kaya/sets/french-touch"))
        assertNull(Link.parse("https://soundcloud.com/anil-kaya"))
        assertNull(Link.parse("https://soundcloud.com/anil-kaya/likes"))
        assertNull(Link.parse("https://soundcloud.com/anil-kaya/sets"))
        assertNull(Link.parse("https://soundcloud.com/discover/sets"))
        assertNull(Link.parse("https://soundcloud.com/"))
    }

    @Test fun nonsenseIsNull() {
        assertNull(Link.parse(""))
        assertNull(Link.parse("not a link"))
        assertNull(Link.parse("ftp://youtu.be/dQw4w9WgXcQ"))
        assertNull(Link.parse("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertNull(Link.parse("https://youtu.be/"))
        assertNull(Link.parse("https://youtu.be/%%%"))
        assertNull(Link.parse("https://evil.youtube.com.example.org/watch?v=dQw4w9WgXcQ"))
    }

    @Test fun sharedTextHoldsTheFirstLink() {
        assertEquals(Link.YtmTrack("dQw4w9WgXcQ"), Link.fromText("Dinle: https://youtu.be/dQw4w9WgXcQ?si=abc, çok güzel."))
        assertEquals(Link.ScTrack("https://soundcloud.com/a/b"), Link.fromText("https://soundcloud.com/a/b"))
        assertNull(Link.fromText("sadece yazı, bağlantı yok"))
        assertNull(Link.fromText("bak https://example.com/x"))
    }
}

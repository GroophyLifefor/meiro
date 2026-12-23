package com.muratkirazkaya.meiro.playback

import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.data.ListOrigin
import com.muratkirazkaya.meiro.sync.Ids
import com.muratkirazkaya.meiro.sync.Origin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Contract section 4: the origin's kinds and ids. */
class PlayOriginTest {
    private val lists = listOf(
        Library("own", "Yol"), Library("shared", "Ortak", serverId = "srv-1"),
        Library("mix", "Daily Mix 1", serverId = "srv-2", origin = ListOrigin("meiro", "daily-mix-1")),
        Library("liked", "Beğenilenler", serverId = "srv-3", origin = ListOrigin("ytm", "LM")),
    )
    private fun of(kind: ContextKind, id: String = "", name: String = "") = PlayStart(QueueContext(kind, id, name)).origin { id2 -> lists.firstOrNull { it.id == id2 } }

    @Test fun aListIsNamedAsTheServerKnowsIt() {
        assertEquals(Origin("list", Ids.libraryId("own"), "Yol"), of(ContextKind.Playlist, "own", "Yol"))
        assertEquals(Origin("list", "srv-1"), of(ContextKind.Playlist, "shared"))
        assertEquals("a list brought over is the listener's own", Origin("list", "srv-3"), of(ContextKind.Playlist, "liked"))
        assertEquals(Origin("mix", "daily-mix-1"), of(ContextKind.Playlist, "mix"))
        assertEquals("mix", of(ContextKind.Mix)!!.kind)
    }

    @Test fun theOtherPlaces() {
        assertEquals(Origin("search", name = "duman"), of(ContextKind.Search, "duman", "Arama: duman"))
        assertEquals(Origin("album", "MPRE1", "A"), of(ContextKind.Album, "MPRE1", "A"))
        assertEquals(Origin("playlist", "PL1", "P"), of(ContextKind.YtmList, "PL1", "P"))
        assertEquals("link", of(ContextKind.Link)!!.kind)
        assertNull(of(ContextKind.None))
        assertEquals(Origin("radio"), PlayStart(QueueContext(ContextKind.Album, "x"), "radio").origin { null })
        assertEquals(200, of(ContextKind.Search, "x".repeat(300))!!.name.length)
    }
}

package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Library
import com.muratkirazkaya.meiro.data.ListOrigin
import com.muratkirazkaya.meiro.data.Source
import com.muratkirazkaya.meiro.data.own
import com.muratkirazkaya.meiro.recommend.DailyMixMaker
import com.muratkirazkaya.meiro.recommend.RelatedCache
import com.muratkirazkaya.meiro.recommend.RelatedSources
import com.muratkirazkaya.meiro.sync.Mix
import com.muratkirazkaya.meiro.sync.MixState
import com.muratkirazkaya.meiro.sync.MixStatus
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.screens.MixCover
import com.muratkirazkaya.meiro.ui.screens.SERVER_MIX_NOTE
import com.muratkirazkaya.meiro.youtube.MusicItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** The server's Daily Mixes in the phone's mappings: Home's shelf, the mix page, and kept out of the listener's own lists. */
class ServerMixMappingTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = ZonedDateTime.of(2026, 12, 17, 21, 10, 0, 0, zone)
    private val today = "2026-12-17"

    private fun item(id: String, artist: String = "A", why: String = "") =
        Item(source = Source.YTM, key = id, title = "T $id", artist = artist, durationMs = 180_000, why = why, updatedAt = Instant.parse("2026-12-17T08:00:00Z"))

    private fun serverMix(slot: Int, subtitle: String, vararg ids: String) = Library(
        id = "local-$slot", name = "Daily Mix $slot", serverId = "srv-$slot", items = ids.map { item(it, why = "dinlediğin 2 şarkının yanında çıkıyor") },
        origin = ListOrigin("meiro", "daily-mix-$slot", subtitle),
    )

    private val own = Library(id = "gece", name = "Gece Sürüşü", items = listOf(item("g1"), item("g2")))
    // Kept in the store in another order than their slots.
    private val libs = listOf(serverMix(2, "D ve E", "b1"), own, serverMix(1, "A, B ve C", "a1", "a2"), serverMix(3, "F", ))

    @Test fun whileTheServerMakesThemOneCardSaysItsNumbers() {
        val s = HomeMapping.mixShelf(MixState(today, MixStatus.BUILDING, 12, 40), libs, today)
        assertEquals(listOf("Daily Mix"), s.tiles.map { it.title })
        assertEquals(listOf("Hazırlanıyor · 12/40"), s.tiles.map { it.meta })
        assertEquals(MixCover, s.tiles.single().cover)
        assertEquals(Provider.Meiro, s.tiles.single().logo)
        assertEquals(listOf(""), s.ids) // it opens nothing
    }

    @Test fun aStoppedRunSaysWhyOnTheCard() {
        val s = HomeMapping.mixShelf(MixState(today, MixStatus.BUILDING, 3, 40, error = "YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek."), libs, today)
        assertEquals("YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek.", s.tiles.single().meta)
        val none = HomeMapping.mixShelf(MixState(today, "", error = "Sunucuya ulaşılamadı, biraz sonra yeniden denenecek."), emptyList(), today)
        assertEquals("Sunucuya ulaşılamadı, biraz sonra yeniden denenecek.", none.tiles.single().meta)
    }

    @Test fun readyMixesAreCardsInTheirOrderWithTheServersLine() {
        val s = HomeMapping.mixShelf(MixState(today, MixStatus.READY, 40, 40, listOf(Mix("srv-1", "Daily Mix 1", "A, B ve C"))), libs, today)
        assertEquals(listOf("Daily Mix 1", "Daily Mix 2"), s.tiles.map { it.title }) // the empty third is left out
        assertEquals(listOf("A, B ve C", "D ve E"), s.tiles.map { it.meta })
        assertEquals(listOf("local-1", "local-2"), s.ids)
        assertTrue(s.tiles.all { it.logo == Provider.Meiro })
        // Another day's, or with nothing known yet: the lists the sync brought are shown.
        assertEquals(listOf("local-1", "local-2"), HomeMapping.mixShelf(MixState(), libs, today).ids)
    }

    @Test fun readyButNotSyncedYetKeepsTheCard() {
        val s = HomeMapping.mixShelf(MixState(today, MixStatus.READY, 40, 40, listOf(Mix("srv-1", "Daily Mix 1", "A"))), listOf(own), today)
        assertEquals(listOf("Hazırlanıyor · 40/40"), s.tiles.map { it.meta })
        // Ready with no mix at all (nothing to make them from): no shelf.
        assertTrue(HomeMapping.mixShelf(MixState(today, MixStatus.READY, 4, 4), listOf(own), today).tiles.isEmpty())
        assertTrue(HomeMapping.mixShelf(MixState(), listOf(own), today).tiles.isEmpty())
    }

    @Test fun withAnAccountHomeLeadsWithTheShelfInsteadOfTheCard() {
        val dailyMix = Library(id = "dm", name = "Daily mix", items = listOf(item("d1"), item("d2")))
        val all = libs + dailyMix
        val guest = HomeMapping.build("", now, emptyList(), all, null, "dm", null)
        assertNotNull(guest.ui.mix)
        assertTrue(guest.ui.mixShelf.isEmpty())
        val account = HomeMapping.build("m@x", now, emptyList(), all, null, "dm", null, MixState(today, MixStatus.BUILDING, 1, 9))
        assertNull(account.ui.mix)
        assertEquals(listOf("Hazırlanıyor · 1/9"), account.ui.mixShelf.map { it.meta })
        assertEquals(listOf(""), account.serverMixIds)
        // The server's mixes are not quick picks, in either case.
        assertEquals(listOf("gece"), account.pickIds)
        assertEquals(listOf("gece"), guest.pickIds)
    }

    @Test fun theServersMixesAreNotTheListenersOwnLists() {
        assertEquals(listOf("gece"), libs.own().map { it.id })
        assertEquals(listOf("gece"), TrackMenuMapping.addToRows(libs, "").map { it.id })
        assertEquals(listOf("gece"), TrackMenuMapping.addTo(libs, "", item("x")).lists.map { it.id })
        assertTrue(SearchMapping.libraryHits("Daily", libs.own()).lists.isEmpty())
    }

    @Test fun theServersMixesAreNoTasteSignal() {
        val maker = DailyMixMaker(object : RelatedSources {
            override suspend fun youtube(videoId: String): List<MusicItem> = emptyList()
            override suspend fun soundCloud(pageUrl: String): List<MusicItem> = emptyList()
        }, RelatedCache())
        assertEquals(listOf("g1", "g2"), maker.tasteSignals(libs, "").map { it.id })
    }

    @Test fun theMixPageShowsItsNameArtistsAndTheServersReasons() {
        val lib = libs[2]
        val p = MixMapping.serverPage(lib, null, "a2")
        assertEquals("Daily Mix 1", p.title)
        assertEquals("A, B ve C · 2 parça", p.kind)
        assertEquals(SERVER_MIX_NOTE, p.note)
        assertEquals(listOf("dinlediğin 2 şarkının yanında çıkıyor", "dinlediğin 2 şarkının yanında çıkıyor"), p.rows.map { it.why })
        assertEquals(listOf(false, true), p.rows.map { it.now })
        assertEquals("Daily Mix 1\n1. T a1 · A\n2. T a2 · A", MixMapping.shareText(lib.items, lib.name))
    }

    @Test fun slotsComeFromTheProviderId() {
        assertEquals(listOf(1, 2, 3), HomeMapping.serverMixes(libs).map { HomeMapping.slot(it) })
        assertEquals(Int.MAX_VALUE, HomeMapping.slot(own))
    }
}

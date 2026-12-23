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
import com.muratkirazkaya.meiro.sync.MixList
import com.muratkirazkaya.meiro.sync.MixState
import com.muratkirazkaya.meiro.sync.MixStatus
import com.muratkirazkaya.meiro.ui.components.Provider
import com.muratkirazkaya.meiro.ui.screens.DAYLIST_NOTE
import com.muratkirazkaya.meiro.ui.screens.DISCOVER_NOTE
import com.muratkirazkaya.meiro.ui.screens.MixCover
import com.muratkirazkaya.meiro.ui.screens.RADAR_NOTE
import com.muratkirazkaya.meiro.ui.screens.SERVER_MIX_NOTE
import com.muratkirazkaya.meiro.youtube.MusicItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The server's Daylist, Haftalık Keşif and Yeni Çıkanlar Radarı in the phone's mappings: Home's "Senin için" shelf in
 * each state, the Daily Mix shelf without them, their page, and kept out of the listener's own lists and taste.
 */
class ServerListMappingTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = ZonedDateTime.of(2026, 12, 17, 21, 10, 0, 0, zone)
    private val today = "2026-12-17"

    private fun item(id: String, why: String = "") =
        Item(source = Source.YTM, key = id, title = "T $id", artist = "A", durationMs = 180_000, why = why, updatedAt = Instant.parse("2026-12-17T08:00:00Z"))

    private fun lib(id: String, name: String, providerId: String, subtitle: String, vararg ids: String) =
        Library(id = id, name = name, serverId = "srv-$id", items = ids.map { item(it, "neden $it") }, origin = ListOrigin("meiro", providerId, subtitle))

    private val daily = lib("dm1", "Daily Mix 1", "daily-mix-1", "A, B ve C", "a1")
    private val daylist = lib("dl", "Daylist · Akşam", "daylist", "Gülay, Kavinsky ve Nilüfer", "d1", "d2")
    private val discover = lib("dw", "Haftalık Keşif", "discover-weekly", "Hidra, Justice ve Mr.Kitty", "w1")
    private val radar = lib("rr", "Yeni Çıkanlar Radarı", "release-radar", "Daft Punk ve Anıl Kaya", "r1")
    private val own = Library(id = "gece", name = "Gece Sürüşü", items = listOf(item("g1")))
    private val all = listOf(radar, own, daylist, daily, discover)

    private fun list(l: String, status: String, done: Int = 0, total: Int = 0, mixes: List<Mix> = emptyList()) = MixList(l, "", status, "", done, total, mixes)
    private fun state(vararg l: MixList, error: String = "") =
        MixState(today, MixStatus.READY, 9, 9, listOf(Mix("m1", "Daily Mix 1")), error = error, lists = listOf(list("daily", "ready", 9, 9)) + l)

    @Test fun readyListsAreCardsInTheirOrderWithTheServersNameAndLine() {
        val s = HomeMapping.listShelf(state(list("daylist", "ready"), list("discover", "ready"), list("radar", "ready")), all, today)
        assertEquals(listOf("Daylist · Akşam", "Haftalık Keşif", "Yeni Çıkanlar Radarı"), s.tiles.map { it.title })
        assertEquals(listOf("Gülay, Kavinsky ve Nilüfer", "Hidra, Justice ve Mr.Kitty", "Daft Punk ve Anıl Kaya"), s.tiles.map { it.meta })
        assertEquals(listOf("dl", "dw", "rr"), s.ids)
        assertTrue(s.tiles.all { it.logo == Provider.Meiro })
    }

    @Test fun aListBeingMadeSaysItsOwnNumbersAndOpensNothing() {
        val s = HomeMapping.listShelf(state(list("daylist", "building", 7, 18), list("discover", "building", 3, 24), list("radar", "waiting")), all, today)
        assertEquals(listOf("Hazırlanıyor · 7/18", "Hazırlanıyor · 3/24", "Daft Punk ve Anıl Kaya"), s.tiles.map { it.meta })
        assertEquals(listOf("Daylist", "Haftalık Keşif", "Yeni Çıkanlar Radarı"), s.tiles.map { it.title })
        assertEquals(listOf(MixCover, MixCover), s.tiles.take(2).map { it.cover })
        // A waiting list shows the one of the period before; the cards being made open nothing.
        assertEquals(listOf("", "", "rr"), s.ids)
    }

    @Test fun aWaitingListWithNothingBeforeHasNoCardAndNoCardHidesTheShelf() {
        val s = HomeMapping.listShelf(state(list("daylist", "waiting"), list("discover", "waiting"), list("radar", "waiting")), listOf(daily, radar), today)
        assertEquals(listOf("rr"), s.ids)
        assertTrue(HomeMapping.listShelf(state(list("daylist", "waiting"), list("discover", "waiting"), list("radar", "waiting")), listOf(daily), today).tiles.isEmpty())
        // A list the server could not fill (ready, no list) has no card either.
        assertTrue(HomeMapping.listShelf(state(list("daylist", "ready")), listOf(daily), today).tiles.isEmpty())
    }

    @Test fun aStoppedRunSaysWhyOnTheCardsBeingMade() {
        val why = "YouTube Music yanıt vermiyor, biraz sonra yeniden denenecek."
        val s = HomeMapping.listShelf(state(list("daylist", "building", 2, 9), list("discover", "ready"), error = why), all, today)
        assertEquals(listOf(why, "Hidra, Justice ve Mr.Kitty", "Daft Punk ve Anıl Kaya"), s.tiles.map { it.meta })
    }

    @Test fun readyButNotSyncedYetKeepsTheCard() {
        val s = HomeMapping.listShelf(state(list("daylist", "ready", 18, 18, listOf(Mix("x", "Daylist · Akşam")))), listOf(daily), today)
        assertEquals(listOf("Hazırlanıyor · 18/18"), s.tiles.map { it.meta })
    }

    @Test fun anOlderServerOrAnotherDayShowsTheListsTheSyncBrought() {
        // An older server says nothing of the lists: the shelf is the lists the sync brought, here none.
        assertTrue(HomeMapping.listShelf(MixState(today, MixStatus.READY, 4, 4), listOf(daily, own), today).tiles.isEmpty())
        // Another day's state (after a restart, before the first ask): what Room holds.
        assertEquals(listOf("dl", "dw", "rr"), HomeMapping.listShelf(MixState(), all, today).ids)
    }

    @Test fun theDailyMixShelfHoldsOnlyTheDailyMixes() {
        assertEquals(listOf("dm1"), HomeMapping.serverMixes(all).map { it.id })
        assertEquals(listOf("dm1"), HomeMapping.mixShelf(MixState(), all, today).ids)
    }

    @Test fun homeHasBothShelvesWithAnAccountAndNeitherWithout() {
        val account = HomeMapping.build("m@x", now, emptyList(), all, null, "", null, state(list("daylist", "building", 1, 5), list("discover", "ready"), list("radar", "ready")))
        assertEquals(listOf("Daily Mix 1"), account.ui.mixShelf.map { it.title })
        assertEquals(listOf("Hazırlanıyor · 1/5", "Hidra, Justice ve Mr.Kitty", "Daft Punk ve Anıl Kaya"), account.ui.listShelf.map { it.meta })
        assertEquals(listOf("", "dw", "rr"), account.serverListIds)
        assertEquals(listOf("gece"), account.pickIds)
        val guest = HomeMapping.build("", now, emptyList(), all, null, "", null)
        assertTrue(guest.ui.listShelf.isEmpty())
        assertTrue(guest.serverListIds.isEmpty())
    }

    @Test fun eachListsPageSaysWhenTheServerMakesItAgain() {
        assertEquals(DAYLIST_NOTE, MixMapping.serverPage(daylist, null, null).note)
        assertEquals(DISCOVER_NOTE, MixMapping.serverPage(discover, null, null).note)
        assertEquals(RADAR_NOTE, MixMapping.serverPage(radar, null, null).note)
        assertEquals(SERVER_MIX_NOTE, MixMapping.serverPage(daily, null, null).note)
        val p = MixMapping.serverPage(daylist, null, null)
        assertEquals("Daylist · Akşam", p.title)
        assertEquals("Gülay, Kavinsky ve Nilüfer · 2 parça", p.kind)
        assertEquals(listOf("neden d1", "neden d2"), p.rows.map { it.why })
    }

    @Test fun theServersListsAreNotTheListenersOwn() {
        assertEquals(listOf("gece"), all.own().map { it.id })
        assertEquals(listOf("gece"), TrackMenuMapping.addToRows(all, "").map { it.id })
        assertEquals(listOf("gece"), TrackMenuMapping.addTo(all, "", item("x")).lists.map { it.id })
        assertTrue(SearchMapping.libraryHits("Daylist", all.own()).lists.isEmpty())
        val maker = DailyMixMaker(object : RelatedSources {
            override suspend fun youtube(videoId: String): List<MusicItem> = emptyList()
            override suspend fun soundCloud(pageUrl: String): List<MusicItem> = emptyList()
        }, RelatedCache())
        assertEquals(listOf("g1"), maker.tasteSignals(all, "").map { it.id })
    }
}

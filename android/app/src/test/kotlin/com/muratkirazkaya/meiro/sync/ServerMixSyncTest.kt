package com.muratkirazkaya.meiro.sync

import com.muratkirazkaya.meiro.data.ListOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The server's Daily Mixes through the sync (the desktop's syncpull.go and syncpage.go changes): a list the server made
 * comes in with its maker, line and reasons, is never sent back, and the first read of an old device does not delete it.
 */
class ServerMixSyncTest {
    private val t0 = Instant.parse("2026-12-17T06:00:00Z")

    private fun mixChanges(updated: Instant = t0, subtitle: String = "A, B ve C", reason: String = "dinlediğin 2 şarkının yanında çıkıyor") = Changes(
        libraries = listOf(ChangedLibrary("srv-dm1", "custom", "meiro", "daily-mix-1", "Daily Mix 1", "", updated, false, 1, subtitle = subtitle)),
        items = listOf(
            ChangedItem("srv-dm1", Track("ytm", "v1", "Song 1", "A"), 0, "", updated, false, 2, reason = reason),
            ChangedItem("srv-dm1", Track("ytm", "v2", "Song 2", "B"), 1, "", updated, false, 3, reason = "dinlediğin sanatçıdan, son zamanlarda çalmadın"),
        ),
        next = 3,
    )

    @Test fun aServerMixComesInWithItsMakerLineAndReasons() {
        val d = Device()
        d.engine.mergeChanges(mixChanges(), migrate = false)
        val lib = d.libraries.list().single()
        assertEquals("Daily Mix 1", lib.name)
        assertEquals(ListOrigin("meiro", "daily-mix-1", "A, B ve C"), lib.origin)
        assertTrue(lib.serverMade)
        assertEquals(listOf("dinlediğin 2 şarkının yanında çıkıyor", "dinlediğin sanatçıdan, son zamanlarda çalmadın"), lib.items.map { it.why })
        // A later record of the list brings the new line.
        d.engine.mergeChanges(mixChanges(t0.plusSeconds(86_400), subtitle = "D ve E"), migrate = false)
        assertEquals("D ve E", d.libraries.list().single().origin.subtitle)
    }

    @Test fun aServerMixIsNeverSentBack() {
        val d = Device()
        d.libraries.create("Mine")
        d.engine.mergeChanges(mixChanges(), migrate = false)
        val snap = d.engine.syncSnapshot()
        assertEquals(listOf("Mine"), snap.libraries.map { it.name })
        assertFalse(snap.items.any { it.libraryId == "srv-dm1" })
    }

    @Test fun theFirstReadOfAnOldDeviceTakesServerMixesInAndDeletesNone() {
        val d = Device()
        val (_, queued) = d.engine.mergeChanges(mixChanges(), migrate = true)
        assertFalse("nothing of the mix is queued for deletion", queued)
        val lib = d.libraries.list().single()
        assertTrue(lib.serverMade)
        assertEquals(listOf("v1", "v2"), lib.items.map { it.key })
        assertEquals(0, d.outbox.pending())
    }

    /** The Daylist, Haftalık Keşif and Yeni Çıkanlar Radarı come in as the Daily Mixes do and are never sent back either. */
    @Test fun theServersOtherListsComeInAndAreNeverSentBack() {
        val d = Device()
        d.libraries.create("Mine")
        val lists = listOf("daylist" to "Daylist · Akşam", "discover-weekly" to "Haftalık Keşif", "release-radar" to "Yeni Çıkanlar Radarı")
        d.engine.mergeChanges(Changes(
            libraries = lists.mapIndexed { i, (pid, name) -> ChangedLibrary("srv-$pid", "custom", "meiro", pid, name, "", t0, false, 1L + i, subtitle = "A ve B") },
            items = lists.mapIndexed { i, (pid, _) -> ChangedItem("srv-$pid", Track("ytm", "v$i", "Song $i", "A"), 0, "", t0, false, 10L + i, reason = "yeni single · Song $i (2026)") },
            next = 12,
        ), migrate = false)
        val got = d.libraries.list().filter { it.serverMade }
        assertEquals(lists.map { it.first }.toSet(), got.map { it.origin.providerId }.toSet())
        assertEquals("yeni single · Song 2 (2026)", got.single { it.origin.providerId == "release-radar" }.items.single().why)
        val snap = d.engine.syncSnapshot()
        assertEquals(listOf("Mine"), snap.libraries.map { it.name })
        assertFalse(snap.items.any { it.libraryId.startsWith("srv-") })
    }

    @Test fun aNoteStillWinsOverAReason() {
        val d = Device()
        val c = mixChanges()
        d.engine.mergeChanges(c.copy(items = listOf(c.items[0].copy(note = "Because you listen to X"))), migrate = false)
        assertEquals("Because you listen to X", d.libraries.list().single().items.single().why)
    }

    @Test fun theWireReadsSubtitleAndReasonAndOldRowsWithoutThem() {
        val ch = SyncJson.decodeFromString(Changes.serializer(), """{"libraries":[
            {"id":"L","kind":"custom","provider":"meiro","provider_id":"daily-mix-2","name":"Daily Mix 2","cover":null,"subtitle":"X ve Y","updated_at":"2026-12-17T06:00:00Z","deleted":false,"seq":5},
            {"id":"M","kind":"custom","provider":null,"provider_id":null,"name":"Mine","cover":null,"updated_at":"2026-12-17T06:00:00Z","deleted":false,"seq":6}],
            "items":[{"library_id":"L","track":{"provider":"ytm","provider_track_id":"v"},"position":0,"note":null,"reason":"neden","updated_at":"2026-12-17T06:00:00Z","deleted":false,"seq":7}],
            "next":7,"more":false}""")
        assertEquals("X ve Y", ch.libraries[0].subtitle)
        assertEquals("", ch.libraries[1].subtitle)
        assertEquals("", ch.libraries[1].provider)
        assertEquals("neden", ch.items[0].reason)
    }
}

package com.muratkirazkaya.meiro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** W8: the rules of the menus, downloads and settings that need no screen. */
class W8MappingTest {
    // Item 6
    @Test fun theDefaultNameIsOneMoreThanTheListsAndSkipsATakenName() {
        assertEquals("Listem #1", ListNaming.defaultName(emptyList()))
        assertEquals("Listem #4", ListNaming.defaultName(listOf("A", "B", "C")))
        assertEquals("Listem #5", ListNaming.defaultName(listOf("A", "B", "C", "listem #4")))
    }

    @Test fun aNameIsEmptyDuplicateUnchangedOrOk() {
        val names = listOf("Gece Sürüşü", "Keşifler")
        assertEquals(ListNaming.Check.Empty, ListNaming.check("  ", names))
        assertEquals(ListNaming.Check.Duplicate, ListNaming.check(" gece sürüşü ", names))
        assertEquals(ListNaming.Check.Ok, ListNaming.check("Yaz", names))
        // A rename: its own name is unchanged (does nothing), another list's name is taken, its own name in other case is fine.
        assertEquals(ListNaming.Check.Unchanged, ListNaming.check("Keşifler ", names, "Keşifler"))
        assertEquals(ListNaming.Check.Duplicate, ListNaming.check("Gece Sürüşü", names, "Keşifler"))
        assertEquals(ListNaming.Check.Ok, ListNaming.check("keşifler", names, "Keşifler"))
    }

    @Test fun theButtonIsDimOnlyForEmptyAndDuplicateAndTheHintIsTheMocks() {
        assertFalse(ListNaming.enabled(ListNaming.Check.Empty)); assertFalse(ListNaming.enabled(ListNaming.Check.Duplicate))
        assertTrue(ListNaming.enabled(ListNaming.Check.Ok)); assertTrue(ListNaming.enabled(ListNaming.Check.Unchanged))
        assertEquals("Bu adda bir liste var", ListNaming.hint(ListNaming.Check.Duplicate))
        assertNull(ListNaming.hint(ListNaming.Check.Ok))
    }

    // Item 7
    @Test fun theLinkSnacksDoNotClaimAllDevicesWithoutAnAccount() {
        assertEquals("Bağlandı · bütün cihazlarda görünür", LinkMapping.doneSnack(true))
        assertEquals("Bağlandı", LinkMapping.doneSnack(false))
        assertEquals("3 / 5 parça bağlandı", LinkMapping.allDone(3, 5))
        assertEquals("bağsız", TrackMenuMapping.UNLINKED)
    }

    // Item 8
    @Test fun everyMenuActionNamesItsOwnFailure() {
        val whats = listOf("add", "new list", "rename", "delete", "copy", "download", "link", "artist", "album", "remove", "source")
        assertEquals(whats.size, whats.map { failedText(it) }.toSet().size)
        assertTrue(whats.none { failedText(it) == MENU_FAILED })
        assertEquals(MENU_FAILED, failedText("something else"))
    }

    // Item 9
    @Test fun theSyncSnackSaysHowItWent() {
        assertEquals("Eşitlendi", AccountMapping.syncDone("", false))
        assertEquals("Eşitlenemedi: sunucuya ulaşılamadı", AccountMapping.syncDone("Sunucuya ulaşılamadı, adresi kontrol et", false))
        assertTrue(AccountMapping.syncDone("", true).startsWith("Eşitlenemedi: oturum"))
    }

    @Test fun aClearedCacheSaysHowMuchRoomItGaveBack() {
        assertEquals("Kapak önbelleği temizlendi · 12 MB boşaldı", AccountMapping.cleared("Kapak önbelleği", 12L * 1024 * 1024 + 100))
        assertEquals("YouTube Music önbelleği temizlendi · 0 B boşaldı", AccountMapping.cleared("YouTube Music önbelleği", -5))
        assertEquals("MusicBrainz önbelleği temizlendi · 2,5 MB boşaldı", AccountMapping.cleared("MusicBrainz önbelleği", (2.5 * 1024 * 1024).toLong()))
    }

    // Item 4: the Library's order
    private fun lib(id: String, name: String, created: Long) = com.muratkirazkaya.meiro.data.Library(id, name, createdAt = java.time.Instant.ofEpochSecond(created))

    @Test fun theLibraryOrdersByLastPlayedAddedOrName() {
        val a = lib("a", "Zeybek", 10); val b = lib("b", "Çay", 20); val c = lib("c", "Alev", 30)
        val libs = listOf(a, b, c)
        assertEquals(listOf("b", "a", "c"), LibrarySorting.sort(libs, LibrarySort.Recent, mapOf("b" to 500L, "a" to 100L)).map { it.id })
        // Never played: newest made first, after the played ones.
        assertEquals(listOf("c", "b", "a"), LibrarySorting.sort(libs, LibrarySort.Recent, emptyMap()).map { it.id })
        assertEquals(listOf("a", "b", "c"), LibrarySorting.sort(libs.reversed(), LibrarySort.Added, emptyMap()).map { it.id })
        assertEquals(listOf("c", "b", "a"), LibrarySorting.sort(libs, LibrarySort.Name, emptyMap()).map { it.id })
        assertEquals(LibrarySort.Recent, LibrarySort.of(99))
    }

    // Item 3
    @Test fun theQueueSummaryNamesWhatWasKeptAndWhatFailed() {
        assertEquals("12 şarkı indirildi · 2 indirilemedi", DownloadsMapping.summary(12, 2))
        assertEquals("3 şarkı indirildi", DownloadsMapping.summary(3, 0))
        assertEquals("2 şarkı indirilemedi", DownloadsMapping.summary(0, 2))
        assertEquals("Sırala · ada göre", DownloadsMapping.sortLabel(DownloadSort.Title))
    }

    // Item 4: the mobile data text says what the format filter does
    @Test fun theQualityTextSaysWhatTheFormatFilterDoes() {
        assertTrue(com.muratkirazkaya.meiro.ui.screens.SettingsText.QUALITY_LOW.contains("≈ 70 kbps"))
        assertEquals(listOf("-f", "bestaudio[abr<=75]/worstaudio"), com.muratkirazkaya.meiro.ytmArgs("x", true, low = true).take(2))
        assertEquals(listOf("-f", "bestaudio"), com.muratkirazkaya.meiro.ytmArgs("x", true).take(2))
    }

    // Item 4: the mix's share text
    @Test fun theMixShareTextListsEveryTrack() {
        val t = MixMapping.shareText(listOf(com.muratkirazkaya.meiro.data.Item(title = "A", artist = "X"), com.muratkirazkaya.meiro.data.Item(title = "B")))
        assertEquals("Daily mix\n1. A · X\n2. B", t)
    }
}

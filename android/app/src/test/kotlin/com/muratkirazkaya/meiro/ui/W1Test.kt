package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.data.Item
import com.muratkirazkaya.meiro.data.Match
import com.muratkirazkaya.meiro.sync.ApiException
import com.muratkirazkaya.meiro.sync.syncMessage
import com.muratkirazkaya.meiro.ui.components.shortQuoted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** UX pass W1: the search's accent folding, the sign-in's Turkish errors and the snack's shortened titles. */
class W1Test {
    private fun item(t: String, a: String) = Item(source = "ytm", key = t, title = t, artist = a, durationMs = 1000)

    @Test fun foldTakesTurkishLettersAndAccentsOff() {
        assertEquals("sarki", Match.fold("Şarkı"))
        assertEquals("sarki", Match.fold("SARKI"))
        assertEquals("istanbul", Match.fold("İstanbul"))
        assertEquals("gulusun", Match.fold("Gülüşün"))
        assertEquals("cagri", Match.fold("Çağrı"))
        assertEquals("beyonce", Match.fold("Beyoncé"))
        // Unlike the link key, words in brackets stay searchable.
        assertEquals("song (official audio)", Match.fold("Song (Official Audio)"))
    }

    @Test fun aPlaylistSearchFindsTurkishLettersWithPlainOnes() {
        val list = listOf(item("Şarkı", "Anıl Kaya"), item("Other", "Tarkan"), item("Çağrı", "Sezen"))
        assertEquals(listOf(0), PlaylistView.order(list, "sarki", PlSort()))
        assertEquals(listOf(0), PlaylistView.order(list, "ŞARKI", PlSort()))
        assertEquals(listOf(0), PlaylistView.order(list, "anil", PlSort()))
        assertEquals(listOf(2), PlaylistView.order(list, "cagri", PlSort()))
        assertEquals(listOf(1), PlaylistView.order(list, "TARKAN", PlSort()))
    }

    @Test fun theHistorySearchFoldsBothSides() {
        assertTrue(HistoryMapping.fold("Şarkı Anıl").contains(HistoryMapping.fold("sarki")))
        assertTrue(HistoryMapping.fold("Sarki").contains(HistoryMapping.fold("ŞARKI")))
        assertFalse(HistoryMapping.fold("Şarkı").contains(HistoryMapping.fold("zzz")))
    }

    @Test fun signInErrorsAreTurkishAndNeverShowRawExceptionText() {
        assertEquals("E-posta ya da şifre yanlış", syncMessage(ApiException(401, "")))
        assertEquals("Giriş yapılamadı", syncMessage(ApiException(400, "bad")))
        assertEquals("Sunucuya ulaşılamadı, adresi kontrol et", syncMessage(ApiException(503, "down")))
        val m = syncMessage(java.net.UnknownHostException("Unable to resolve host \"meiro.example\": No address associated with hostname"))
        assertEquals("Sunucuya ulaşılamadı, adresi kontrol et", m)
        assertFalse(m.contains("resolve"))
    }

    @Test fun aLongQuotedTitleInASnackIsShortened() {
        assertEquals("“Gece Sürüşü” oluşturuldu", shortQuoted("“Gece Sürüşü” oluşturuldu"))
        val long = "“Bu Kalp Seni Unutur mu Fikret Kızılok Canlı” silindi"
        val s = shortQuoted(long)
        assertEquals("“Bu Kalp Seni Unutur mu…” silindi", s)
        assertTrue(s.substringAfter('“').substringBefore('”').length <= 24)
        assertEquals("no quotes at all, however long it is", shortQuoted("no quotes at all, however long it is"))
    }
}

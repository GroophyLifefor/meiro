package com.muratkirazkaya.meiro.ui

import com.muratkirazkaya.meiro.AppContainer
import com.muratkirazkaya.meiro.ui.screens.AccountUi
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The account sheet's and the settings' account lines (`syncAccount`): who, whether everything is sent, when the last sync was. */
object AccountMapping {
    private val TR = Locale.forLanguageTag("tr")

    /** M6f: the settings' YouTube Music line signed out (the mock's). */
    const val YTM_SIGNED_OUT = "Giriş yok. Arama ve çalma hesapsız çalışır."

    /**
     * M6f: the settings' YouTube Music line and button (`youtubeAccountCard`): "Girişli · <account name> · kanal: kişisel"
     * and "Çıkış" signed in ("kişisel" is the account's own channel, the only one the phone acts as), the mock's
     * signed-out line and "Giriş" otherwise. An account with no name says "Girişli · kanal: kişisel".
     */
    fun ytmLine(session: com.muratkirazkaya.meiro.youtube.YtmSession?): Pair<String, String> {
        if (session == null) return YTM_SIGNED_OUT to "Giriş"
        val channel = if (session.channel.isEmpty()) "kişisel" else session.channel
        return (listOf("Girişli") + listOfNotNull(session.name.trim().ifEmpty { null }) + "kanal: $channel").joinToString(" · ") to "Çıkış"
    }

    /** M6f: the snack once the sign-in is kept: "YouTube Music'e girildi · <name>" (the mock's `ytm-in`). */
    fun ytmSignedIn(session: com.muratkirazkaya.meiro.youtube.YtmSession): String =
        "YouTube Music'e girildi" + session.name.trim().let { if (it.isEmpty()) "" else " · $it" }

    /** The address as the mock shows it: the part before "@", then "@…" ("murat@…"). */
    fun shortEmail(email: String): String = if ('@' in email) email.substringBefore('@') + "@…" else email

    /** When something last happened, in words: "az önce", "2 dk önce", "3 sa önce", "4 gün önce"; "hiç" for never. */
    fun ago(at: Instant?, now: Instant): String {
        if (at == null || at.epochSecond <= 0) return "hiç"
        val d = Duration.between(at, now).coerceAtLeast(Duration.ZERO)
        return when {
            d.toMinutes() < 1 -> "az önce"
            d.toHours() < 1 -> "${d.toMinutes()} dk önce"
            d.toDays() < 1 -> "${d.toHours()} sa önce"
            else -> "${d.toDays()} gün önce"
        }
    }

    /** The row of "Bütün indirilenleri sil": what the downloads hold ("1,4 GB · 212 şarkı"). */
    fun downloadsLine(bytes: Long, count: Int): String = "${com.muratkirazkaya.meiro.ui.components.sizeText(bytes)} · $count şarkı. Önbellek değil, indirdiğin şarkılar."

    /** The line under "Mix şarkılarını indir": how many of the mixes' songs are on the phone, and their size. */
    fun mixesLine(on: Boolean, kept: com.muratkirazkaya.meiro.downloads.MixesKept, bytes: Long): String = when {
        !on && kept.kept == 0 -> "Kapalı · dinlediğin mix şarkıları saklanır"
        !on -> "Kapalı · ${kept.kept} / ${kept.total} şarkı telefonda · ${com.muratkirazkaya.meiro.ui.components.sizeText(bytes)}"
        kept.total == 0 -> "Mix'ler hazır olunca iner, internetsiz de çalar"
        else -> "${kept.kept} / ${kept.total} şarkı · ${com.muratkirazkaya.meiro.ui.components.sizeText(bytes)}"
    }

    /** The snack after "Şimdi eşitle": "Eşitlendi", or why it was not (the engine's Turkish message, a session that ended). */
    fun syncDone(lastError: String, expired: Boolean): String = when {
        expired -> "Eşitlenemedi: oturum bitti, yeniden gir"
        lastError.isNotEmpty() -> "Eşitlenemedi: " + lastError.replaceFirstChar { it.lowercase() }.replace(", adresi kontrol et", "")
        else -> "Eşitlendi"
    }

    /** The snack after a cache is cleared: what it was and how much room it gave back ("12 MB boşaldı"). */
    fun cleared(what: String, bytes: Long): String = "$what temizlendi · ${com.muratkirazkaya.meiro.ui.components.sizeText(bytes.coerceAtLeast(0))} boşaldı"

    /** Whether everything is on the server: "eşitleme güncel", "N kayıt bekliyor", "eşitlenemedi", "oturum bitti". */
    fun state(pending: Int, error: String, expired: Boolean): String = when {
        expired -> "oturum bitti"
        error.isNotEmpty() -> "eşitlenemedi"
        pending > 0 -> "$pending kayıt bekliyor"
        else -> "eşitleme güncel"
    }

    fun sheet(c: AppContainer, email: String, signedIn: Boolean, syncing: Boolean): AccountUi {
        val e = c.engine
        if (!signedIn) return AccountUi(avatarInitial(email), "Hesap yok · bu cihazda", "hesap yok", false)
        val st = state(e.outbox.pending(), e.lastError, e.expired)
        return AccountUi(avatarInitial(email), "${shortEmail(email)} · $st", if (syncing) "eşitleniyor" else ago(e.settings.syncLastAt, Instant.now()), true)
    }

    /** The settings' "Meiro hesabı" line: "murat@… · eşitleme güncel, 2 dk önce", or the guest's. */
    fun settingsLine(c: AppContainer, email: String, signedIn: Boolean): String {
        if (!signedIn) return "Hesap yok · dinlemeler ve listeler bu cihazda kalır"
        val e = c.engine
        return "${shortEmail(email)} · ${state(e.outbox.pending(), e.lastError, e.expired)}, ${ago(e.settings.syncLastAt, Instant.now())}"
    }

    /** The Turkish locative suffix after a number read out ("07:12'de", "10:30'da", "18:40'ta"). */
    fun locative(n: Int): String {
        val word = when {
            n == 0 -> "sıfır"
            n % 10 != 0 -> listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")[n % 10]
            else -> listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")[(n / 10) % 10]
        }
        val v = word.last { it in "aeıioöuü" }
        val vowel = if (v in "aıou") 'a' else 'e'
        val hard = word.last() in "çfhkpsşt"
        return (if (hard) "t" else "d") + vowel
    }

    /**
     * The settings' Daily mix line (desktop `recommendationsCard` status): "Bugün 07:12'de yapıldı", the day of the last
     * one, a run on its way, or none yet.
     */
    /** The settings' Daily mix line with a Meiro account, whose server makes the Daily Mixes. */
    const val SERVER_MIXES_LINE = "Daily Mix'lerini Meiro sunucusu yapar, her cihazda aynı. Ana sayfada."

    fun dailyMixLine(made: Instant?, madeDate: String, busy: Boolean, on: Boolean, now: Instant, zone: ZoneId): String {
        if (!on) return "Öneriler kapalı."
        if (busy) return "Dinlediklerine benzer şarkılar aranıyor."
        val today = now.atZone(zone).toLocalDate()
        val day = madeDate.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return "Henüz Daily mix yok. Önce biraz dinlemek gerekiyor."
        if (day == today && made != null) {
            val t = made.atZone(zone)
            val hm = "%02d:%02d".format(t.hour, t.minute)
            return "Bugün $hm'${locative(if (t.minute == 0) t.hour else t.minute)} yapıldı"
        }
        if (day == today) return "Bugünün Daily mix'i listelerinde."
        return "Son Daily mix ${day.format(DateTimeFormatter.ofPattern("d MMMM", TR))}'${monthSuffix(day.format(DateTimeFormatter.ofPattern("MMMM", TR)))} yapıldı"
    }

    /** A date ends in the month's name, so its suffix follows the month ("3 Kasım'da", "1 Eylül'de", "5 Mart'ta"). */
    fun monthSuffix(month: String): String {
        val v = month.last { it in "aeıioöuü" }
        val vowel = if (v in "aıou") 'a' else 'e'
        return (if (month.last() in "çfhkpsşt") "t" else "d") + vowel
    }
}

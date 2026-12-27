package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.theme.SeedColors
import com.muratkirazkaya.meiro.ui.theme.PaletteStyle
import com.muratkirazkaya.meiro.ui.theme.MeiroText
import com.muratkirazkaya.meiro.ui.components.HueSlider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.semantics.Role
import com.muratkirazkaya.meiro.ui.components.toggleableNoIndication
import com.muratkirazkaya.meiro.ui.components.selectableNoIndication
import com.muratkirazkaya.meiro.ui.components.a11y
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.MeiroSlider
import com.muratkirazkaya.meiro.ui.components.MeiroSwitch
import com.muratkirazkaya.meiro.ui.components.Segmented
import com.muratkirazkaya.meiro.ui.components.TextButton
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.components.clickableNoIndication
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.icons.MeiroLogos
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/** The words of the settings that change with the choice. */
object SettingsText {
    const val QUALITY_LOW = "Mobil veride düşük (en çok ≈ 70 kbps). Wi-Fi'de en yüksek. Şarkı başlarken seçilir."
    const val QUALITY_HIGH = "Mobil veride de en yüksek. Daha çok veri harcar."
    fun quality(low: Boolean) = if (low) QUALITY_LOW else QUALITY_HIGH
}

/** The theme the app uses: the system's, or always light or dark (desktop `settings.Theme`). */
enum class ThemeChoice { System, Light, Dark }

/** Mock screen `settings`: every row's lines and state. Rows whose feature the app does not have show the mock's text and do nothing. */
data class SettingsUi(
    val accountSub: String,
    /** "Çıkış" signed in, "Giriş" without an account. */
    val accountButton: String,
    val server: String,
    val ytmSub: String = "Giriş yok. Arama ve çalma hesapsız çalışır.",
    val ytmButton: String = "Giriş",
    val theme: ThemeChoice = ThemeChoice.System,
    val wallpaper: Boolean = false,
    /** The place of the chosen colour among the swatches; -1 when the slider chose one, or the colour comes from elsewhere. */
    val swatch: Int = 0,
    /** The colour chosen last ("#rrggbb"): the slider stands on its hue and the palettes are drawn in it. */
    val seed: String = SeedColors.DEFAULT,
    val palette: PaletteStyle = PaletteStyle.TonalSpot,
    /** "Tüm renkler kapaktan": every colour of the app grows from the cover of the song that plays. */
    val coverApp: Boolean = false,
    val coverColor: Boolean = true,
    val loudness: Boolean = false,
    /** "Kapalı", or the name of the curve in use. */
    val equalizer: String = "Kapalı",
    val quality: String = SettingsText.QUALITY_LOW,
    /** The wallpaper's colours need Android 12: below it the switch is dim and does nothing. */
    val wallpaperAvailable: Boolean = true,
    val recommend: Boolean = true,
    /** "Yeni sanatçılar": the share of the picks by artists never played, 0..1. */
    val explore: Float = 0.3f,
    val dailyMix: String = "",
    val dailyMixBusy: Boolean = false,
    val wifiOnly: Boolean = false,
    val keepMixes: Boolean = true,
    /** How many of the mixes' songs are on the phone, and their size. */
    val mixes: String = "",
    /** "Bütün indirilenleri sil": what the downloads hold now ("1,4 GB · 212 şarkı"). */
    val downloadsSub: String = "",
    val ytCache: String = "",
    val scCache: String = "",
    val coverCache: String = "",
    val mbCache: String = "",
    val history: String = "",
    val version: String = "Meiro",
    val versionSub: String = "Android · APK",
    val ytdlp: String = "",
    val ytdlpBusy: Boolean = false,
) {
    val exploreSub: String get() = "Önerilerin %${Math.round(explore * 100)}'${percentSuffix(Math.round(explore * 100))} hiç dinlemediğin sanatçılardan"

    companion object {
        /** The Turkish suffix after a percentage read out ("%30'u", "%40'ı", "%25'i", "%100'ü"). */
        fun percentSuffix(n: Int): String {
            val last = when {
                n == 0 -> "sıfır"
                n % 10 != 0 -> listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")[n % 10]
                n % 100 != 0 -> listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")[(n / 10) % 10]
                else -> "yüz"
            }
            val v = last.last { it in "aeıioöuü" }
            return when (v) { 'a', 'ı' -> "ı"; 'e', 'i' -> "i"; 'o', 'u' -> "u"; else -> "ü" }
        }
    }
}

class SettingsActions(
    val onBack: () -> Unit = {},
    val onAccount: () -> Unit = {},
    val onServer: () -> Unit = {},
    val onYtm: () -> Unit = {},
    /** M6f: a tap anywhere on the YouTube Music row (signed out it opens the sign-in page, as the mock's row does); null: none. */
    val onYtmRow: (() -> Unit)? = null,
    val onTheme: (ThemeChoice) -> Unit = {},
    val onWallpaper: () -> Unit = {},
    val onSwatch: (Int) -> Unit = {},
    val onHue: (Float) -> Unit = {},
    val onPalette: (PaletteStyle) -> Unit = {},
    val onCoverApp: () -> Unit = {},
    val onCoverColor: () -> Unit = {},
    val onLoudness: () -> Unit = {},
    val onEqualizer: () -> Unit = {},
    val onQuality: () -> Unit = {},
    val onRecommend: () -> Unit = {},
    val onExplore: (Float) -> Unit = {},
    val onExploreDone: () -> Unit = {},
    val onDailyMix: () -> Unit = {},
    val onWifiOnly: () -> Unit = {},
    val onKeepMixes: () -> Unit = {},
    val onDeleteDownloads: () -> Unit = {},
    val onClearYt: () -> Unit = {},
    val onClearSc: () -> Unit = {},
    val onClearCovers: () -> Unit = {},
    val onClearMb: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onFeedback: () -> Unit = {},
    val onYtdlp: () -> Unit = {},
)

/** What a screen reader calls each of [SeedColors.SWATCHES]. */
private val SwatchNames = listOf("Mor", "Çivit mavisi", "Mavi", "Gök mavisi", "Turkuaz", "Yeşil", "Limon", "Kehribar", "Turuncu", "Kırmızı", "Pembe", "Orkide")

/** The mock's `.swatches`: a round colour each, a ring around the chosen one, six in a row or as many as fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(chosen: Int, onSwatch: (Int) -> Unit) {
    val c = Meiro.colors
    FlowRow(Modifier.padding(start = 54.dp, end = 16.dp, top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), maxItemsInEachRow = 6) {
        SeedColors.SWATCHES.forEachIndexed { i, hex ->
            val col = remember(hex) { Color(android.graphics.Color.parseColor(hex)) }
            Box(
                Modifier.size(36.dp).inv("swatch${i + 1}", bg = col, radiusDp = 18f).clip(CircleShape).background(col)
                    .border(3.dp, if (i == chosen) c.onSurface else Color.Transparent, CircleShape)
                    .a11y(SwatchNames[i]).selectableNoIndication(i == chosen, Role.RadioButton) { onSwatch(i) },
            )
        }
    }
}

/** The mock's `.pals`: each palette as a circle of the three colours it gives [seed], with its name under it. */
@Composable
private fun Palettes(seed: String, chosen: PaletteStyle, onPalette: (PaletteStyle) -> Unit) {
    val c = Meiro.colors
    val dark = Meiro.dark
    Row(Modifier.fillMaxWidth().padding(start = 46.dp, end = 8.dp, top = 6.dp, bottom = 10.dp)) {
        for (style in PaletteStyle.entries) {
            val key = "pal${style.ordinal + 1}"
            val on = style == chosen
            Column(Modifier.weight(1f).inv("$key.btn").selectableNoIndication(on, Role.RadioButton) { onPalette(style) }, horizontalAlignment = Alignment.CenterHorizontally) {
                val colours = remember(seed, dark) { SeedColors.preview(seed, style, dark) }
                Box(
                    Modifier.size(44.dp).inv(key, radiusDp = 22f).clip(CircleShape)
                        .drawBehind {
                            if (colours.size < 3) return@drawBehind
                            drawArc(colours[0], 180f, 180f, true)
                            drawArc(colours[1], 90f, 90f, true)
                            drawArc(colours[2], 0f, 90f, true)
                        }
                        .border(3.dp, if (on) c.onSurface else Color.Transparent, CircleShape),
                )
                MText(style.label, PaletteText, if (on) c.onSurface else c.onSurfaceVariant, "$key.name", Modifier.padding(top = 4.dp), maxLines = 1)
            }
        }
    }
}

private val PaletteText = MeiroText(12f, 500, 16f, 0.2f)

/**
 * Mock screen `settings` ("Ayarlar"): Hesaplar (Meiro account, server, YouTube Music, Last.fm), Görünüm (theme, the
 * wallpaper colour, the swatches, the hue slider and the palettes, the colour from the cover), Çalma (loudness, the equaliser, source order, quality on mobile data),
 * Öneriler (recommend songs, new artists, Daily mix), İndirme ve depolama (Wi-Fi only, the four caches), Geçmiş and
 * Hakkında (feedback, credit, version, yt-dlp).
 */
@Composable
fun SettingsScreen(ui: SettingsUi, actions: SettingsActions = SettingsActions(), state: LazyListState = rememberLazyListState()) {
    val c = Meiro.colors
    Column(Modifier.fillMaxSize()) {
        TopBar("Ayarlar", onBack = actions.onBack, avatar = false)
        LazyColumn(Modifier.fillMaxSize(), state) {
            item(key = "g1") { Group("group1", "Hesaplar") }
            item(key = "account") { SettingRow("account", MeiroIcons.Person, "Meiro hesabı", ui.accountSub) { TextButton("account.btn", ui.accountButton, actions.onAccount) } }
            item(key = "server") { SettingRow("server", MeiroIcons.Sync, "Sunucu", ui.server) { TextButton("server.btn", "Değiştir", actions.onServer) } }
            item(key = "ytm") {
                SettingRow("ytm", null, "YouTube Music", ui.ytmSub, lead = { LogoBox { Image(MeiroLogos.Ytm, null, Modifier.size(14.dp).inv("ytm.icon")) } }, tag = "isteğe bağlı", onClick = actions.onYtmRow) {
                    TextButton("ytm.btn", ui.ytmButton, actions.onYtm)
                }
            }
            item(key = "g2") { Group("group2", "Görünüm") }
            item(key = "theme") { SettingRow("theme", MeiroIcons.Palette, "Tema", null) {} }
            item(key = "theme.seg") {
                Segmented(
                    "theme.seg", listOf("Sistem", "Açık", "Koyu"), listOf("theme.system", "theme.light", "theme.dark"), ui.theme.ordinal,
                    { actions.onTheme(ThemeChoice.entries[it]) }, Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }
            item(key = "wallpaper") {
                SettingRow(
                    "wallpaper", null, "Duvar kağıdından renk", "Android 12+ için. Kapalıyken aşağıdaki renk.",
                    toggle = RowToggle("wallpaper.switch", ui.wallpaper && ui.wallpaperAvailable, actions.onWallpaper, enabled = ui.wallpaperAvailable),
                )
            }
            item(key = "swatches") { Swatches(ui.swatch, actions.onSwatch) }
            item(key = "hue") { HueSlider("hue", remember(ui.seed) { SeedColors.hueOf(ui.seed) }, actions.onHue, Modifier.padding(start = 54.dp, end = 16.dp)) }
            item(key = "palettes") { Palettes(ui.seed, ui.palette, actions.onPalette) }
            item(key = "coverColor") {
                SettingRow("coverColor", null, "Rengi kapaktan al", "Oynatıcı çalan şarkının kapağına göre renklenir.", toggle = RowToggle("coverColor.switch", ui.coverColor, actions.onCoverColor))
            }
            item(key = "coverApp") {
                SettingRow("coverApp", null, "Tüm renkler kapaktan", "Uygulama çalan şarkının kapağına göre renklenir.", toggle = RowToggle("coverApp.switch", ui.coverApp, actions.onCoverApp))
            }
            item(key = "g3") { Group("group3", "Çalma") }
            item(key = "loudness") { SettingRow("loudness", MeiroIcons.Volume, "Ses seviyesini dengele", null, toggle = RowToggle("loudness.switch", ui.loudness, actions.onLoudness)) }
            item(key = "equalizer") { SettingRow("equalizer", null, "Ekolayzır", ui.equalizer) { TextButton("equalizer.btn", "Ayarla", actions.onEqualizer) } }
            item(key = "quality") { SettingRow("quality", null, "Mobil veride ses kalitesi", ui.quality) { TextButton("quality.btn", "Değiştir", actions.onQuality) } }
            item(key = "g4") { Group("group4", "Öneriler") }
            item(key = "recommend") {
                SettingRow(
                    "recommend", MeiroIcons.Spark, "Şarkı öner", "Daily mix ve kuyruğa öneri. Meiro hesabındaki tüm dinlemelerden öğrenir.",
                    toggle = RowToggle("recommend.switch", ui.recommend, actions.onRecommend),
                )
            }
            item(key = "explore") { SettingRow("explore", null, "Yeni sanatçılar", ui.exploreSub) { MeiroSlider("explore.slider", ui.explore, actions.onExplore, actions.onExploreDone, label = "Yeni sanatçılar") } }
            item(key = "dailyMix") { SettingRow("dailyMix", null, "Daily mix", ui.dailyMix) { TextButton("dailyMix.btn", "Şimdi yap", actions.onDailyMix, enabled = ui.recommend && !ui.dailyMixBusy) } }
            item(key = "g5") { Group("group5", "İndirme ve depolama") }
            item(key = "wifi") { SettingRow("wifi", MeiroIcons.Wifi, "Yalnız Wi-Fi'de indir", null, toggle = RowToggle("wifi.switch", ui.wifiOnly, actions.onWifiOnly)) }
            item(key = "mixes") { SettingRow("mixes", null, "Mix şarkılarını indir", ui.mixes, toggle = RowToggle("mixes.switch", ui.keepMixes, actions.onKeepMixes)) }
            item(key = "ytCache") { SettingRow("ytCache", MeiroIcons.Storage, "YouTube Music önbelleği", ui.ytCache) { TextButton("ytCache.btn", "Temizle", actions.onClearYt) } }
            item(key = "scCache") { SettingRow("scCache", null, "SoundCloud önbelleği", ui.scCache) { TextButton("scCache.btn", "Temizle", actions.onClearSc) } }
            item(key = "coverCache") { SettingRow("coverCache", null, "Kapak önbelleği", ui.coverCache) { TextButton("coverCache.btn", "Temizle", actions.onClearCovers) } }
            item(key = "mbCache") { SettingRow("mbCache", null, "MusicBrainz önbelleği", ui.mbCache) { TextButton("mbCache.btn", "Temizle", actions.onClearMb) } }
            item(key = "downloads") { SettingRow("downloads", null, "Bütün indirilenleri sil", ui.downloadsSub) { TextButton("downloads.btn", "Hepsini sil", actions.onDeleteDownloads) } }
            item(key = "g6") { Group("group6", "Geçmiş") }
            item(key = "history") { SettingRow("history", MeiroIcons.History, "Dinleme geçmişi", ui.history) { TextButton("history.btn", "Aç", actions.onHistory) } }
            item(key = "g7") { Group("group7", "Hakkında") }
            item(key = "feedback") { SettingRow("feedback", MeiroIcons.Feedback, "Geri bildirim", "Sorun ya da öneri yaz, Murat'a gider.") { TextButton("feedback.btn", "Yaz", actions.onFeedback) } }
            item(key = "credit") { SettingRow("credit", MeiroIcons.Person, "Meiro fork'u üzerine Murat Kirazkaya tarafından geliştirilmiştir", null) {} }
            item(key = "version") { SettingRow("version", MeiroIcons.Info, ui.version, ui.versionSub) {} }
            item(key = "ytdlp") { SettingRow("ytdlp", null, "yt-dlp", ui.ytdlp) { TextButton("ytdlp.btn", "Güncelle", actions.onYtdlp, enabled = !ui.ytdlpBusy) } }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** `.sgroup`: 22/16/8 padding, 13/500 primary; the whole block is the element. */
@Composable
private fun Group(p: String, title: String) {
    Box(Modifier.fillMaxWidth().inv(p).padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp)) {
        MText(title, MeiroType.SettingsGroup, Meiro.colors.primary, "$p.label", maxLines = 1)
    }
}

/** The `span.src` (24dp wide) that centres a 14dp logo where a row's glyph would be. */
@Composable
private fun LogoBox(content: @Composable () -> Unit) {
    Box(Modifier.width(24.dp), Alignment.Center) { content() }
}

/**
 * `.srow`: at least 64dp, 10dp/16dp padding, 14dp apart: the glyph (or [lead], or a 24dp space), the title (16/22) with
 * an optional [tag] and the line under it (13/18, wraps), and [trailing] (a button, a switch, the slider).
 */
@Composable
internal fun SettingRow(
    p: String, icon: ImageVector?, title: String, sub: String?, lead: (@Composable () -> Unit)? = null, tag: String? = null,
    onClick: (() -> Unit)? = null,
    /** A switch: the whole row is the switch (one node for a screen reader, its title the label), the switch only drawn. */
    toggle: RowToggle? = null,
    /** No icon and no place kept for one: a page whose rows have none. */
    bare: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Meiro.colors
    Row(
        Modifier.fillMaxWidth()
            .then(if (toggle != null) Modifier.toggleableNoIndication(toggle.on, toggle.enabled, onToggle = toggle.onToggle) else if (onClick != null) Modifier.clickableNoIndication(onClick) else Modifier)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        when {
            lead != null -> lead()
            icon != null -> MIcon(icon, c.onSurfaceVariant, "$p.icon")
            !bare -> Spacer(Modifier.width(24.dp))
        }
        Column(Modifier.weight(1f)) {
            if (tag == null) MText(title, MeiroType.SettingTitle, c.onSurface, "$p.title", Modifier.fillMaxWidth())
            else Row(Modifier.fillMaxWidth().inv("$p.title"), verticalAlignment = Alignment.CenterVertically) {
                MText(title, MeiroType.SettingTitle, c.onSurface, "$p.title.label", maxLines = 1)
                Box(
                    Modifier.padding(start = 6.dp).inv("$p.tag", bg = c.surfaceContainerHighest, radiusDp = 6f).clip(RoundedCornerShape(6.dp))
                        .background(c.surfaceContainerHighest).padding(horizontal = 8.dp),
                ) { MText(tag, MeiroType.SettingSub, c.onSurfaceVariant, "$p.tag.label", maxLines = 1) }
            }
            if (sub != null) MText(sub, MeiroType.SettingSub, c.onSurfaceVariant, "$p.sub", Modifier.fillMaxWidth())
        }
        if (toggle != null) Box(Modifier.alpha(if (toggle.enabled) 1f else 0.38f)) { MeiroSwitch(toggle.key, toggle.on, {}) }
        trailing()
    }
}

/** What makes a settings row a switch: the switch's inventory [key], its state and the flip ([enabled] false: dimmed, a screen reader hears it disabled). */
internal class RowToggle(val key: String, val on: Boolean, val onToggle: () -> Unit, val enabled: Boolean = true)

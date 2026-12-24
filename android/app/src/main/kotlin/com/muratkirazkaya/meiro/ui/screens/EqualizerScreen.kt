package com.muratkirazkaya.meiro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.playback.Equalizer
import com.muratkirazkaya.meiro.ui.components.MIcon
import com.muratkirazkaya.meiro.ui.components.MText
import com.muratkirazkaya.meiro.ui.components.SearchChipBox
import com.muratkirazkaya.meiro.ui.components.TopBar
import com.muratkirazkaya.meiro.ui.icons.MeiroIcons
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroText
import kotlin.math.abs
import kotlin.math.roundToInt

data class EqualizerUi(val on: Boolean = false, val bands: List<Float> = Equalizer.FLAT)

class EqualizerActions(val onBack: () -> Unit = {}, val onToggle: () -> Unit = {}, val onBands: (List<Float>) -> Unit = {})

/** What the equaliser's page writes. */
object EqualizerText {
    const val HINT = "Çizginin üstü o sesi artırır, altı kısar."
    /** "31", "1k": a band's name under its slider. */
    fun label(hz: Int) = if (hz >= 1000) "${hz / 1000}k" else "$hz"
    fun hz(hz: Int) = if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz"
    /** "+7,5 dB", "0 dB". */
    fun db(gain: Float): String {
        val tenths = (abs(gain) * 10).roundToInt()
        val n = "${tenths / 10}" + if (tenths % 10 == 0) "" else ",${tenths % 10}"
        return (if (tenths == 0) "" else if (gain > 0) "+" else "-") + n + " dB"
    }
}

/**
 * Mock screen `eq`, the desktop's Equaliser on a page of its own, so a band moves without the settings scrolling under the
 * finger: the switch, the ready curves, and an upright slider for each band. The curve is heard as it changes; switched
 * off, it stays as it was set.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(ui: EqualizerUi, actions: EqualizerActions = EqualizerActions()) {
    val c = Meiro.colors
    var touched by remember { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Ekolayzır", onBack = actions.onBack, avatar = false)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingRow("eq", null, "Ekolayzırı kullan", "Bütün şarkılara uygulanır.", bare = true, toggle = RowToggle("eq.switch", ui.on, actions.onToggle))
            Column(Modifier.fillMaxWidth().alpha(if (ui.on) 1f else .38f)) {
                val hz = Equalizer.FREQUENCIES.getOrNull(touched)
                Box(Modifier.fillMaxWidth().padding(top = 16.dp), Alignment.Center) {
                    MText(if (hz == null) EqualizerText.HINT else "${EqualizerText.hz(hz)} · ${EqualizerText.db(ui.bands[touched])}", CaptionText, c.onSurfaceVariant, "eq.value", maxLines = 1)
                }
                Box(Modifier.fillMaxWidth().padding(start = 15.dp, end = 15.dp, top = 16.dp)) {
                    Box(Modifier.padding(horizontal = 1.dp).offset(y = (BAND_HEIGHT / 2 - .5f).dp).fillMaxWidth().height(1.dp).inv("eq.zero", bg = c.outlineVariant).background(c.outlineVariant))
                    // Ten names share the width: they grow with the system's text only as far as they stay apart.
                    val density = LocalDensity.current
                    val names = Density(density.density, minOf(density.fontScale, 1.1f))
                    Row(Modifier.fillMaxWidth()) {
                        Equalizer.FREQUENCIES.forEachIndexed { i, f ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Band("band${i + 1}", f, ui.bands[i], ui.on) { g ->
                                    touched = i
                                    if (g != ui.bands[i]) actions.onBands(ui.bands.toMutableList().also { it[i] = g })
                                }
                                CompositionLocalProvider(LocalDensity provides names) {
                                    MText(EqualizerText.label(f), LabelText, c.onSurfaceVariant, "band${i + 1}.name", Modifier.padding(top = 8.dp, bottom = 24.dp), maxLines = 1)
                                }
                            }
                        }
                    }
                }
                // Under the bands: a chip grows with its check mark and may wrap, which must not move a band under the finger.
                FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    Equalizer.PRESETS.forEachIndexed { i, p ->
                        val sel = p.bands == ui.bands
                        SearchChipBox("preset${i + 1}", p.name, sel, { if (ui.on) { touched = -1; actions.onBands(p.bands) } }) {
                            if (sel) MIcon(MeiroIcons.Check, c.onSecondaryContainer, "preset.check", size = 14)
                        }
                    }
                }
            }
        }
    }
}

private const val BAND_HEIGHT = 200f
private const val THUMB = 4f

/** Half a decibel is the smallest step a band takes. */
private fun snap(gain: Float) = ((gain * 2).roundToInt() / 2f).coerceIn(-Equalizer.RANGE_DB, Equalizer.RANGE_DB)

/** One band: a tap or a drag up and down sets its gain, a fill runs from the 0 dB line to the thumb. */
@Composable
private fun Band(key: String, hz: Int, gain: Float, enabled: Boolean, onGain: (Float) -> Unit) {
    val c = Meiro.colors
    val change by rememberUpdatedState(onGain)
    val share = (gain / Equalizer.RANGE_DB + 1) / 2
    val top = (BAND_HEIGHT - THUMB) * (1 - share)
    val middle = top + THUMB / 2
    Box(
        Modifier.fillMaxWidth().height(BAND_HEIGHT.dp)
            .semantics {
                contentDescription = EqualizerText.hz(hz)
                stateDescription = EqualizerText.db(gain)
                progressBarRangeInfo = ProgressBarRangeInfo(gain, -Equalizer.RANGE_DB..Equalizer.RANGE_DB, 23)
                if (enabled) setProgress { change(snap(it)); true } else disabled()
            }
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(Unit) { detectTapGestures { change(snap((1 - 2 * it.y / size.height) * Equalizer.RANGE_DB)) } }
                    .pointerInput(Unit) { detectVerticalDragGestures { ch, _ -> ch.consume(); change(snap((1 - 2 * ch.position.y / size.height) * Equalizer.RANGE_DB)) } },
            ),
        Alignment.TopCenter,
    ) {
        Box(Modifier.width(4.dp).height(BAND_HEIGHT.dp).inv(key, bg = c.surfaceContainerHighest, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.surfaceContainerHighest))
        val from = minOf(middle, BAND_HEIGHT / 2)
        if (gain != 0f) Box(Modifier.offset(y = from.dp).width(4.dp).height(abs(middle - BAND_HEIGHT / 2).dp).inv("$key.fill", bg = c.primary).background(c.primary))
        Box(Modifier.offset(y = top.dp).width(20.dp).height(THUMB.dp).inv("$key.thumb", bg = c.primary, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.primary))
    }
}

private val CaptionText = MeiroText(13f, 400, 18f, 0.2f, tabular = true)
private val LabelText = MeiroText(12f, 400, 16f, 0.2f)

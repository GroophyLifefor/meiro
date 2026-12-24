package com.muratkirazkaya.meiro.ui.components

import com.muratkirazkaya.meiro.ui.theme.SeedColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro
import com.muratkirazkaya.meiro.ui.theme.MeiroType

/**
 * The mock's `.seg`: a 40dp outlined pill (1dp outline, 20dp radius, 16dp side margins) of equal buttons with a 1dp line
 * between them; the chosen one has the secondary container. [keys] tag the buttons (their labels are "<key>.label").
 */
@Composable
fun Segmented(key: String, labels: List<String>, keys: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(20.dp)
    val line = c.outline
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).height(IntrinsicSize.Min).heightIn(min = 40.dp).inv(key, radiusDp = 20f)
            .clip(shape).border(1.dp, c.outline, shape).padding(1.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().inv(keys[i], bg = if (on) c.secondaryContainer else null)
                    .then(if (on) Modifier.background(c.secondaryContainer) else Modifier)
                    .then(if (i > 0) Modifier.drawBehind { drawLine(line, Offset(0.5f, 0f), Offset(0.5f, size.height), 1.dp.toPx()) } else Modifier)
                    .selectableNoIndication(on, Role.RadioButton) { onSelect(i) },
                Alignment.Center,
            ) { MText(label, MeiroType.Segment, if (on) c.onSecondaryContainer else c.onSurface, "${keys[i]}.label", maxLines = 1) }
        }
    }
}

/** The mock's `.sw`: 52x32 with a 2px border; on, primary with a 24px knob at the end; off, the outline colours with a 16px knob. */
@Composable
fun MeiroSwitch(
    key: String, on: Boolean, onClick: () -> Unit, knobKey: String = "$key.knob",
    /** What a screen reader says; the switch alone has no text. Null when the row around it is the one switch (it is then only drawn). */
    label: String? = null,
) {
    val c = Meiro.colors
    val shape = RoundedCornerShape(16.dp)
    val bg = if (on) c.primary else c.surfaceContainerHighest
    Box(
        Modifier.size(52.dp, 32.dp).inv(key, bg = bg, radiusDp = 16f).clip(shape).background(bg)
            .border(2.dp, if (on) c.primary else c.outline, shape)
            .then(if (label != null) Modifier.a11y(label).toggleableNoIndication(on, onToggle = onClick) else Modifier),
    ) {
        // `.sw::after` moves, grows and changes colour in .15s; the first composition is already settled.
        val knob by animateColorAsState(if (on) c.onPrimary else c.outline, Motion.switchSpec())
        val x by animateDpAsState(if (on) 24.dp else 8.dp, Motion.switchSpec())
        val y by animateDpAsState(if (on) 4.dp else 8.dp, Motion.switchSpec())
        val d by animateDpAsState(if (on) 24.dp else 16.dp, Motion.switchSpec())
        Box(
            Modifier.offset(x = x, y = y).size(d)
                .inv(knobKey, bg = knob, radiusDp = d.value / 2f).clip(CircleShape).background(knob),
        )
    }
}

/** The mock's `.btn.text`: 40dp, 20dp radius, 12dp sides, the 14/500 label in primary. */
@Composable
fun TextButton(key: String, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val c = Meiro.colors
    Box(
        Modifier.heightIn(min = 40.dp).inv(key, radiusDp = 20f).clip(RoundedCornerShape(20.dp))
            .clickableNoIndication { if (enabled) onClick() }.semantics { role = Role.Button; if (!enabled) disabled() }.padding(horizontal = 12.dp),
        Alignment.Center,
    ) { MText(label, MeiroType.ButtonLabel, if (enabled) c.primary else c.primary.copy(alpha = 0.38f), "$key.label", maxLines = 1) }
}

/**
 * The mock's `.slider`: a 120x4 track (surface-container-highest) with the primary fill to [value] (0..1) and a 4x20
 * thumb at its end. A tap or a drag sets the value; [onChange] gets it as the finger moves, [onDone] when it lifts.
 */
@Composable
fun MeiroSlider(key: String, value: Float, onChange: (Float) -> Unit, onDone: () -> Unit = {}, label: String = "") {
    val c = Meiro.colors
    val v = value.coerceIn(0f, 1f)
    // The touch area is 32dp high around the 4dp track; the thumb hangs 8dp above and below the track.
    Box(
        // 32dp in the layout (the mock's), 48dp to touch: the box is laid out taller than it reports, its middle where it was.
        Modifier.width(120.dp).height(32.dp).requiredHeight(48.dp).slide(v, label, "%${(v * 100).roundToInt()}", onChange, onDone),
        Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).inv(key, bg = c.surfaceContainerHighest, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(v).fillMaxHeight().inv("$key.fill", bg = c.primary, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.primary))
        }
        Box(
            Modifier.offset(x = (120 * v).dp).width(4.dp).height(20.dp)
                .inv("$key.thumb", bg = c.primary, radiusDp = 2f).clip(RoundedCornerShape(2.dp)).background(c.primary),
        )
    }
}

/**
 * What a finger and a screen reader do to a slider as wide as the element: a tap or a horizontal drag sets the share of
 * the width (0 to 1), a screen reader's own gesture moves it in steps of a tenth; [state] is what it reads out.
 */
private fun Modifier.slide(value: Float, label: String, state: String, onChange: (Float) -> Unit, onDone: () -> Unit): Modifier = composed {
    var width by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    onSizeChanged { width = maxOf(1, it.width) }
        .semantics {
            contentDescription = label
            stateDescription = state
            progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f, 9)
            setProgress { to -> change(to.coerceIn(0f, 1f)); done(); true }
        }
        .pointerInput(Unit) { detectTapGestures { change((it.x / width).coerceIn(0f, 1f)); done() } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = { done() }) { ch, _ -> change((ch.position.x / width).coerceIn(0f, 1f)) }
        }
}

/** The mock's `.hue`: any hue for the app's colour, in degrees, on a bar of all of them (the desktop's "Hue"). */
@Composable
fun HueSlider(key: String, hue: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val c = Meiro.colors
    val v = (hue / 360f).coerceIn(0f, 1f)
    val bar = remember { Brush.horizontalGradient((0..24).map { Color(android.graphics.Color.parseColor(SeedColors.fromHue(it * 15f))) }) }
    BoxWithConstraints(modifier.fillMaxWidth().height(32.dp).requiredHeight(48.dp).slide(v, "Renk tonu", "${hue.roundToInt()} derece", { onChange(it * 360f) }, {}), Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(16.dp).inv(key, radiusDp = 8f).clip(RoundedCornerShape(8.dp)).background(bar))
        Box(
            Modifier.offset(x = (maxWidth - 6.dp) * v).width(6.dp).height(28.dp)
                .inv("$key.thumb", bg = c.onSurface, radiusDp = 3f).clip(RoundedCornerShape(3.dp)).background(c.onSurface),
        )
    }
}

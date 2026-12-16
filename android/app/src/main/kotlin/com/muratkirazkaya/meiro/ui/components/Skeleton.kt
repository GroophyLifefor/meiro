package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.inv.inv
import com.muratkirazkaya.meiro.ui.theme.Meiro

/** Whether skeletons sweep; the tests switch it off (an infinite animation never lets a test render settle). */
val LocalSkeletonAnimates = androidx.compose.runtime.staticCompositionLocalOf { true }

/** background-position 200% -> -200% over 1.4 s, ease-in-out, repeated (the mock's `@keyframes sk`); a fixed phase without [animate]. */
@Composable
fun rememberSkelPhase(animate: Boolean = LocalSkeletonAnimates.current): State<Float> =
    if (animate) rememberInfiniteTransition(label = "skel").animateFloat(
        2f, -2f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "skel.phase",
    ) else remember { mutableFloatStateOf(2f) }

/** One `.skel` block: the sweeping gradient (surface-container, surface-container-high, surface-container), clipped to its radius. */
@Composable
fun Skel(key: String, modifier: Modifier, radius: Dp, phase: State<Float>) {
    val c = Meiro.colors
    val base = c.surfaceContainer
    val high = c.surfaceContainerHigh
    Box(
        modifier.inv(key, radiusDp = radius.value).clip(RoundedCornerShape(radius)).drawBehind {
            // The gradient image is twice as wide as the block and repeats (CSS background-repeat); background-position
            // p% puts its left edge at p * (block - image) = -p * w.
            val w = size.width
            val left = -phase.value * w
            drawRect(Brush.linearGradient(listOf(base, high, base), start = Offset(left, 0f), end = Offset(left + 2 * w, 0f), tileMode = androidx.compose.ui.graphics.TileMode.Repeated))
        },
    )
}

/** The mock's skeleton rows: a 48dp cover and two lines, 12dp apart, each row followed by 16dp (`skel.rowN.*`). */
@Composable
fun SkeletonRows(count: Int, phase: State<Float>) {
    for (n in 1..count) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Skel("skel.row$n.cover", Modifier.size(48.dp), 8.dp, phase)
            Column(Modifier.weight(1f)) {
                Skel("skel.row$n.line1", Modifier.fillMaxWidth(0.7f).height(14.dp), 8.dp, phase)
                Spacer(Modifier.height(8.dp))
                Skel("skel.row$n.line2", Modifier.fillMaxWidth(0.45f).height(12.dp), 8.dp, phase)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The rows' own container in the mock (`padding:8px 16px`). */
@Composable
fun SkeletonList(count: Int, animate: Boolean = LocalSkeletonAnimates.current, modifier: Modifier = Modifier) {
    val phase = rememberSkelPhase(animate)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { SkeletonRows(count, phase) }
}

package com.muratkirazkaya.meiro.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.theme.Meiro
import kotlin.math.min
import kotlin.math.roundToInt

/** The pull's numbers, the mock's `GEST.PTR`: the circle follows half the finger's move, at most 72dp down, and 56dp down is enough to refresh. */
const val PULL_THRESHOLD_DP = 56f
const val PULL_MAX_DP = 72f

/**
 * Pull to refresh as the mock draws it (`.ptr`): at the top of a list a pull down brings a circle (40dp, surface-container-high) down
 * from the top bar with half the finger's move; let go with it 56dp down and it rests under the bar, turning, while [refreshing];
 * else it goes back up. Created by [rememberPullRefresh]; [connection] goes on the list, [PullIndicator] over the screen.
 */
class PullRefreshState internal constructor(private val thresholdPx: Float, private val maxPx: Float) {
    /** The finger's move (px) since the list was at its top; the circle is half of it. */
    internal var pull by mutableFloatStateOf(0f)
    internal var refreshing by mutableFloatStateOf(0f)
    internal var onRefresh: () -> Unit = {}

    /** How far down the circle is, 0 to [maxPx]. */
    internal val k: Float get() = min(maxPx, pull / 2)

    val isRefreshing: Boolean get() = refreshing > 0f

    /** The finger let go: refreshes when the circle is far enough down, and always goes back to rest. */
    fun release(): Boolean {
        val go = k >= thresholdPx && refreshing == 0f
        pull = 0f
        if (go) onRefresh()
        return go
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (refreshing > 0f || source != NestedScrollSource.UserInput || pull <= 0f || available.y >= 0f) return Offset.Zero
            val d = kotlin.math.max(available.y, -pull)
            pull += d
            return Offset(0f, d)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (refreshing > 0f || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            pull += available.y
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pull <= 0f) return Velocity.Zero
            release()
            return available
        }
    }
}

/** [refreshing] is whether the page is being read; [onRefresh] starts the read when a pull is let go far enough. */
@Composable
fun rememberPullRefresh(refreshing: Boolean, onRefresh: () -> Unit): PullRefreshState {
    val d = LocalDensity.current
    val s = remember(d) { PullRefreshState(with(d) { PULL_THRESHOLD_DP.dp.toPx() }, with(d) { PULL_MAX_DP.dp.toPx() }) }
    androidx.compose.runtime.SideEffect { s.onRefresh = onRefresh; s.refreshing = if (refreshing) 1f else 0f }
    return s
}

/** The circle, [below] the top bar's bottom edge (the mock's `.ptr`). At rest (nothing pulled, nothing read) it draws nothing. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.PullIndicator(state: PullRefreshState, below: androidx.compose.ui.unit.Dp) {
    val density = LocalDensity.current
    val c = Meiro.colors
    val busy = state.isRefreshing
    if (state.pull <= 0f && !busy) return
    // Pulled: the circle follows (k - 72dp from under the bar); refreshing: it rests right under the bar (the mock's translateY(24px)).
    val maxPx = with(density) { PULL_MAX_DP.dp.toPx() }
    val target = if (busy) 0f else state.k - maxPx
    val y by animateFloatAsState(target, tween(if (state.pull > 0f) 0 else 280), label = "ptr.y")
    val k = if (busy) with(density) { PULL_THRESHOLD_DP.dp.toPx() } else state.k
    val progress = (k / with(density) { PULL_THRESHOLD_DP.dp.toPx() }).coerceIn(0f, 1f)
    Box(
        Modifier.align(Alignment.TopCenter).offset { IntOffset(0, with(density) { below.roundToPx() } + y.roundToInt()) }
            .graphicsLayer { scaleX = 0.6f + 0.4f * progress; scaleY = scaleX }
            .size(40.dp).clip(CircleShape).background(c.surfaceContainerHigh),
        Alignment.Center,
    ) {
        Spinner(null, 22, 3f, c.outlineVariant, c.primary, if (busy) Modifier else Modifier.graphicsLayer { rotationZ = k / density.density * 4f }, spinning = busy)
    }
}

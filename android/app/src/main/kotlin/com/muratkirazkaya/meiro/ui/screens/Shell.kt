package com.muratkirazkaya.meiro.ui.screens

import com.muratkirazkaya.meiro.ui.components.hiddenFromReader
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.muratkirazkaya.meiro.ui.components.Motion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.components.MiniPlayer
import com.muratkirazkaya.meiro.ui.components.MiniState
import com.muratkirazkaya.meiro.ui.components.NavBar
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.theme.Meiro

/** System bar sizes the shell leaves room for (real values on a device, fixed in screenshot tests). */
data class SystemBars(val top: Dp, val bottom: Dp)

/**
 * Status-bar space, content, mini player (8dp side margins, 8dp below), bottom bar. The status bar and
 * the gesture pill are drawn by the system on a device; the mock's copies of them are not part of the app.
 */
@Composable
fun MeiroShell(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    bars: SystemBars,
    mini: MiniState?,
    onPlayPause: () -> Unit = {},
    onNext: () -> Unit = {},
    /** A swipe to the right on the mini player: the track before. */
    onPrev: () -> Unit = {},
    /** A tap on the mini player: the full player opens. */
    onOpenPlayer: () -> Unit = {},
    /** The mini player's bar, read here so that only the mini player redraws as it moves (null: [MiniState.progress]). */
    miniProgress: androidx.compose.runtime.State<Float>? = null,
    /** The mini player's own touch handling beyond its tap (the swipe up that opens the full player). */
    miniModifier: Modifier = Modifier,
    /** A sheet, a menu or the full player is over the shell: a screen reader does not read the page, the mini player and the bar under it. */
    covered: Boolean = false,
    content: @Composable () -> Unit,
) {
    // The keyboard takes its room from the page (imePadding), and the mini player and the bar make way for it: with the
    // keyboard up the last result is not behind it. The tests and the system without an IME see no difference.
    val ime = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().hiddenFromReader(covered).background(Meiro.colors.surface).imePadding()) {
        Spacer(Modifier.height(bars.top))
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        if (!ime) {
            // The mock draws the mini player over a song that plays; with nothing queued there is no mock for it, so it is hidden.
            // It slides up and fades in when something starts playing, and goes the other way when playback stops; the last
            // state stays drawn while it leaves.
            val lastMini = remember { mutableStateOf<MiniState?>(null) }
            if (mini != null) lastMini.value = mini
            AnimatedVisibility(
                visible = mini != null,
                enter = fadeIn(Motion.sheetSpec()) + slideInVertically(Motion.sheetSpec()) { it / 2 } + expandVertically(Motion.sheetSpec()),
                exit = fadeOut(Motion.scrimSpec()) + slideOutVertically(Motion.sheetSpec()) { it / 2 } + shrinkVertically(Motion.sheetSpec()),
            ) {
                lastMini.value?.let { m ->
                    MiniPlayer(m, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).then(miniModifier), onPlayPause, onNext, onOpenPlayer, miniProgress, onPrev)
                }
            }
            NavBar(selected, onSelect, bars.bottom)
        }
    }
}

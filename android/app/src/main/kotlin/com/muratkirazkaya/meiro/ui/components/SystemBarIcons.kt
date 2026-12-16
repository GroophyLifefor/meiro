package com.muratkirazkaya.meiro.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** The full player is "open" for the bars once it is more than half open (its closed share under this). */
const val PLAYER_BARS_SWITCH = 0.5f

/**
 * Whether the status and navigation bars draw light icons: the full player is dark whatever the theme, so over it (more than
 * half open: [playerClosed] under [PLAYER_BARS_SWITCH]) the icons are light; elsewhere they follow the theme (light icons on
 * the dark theme).
 */
fun lightBarIcons(themeDark: Boolean, playerClosed: Float): Boolean = themeDark || playerClosed < PLAYER_BARS_SWITCH

/**
 * Keeps the status bar's and the navigation bar's icon colour right for what is under them: the theme's own, and light while
 * the full player is more than half open (also while it is pulled, so the icons switch as the player passes the middle).
 */
@Composable
fun PlayerSystemBars(slide: PlayerSlide, themeDark: Boolean) {
    val view = LocalView.current
    val light by remember(slide, themeDark) { derivedStateOf { lightBarIcons(themeDark, slide.closed) } }
    DisposableEffect(view, light) {
        val controller = (view.context as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        // isAppearanceLight* means dark icons (for a light bar).
        controller?.isAppearanceLightStatusBars = !light
        controller?.isAppearanceLightNavigationBars = !light
        onDispose {}
    }
}

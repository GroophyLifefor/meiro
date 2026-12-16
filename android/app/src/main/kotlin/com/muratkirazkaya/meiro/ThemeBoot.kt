package com.muratkirazkaya.meiro

import android.content.Context
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.muratkirazkaya.meiro.ui.screens.ThemeChoice

/**
 * The saved "Tema" (Sistem / Açık / Koyu) read before the first frame. The settings are in the database-free `meiro-settings`
 * preferences file (the same one [AppContainer] reads, a few lines of XML), so the activity can apply the choice before its
 * window is made and the first composition can start from it: no frame of the system's day or night surface, then the chosen one.
 */
object ThemeBoot {
    private const val FILE = "meiro-settings"
    private const val KEY = "theme"

    /** The saved choice; [ThemeChoice.System] when none is saved. */
    fun saved(context: Context): ThemeChoice =
        ThemeChoice.entries.getOrElse(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY, 0)) { ThemeChoice.System }

    /** Whether the choice is the dark theme, given the system's own setting for "Sistem". */
    fun isDark(choice: ThemeChoice, systemDark: Boolean): Boolean = when (choice) {
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
        ThemeChoice.System -> systemDark
    }

    /** The launch theme of an explicit choice; null for "Sistem", whose [R.style.Theme_Meiro] follows the system's day and night. */
    fun launchTheme(choice: ThemeChoice): Int? = when (choice) {
        ThemeChoice.Light -> R.style.Theme_Meiro_Light
        ThemeChoice.Dark -> R.style.Theme_Meiro_Dark
        ThemeChoice.System -> null
    }

    /** Before `super.onCreate`: the saved choice's launch theme is the activity's theme. Returns the choice. */
    fun beforeCreate(activity: ComponentActivity): ThemeChoice {
        val choice = saved(activity)
        launchTheme(choice)?.let { activity.setTheme(it) }
        return choice
    }

    /** After `super.onCreate`: edge to edge, with the bars' icons for the surface the window shows (not the system's guess). */
    fun edgeToEdge(activity: ComponentActivity, choice: ThemeChoice) {
        when (choice) {
            ThemeChoice.System -> activity.enableEdgeToEdge()
            ThemeChoice.Dark -> activity.enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
            ThemeChoice.Light -> activity.enableEdgeToEdge(SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        }
    }
}

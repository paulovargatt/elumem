package com.paulo.elumem.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Light or dark, the person's choice on this device. Light is the default and the system's dark setting is never
 * consulted: dark exists only because someone tapped the lamp. Snapshot state, so every [Lumen] read follows it.
 */
object LumenMode {
    private const val PREFS = "ui"
    private const val KEY = "dark"

    private var isDark by mutableStateOf(false)

    val dark: Boolean get() = isDark

    /** Reads the saved choice. Called once in Application.onCreate, before any window draws, so nothing flashes. */
    fun init(ctx: Context) {
        isDark = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    /** Switches and remembers. Prefer [ThemeReveal.toggle], which animates the change. */
    fun set(ctx: Context, dark: Boolean) {
        isDark = dark
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, dark).apply()
    }

    /** Tests and previews only: switches without saving. */
    fun force(dark: Boolean) {
        isDark = dark
    }
}

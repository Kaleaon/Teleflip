// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import com.teleflip.app.R
import java.util.Calendar

/*
 * Runtime theme application for the 1.1.0 theme picker (Joe-reported
 * 1.0.7 bug (f), Dec 3 2026). The picker stores one palette id in
 * "teleflip_prefs" under ThemePalettes.PREF_KEY; every activity calls
 * applyTheme() BEFORE super.onCreate() so the window is inflated
 * with the stored theme instead of the manifest default. Changing
 * the choice stores the next palette and recreates the activity —
 * MainActivity re-opens Settings after the recreate so Joe stays
 * where he was. An unknown stored id falls back to TeleFlip Dark
 * (ThemePalettes.byId), so a stale preference can never break the UI.
 */
object ThemeApplier {
    /** The SharedPreferences file the general settings live in. */
    const val PREFS_NAME: String = "teleflip_prefs"

    /**
     * The style resource for a stored palette id. Mirrors
     * ThemePalettes.styleNameFor — the names there are pinned by
     * the pure layout test, the R.style constants here by the
     * full-app compile + aapt2.
     */
    fun styleResFor(paletteId: String): Int =
        when (ThemePalettes.byId(paletteId).id) {
            ThemePalettes.TELEFLIP_LIGHT.id -> R.style.Theme_TeleFlip_Light
            ThemePalettes.LCARS_TNG.id -> R.style.Theme_TeleFlip_LcarsTng
            ThemePalettes.LCARS_BLUE.id -> R.style.Theme_TeleFlip_LcarsBlue
            ThemePalettes.METRO_ZUNE.id -> R.style.Theme_TeleFlip_MetroZune
            ThemePalettes.METRO_MAGENTA.id -> R.style.Theme_TeleFlip_MetroMagenta
            else -> R.style.Theme_TeleFlip_Dark
        }

    /** The stored palette id, defaulting to TeleFlip Dark. */
    fun currentPaletteId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(ThemePalettes.PREF_KEY, ThemePalettes.DEFAULT.id)
            ?: ThemePalettes.DEFAULT.id
    }

    /** Persist a palette choice (the picker only stores known ids). */
    fun storePalette(
        context: Context,
        paletteId: String,
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(ThemePalettes.PREF_KEY, ThemePalettes.byId(paletteId).id)
            .apply()
    }

    /** The stored night-mode id, defaulting to Off. */
    fun currentNightModeId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return NightModePolicy.byId(prefs.getString(NightModePolicy.PREF_KEY, null)).id
    }

    /** Persist a night-mode choice (the cycle only stores known ids). */
    fun storeNightMode(
        context: Context,
        modeId: String,
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(NightModePolicy.PREF_KEY, NightModePolicy.byId(modeId).id)
            .apply()
    }

    /**
     * The palette that actually paints right now: the stored manual
     * palette resolved through the night-mode setting at the local
     * hour (parity §3.2). The stored manual choice is never
     * rewritten, so Off restores it exactly.
     */
    fun effectivePaletteId(context: Context): String =
        NightModePolicy.effectivePaletteId(
            manualPaletteId = currentPaletteId(context),
            modeId = currentNightModeId(context),
            hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        )

    /**
     * Apply the stored theme to an activity. MUST be called before
     * super.onCreate() — afterwards the window keeps the manifest
     * theme. Reads prefs through the application context so the
     * read is safe before the activity is attached.
     */
    fun applyTheme(activity: Activity) {
        applyTheme(activity, effectivePaletteId(activity.applicationContext))
    }

    /** Apply a specific palette id (e.g., passed across processes via Intent extra). */
    fun applyTheme(
        activity: Activity,
        paletteId: String,
    ) {
        activity.setTheme(styleResFor(paletteId))
    }
}

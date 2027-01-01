// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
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
@Suppress("TooManyFunctions")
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

    /** Persist a night-mode choice (the picker only stores known ids). */
    fun storeNightMode(
        context: Context,
        modeId: String,
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(NightModePolicy.PREF_KEY, NightModePolicy.byId(modeId).id)
            .apply()
    }

    /** True when Android's system UI night mode is currently active. */
    fun isSystemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** Stored scheduled night start hour (0-23), defaulting to 20 (8 PM). */
    fun currentNightStartHour(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return NightModePolicy.normalizeHour(
            prefs.getInt(NightModePolicy.PREF_KEY_START_HOUR, NightModePolicy.NIGHT_START_HOUR),
        )
    }

    /** Stored scheduled night end hour (0-23), defaulting to 7 (7 AM). */
    fun currentNightEndHour(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return NightModePolicy.normalizeHour(
            prefs.getInt(NightModePolicy.PREF_KEY_END_HOUR, NightModePolicy.NIGHT_END_HOUR),
        )
    }

    /** Persist custom scheduled night start and end hours (normalized 0-23). */
    fun storeNightSchedule(
        context: Context,
        startHour: Int,
        endHour: Int,
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(NightModePolicy.PREF_KEY_START_HOUR, NightModePolicy.normalizeHour(startHour))
            .putInt(NightModePolicy.PREF_KEY_END_HOUR, NightModePolicy.normalizeHour(endHour))
            .apply()
    }

    /**
     * The palette that actually paints right now: the stored manual
     * palette resolved through the night-mode setting using system
     * dark mode and the configured local schedule (parity §3.2). The
     * stored manual choice is never rewritten, so Off restores it
     * exactly.
     */
    fun effectivePaletteId(context: Context): String =
        NightModePolicy.effectivePaletteId(
            manualPaletteId = currentPaletteId(context),
            modeId = currentNightModeId(context),
            hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            systemDark = isSystemDark(context),
            startHour = currentNightStartHour(context),
            endHour = currentNightEndHour(context),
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

    /**
     * Resolve a semantic theme color attribute (e.g. `R.attr.tfTextPrimary`)
     * from [context]'s active theme, falling back to [fallback] when the
     * attribute is missing (for example in unstyled unit-test contexts).
     */
    @ColorInt
    fun resolveColor(
        context: Context,
        @AttrRes attrResId: Int,
        @ColorInt fallback: Int = defaultColorForAttr(attrResId),
    ): Int {
        val typedValue = TypedValue()
        val resolved = context.theme?.resolveAttribute(attrResId, typedValue, true) == true
        return when {
            !resolved -> fallback
            typedValue.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT -> typedValue.data
            typedValue.resourceId != 0 -> ContextCompat.getColor(context, typedValue.resourceId)
            else -> fallback
        }
    }

    @ColorInt
    private fun defaultColorForAttr(
        @AttrRes attrResId: Int,
    ): Int =
        when (attrResId) {
            R.attr.tfSurface -> ThemePalettes.DEFAULT.card
            R.attr.tfSoftkeyDivider -> ThemePalettes.DEFAULT.softkeyDivider
            R.attr.tfTextPrimary -> ThemePalettes.DEFAULT.textPrimary
            R.attr.tfTextSecondary -> ThemePalettes.DEFAULT.textSecondary
            R.attr.tfTextHint -> ThemePalettes.DEFAULT.textHint
            R.attr.tfTextAccent -> ThemePalettes.DEFAULT.textAccent
            R.attr.tfTextError -> ThemePalettes.DEFAULT.textError
            R.attr.tfFocus -> ThemePalettes.DEFAULT.focusHighlight
            R.attr.tfFocusGold -> ThemePalettes.DEFAULT.focusHighlightGold
            R.attr.tfRecordBannerBg -> ThemePalettes.DEFAULT.recordBannerBg
            R.attr.tfSlowModeBannerBg -> ThemePalettes.DEFAULT.slowModeBannerBg
            else -> Color.WHITE
        }
}

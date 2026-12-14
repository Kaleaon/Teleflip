// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources

/*
 * Runtime application of the font-size setting (parity queue B6).
 * The Settings cycle stores one option id in "teleflip_prefs" under
 * FontSizePolicy.PREF_KEY; every activity wraps its base context in
 * attachBaseContext() so the whole window — layouts, dialogs shown
 * from the activity, programmatic textSize values — inflates at
 * the chosen scale. Changing the choice stores the next option and
 * recreates the activity, the same pattern as the theme picker.
 * An unknown stored id falls back to Normal (FontSizePolicy.byId),
 * so a stale preference can never break the UI.
 */
object FontSizeApplier {
    /** The stored option id, defaulting to Normal. */
    fun currentOptionId(context: Context): String {
        val prefs = context.getSharedPreferences(ThemeApplier.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(FontSizePolicy.PREF_KEY, FontSizePolicy.DEFAULT.id)
            ?: FontSizePolicy.DEFAULT.id
    }

    /** Persist a choice (the Settings cycle only stores known ids). */
    fun storeOption(
        context: Context,
        optionId: String,
    ) {
        context.getSharedPreferences(ThemeApplier.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(FontSizePolicy.PREF_KEY, FontSizePolicy.byId(optionId).id)
            .apply()
    }

    /**
     * Wrap a base context with the stored font scale applied on top
     * of the system scale. Normal at system 1.0 returns the base
     * unchanged, so the default path is exactly today's rendering.
     */
    fun wrap(base: Context): Context {
        val optionId = currentOptionId(base)
        val systemScale = base.resources.configuration.fontScale
        val effective = FontSizePolicy.effectiveScale(systemScale, optionId)
        if (effective == systemScale) return base
        val config = Configuration(base.resources.configuration)
        config.fontScale = effective
        return base.createConfigurationContext(config)
    }

    /**
     * Applies an explicit font-size option (e.g., passed across processes via
     * Intent extra) onto [resources] using the original [systemScale].
     */
    fun applyToResources(
        resources: Resources,
        systemScale: Float,
        optionId: String,
    ) {
        val effective = FontSizePolicy.effectiveScale(systemScale, optionId)
        if (resources.configuration.fontScale == effective) return
        val config = Configuration(resources.configuration)
        config.fontScale = effective
        @Suppress("DEPRECATION")
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}

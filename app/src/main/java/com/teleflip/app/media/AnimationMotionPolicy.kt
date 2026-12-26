// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.provider.Settings
import com.teleflip.app.ui.ThemeApplier

/**
 * Shared reduced-motion policy for animated GIFs and TGS stickers
 * (WCAG 2.2 SC 2.2.2 Pause, Stop, Hide).
 *
 * Motion is reduced whenever either Android's global "Remove animations"
 * setting ([Settings.Global.ANIMATOR_DURATION_SCALE] == 0f) or TeleFlip's
 * in-app Reduce Motion preference (`reduce_motion_enabled` in `teleflip_prefs`)
 * is enabled.
 */
object AnimationMotionPolicy {
    const val PREFS_NAME: String = ThemeApplier.PREFS_NAME
    const val KEY_REDUCE_MOTION_ENABLED: String = "reduce_motion_enabled"

    fun isReduceMotionEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_REDUCE_MOTION_ENABLED, false)
    }

    fun setReduceMotionEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_REDUCE_MOTION_ENABLED, enabled)
            .apply()
    }

    fun isSystemReduceMotionEnabled(context: Context): Boolean {
        val scale =
            try {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                )
            } catch (_: Exception) {
                1f
            }
        return scale == 0f
    }

    fun shouldReduceMotion(context: Context): Boolean = isReduceMotionEnabled(context) || isSystemReduceMotionEnabled(context)

    fun shouldAutoPlayAnimations(context: Context): Boolean = !shouldReduceMotion(context)
}

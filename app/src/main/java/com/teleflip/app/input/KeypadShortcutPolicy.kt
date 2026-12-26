// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.input

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

/**
 * Shared policy and preference gate for single-key character shortcuts
 * (`0`-`9`, `*`, `#`) across activities, screens, browser, media viewers,
 * and dialogs (WCAG 2.2 SC 2.1.4 / Technique G217).
 *
 * Defaults to enabled (`true`) to preserve flip-phone keypad ergonomics.
 * Disabling stops single-character shortcut triggers while keeping text
 * entry, PIN entry, D-pad, Center, Back, and Softkey navigation active.
 */
object KeypadShortcutPolicy {
    const val PREFS_NAME: String = "teleflip_prefs"
    const val PREF_KEY: String = "single_key_shortcuts_enabled"
    const val DEFAULT_ENABLED: Boolean = true

    fun isEnabled(prefs: SharedPreferences): Boolean =
        try {
            prefs.getBoolean(PREF_KEY, DEFAULT_ENABLED)
        } catch (_: Exception) {
            DEFAULT_ENABLED
        }

    fun isEnabled(context: Context): Boolean =
        try {
            isEnabled(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
        } catch (_: Exception) {
            DEFAULT_ENABLED
        }

    fun setEnabled(
        prefs: SharedPreferences,
        enabled: Boolean,
    ) {
        prefs.edit()?.putBoolean(PREF_KEY, enabled)?.apply()
    }

    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        setEnabled(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), enabled)
    }

    /** True for single-character keypad shortcut keys (`0`-`9`, `*`, `#`). */
    fun isSingleKeyShortcutKey(keyCode: Int): Boolean =
        keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND

    /** Returns true if [keyCode] is allowed to fire under [shortcutsEnabled]. */
    fun allowsShortcutKey(
        keyCode: Int,
        shortcutsEnabled: Boolean,
    ): Boolean = shortcutsEnabled || !isSingleKeyShortcutKey(keyCode)

    /** Convenience context overload for [allowsShortcutKey]. */
    fun allowsShortcutKey(
        context: Context,
        keyCode: Int,
    ): Boolean = allowsShortcutKey(keyCode, isEnabled(context))

    fun settingsLabel(enabled: Boolean): String =
        if (enabled) {
            "⌨️ Single-Key Shortcuts: On"
        } else {
            "⌨️ Single-Key Shortcuts: Off"
        }

    fun accessibilityLabel(): String = "Single-Key Shortcuts"
}

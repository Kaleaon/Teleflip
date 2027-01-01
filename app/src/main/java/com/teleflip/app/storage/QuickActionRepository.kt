// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.QuickActionPolicy

/**
 * SharedPreferences repository for the customizable Quick-menu actions.
 * Seeds [QuickActionPolicy.DEFAULT_ENABLED] on first use.
 */
object QuickActionRepository {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val KEY = "pref_quick_actions"

    fun load(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return QuickActionPolicy.decode(prefs.getString(KEY, null))
            ?: save(context, QuickActionPolicy.DEFAULT_ENABLED)
    }

    fun save(
        context: Context,
        actions: List<String>,
    ): List<String> {
        val sanitized = QuickActionPolicy.sanitize(actions)
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, QuickActionPolicy.encode(sanitized))
            .apply()
        return sanitized
    }

    fun toggle(
        context: Context,
        action: String,
    ): List<String> = save(context, QuickActionPolicy.toggle(load(context), action))
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.QuickReplyPolicy

/**
 * Per-account-slot SharedPreferences repository for customizable Quick Replies.
 * Seeds [QuickReplyPolicy.DEFAULT_QUICK_REPLIES] on first launch for each slot.
 */
object QuickReplyRepository {
    private const val PREFS_NAME = "teleflip_prefs"

    fun load(
        context: Context,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = QuickReplyPolicy.prefKeyForSlot(slot)
        val decoded = QuickReplyPolicy.decode(prefs.getString(key, null))
        if (decoded != null) {
            return decoded
        }
        return save(context, QuickReplyPolicy.DEFAULT_QUICK_REPLIES, slot)
    }

    fun save(
        context: Context,
        phrases: List<String>,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> {
        val sanitized = QuickReplyPolicy.sanitize(phrases)
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(QuickReplyPolicy.prefKeyForSlot(slot), QuickReplyPolicy.encode(sanitized))
            .apply()
        return sanitized
    }

    fun add(
        context: Context,
        rawPhrase: String,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String>? {
        val updated = QuickReplyPolicy.add(load(context, slot), rawPhrase) ?: return null
        return save(context, updated, slot)
    }

    fun edit(
        context: Context,
        index: Int,
        rawPhrase: String,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String>? {
        val updated = QuickReplyPolicy.edit(load(context, slot), index, rawPhrase) ?: return null
        return save(context, updated, slot)
    }

    fun delete(
        context: Context,
        index: Int,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> = save(context, QuickReplyPolicy.delete(load(context, slot), index), slot)

    fun moveUp(
        context: Context,
        index: Int,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> = save(context, QuickReplyPolicy.move(load(context, slot), index, -1), slot)

    fun moveDown(
        context: Context,
        index: Int,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> = save(context, QuickReplyPolicy.move(load(context, slot), index, 1), slot)

    fun resetToDefaults(
        context: Context,
        slot: Int = AccountSlots.activeSlot(context),
    ): List<String> = save(context, QuickReplyPolicy.DEFAULT_QUICK_REPLIES, slot)
}

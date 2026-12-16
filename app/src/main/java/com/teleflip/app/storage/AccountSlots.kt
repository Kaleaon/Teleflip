// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.AccountListLabels
import com.teleflip.app.model.AccountSlotPolicy

/*
 * Prefs-backed multi-account registry (parity B12 slice 1). Holds
 * which account slot is active, which slots have a logged-in (or
 * logging-in) account, and each slot's display label. All naming
 * and slot decisions live in the pure AccountSlotPolicy; this is
 * only the storage. Defaults reproduce the single-account install
 * exactly: active slot 1, occupied {1}, no labels.
 *
 * Nothing here switches accounts by itself — the switch slice
 * sets the active slot, then closes TDLib and restarts it (the
 * storage-switch restart path), and the auth handler resolves
 * the new slot's database/files/key through this registry.
 */
object AccountSlots {
    private const val PREFS_NAME = "teleflip_prefs"

    private fun labelPrefName(slot: Int): String = "pref_account_label_acct${AccountSlotPolicy.normalizeSlot(slot)}"

    fun activeSlot(context: Context): Int =
        AccountSlotPolicy.normalizeSlot(
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(AccountSlotPolicy.PREF_ACTIVE_SLOT, AccountSlotPolicy.PRIMARY_SLOT),
        )

    /** Refuses invalid slots; returns whether the slot was set. */
    fun setActiveSlot(
        context: Context,
        slot: Int,
    ): Boolean {
        if (slot !in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS) return false
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(AccountSlotPolicy.PREF_ACTIVE_SLOT, slot)
            .apply()
        FallbackMediaResolver.clearResolvedPathCache()
        return true
    }

    fun occupiedSlots(context: Context): Set<Int> =
        AccountSlotPolicy.decodeOccupied(
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(AccountSlotPolicy.PREF_OCCUPIED_SLOTS, null),
        )

    /** Mark a slot as holding an account (login started or done). */
    fun markOccupied(
        context: Context,
        slot: Int,
    ): Boolean {
        if (slot !in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS) return false
        val updated = occupiedSlots(context) + slot
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(AccountSlotPolicy.PREF_OCCUPIED_SLOTS, AccountSlotPolicy.encodeOccupied(updated))
            .apply()
        return true
    }

    /** Remove a signed-out slot from the occupied set (falls back to slot 1 if empty). */
    fun unmarkOccupied(
        context: Context,
        slot: Int,
    ): Boolean {
        if (slot !in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS) return false
        val updated = AccountSlotPolicy.releaseSlot(occupiedSlots(context), slot)
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(AccountSlotPolicy.PREF_OCCUPIED_SLOTS, AccountSlotPolicy.encodeOccupied(updated))
            .apply()
        return true
    }

    fun label(
        context: Context,
        slot: Int,
    ): String =
        AccountListLabels.slotLabel(
            slot,
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(labelPrefName(slot), null),
        )

    /** Save the display label (account name, never a phone number). */
    fun setLabel(
        context: Context,
        slot: Int,
        label: String,
    ) {
        if (slot !in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS) return
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(labelPrefName(slot), label.trim())
            .apply()
    }

    /** Drop the display label (logout: the slot no longer holds that name). */
    fun clearLabel(
        context: Context,
        slot: Int,
    ) {
        if (slot !in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS) return
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(labelPrefName(slot))
            .apply()
    }
}

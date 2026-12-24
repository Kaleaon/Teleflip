// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.io.File

/*
 * Multi-account slots (parity B12, Dec 10 2026 survey). Official
 * clients hold up to three accounts; TeleFlip assumed exactly one
 * everywhere: one TDLib database directory, one files directory,
 * one wrapped database key in prefs, one session backup. TDLib
 * itself is one account per client instance, so a second account
 * means a second database + files directory + key slot, switched
 * by closing the client and restarting it on the other slot (the
 * storage-switch restart already proves that path).
 *
 * Slot 1 is the existing install and MUST keep resolving to
 * today's exact paths and pref names — no migration, no re-login.
 * Slots 2..3 get suffixed names. This policy holds every naming
 * and slot decision so the wiring cannot drift; it is pure (no
 * Android classes) and plain-JUnit testable. The prefs-backed
 * registry lives in storage/AccountSlots.
 */
@Suppress("TooManyFunctions")
object AccountSlotPolicy {
    /** Official clients cap at three accounts; match that. */
    const val MAX_ACCOUNTS = 3

    /** The pre-multi-account install; its names never change. */
    const val PRIMARY_SLOT = 1

    const val PREF_ACTIVE_SLOT = "pref_active_account_slot"
    const val PREF_OCCUPIED_SLOTS = "pref_occupied_account_slots"

    /** What picking a slot in the account list should do. */
    enum class SwitchDecision {
        /** Already on this slot; do nothing. */
        SAME_SLOT,

        /** Occupied slot; close TDLib and restart on it. */
        SWITCH,

        /** Free slot; restart on it and run the login flow. */
        ADD_ACCOUNT,

        /** Out of range; refuse. */
        INVALID,
    }

    /** Corrupt or future-version pref values fall back to primary. */
    fun normalizeSlot(raw: Int): Int = if (raw in PRIMARY_SLOT..MAX_ACCOUNTS) raw else PRIMARY_SLOT

    /**
     * TDLib database directory name under filesDir. Slot 1 keeps
     * `tdlib_<apiId>`; later slots suffix the account number.
     * The session-backup coordinator parses this shape back to a
     * slot and refuses a backup whose slot is not the active one.
     */
    fun databaseDirName(
        apiId: Int,
        slot: Int,
    ): String =
        if (normalizeSlot(slot) == PRIMARY_SLOT) {
            "tdlib_$apiId"
        } else {
            "tdlib_${apiId}_acct${normalizeSlot(slot)}"
        }

    /**
     * TDLib files directory name. Slot 1 keeps `Telegram`; later
     * slots are siblings (`Telegram-acct2`), never nested inside
     * another account's files, so file ids cannot collide.
     */
    fun filesDirName(slot: Int): String =
        if (normalizeSlot(slot) == PRIMARY_SLOT) {
            "Telegram"
        } else {
            "Telegram-acct${normalizeSlot(slot)}"
        }

    /** Wrapped database-key pref; slot 1 keeps the SEC-03 name. */
    fun dbKeyPrefName(slot: Int): String =
        if (normalizeSlot(slot) == PRIMARY_SLOT) {
            "pref_tdlib_db_key_enc_v1"
        } else {
            "pref_tdlib_db_key_enc_v1_acct${normalizeSlot(slot)}"
        }

    /** Legacy-unencrypted flag pref, per slot like the key. */
    fun legacyUnencryptedPrefName(slot: Int): String =
        if (normalizeSlot(slot) == PRIMARY_SLOT) {
            "pref_tdlib_db_legacy_unencrypted"
        } else {
            "pref_tdlib_db_legacy_unencrypted_acct${normalizeSlot(slot)}"
        }

    /**
     * Decode the occupied-slot pref. Junk and out-of-range entries are
     * dropped; if the set becomes empty (or pref is missing), fall back
     * to the primary slot so fresh single-account installs keep slot 1.
     */
    fun decodeOccupied(raw: String?): Set<Int> {
        val parsed =
            raw
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.filter { it in PRIMARY_SLOT..MAX_ACCOUNTS }
                ?.toSet()
                ?: emptySet()
        return parsed.ifEmpty { setOf(PRIMARY_SLOT) }
    }

    fun encodeOccupied(occupied: Set<Int>): String {
        val valid = occupied.filter { it in PRIMARY_SLOT..MAX_ACCOUNTS }.toSet()
        return valid
            .ifEmpty { setOf(PRIMARY_SLOT) }
            .sorted()
            .joinToString(",")
    }

    /**
     * Release a signed-out slot from the occupied set. Any slot (including
     * slot 1) may be removed while another occupied slot remains; fall back
     * to slot 1 only when the set becomes empty.
     */
    fun releaseSlot(
        occupied: Set<Int>,
        slot: Int,
    ): Set<Int> {
        val remaining =
            occupied
                .filter { it in PRIMARY_SLOT..MAX_ACCOUNTS && it != slot }
                .toSet()
        return remaining.ifEmpty { setOf(PRIMARY_SLOT) }
    }

    /**
     * Lowest remaining occupied slot to switch to after logging out of
     * [loggedOutSlot], or null when no other occupied slot exists.
     */
    fun fallbackSlotAfterLogout(
        occupied: Set<Int>,
        loggedOutSlot: Int,
    ): Int? {
        val normalized = normalizeSlot(loggedOutSlot)
        return occupied
            .filter { it in PRIMARY_SLOT..MAX_ACCOUNTS && it != normalized }
            .minOrNull()
    }

    /** True when at least one valid occupied slot differs from [activeSlot]. */
    fun hasOtherOccupiedSlot(
        activeSlot: Int,
        occupied: Set<Int>,
    ): Boolean {
        val normalized = normalizeSlot(activeSlot)
        return occupied.any { it in PRIMARY_SLOT..MAX_ACCOUNTS && it != normalized }
    }

    /** Lowest free slot, or null when all three are taken. */
    fun nextFreeSlot(occupied: Set<Int>): Int? = (PRIMARY_SLOT..MAX_ACCOUNTS).firstOrNull { it !in occupied }

    fun switchDecision(
        currentSlot: Int,
        targetSlot: Int,
        occupied: Set<Int>,
    ): SwitchDecision =
        when {
            targetSlot !in PRIMARY_SLOT..MAX_ACCOUNTS -> SwitchDecision.INVALID
            targetSlot == normalizeSlot(currentSlot) -> SwitchDecision.SAME_SLOT
            targetSlot in occupied -> SwitchDecision.SWITCH
            else -> SwitchDecision.ADD_ACCOUNT
        }

    /**
     * Chat-cache subdirectory under the app cache dir (B12 slice
     * 3). The primary slot's cache predates multi-account and sits
     * directly in the cache dir (`chats.jsonl`, `messages/`,
     * `meta.json`), so it returns null — no migration, the files
     * stay where they are. Later slots get their own subdirectory
     * so no account ever restores or overwrites another's chats.
     */
    fun chatCacheDirName(slot: Int): String? =
        if (normalizeSlot(slot) == PRIMARY_SLOT) {
            null
        } else {
            "chatcache-acct${normalizeSlot(slot)}"
        }

    private val DATABASE_DIR_NAME = Regex("tdlib_([0-9]+)(?:_acct([0-9]+))?")

    /**
     * Stay-signed-in (Joe, Dec 24 2026): the database dir name embeds
     * the configured apiId, so an apiId change/reset used to create a
     * brand-new empty dir and Joe appeared logged out while his real
     * session sat in the old dir. Given the non-empty sibling dir
     * names under filesDir, return the one orphaned database dir for
     * this slot under a different apiId — only when exactly one
     * candidate exists, so two real sessions are never guessed
     * between. Quarantined key-lost dirs (`.keylost-` suffix) and the
     * legacy `tdlib` dir never match.
     */
    fun orphanedDatabaseDirName(
        targetName: String,
        slot: Int,
        existingNames: Collection<String>,
    ): String? {
        val normalized = normalizeSlot(slot)
        val candidates =
            existingNames.filter { name ->
                if (name == targetName) return@filter false
                val match = DATABASE_DIR_NAME.matchEntire(name) ?: return@filter false
                val dirSlot = match.groupValues[2].toIntOrNull() ?: PRIMARY_SLOT
                dirSlot == normalized
            }
        return candidates.singleOrNull()
    }

    /**
     * Rename the single orphaned database dir (see
     * [orphanedDatabaseDirName]) onto [targetName] so TDLib opens the
     * existing session instead of a fresh logged-out database. Only
     * runs when the target is missing or an empty directory (an empty
     * target holds no session to lose); a non-empty target, multiple
     * candidates, or a failed rename leaves every dir untouched.
     * Returns the adopted dir name, or null when nothing was adopted.
     * Must run before the database encryption key is resolved, so the
     * adopted dir counts as the existing database it is.
     */
    fun adoptOrphanedDatabaseDir(
        filesDir: File,
        targetName: String,
        slot: Int,
    ): String? {
        val target = File(filesDir, targetName)
        if (target.exists() && (!target.isDirectory || !target.list().isNullOrEmpty())) {
            return null
        }
        val siblings =
            filesDir
                .listFiles()
                ?.filter { it.isDirectory && !it.list().isNullOrEmpty() }
                ?.map { it.name }
                ?: return null
        val orphanName = orphanedDatabaseDirName(targetName, slot, siblings) ?: return null
        if (target.exists() && !target.delete()) {
            return null
        }
        return if (File(filesDir, orphanName).renameTo(target)) orphanName else null
    }

    /**
     * Dedicated per-account SharedPreferences file name for notification mute
     * sets, sound-mute sets, custom sound URIs, and scope flags, isolated from
     * the shared `teleflip_prefs` file.
     */
    fun mutePrefsName(slot: Int): String = "teleflip_mute_prefs_acct${normalizeSlot(slot)}"
}

/*
 * Account-list wording (B12 slice 2), split from AccountSlotPolicy
 * so neither object trips detekt's function cap. Pure like the
 * policy; the Settings button and dialog render these verbatim.
 */
object AccountListLabels {
    /** Account-list row label; saved name wins, never a phone number. */
    fun slotLabel(
        slot: Int,
        savedLabel: String?,
    ): String {
        val saved = savedLabel?.trim().orEmpty()
        if (saved.isNotEmpty()) return saved
        return if (AccountSlotPolicy.normalizeSlot(slot) == AccountSlotPolicy.PRIMARY_SLOT) {
            "Account 1 (primary)"
        } else {
            "Account ${AccountSlotPolicy.normalizeSlot(slot)}"
        }
    }

    /**
     * One row of the Settings account list (B12 slice 2): the
     * active slot is checked, an occupied slot shows its saved
     * name, and a free slot is the add-account entry. The slot
     * number stays visible on free rows so the cap is obvious.
     */
    fun rowLabel(
        slot: Int,
        activeSlot: Int,
        occupied: Set<Int>,
        savedLabel: String?,
    ): String =
        when {
            AccountSlotPolicy.normalizeSlot(slot) == AccountSlotPolicy.normalizeSlot(activeSlot) ->
                "✓ 👤 ${slotLabel(slot, savedLabel)} (current)"
            slot in occupied -> "👤 ${slotLabel(slot, savedLabel)}"
            else -> "➕ Add account (slot ${AccountSlotPolicy.normalizeSlot(slot)} of ${AccountSlotPolicy.MAX_ACCOUNTS})"
        }

    /** Settings button label: who is active and how full the cap is. */
    fun settingsLabel(
        activeSlot: Int,
        occupied: Set<Int>,
        savedLabel: String?,
    ): String {
        val count = occupied.count { it in AccountSlotPolicy.PRIMARY_SLOT..AccountSlotPolicy.MAX_ACCOUNTS }
        return "👥 Accounts: ${slotLabel(activeSlot, savedLabel)} ($count of ${AccountSlotPolicy.MAX_ACCOUNTS})"
    }
}

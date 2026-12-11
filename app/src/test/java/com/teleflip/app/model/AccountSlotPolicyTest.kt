// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountSlotPolicyTest {
    @Test
    fun primarySlotKeepsTodaysExactNames() {
        assertEquals("tdlib_12345", AccountSlotPolicy.databaseDirName(12345, 1))
        assertEquals("Telegram", AccountSlotPolicy.filesDirName(1))
        assertEquals("pref_tdlib_db_key_enc_v1", AccountSlotPolicy.dbKeyPrefName(1))
        assertEquals(
            "pref_tdlib_db_legacy_unencrypted",
            AccountSlotPolicy.legacyUnencryptedPrefName(1),
        )
    }

    @Test
    fun laterSlotsGetSuffixedNames() {
        assertEquals("tdlib_12345_acct2", AccountSlotPolicy.databaseDirName(12345, 2))
        assertEquals("tdlib_12345_acct3", AccountSlotPolicy.databaseDirName(12345, 3))
        assertEquals("Telegram-acct2", AccountSlotPolicy.filesDirName(2))
        assertEquals("pref_tdlib_db_key_enc_v1_acct3", AccountSlotPolicy.dbKeyPrefName(3))
        assertEquals(
            "pref_tdlib_db_legacy_unencrypted_acct2",
            AccountSlotPolicy.legacyUnencryptedPrefName(2),
        )
    }

    @Test
    fun invalidSlotsNormalizeToPrimary() {
        assertEquals(1, AccountSlotPolicy.normalizeSlot(0))
        assertEquals(1, AccountSlotPolicy.normalizeSlot(4))
        assertEquals(1, AccountSlotPolicy.normalizeSlot(-2))
        assertEquals("tdlib_12345", AccountSlotPolicy.databaseDirName(12345, 99))
        assertEquals(3, AccountSlotPolicy.normalizeSlot(3))
    }

    @Test
    fun occupiedDecodeAlwaysIncludesPrimaryAndDropsJunk() {
        assertEquals(setOf(1), AccountSlotPolicy.decodeOccupied(null))
        assertEquals(setOf(1), AccountSlotPolicy.decodeOccupied(""))
        assertEquals(setOf(1, 3), AccountSlotPolicy.decodeOccupied("3, junk, 9"))
        assertEquals(setOf(1, 2), AccountSlotPolicy.decodeOccupied(" 2 "))
    }

    @Test
    fun occupiedEncodeRoundTripsSorted() {
        assertEquals("1,3", AccountSlotPolicy.encodeOccupied(setOf(3, 1)))
        assertEquals("1", AccountSlotPolicy.encodeOccupied(emptySet()))
        assertEquals(
            setOf(1, 2, 3),
            AccountSlotPolicy.decodeOccupied(AccountSlotPolicy.encodeOccupied(setOf(1, 2, 3))),
        )
    }

    @Test
    fun nextFreeSlotAndCap() {
        assertEquals(2, AccountSlotPolicy.nextFreeSlot(setOf(1)))
        assertEquals(3, AccountSlotPolicy.nextFreeSlot(setOf(1, 2)))
        assertNull(AccountSlotPolicy.nextFreeSlot(setOf(1, 2, 3)))
    }

    @Test
    fun switchDecisions() {
        val occupied = setOf(1, 2)
        assertEquals(
            AccountSlotPolicy.SwitchDecision.SAME_SLOT,
            AccountSlotPolicy.switchDecision(1, 1, occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.SWITCH,
            AccountSlotPolicy.switchDecision(1, 2, occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.ADD_ACCOUNT,
            AccountSlotPolicy.switchDecision(1, 3, occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.INVALID,
            AccountSlotPolicy.switchDecision(1, 4, occupied),
        )
    }

    @Test
    fun labelsPreferSavedName() {
        assertEquals("Account 1 (primary)", AccountSlotPolicy.slotLabel(1, null))
        assertEquals("Account 2", AccountSlotPolicy.slotLabel(2, "  "))
        assertEquals("Work", AccountSlotPolicy.slotLabel(2, " Work "))
    }
}

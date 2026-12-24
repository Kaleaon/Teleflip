// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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
    fun occupiedDecodeFallsBackToPrimaryOnlyWhenEmptyAndDropsJunk() {
        assertEquals(setOf(1), AccountSlotPolicy.decodeOccupied(null))
        assertEquals(setOf(1), AccountSlotPolicy.decodeOccupied(""))
        assertEquals(setOf(1), AccountSlotPolicy.decodeOccupied("junk, 9"))
        assertEquals(setOf(3), AccountSlotPolicy.decodeOccupied("3, junk, 9"))
        assertEquals(setOf(2), AccountSlotPolicy.decodeOccupied(" 2 "))
        assertEquals(setOf(1, 3), AccountSlotPolicy.decodeOccupied("1, 3, junk, 9"))
    }

    @Test
    fun occupiedEncodeRoundTripsSorted() {
        assertEquals("1,3", AccountSlotPolicy.encodeOccupied(setOf(3, 1)))
        assertEquals("2", AccountSlotPolicy.encodeOccupied(setOf(2)))
        assertEquals("1", AccountSlotPolicy.encodeOccupied(emptySet()))
        assertEquals(
            setOf(1, 2, 3),
            AccountSlotPolicy.decodeOccupied(AccountSlotPolicy.encodeOccupied(setOf(1, 2, 3))),
        )
        assertEquals(
            setOf(2),
            AccountSlotPolicy.decodeOccupied(AccountSlotPolicy.encodeOccupied(setOf(2))),
        )
    }

    @Test
    fun releaseSlotRemovesAnySignedOutSlotAndFallsBackOnlyWhenEmpty() {
        assertEquals(setOf(1), AccountSlotPolicy.releaseSlot(setOf(1, 2), 2))
        assertEquals(setOf(2), AccountSlotPolicy.releaseSlot(setOf(1, 2), 1))
        assertEquals(setOf(1, 3), AccountSlotPolicy.releaseSlot(setOf(1, 2, 3), 2))
        assertEquals(setOf(1), AccountSlotPolicy.releaseSlot(setOf(1), 1))
        assertEquals(setOf(1), AccountSlotPolicy.releaseSlot(setOf(2), 2))
        assertEquals(setOf(1, 2), AccountSlotPolicy.releaseSlot(setOf(1, 2), 99))
    }

    @Test
    fun fallbackSlotAfterLogoutSelectsLowestRemainingOrNull() {
        assertEquals(1, AccountSlotPolicy.fallbackSlotAfterLogout(setOf(1, 2), 2))
        assertEquals(2, AccountSlotPolicy.fallbackSlotAfterLogout(setOf(1, 2), 1))
        assertEquals(1, AccountSlotPolicy.fallbackSlotAfterLogout(setOf(1, 2, 3), 2))
        assertEquals(2, AccountSlotPolicy.fallbackSlotAfterLogout(setOf(1, 2, 3), 1))
        assertNull(AccountSlotPolicy.fallbackSlotAfterLogout(setOf(1), 1))
        assertNull(AccountSlotPolicy.fallbackSlotAfterLogout(setOf(2), 2))
    }

    @Test
    fun hasOtherOccupiedSlotDetectsDifferentOccupiedSlots() {
        assertFalse(AccountSlotPolicy.hasOtherOccupiedSlot(1, setOf(1)))
        assertTrue(AccountSlotPolicy.hasOtherOccupiedSlot(2, setOf(1)))
        assertTrue(AccountSlotPolicy.hasOtherOccupiedSlot(1, setOf(1, 2)))
        assertFalse(AccountSlotPolicy.hasOtherOccupiedSlot(2, setOf(2)))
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
    fun switchDecisionsFromUnauthenticatedActiveSlot() {
        // User started adding an account on slot 2 while only slot 1 is occupied.
        val occupied = setOf(1)
        assertEquals(
            AccountSlotPolicy.SwitchDecision.SWITCH,
            AccountSlotPolicy.switchDecision(currentSlot = 2, targetSlot = 1, occupied = occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.SAME_SLOT,
            AccountSlotPolicy.switchDecision(currentSlot = 2, targetSlot = 2, occupied = occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.ADD_ACCOUNT,
            AccountSlotPolicy.switchDecision(currentSlot = 2, targetSlot = 3, occupied = occupied),
        )
        assertEquals(
            AccountSlotPolicy.SwitchDecision.INVALID,
            AccountSlotPolicy.switchDecision(currentSlot = 2, targetSlot = 0, occupied = occupied),
        )
    }

    @Test
    fun labelsPreferSavedName() {
        assertEquals("Account 1 (primary)", AccountListLabels.slotLabel(1, null))
        assertEquals("Account 2", AccountListLabels.slotLabel(2, "  "))
        assertEquals("Work", AccountListLabels.slotLabel(2, " Work "))
    }

    @Test
    fun rowLabelsMarkCurrentOccupiedAndFree() {
        val occupied = setOf(1, 2)
        assertEquals(
            "✓ 👤 Joe (current)",
            AccountListLabels.rowLabel(1, activeSlot = 1, occupied = occupied, savedLabel = "Joe"),
        )
        assertEquals(
            "👤 Work",
            AccountListLabels.rowLabel(2, activeSlot = 1, occupied = occupied, savedLabel = "Work"),
        )
        assertEquals(
            "➕ Add account (slot 3 of 3)",
            AccountListLabels.rowLabel(3, activeSlot = 1, occupied = occupied, savedLabel = null),
        )
    }

    @Test
    fun settingsLabelShowsActiveAndCount() {
        assertEquals(
            "👥 Accounts: Account 1 (primary) (1 of 3)",
            AccountListLabels.settingsLabel(1, setOf(1), null),
        )
        assertEquals(
            "👥 Accounts: Work (2 of 3)",
            AccountListLabels.settingsLabel(2, setOf(1, 2), "Work"),
        )
    }

    @Test
    fun chatCacheDirPrimaryStaysInCacheRootLaterSlotsGetSubdirs() {
        // Primary: null = the cache dir itself, where the
        // pre-multi-account cache already lives (no migration).
        assertEquals(null, AccountSlotPolicy.chatCacheDirName(1))
        assertEquals("chatcache-acct2", AccountSlotPolicy.chatCacheDirName(2))
        assertEquals("chatcache-acct3", AccountSlotPolicy.chatCacheDirName(3))
        // Junk slots normalize to primary, like every other name.
        assertEquals(null, AccountSlotPolicy.chatCacheDirName(0))
        assertEquals(null, AccountSlotPolicy.chatCacheDirName(99))
    }

    @Test
    fun orphanedDatabaseDirIsTheSingleOtherApiIdDirForTheSlot() {
        assertEquals(
            "tdlib_111",
            AccountSlotPolicy.orphanedDatabaseDirName(
                "tdlib_222",
                1,
                listOf("tdlib_111", "Telegram", "settings"),
            ),
        )
        assertEquals(
            "tdlib_111_acct2",
            AccountSlotPolicy.orphanedDatabaseDirName(
                "tdlib_222_acct2",
                2,
                listOf("tdlib_111", "tdlib_111_acct2", "tdlib_111_acct3"),
            ),
        )
    }

    @Test
    fun orphanedDatabaseDirRefusesAmbiguousOrForeignDirs() {
        // Two candidates: never guess between real sessions.
        assertNull(
            AccountSlotPolicy.orphanedDatabaseDirName(
                "tdlib_222",
                1,
                listOf("tdlib_111", "tdlib_333"),
            ),
        )
        // Another slot's dir, the legacy dir, and a quarantined
        // key-lost dir are not orphans for this slot.
        assertNull(
            AccountSlotPolicy.orphanedDatabaseDirName(
                "tdlib_222",
                1,
                listOf("tdlib_111_acct2", "tdlib", "tdlib_111.keylost-20261224"),
            ),
        )
        // The target itself is not its own orphan.
        assertNull(
            AccountSlotPolicy.orphanedDatabaseDirName("tdlib_222", 1, listOf("tdlib_222")),
        )
    }

    @Test
    fun adoptOrphanedDatabaseDirRenamesSessionOntoMissingTarget() {
        val filesDir = Files.createTempDirectory("teleflip-adopt").toFile()
        try {
            val orphan = File(filesDir, "tdlib_111").apply { mkdirs() }
            File(orphan, "db.sqlite").writeText("session")
            assertEquals(
                "tdlib_111",
                AccountSlotPolicy.adoptOrphanedDatabaseDir(filesDir, "tdlib_222", 1),
            )
            assertEquals("session", File(filesDir, "tdlib_222/db.sqlite").readText())
            assertFalse(orphan.exists())
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun adoptOrphanedDatabaseDirReplacesOnlyAnEmptyTarget() {
        val filesDir = Files.createTempDirectory("teleflip-adopt").toFile()
        try {
            val orphan = File(filesDir, "tdlib_111").apply { mkdirs() }
            File(orphan, "db.sqlite").writeText("session")
            File(filesDir, "tdlib_222").mkdirs()
            assertEquals(
                "tdlib_111",
                AccountSlotPolicy.adoptOrphanedDatabaseDir(filesDir, "tdlib_222", 1),
            )
            assertEquals("session", File(filesDir, "tdlib_222/db.sqlite").readText())
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun adoptOrphanedDatabaseDirLeavesNonEmptyTargetAndEmptyOrphansAlone() {
        val filesDir = Files.createTempDirectory("teleflip-adopt").toFile()
        try {
            val orphan = File(filesDir, "tdlib_111").apply { mkdirs() }
            File(orphan, "db.sqlite").writeText("old session")
            val target = File(filesDir, "tdlib_222").apply { mkdirs() }
            File(target, "db.sqlite").writeText("current session")
            assertNull(AccountSlotPolicy.adoptOrphanedDatabaseDir(filesDir, "tdlib_222", 1))
            assertEquals("current session", File(target, "db.sqlite").readText())
            assertEquals("old session", File(orphan, "db.sqlite").readText())
            // An empty orphan holds no session; nothing to adopt.
            target.deleteRecursively()
            orphan.deleteRecursively()
            orphan.mkdirs()
            assertNull(AccountSlotPolicy.adoptOrphanedDatabaseDir(filesDir, "tdlib_222", 1))
            assertTrue(orphan.exists())
        } finally {
            filesDir.deleteRecursively()
        }
    }
}

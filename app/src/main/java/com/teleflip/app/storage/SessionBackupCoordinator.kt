// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.security.DatabaseKeyBackup
import java.io.File

/**
 * Wiring plan for the SD-card session backup (parity queue A1 step 3;
 * Joe's order Dec 7, 2026): what goes into the backup, in what order,
 * and what must be true before anything is touched. The Settings /
 * first-run UI (next step) supplies the Android pieces — the real
 * `filesDir`/`shared_prefs` locations, DatabaseKeyStore export and
 * import, and a TDLib quiesce — through the lambdas here, so this
 * ordering logic stays pure and unit-tested off-device.
 *
 * Backup contents, two sections:
 * - "tdlib": the whole `tdlib_<apiId>` database directory.
 * - "settings": every shared_prefs XML file, plus two coordinator
 *   files — the raw database key ([DatabaseKeyBackup.FILE_NAME],
 *   without which an erased app could never reopen the database)
 *   and [TDLIB_DIR_FILE] recording the database directory's name,
 *   because a fresh install does not yet know the apiId that names
 *   it (the stored apiId is Keystore-wrapped and dies with the app).
 *
 * Restore is all-or-nothing up front: the backup verifies, the key
 * decodes, and the recorded directory name validates before any
 * target is touched. Only then are the sections swapped in and the
 * key imported under this install's Keystore key. The caller must
 * restart the process after a restore before starting TDLib or
 * reading preferences — SharedPreferences caches in memory and would
 * otherwise overwrite the restored files.
 *
 * The backup folder is as sensitive as the signed-in session (see
 * [SessionBackup]); the UI must warn plainly before the first backup.
 * Nothing here logs key material.
 */
object SessionBackupCoordinator {
    const val SECTION_TDLIB = "tdlib"
    const val SECTION_SETTINGS = "settings"
    const val TDLIB_DIR_FILE = "tdlib-dir.txt"

    // Slot 1 is `tdlib_<apiId>`; later account slots suffix
    // `_acctN` (AccountSlotPolicy.databaseDirName, B12 slice 3b).
    private val TDLIB_DIR_NAME = Regex("tdlib_[0-9]+(?:_acct([0-9]+))?")

    /**
     * The account slot a TDLib database directory name belongs
     * to, or null when the name is not one this app creates:
     * no suffix is the primary slot, `_acct2`/`_acct3` are the
     * later slots, and anything else (`_acct1`, `_acct4`, junk)
     * is refused rather than guessed.
     */
    fun slotOfTdlibDirName(name: String): Int? {
        val match = TDLIB_DIR_NAME.matchEntire(name) ?: return null
        val suffix = match.groupValues[1]
        if (suffix.isEmpty()) return AccountSlotPolicy.PRIMARY_SLOT
        val slot = suffix.toIntOrNull() ?: return null
        return slot.takeIf { it in (AccountSlotPolicy.PRIMARY_SLOT + 1)..AccountSlotPolicy.MAX_ACCOUNTS }
    }

    /**
     * Write a session backup to [backupDir]. [exportRawKey] must
     * return the current raw database key or null (legacy
     * unencrypted database, undecryptable blob, Keystore down) —
     * null refuses the backup rather than writing one that could
     * never be restored. [quiesceTdlib] must stop TDLib writing its
     * database directory and return true only once it has; false
     * refuses, leaving any previous backup untouched.
     */
    fun backup(
        backupDir: File,
        tdlibDir: File,
        sharedPrefsDir: File,
        exportRawKey: () -> ByteArray?,
        quiesceTdlib: () -> Boolean,
        createdAtMillis: Long,
        appVersion: String,
    ): SessionBackup.Outcome {
        if (slotOfTdlibDirName(tdlibDir.name) == null) {
            return SessionBackup.Outcome(false, "Not a TDLib database folder: ${tdlibDir.name}")
        }
        val keyText =
            encodeExportedKey(exportRawKey)
                ?: return SessionBackup.Outcome(
                    false,
                    "Database key unavailable; backup would not restore after an erase",
                )
        val parent =
            backupDir.absoluteFile.parentFile
                ?: return SessionBackup.Outcome(false, "Backup folder has no parent: $backupDir")
        val staging = File(parent, backupDir.name + ".settings-staging")
        return try {
            stageSettings(staging, sharedPrefsDir, keyText, tdlibDir.name)
            if (!quiesceTdlib()) {
                return SessionBackup.Outcome(false, "TDLib did not stop; backup not written")
            }
            SessionBackup.backup(
                mapOf(SECTION_TDLIB to tdlibDir, SECTION_SETTINGS to staging),
                backupDir,
                createdAtMillis,
                appVersion,
            )
        } catch (e: Exception) {
            SessionBackup.Outcome(false, "Backup failed: ${e.message}")
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * Restore the backup in [backupDir]: database directory under
     * [filesDir] (name from the backup), preferences into
     * [sharedPrefsDir], then [importRawKey] adopts the backed-up
     * key. Refuses before touching anything when the backup does
     * not verify, the key file does not decode, the recorded
     * directory name is not a `tdlib_<apiId>` name, or the backup
     * belongs to a different account slot than [expectedSlot] —
     * restoring account 2's session (and importing its key) over
     * account 1 would destroy the wrong account.
     */
    fun restore(
        backupDir: File,
        filesDir: File,
        sharedPrefsDir: File,
        expectedSlot: Int = AccountSlotPolicy.PRIMARY_SLOT,
        importRawKey: (ByteArray) -> Boolean,
    ): SessionBackup.Outcome {
        val plan =
            readPlan(backupDir, expectedSlot)
                ?: return SessionBackup.Outcome(false, "No restorable session backup in $backupDir")
        val restored =
            SessionBackup.restore(
                backupDir,
                mapOf(
                    SECTION_TDLIB to File(filesDir, plan.tdlibDirName),
                    SECTION_SETTINGS to sharedPrefsDir,
                ),
            )
        if (!restored.ok) {
            plan.key.fill(0)
            return restored
        }
        // The coordinator files rode in the settings section; they do
        // not belong in shared_prefs once the restore has landed.
        File(sharedPrefsDir, DatabaseKeyBackup.FILE_NAME).delete()
        File(sharedPrefsDir, TDLIB_DIR_FILE).delete()
        val imported =
            try {
                importRawKey(plan.key)
            } catch (_: Exception) {
                false
            }
        plan.key.fill(0)
        if (!imported) {
            return SessionBackup.Outcome(
                false,
                "Files restored but the database key could not be imported; " +
                    "do not start Telegram until this is resolved",
                restored.manifest,
            )
        }
        return SessionBackup.Outcome(true, "Session restored from backup", restored.manifest)
    }

    /** True when [backupDir] holds a backup [restore] would accept. */
    fun hasRestorableBackup(
        backupDir: File,
        expectedSlot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): Boolean {
        val plan = readPlan(backupDir, expectedSlot) ?: return false
        plan.key.fill(0)
        return true
    }

    private class Plan(
        val tdlibDirName: String,
        val key: ByteArray,
    )

    /** Verify + decode everything restore needs; null = refuse. */
    private fun readPlan(
        backupDir: File,
        expectedSlot: Int,
    ): Plan? {
        if (!SessionBackup.verify(backupDir).ok) return null
        val settings = File(backupDir, SECTION_SETTINGS)
        val keyFile = File(settings, DatabaseKeyBackup.FILE_NAME)
        val dirFile = File(settings, TDLIB_DIR_FILE)
        if (!keyFile.isFile || !dirFile.isFile) return null
        val key = DatabaseKeyBackup.decode(keyFile.readText()) ?: return null
        val dirName = dirFile.readText().trim()
        if (slotOfTdlibDirName(dirName) != AccountSlotPolicy.normalizeSlot(expectedSlot)) {
            key.fill(0)
            return null
        }
        return Plan(dirName, key)
    }

    private fun encodeExportedKey(exportRawKey: () -> ByteArray?): String? {
        val key =
            try {
                exportRawKey()
            } catch (_: Exception) {
                null
            } ?: return null
        val text = DatabaseKeyBackup.encode(key)
        key.fill(0)
        return text
    }

    private fun stageSettings(
        staging: File,
        sharedPrefsDir: File,
        keyText: String,
        tdlibDirName: String,
    ) {
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Cannot create settings staging folder: $staging" }
        sharedPrefsDir.listFiles()
            ?.filter { it.isFile && it.extension == "xml" }
            ?.forEach { it.copyTo(File(staging, it.name), overwrite = true) }
        File(staging, DatabaseKeyBackup.FILE_NAME).writeText(keyText)
        File(staging, TDLIB_DIR_FILE).writeText(tdlibDirName + "\n")
    }
}

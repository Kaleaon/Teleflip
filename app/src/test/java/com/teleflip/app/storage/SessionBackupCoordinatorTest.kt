// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.security.DatabaseKeyBackup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SessionBackupCoordinatorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val rawKey = ByteArray(32) { it.toByte() }

    private fun folder(
        name: String,
        files: Map<String, String>,
    ): File {
        val dir = File(tmp.root, name)
        for ((path, content) in files) {
            val file = File(dir, path)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
        return dir
    }

    private fun backupDir(): File = File(tmp.root, "Download/${SessionBackup.BACKUP_FOLDER_NAME}")

    private fun makeBackup(): File {
        val tdlib = folder("src/tdlib_4242", mapOf("td.binlog" to "session", "db.sqlite" to "db"))
        val prefs = folder("src/shared_prefs", mapOf("teleflip_prefs.xml" to "<map/>", "notes.txt" to "skip"))
        val made =
            SessionBackupCoordinator.backup(
                backupDir(),
                tdlib,
                prefs,
                exportRawKey = { rawKey.copyOf() },
                quiesceTdlib = { true },
                createdAtMillis = 99L,
                appVersion = "1.1.5",
            )
        assertTrue(made.message, made.ok)
        return backupDir()
    }

    @Test
    fun backupStagesPrefsKeyAndDirNameThenRestoreRoundTrips() {
        val backup = makeBackup()
        val settings = File(backup, SessionBackupCoordinator.SECTION_SETTINGS)
        assertTrue(File(settings, "teleflip_prefs.xml").isFile)
        assertFalse("non-xml prefs files are not staged", File(settings, "notes.txt").exists())
        assertArrayEquals(rawKey, DatabaseKeyBackup.decode(File(settings, DatabaseKeyBackup.FILE_NAME).readText())!!)
        assertEquals("tdlib_4242", File(settings, SessionBackupCoordinator.TDLIB_DIR_FILE).readText().trim())
        assertTrue(SessionBackupCoordinator.hasRestorableBackup(backup))

        val filesDir = File(tmp.root, "restored/files")
        val prefsDir = File(tmp.root, "restored/shared_prefs")
        var imported: ByteArray? = null
        val restored =
            SessionBackupCoordinator.restore(backup, filesDir, prefsDir) { key ->
                imported = key.copyOf()
                true
            }
        assertTrue(restored.message, restored.ok)
        assertEquals("session", File(filesDir, "tdlib_4242/td.binlog").readText())
        assertEquals("<map/>", File(prefsDir, "teleflip_prefs.xml").readText())
        assertFalse(File(prefsDir, DatabaseKeyBackup.FILE_NAME).exists())
        assertFalse(File(prefsDir, SessionBackupCoordinator.TDLIB_DIR_FILE).exists())
        assertArrayEquals(rawKey, imported)
    }

    @Test
    fun backupRefusesWhenKeyUnavailableOrQuiesceFails() {
        val tdlib = folder("src/tdlib_4242", mapOf("td.binlog" to "session"))
        val prefs = folder("src/shared_prefs", mapOf("teleflip_prefs.xml" to "<map/>"))
        val noKey =
            SessionBackupCoordinator.backup(
                backupDir(),
                tdlib,
                prefs,
                exportRawKey = { null },
                quiesceTdlib = { true },
                createdAtMillis = 1L,
                appVersion = "1.1.5",
            )
        assertFalse(noKey.ok)
        assertFalse(backupDir().exists())

        val notQuiesced =
            SessionBackupCoordinator.backup(
                backupDir(),
                tdlib,
                prefs,
                exportRawKey = { rawKey.copyOf() },
                quiesceTdlib = { false },
                createdAtMillis = 1L,
                appVersion = "1.1.5",
            )
        assertFalse(notQuiesced.ok)
        assertFalse(backupDir().exists())
    }

    @Test
    fun backupRefusesNonTdlibDirectoryName() {
        val tdlib = folder("src/databases", mapOf("td.binlog" to "session"))
        val prefs = folder("src/shared_prefs", mapOf("teleflip_prefs.xml" to "<map/>"))
        val made =
            SessionBackupCoordinator.backup(
                backupDir(),
                tdlib,
                prefs,
                exportRawKey = { rawKey.copyOf() },
                quiesceTdlib = { true },
                createdAtMillis = 1L,
                appVersion = "1.1.5",
            )
        assertFalse(made.ok)
        assertFalse(backupDir().exists())
    }

    @Test
    fun restoreRefusesBadKeyFileBeforeTouchingTargets() {
        // A backup whose manifest verifies but whose key file is not a
        // v1 key file: restore must refuse with targets untouched.
        val tdlib = folder("src/tdlib_4242", mapOf("td.binlog" to "session"))
        val settings =
            folder(
                "src/settings",
                mapOf(
                    "teleflip_prefs.xml" to "<map/>",
                    DatabaseKeyBackup.FILE_NAME to "not a key file\n",
                    SessionBackupCoordinator.TDLIB_DIR_FILE to "tdlib_4242\n",
                ),
            )
        val made =
            SessionBackup.backup(
                mapOf("tdlib" to tdlib, "settings" to settings),
                backupDir(),
                createdAtMillis = 1L,
                appVersion = "1.1.5",
            )
        assertTrue(made.message, made.ok)
        assertFalse(SessionBackupCoordinator.hasRestorableBackup(backupDir()))

        val filesDir = folder("restored/files/tdlib_4242", mapOf("td.binlog" to "keep-me"))
        val prefsDir = File(tmp.root, "restored/shared_prefs")
        var importCalled = false
        val restored =
            SessionBackupCoordinator.restore(backupDir(), filesDir.parentFile!!, prefsDir) {
                importCalled = true
                true
            }
        assertFalse(restored.ok)
        assertFalse(importCalled)
        assertEquals("keep-me", File(filesDir, "td.binlog").readText())
        assertFalse(prefsDir.exists())
    }

    @Test
    fun restoreReportsKeyImportFailureAfterFilesLand() {
        val backup = makeBackup()
        val filesDir = File(tmp.root, "restored/files")
        val prefsDir = File(tmp.root, "restored/shared_prefs")
        val restored = SessionBackupCoordinator.restore(backup, filesDir, prefsDir) { false }
        assertFalse(restored.ok)
        assertTrue(restored.message.contains("could not be imported"))
        assertEquals("session", File(filesDir, "tdlib_4242/td.binlog").readText())
    }

    @Test
    fun slotOfTdlibDirNameParsesOnlyRealSlots() {
        assertEquals(1, SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242"))
        assertEquals(2, SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242_acct2"))
        assertEquals(3, SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242_acct3"))
        assertNull(SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242_acct1"))
        assertNull(SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242_acct4"))
        assertNull(SessionBackupCoordinator.slotOfTdlibDirName("tdlib_4242_acct"))
        assertNull(SessionBackupCoordinator.slotOfTdlibDirName("tdlib_"))
        assertNull(SessionBackupCoordinator.slotOfTdlibDirName("databases"))
    }

    @Test
    fun laterSlotBackupRoundTripsOnlyIntoItsOwnSlot() {
        val tdlib = folder("src/tdlib_4242_acct2", mapOf("td.binlog" to "acct2-session"))
        val prefs = folder("src/shared_prefs", mapOf("teleflip_prefs.xml" to "<map/>"))
        val made =
            SessionBackupCoordinator.backup(
                backupDir(),
                tdlib,
                prefs,
                exportRawKey = { rawKey.copyOf() },
                quiesceTdlib = { true },
                createdAtMillis = 7L,
                appVersion = "1.1.5",
            )
        assertTrue(made.message, made.ok)
        assertTrue(SessionBackupCoordinator.hasRestorableBackup(backupDir(), expectedSlot = 2))
        assertFalse(
            "account 2's backup is not restorable into account 1",
            SessionBackupCoordinator.hasRestorableBackup(backupDir(), expectedSlot = 1),
        )

        val filesDir = folder("restored/files/tdlib_4242", mapOf("td.binlog" to "keep-me"))
        val prefsDir = File(tmp.root, "restored/shared_prefs")
        var importCalled = false
        val wrongSlot =
            SessionBackupCoordinator.restore(backupDir(), filesDir.parentFile!!, prefsDir, expectedSlot = 1) {
                importCalled = true
                true
            }
        assertFalse(wrongSlot.ok)
        assertFalse(importCalled)
        assertEquals("keep-me", File(filesDir, "td.binlog").readText())
        assertFalse(prefsDir.exists())

        var imported: ByteArray? = null
        val restored =
            SessionBackupCoordinator.restore(backupDir(), filesDir.parentFile!!, prefsDir, expectedSlot = 2) { key ->
                imported = key.copyOf()
                true
            }
        assertTrue(restored.message, restored.ok)
        assertEquals("acct2-session", File(filesDir.parentFile, "tdlib_4242_acct2/td.binlog").readText())
        assertEquals("keep-me", File(filesDir, "td.binlog").readText())
        assertArrayEquals(rawKey, imported)
    }

    @Test
    fun hasRestorableBackupFalseWhenNothingThere() {
        assertFalse(SessionBackupCoordinator.hasRestorableBackup(backupDir()))
    }
}

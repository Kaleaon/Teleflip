// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SessionBackupTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun section(
        name: String,
        files: Map<String, String>,
    ): File {
        val dir = tmp.newFolder(name)
        for ((path, content) in files) {
            val file = File(dir, path)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
        return dir
    }

    @Test
    fun backupThenRestoreRoundTripsSections() {
        val tdlib = section("tdlib-src", mapOf("td.binlog" to "session-bytes", "sub/db.sqlite" to "db"))
        val settings = section("settings-src", mapOf("prefs.txt" to "theme=dark"))
        val backupDir = File(tmp.root, "Download/${SessionBackup.BACKUP_FOLDER_NAME}")

        val made =
            SessionBackup.backup(
                mapOf("tdlib" to tdlib, "settings" to settings),
                backupDir,
                createdAtMillis = 1234L,
                appVersion = "1.1.5",
            )
        assertTrue(made.message, made.ok)
        assertEquals(3, made.manifest?.entries?.size)
        assertEquals(1234L, SessionBackup.readManifest(backupDir)?.createdAtMillis)
        assertTrue(SessionBackup.verify(backupDir).ok)

        val tdlibTarget = File(tmp.root, "restored/tdlib_123")
        val settingsTarget = File(tmp.root, "restored/settings")
        val restored =
            SessionBackup.restore(
                backupDir,
                mapOf("tdlib" to tdlibTarget, "settings" to settingsTarget),
            )
        assertTrue(restored.message, restored.ok)
        assertEquals("session-bytes", File(tdlibTarget, "td.binlog").readText())
        assertEquals("db", File(tdlibTarget, "sub/db.sqlite").readText())
        assertEquals("theme=dark", File(settingsTarget, "prefs.txt").readText())
    }

    @Test
    fun secondBackupReplacesFirstAndLeavesNoStaging() {
        val source = section("src", mapOf("a.txt" to "one"))
        val backupDir = File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME)
        assertTrue(SessionBackup.backup(mapOf("tdlib" to source), backupDir, 1L, "1.1.4").ok)

        File(source, "a.txt").writeText("two")
        File(source, "b.txt").writeText("new")
        val second = SessionBackup.backup(mapOf("tdlib" to source), backupDir, 2L, "1.1.5")
        assertTrue(second.message, second.ok)
        assertEquals("two", File(backupDir, "tdlib/a.txt").readText())
        assertEquals("new", File(backupDir, "tdlib/b.txt").readText())
        assertFalse(File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME + ".staging").exists())
        assertFalse(File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME + ".old").exists())
    }

    @Test
    fun failedBackupKeepsPreviousBackup() {
        val source = section("src", mapOf("a.txt" to "good"))
        val backupDir = File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME)
        assertTrue(SessionBackup.backup(mapOf("tdlib" to source), backupDir, 1L, "1.1.4").ok)

        val failed =
            SessionBackup.backup(
                mapOf("tdlib" to File(tmp.root, "does-not-exist")),
                backupDir,
                2L,
                "1.1.5",
            )
        assertFalse(failed.ok)
        assertEquals("good", File(backupDir, "tdlib/a.txt").readText())
        assertTrue(SessionBackup.verify(backupDir).ok)
    }

    @Test
    fun corruptedBackupFailsVerifyAndRestoreTouchesNothing() {
        val source = section("src", mapOf("a.txt" to "good"))
        val backupDir = File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME)
        assertTrue(SessionBackup.backup(mapOf("tdlib" to source), backupDir, 1L, "1.1.5").ok)
        File(backupDir, "tdlib/a.txt").writeText("tampered!")

        assertFalse(SessionBackup.verify(backupDir).ok)
        val target = section("target", mapOf("keep.txt" to "keep"))
        val restored = SessionBackup.restore(backupDir, mapOf("tdlib" to target))
        assertFalse(restored.ok)
        assertEquals("keep", File(target, "keep.txt").readText())
        assertFalse(File(target, "a.txt").exists())
    }

    @Test
    fun manifestPathTraversalIsRefused() {
        val backupDir = tmp.newFolder(SessionBackup.BACKUP_FOLDER_NAME)
        File(backupDir, SessionBackup.MANIFEST_NAME).writeText(
            "teleflip-session-backup 1\n" +
                "createdAtMillis=1\n" +
                "appVersion=1.1.5\n" +
                "entry\ttdlib/../../evil.txt\t4\t${"0".repeat(64)}\n",
        )
        assertNotNull(SessionBackup.readManifest(backupDir))
        val outcome = SessionBackup.verify(backupDir)
        assertFalse(outcome.ok)
        assertTrue(outcome.message.contains("escapes"))
    }

    @Test
    fun missingOrMalformedManifestReadsNull() {
        val empty = tmp.newFolder("empty")
        assertNull(SessionBackup.readManifest(empty))
        assertFalse(SessionBackup.verify(empty).ok)

        val bad = tmp.newFolder("bad")
        File(bad, SessionBackup.MANIFEST_NAME).writeText("not a backup\n")
        assertNull(SessionBackup.readManifest(bad))
    }

    @Test
    fun restoreRefusesSectionWithoutTarget() {
        val source = section("src", mapOf("a.txt" to "good"))
        val backupDir = File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME)
        assertTrue(SessionBackup.backup(mapOf("tdlib" to source), backupDir, 1L, "1.1.5").ok)

        val restored = SessionBackup.restore(backupDir, mapOf("settings" to File(tmp.root, "x")))
        assertFalse(restored.ok)
        assertFalse(File(tmp.root, "x").exists())
    }

    @Test
    fun badSectionNameAndEmptySectionsAreRefused() {
        val source = section("src", mapOf("a.txt" to "good"))
        val backupDir = File(tmp.root, SessionBackup.BACKUP_FOLDER_NAME)
        assertFalse(SessionBackup.backup(emptyMap(), backupDir, 1L, "1.1.5").ok)
        assertFalse(SessionBackup.backup(mapOf("../evil" to source), backupDir, 1L, "1.1.5").ok)
        assertFalse(backupDir.exists())
    }
}

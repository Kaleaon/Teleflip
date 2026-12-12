// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadDirectoryTest {
    @Test
    fun sdVolumeRootFromAppPrivateSdDir() {
        assertEquals(
            File("/storage/ABCD-1234"),
            DownloadDirectory.sdVolumeRootFrom(File("/storage/ABCD-1234/Android/data/com.teleflip.app/files")),
        )
        assertEquals(
            File("/storage/emulated/0"),
            DownloadDirectory.sdVolumeRootFrom(File("/storage/emulated/0/Android/data/com.teleflip.app/files")),
        )
        assertEquals(
            File("/storage/ABCD-1234"),
            DownloadDirectory.sdVolumeRootFrom(File("/storage/ABCD-1234/Android/data/com.teleflip.app/files/Download")),
        )
    }

    @Test
    fun sdVolumeRootFromNonAppPrivatePathIsNull() {
        assertNull(DownloadDirectory.sdVolumeRootFrom(File("/storage/ABCD-1234")))
        assertNull(DownloadDirectory.sdVolumeRootFrom(File("/storage/ABCD-1234/Download")))
        assertNull(DownloadDirectory.sdVolumeRootFrom(File("/Android/data/com.teleflip.app/files")))
    }

    @Test
    fun publicDownloadDirectoryPhoneUsesPublicDownloads() {
        val phoneDownloads = File("/storage/emulated/0/Download")
        assertEquals(
            File("/storage/emulated/0/Download"),
            DownloadDirectory.publicDownloadDirectory(false, phoneDownloads, File("/storage/ABCD-1234")),
        )
    }

    @Test
    fun publicDownloadDirectorySdUsesCardPublicDownload() {
        assertEquals(
            File("/storage/ABCD-1234/Download"),
            DownloadDirectory.publicDownloadDirectory(true, File("/storage/emulated/0/Download"), File("/storage/ABCD-1234")),
        )
    }

    @Test
    fun legacyPublicDownloadDirectoryIsTheOldSubfolder() {
        // Migration source only: where downloads landed before
        // Dec 12, 2026, so those files can move up into Downloads.
        assertEquals(
            File("/storage/ABCD-1234/Download/TeleFlip_Downloads"),
            DownloadDirectory.legacyPublicDownloadDirectory(
                true,
                File("/storage/emulated/0/Download"),
                File("/storage/ABCD-1234"),
            ),
        )
        assertEquals(
            File("/storage/emulated/0/Download/TeleFlip_Downloads"),
            DownloadDirectory.legacyPublicDownloadDirectory(false, File("/storage/emulated/0/Download"), null),
        )
        assertNull(DownloadDirectory.legacyPublicDownloadDirectory(true, File("/storage/emulated/0/Download"), null))
    }

    @Test
    fun publicDownloadDirectorySdWithoutRootIsNull() {
        assertNull(
            DownloadDirectory.publicDownloadDirectory(true, File("/storage/emulated/0/Download"), null),
        )
    }

    @Test
    fun sessionBackupDirectoryPhoneUsesPublicDownloads() {
        assertEquals(
            File("/storage/emulated/0/Download/TeleFlipBackup"),
            DownloadDirectory.sessionBackupDirectory(
                false,
                File("/storage/emulated/0/Download"),
                File("/storage/ABCD-1234"),
            ),
        )
    }

    @Test
    fun sessionBackupDirectorySdUsesCardPublicDownload() {
        assertEquals(
            File("/storage/ABCD-1234/Download/TeleFlipBackup"),
            DownloadDirectory.sessionBackupDirectory(
                true,
                File("/storage/emulated/0/Download"),
                File("/storage/ABCD-1234"),
            ),
        )
    }

    @Test
    fun sessionBackupDirectorySdWithoutRootIsNull() {
        // No app-private fallback: a backup that dies with the app
        // is worse than a refused backup.
        assertNull(
            DownloadDirectory.sessionBackupDirectory(true, File("/storage/emulated/0/Download"), null),
        )
    }

    @Test
    fun sessionBackupCandidatesChecksPhoneThenCard() {
        assertEquals(
            listOf(
                File("/storage/emulated/0/Download/TeleFlipBackup"),
                File("/storage/ABCD-1234/Download/TeleFlipBackup"),
            ),
            DownloadDirectory.sessionBackupCandidates(
                File("/storage/emulated/0/Download"),
                File("/storage/ABCD-1234"),
            ),
        )
        assertEquals(
            listOf(File("/storage/emulated/0/Download/TeleFlipBackup")),
            DownloadDirectory.sessionBackupCandidates(File("/storage/emulated/0/Download"), null),
        )
    }

    @Test
    fun sessionBackupFolderNamePerSlot() {
        assertEquals("TeleFlipBackup", DownloadDirectory.sessionBackupFolderName(1))
        assertEquals("TeleFlipBackup-acct2", DownloadDirectory.sessionBackupFolderName(2))
        assertEquals("TeleFlipBackup-acct3", DownloadDirectory.sessionBackupFolderName(3))
        assertEquals(
            File("/storage/emulated/0/Download/TeleFlipBackup-acct2"),
            DownloadDirectory.sessionBackupDirectory(
                false,
                File("/storage/emulated/0/Download"),
                null,
                slot = 2,
            ),
        )
        assertEquals(
            listOf(
                File("/storage/emulated/0/Download/TeleFlipBackup-acct3"),
                File("/storage/ABCD-1234/Download/TeleFlipBackup-acct3"),
            ),
            DownloadDirectory.sessionBackupCandidates(
                File("/storage/emulated/0/Download"),
                File("/storage/ABCD-1234"),
                slot = 3,
            ),
        )
    }

    @Test
    fun resolveUsesPublicDirWhenWritable() {
        val tmp = Files.createTempDirectory("dlpublic").toFile()
        try {
            val publicDir = File(tmp, "Download/TeleFlip_Downloads")
            val legacyDir = File(tmp, "private/TeleFlip_Downloads")
            assertEquals(publicDir, DownloadDirectory.resolveDownloadDirectory(publicDir, legacyDir))
            assertTrue(publicDir.isDirectory)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun resolveFallsBackWhenPublicDirIsBlocked() {
        val tmp = Files.createTempDirectory("dlpublic").toFile()
        try {
            // A file sits where the public folder should be: mkdirs fails.
            val blocker = File(tmp, "Download/TeleFlip_Downloads")
            blocker.parentFile?.mkdirs()
            blocker.writeText("not a directory")
            val legacyDir = File(tmp, "private/TeleFlip_Downloads")
            assertEquals(legacyDir, DownloadDirectory.resolveDownloadDirectory(blocker, legacyDir))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun resolveFallsBackWhenPublicDirIsNull() {
        val legacyDir = File("/tmp/does-not-matter/TeleFlip_Downloads")
        assertEquals(legacyDir, DownloadDirectory.resolveDownloadDirectory(null, legacyDir))
    }

    @Test
    fun migrateMovesLegacyContentsToPublicDir() {
        val tmp = Files.createTempDirectory("dlpublic").toFile()
        try {
            val legacyDir = File(tmp, "private/TeleFlip_Downloads")
            val photo = File(legacyDir, "photo.jpg")
            photo.parentFile?.mkdirs()
            photo.writeText("photo-bytes")
            val sub = File(legacyDir, "voice")
            sub.mkdirs()
            File(sub, "note.ogg").writeText("voice-bytes")

            val targetDir = File(tmp, "Download/TeleFlip_Downloads")
            val moved = DownloadDirectory.migrateLegacyDownloads(legacyDir, targetDir)
            assertEquals(2, moved)
            assertEquals("photo-bytes", File(targetDir, "photo.jpg").readText())
            assertEquals("voice-bytes", File(targetDir, "voice/note.ogg").readText())
            assertFalse(photo.exists())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun migrateSkipsNamesAlreadyAtTarget() {
        val tmp = Files.createTempDirectory("dlpublic").toFile()
        try {
            val legacyDir = File(tmp, "private/TeleFlip_Downloads")
            legacyDir.mkdirs()
            File(legacyDir, "kept.jpg").writeText("legacy-bytes")
            val targetDir = File(tmp, "Download/TeleFlip_Downloads")
            targetDir.mkdirs()
            File(targetDir, "kept.jpg").writeText("target-bytes")

            val moved = DownloadDirectory.migrateLegacyDownloads(legacyDir, targetDir)
            assertEquals(0, moved)
            assertEquals("target-bytes", File(targetDir, "kept.jpg").readText())
            assertTrue(File(legacyDir, "kept.jpg").exists())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun needsStoragePermissionAskOnlyOnApi28AndBelowWithoutGrant() {
        // Joe's Schok is API 27: no grant means ask, never silently
        // fall back to the app-private folder.
        assertEquals(true, DownloadDirectory.needsStoragePermissionAsk(27, false))
        assertEquals(true, DownloadDirectory.needsStoragePermissionAsk(28, false))
        assertEquals(false, DownloadDirectory.needsStoragePermissionAsk(27, true))
        assertEquals(false, DownloadDirectory.needsStoragePermissionAsk(29, false))
        assertEquals(false, DownloadDirectory.needsStoragePermissionAsk(34, false))
    }

    @Test
    fun migrateIsNoopWhenLegacyDirMissingOrSameAsTarget() {
        val tmp = Files.createTempDirectory("dlpublic").toFile()
        try {
            assertEquals(0, DownloadDirectory.migrateLegacyDownloads(File(tmp, "missing"), File(tmp, "target")))
            val same = File(tmp, "same")
            same.mkdirs()
            assertEquals(0, DownloadDirectory.migrateLegacyDownloads(same, same))
        } finally {
            tmp.deleteRecursively()
        }
    }
}

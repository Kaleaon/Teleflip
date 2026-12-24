// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SdPublicDownloadsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun acceptsOnlySelectedVolumePublicDownloads() {
        assertTrue(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:Download"))
        assertTrue(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "abcd-1234:Downloads"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "primary:Download"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "EFGH-5678:Download"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("ABCD-1234", "ABCD-1234:Download/TeleFlip"))
        assertFalse(SdPublicDownloads.matchesDownloadTree("primary", "primary:Download"))
    }

    @Test
    fun rawWritesNeverOverwriteAndDeduplicateOnlyExactContents() {
        val dir = temp.newFolder("Download")
        val original = File(dir, "photo.jpg").apply { writeText("abc") }
        val saved = SdPublicDownloads.saveRaw(dir, "photo.jpg", 3) { "xyz".byteInputStream() }
        assertEquals("abc", original.readText())
        assertEquals("photo (1).jpg", saved.displayName)
        assertEquals("xyz", saved.file?.readText())
        val again = SdPublicDownloads.saveRaw(dir, "photo.jpg", 3) { "xyz".byteInputStream() }
        assertEquals(saved, again)
        assertEquals(2, dir.listFiles()?.size)
    }

    @Test
    fun rawRejectsPathTraversal() {
        val dir = temp.newFolder("Download")
        assertTrue(runCatching { SdPublicDownloads.saveRaw(dir, "../outside.txt", 3) { "bad".byteInputStream() } }.isFailure)
        assertFalse(File(dir.parentFile, "outside.txt").exists())
    }

    @Test
    fun incompleteCopyDeletesOnlyItsNewPartialFile() {
        val dir = temp.newFolder("Download")
        val original = File(dir, "photo.jpg").apply { writeText("keep") }
        val attempt = runCatching { SdPublicDownloads.saveRaw(dir, "photo.jpg", 5) { "bad".byteInputStream() } }
        assertTrue(attempt.isFailure)
        assertEquals("keep", original.readText())
        assertFalse(File(dir, "photo (1).jpg").exists())
    }
}

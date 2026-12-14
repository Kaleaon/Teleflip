// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Plain-JUnit tests for [UpdateDialogText]: every manager state maps to
 * the copy the UpdateDialog renders. The Android dialog itself needs
 * Robolectric (same standing limit as the other update seams), so only
 * the pure state → content mapping is covered here.
 */
class UpdateDialogTextTest {
    @Test
    fun availableShowsVersionAndDownload() {
        val content = UpdateDialogText.forState(UpdateState.UpdateAvailable(UPDATE_INFO))
        assertEquals("Update available", content.title)
        assertTrue(content.message.contains("1.0.7"))
        assertEquals("Download", content.leftLabel)
        assertEquals("Download", content.centerLabel)
        assertEquals("Later", content.rightLabel)
        assertFalse(content.showProgressBar)
    }

    @Test
    fun availableShowsSizeWhenKnown() {
        val content = UpdateDialogText.forState(UpdateState.UpdateAvailable(UPDATE_INFO))
        assertEquals("Download size: 42.0 MB", content.detail)
    }

    @Test
    fun availableHidesSizeWhenUnknown() {
        val info = UPDATE_INFO.copy(sizeBytes = null)
        val content = UpdateDialogText.forState(UpdateState.UpdateAvailable(info))
        assertNull(content.detail)
    }

    @Test
    fun upToDateShowsClose() {
        val content = UpdateDialogText.forState(UpdateState.UpToDate)
        assertEquals("You're up to date", content.title)
        assertEquals("", content.leftLabel)
        assertEquals("Close", content.rightLabel)
        assertFalse(content.showProgressBar)
    }

    @Test
    fun downloadingShowsLabelAndPercent() {
        val progress = UpdateDownloadProgress(ONE_MB, FOUR_MB)
        val content = UpdateDialogText.forState(UpdateState.Downloading(progress))
        assertEquals("Downloading update", content.title)
        assertEquals("1.0 MB of 4.0 MB · 25%", content.message)
        assertEquals(25, content.progressPercent)
        assertTrue(content.showProgressBar)
        // RSK / Back cancels the download (1.0.7 bug (c)).
        assertEquals("Cancel", content.rightLabel)
    }

    @Test
    fun downloadingUnknownTotalShowsBytesOnly() {
        val progress = UpdateDownloadProgress(ONE_MB, 0L)
        val content = UpdateDialogText.forState(UpdateState.Downloading(progress))
        assertEquals("1.0 MB downloaded", content.message)
        assertEquals(0, content.progressPercent)
        assertTrue(content.showProgressBar)
    }

    @Test
    fun verifyingShowsIndeterminate() {
        val content = UpdateDialogText.forState(UpdateState.Verifying)
        assertEquals("Checking update", content.title)
        assertNull(content.progressPercent)
        assertTrue(content.showProgressBar)
        // RSK / Back cancels the verify too (1.0.7 bug (c)).
        assertEquals("Cancel", content.rightLabel)
    }

    @Test
    fun cancelledWithInfoShowsResumeSoftkeys() {
        val content = UpdateDialogText.forState(UpdateState.Cancelled(UPDATE_INFO))
        assertEquals("Download cancelled", content.title)
        assertTrue(content.message.contains("kept"))
        assertTrue(content.message.contains("Resume"))
        assertTrue(content.message.contains("resume"))
        assertEquals("Resume", content.leftLabel)
        assertEquals("Resume", content.centerLabel)
        assertEquals("Close", content.rightLabel)
    }

    @Test
    fun cancelledWithoutInfoShowsResumeHintWithoutSoftkeys() {
        val content = UpdateDialogText.forState(UpdateState.Cancelled())
        assertEquals("Download cancelled", content.title)
        assertTrue(content.message.contains("kept"))
        assertTrue(content.message.contains("resume"))
        assertEquals("", content.leftLabel)
        assertEquals("", content.centerLabel)
        assertEquals("Close", content.rightLabel)
    }

    @Test
    fun readyToInstallShowsInstall() {
        val state = UpdateState.ReadyToInstall(UPDATE_INFO, File("teleflip-update.apk"))
        val content = UpdateDialogText.forState(state)
        assertEquals("Update ready", content.title)
        assertTrue(content.message.contains("1.0.7"))
        assertEquals("Install", content.leftLabel)
        assertEquals("Install", content.centerLabel)
        assertEquals("Later", content.rightLabel)
        assertFalse(content.showProgressBar)
    }

    @Test
    fun installingShowsClose() {
        val content = UpdateDialogText.forState(UpdateState.Installing)
        assertEquals("Installing update", content.title)
        assertEquals("Close", content.rightLabel)
    }

    @Test
    fun errorWithoutInfoShowsReasonAndNoRetrySoftkeys() {
        val content = UpdateDialogText.forState(UpdateState.Error("Could not check for updates — no connection"))
        assertEquals("Update failed", content.title)
        assertEquals("Could not check for updates — no connection", content.message)
        assertEquals("", content.leftLabel)
        assertEquals("", content.centerLabel)
        assertEquals("Close", content.rightLabel)
    }

    @Test
    fun errorWithInfoShowsRetrySoftkeys() {
        val content =
            UpdateDialogText.forState(
                UpdateState.Error("Update download failed: network error", UPDATE_INFO),
            )
        assertEquals("Update failed", content.title)
        assertEquals("Update download failed: network error", content.message)
        assertEquals("Retry", content.leftLabel)
        assertEquals("Retry", content.centerLabel)
        assertEquals("Close", content.rightLabel)
    }

    @Test
    fun installNotAllowedShowsOpenSettings() {
        val content = UpdateDialogText.forInstallNotAllowed()
        assertEquals("Allow installs", content.title)
        assertEquals("Open settings", content.leftLabel)
        assertEquals("", content.centerLabel)
        assertEquals("Later", content.rightLabel)
    }

    @Test
    fun checkingShowsLater() {
        val content = UpdateDialogText.forState(UpdateState.Checking)
        assertEquals("Checking for updates", content.title)
        assertTrue(content.showProgressBar)
        assertEquals("", content.leftLabel)
        assertEquals("Later", content.rightLabel)
    }

    companion object {
        private const val ONE_MB = 1_048_576L
        private const val FOUR_MB = 4_194_304L
        private const val SIZE_42_MB = 44_040_192L
        private val UPDATE_INFO =
            UpdateInfo(
                versionCode = 8,
                versionName = "1.0.7",
                apkUrl = "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
                sha256 = "a".repeat(64),
                sizeBytes = SIZE_42_MB,
            )
    }
}

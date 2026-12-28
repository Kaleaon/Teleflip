// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSaveDownloadsPolicyTest {
    @Test
    fun onlyMessageMediaAutoSaves() {
        assertTrue(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = true, isAvatar = false))
        // The 19,000-item flood: avatars and non-message files.
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = true, isAvatar = true))
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = false, isAvatar = false))
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = false, isMessageMedia = true, isAvatar = false))
    }

    @Test
    fun fullFolderHasNoRoom() {
        assertTrue(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 100L, sourceBytes = 100L))
        assertFalse(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 99L, sourceBytes = 100L))
        assertFalse(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 0L, sourceBytes = 1L))
        assertTrue(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 0L, sourceBytes = 0L))
    }

    @Test
    fun collisionNamesStepBeforeExtension() {
        assertEquals("photo.jpg", AutoSaveDownloadsPolicy.candidateName("photo.jpg", 0))
        assertEquals("photo (1).jpg", AutoSaveDownloadsPolicy.candidateName("photo.jpg", 1))
        assertEquals("archive.tar (2).gz", AutoSaveDownloadsPolicy.candidateName("archive.tar.gz", 2))
        assertEquals("README (1)", AutoSaveDownloadsPolicy.candidateName("README", 1))
        assertEquals(".nomedia (1)", AutoSaveDownloadsPolicy.candidateName(".nomedia", 1))
    }

    @Test
    fun failureNoticesCoalesceAndResetOnSuccess() {
        val gate = AutoSaveDownloadsPolicy.FailureNoticeGate(intervalMs = 1_000L)
        assertTrue(gate.tryAcquire(nowMs = 0L))
        assertFalse(gate.tryAcquire(nowMs = 500L))
        assertTrue(gate.tryAcquire(nowMs = 1_000L))
        gate.reset()
        assertTrue(gate.tryAcquire(nowMs = 1_100L))
    }

    @Test
    fun failureMessagesNameTheProblem() {
        assertTrue(AutoSaveDownloadsPolicy.failureMessage(storageFull = true).contains("full"))
        assertTrue(AutoSaveDownloadsPolicy.failureMessage(storageFull = false).contains("Downloads"))
    }
}

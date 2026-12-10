// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionBackupMessagesTest {
    @Test
    fun backupWarningNamesFolderAndSensitivity() {
        val text = SessionBackupMessages.backupWarning("/sdcard/Download/TeleFlipBackup")
        assertTrue(text.contains("/sdcard/Download/TeleFlipBackup"))
        assertTrue(text.contains("can sign in as you"))
        assertTrue(text.contains("disconnects briefly"))
    }

    @Test
    fun restoreWarningNamesFolderReplacementAndRestart() {
        val text = SessionBackupMessages.restoreWarning("/storage/Download/TeleFlipBackup")
        assertTrue(text.contains("/storage/Download/TeleFlipBackup"))
        assertTrue(text.contains("replaces the session"))
        assertTrue(text.contains("app restarts"))
    }

    @Test
    fun firstRunOfferNamesFolderNoCodeAndRestart() {
        val text = SessionBackupMessages.firstRunOffer("/sdcard/Download/TeleFlipBackup")
        assertTrue(text.contains("/sdcard/Download/TeleFlipBackup"))
        assertTrue(text.contains("without a sign-in code"))
        assertTrue(text.contains("app restarts"))
    }

    @Test
    fun keyImportFailureIsRecognised() {
        assertTrue(
            SessionBackupMessages.isKeyImportFailure(
                "Files restored but the database key could not be imported; " +
                    "do not start Telegram until this is resolved",
            ),
        )
        assertFalse(SessionBackupMessages.isKeyImportFailure("No restorable session backup"))
        assertFalse(SessionBackupMessages.isKeyImportFailure("Session restored from backup"))
    }

    @Test
    fun backupDoneNamesFolder() {
        assertTrue(SessionBackupMessages.backupDone("/x/TeleFlipBackup").contains("/x/TeleFlipBackup"))
    }
}

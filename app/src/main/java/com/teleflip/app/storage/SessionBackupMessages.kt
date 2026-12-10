// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/**
 * Plain-language text for the session backup / restore dialogs
 * (parity A1 step 4b). Pure so the wording — above all the warning
 * that the backup folder is as sensitive as the signed-in session —
 * is unit-tested off-device and cannot quietly soften in a UI edit.
 */
object SessionBackupMessages {
    fun backupWarning(backupPath: String): String =
        "This copies your signed-in Telegram session to:\n\n" +
            "$backupPath\n\n" +
            "Anyone who gets that folder can sign in as you — treat it " +
            "like your phone itself, and keep the card somewhere safe. " +
            "Telegram disconnects briefly while the copy is made."

    fun restoreWarning(backupPath: String): String =
        "This replaces the session on this phone with the backup in:\n\n" +
            "$backupPath\n\n" +
            "The app restarts when it is done. Anything signed in now " +
            "that is not in the backup is lost."

    fun firstRunOffer(backupPath: String): String =
        "A session backup was found in:\n\n" +
            "$backupPath\n\n" +
            "Restoring it signs you in without a sign-in code. " +
            "The app restarts when it is done."

    const val NO_BACKUP_FOLDER =
        "No public storage folder is available for the backup. " +
            "Check the SD card / storage setting and try again."

    const val NO_RESTORABLE_BACKUP =
        "No restorable session backup was found on the phone or SD card."

    const val NEED_STORAGE_PERMISSION =
        "Storage permission is needed for the backup folder. " +
            "Grant it, then tap again."

    const val ALREADY_RUNNING = "A backup or restore is already running."

    const val BACKING_UP = "Backing up session… Telegram will reconnect after."

    const val RESTORING = "Restoring session… the app will restart after."

    fun backupDone(backupPath: String): String = "Session backed up to $backupPath"

    /**
     * True when a failed restore already swapped the files in but
     * could not import the database key: Telegram must stay stopped
     * (starting it would open the restored database with the wrong
     * key), so the caller must not restart anything.
     */
    fun isKeyImportFailure(message: String): Boolean = message.startsWith("Files restored but")
}

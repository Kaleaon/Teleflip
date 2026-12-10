// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/**
 * Pure decision for the first-run session-restore offer (parity A1
 * step 5): on a fresh install / erased app there is no session, so
 * the first time auth waits for a phone number, a restorable backup
 * on the phone or SD card is offered before sign-in — restoring it
 * signs in without a code. The offer happens at most once per
 * process, never while a login is already in flight (wait-code /
 * wait-password), and never without storage permission: a missing
 * grant skips the silent check instead of ambushing first run with
 * a permission request (Settings > Restore Session stays the manual
 * path). The candidate scan touches storage, so it is a lambda that
 * only runs once the cheap gates pass.
 */
object FirstRunRestoreOffer {
    fun shouldOffer(
        isWaitPhoneNumber: Boolean,
        alreadyOffered: Boolean,
        hasStoragePermission: Boolean,
        hasRestorableCandidate: () -> Boolean,
    ): Boolean =
        isWaitPhoneNumber &&
            !alreadyOffered &&
            hasStoragePermission &&
            hasRestorableCandidate()
}

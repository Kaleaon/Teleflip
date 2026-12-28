// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Saved-passport label for two-step
 * verification (slice 534).
 * TdApi.PasswordState.hasPassportData
 * was dropped everywhere: the settings
 * header showed password on/off, hint,
 * recovery-email state and any pending
 * reset, but never that Telegram
 * Passport data is saved on the account
 * -- so identity documents Joe stored
 * (or did not know were stored) were
 * invisible from the phone. Positive
 * only -- false renders nothing, so
 * accounts without Passport data see no
 * new line. Shown as a header line in
 * the two-step menu. Display only;
 * rendering it never fetches, opens or
 * deletes Passport data. Pure,
 * plain-JUnit testable.
 */
object PassportDataLabel {
    /** Header line, or null when no Passport data is saved. */
    fun headerLine(hasPassportData: Boolean): UiText? {
        if (!hasPassportData) return null
        return UiText.resource(R.string.label_passport_data_passport_data_saved)
    }
}

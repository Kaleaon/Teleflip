// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.View

/**
 * Semantic autofill purposes mapped to standard Android autofill hint tokens.
 *
 * Uses standard platform constants ([View.AUTOFILL_HINT_PHONE], etc.) and
 * `androidx.autofill.HintConstants` string values directly to avoid adding an
 * AndroidX Autofill AAR dependency.
 */
enum class AutofillPurpose(
    val attrValue: Int,
    val hint: String,
) {
    PHONE(1, View.AUTOFILL_HINT_PHONE),
    EMAIL_ADDRESS(2, View.AUTOFILL_HINT_EMAIL_ADDRESS),
    USERNAME(3, View.AUTOFILL_HINT_USERNAME),
    PASSWORD(4, View.AUTOFILL_HINT_PASSWORD),
    NEW_PASSWORD(5, "newPassword"),
    GIVEN_NAME(6, "personGivenName"),
    FAMILY_NAME(7, "personFamilyName"),
    SMS_OTP(8, "smsOTPCode"),
    EMAIL_OTP(9, "emailOTPCode"),
    ;

    companion object {
        fun fromAttrValue(value: Int): AutofillPurpose? = entries.firstOrNull { it.attrValue == value }
    }
}

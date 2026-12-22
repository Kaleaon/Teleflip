// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Login-email pattern label for
 * two-step verification (slice 535).
 * TdApi.PasswordState
 * .loginEmailAddressPattern was dropped
 * everywhere: when Telegram sends login
 * codes to an email address instead of
 * an SMS, the masked pattern of that
 * address never reached the phone, so
 * Joe could not tell which inbox a
 * login code went to. Blank renders
 * nothing, so accounts without email
 * login see no new line. The pattern is
 * already masked by Telegram; shown as
 * a header line in the two-step menu.
 * Display only; rendering it never
 * requests, resends or confirms a code.
 * Pure, plain-JUnit testable.
 */
object LoginEmailPatternLabel {
    /** Header line, or null when no login email is set. */
    fun headerLine(loginEmailAddressPattern: String?): String? {
        val pattern = loginEmailAddressPattern?.trim().orEmpty()
        if (pattern.isEmpty()) return null
        return "Login email: $pattern"
    }
}

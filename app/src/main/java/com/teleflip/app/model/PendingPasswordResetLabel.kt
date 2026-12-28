// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Pending-reset label for two-step
 * verification (slice 533).
 * TdApi.PasswordState.pendingResetDate
 * was dropped everywhere: the settings
 * header showed password on/off, hint
 * and recovery-email state, but never
 * that a password reset is already
 * pending and when it takes effect --
 * so a reset Joe did not start (or one
 * he started and forgot) was invisible
 * until the password silently changed.
 * Positive-only -- 0 (no reset pending)
 * renders nothing. Shown as a header
 * line in the two-step menu. Display
 * only; rendering it never cancels,
 * confirms or fetches anything. Pure,
 * plain-JUnit testable.
 */
object PendingPasswordResetLabel {
    /** Header line, or null when no reset is pending. */
    fun headerLine(pendingResetDate: Int): UiText? {
        if (pendingResetDate <= 0) return null
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(pendingResetDate * 1000L))
        return UiText.resource(R.string.label_pending_password_reset_password_reset_pending_takes_effect, date)
    }
}

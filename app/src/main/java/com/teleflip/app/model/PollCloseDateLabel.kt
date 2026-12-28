// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/*
 * Close-date label for a poll (slice 577).
 * TdApi.Poll.closeDate was dropped in every
 * poll mapping, so a poll set to close at a
 * known time looked exactly like one that
 * stays open until its creator closes it --
 * on a keypad phone Joe could not tell a
 * vote was about to stop counting. Stored
 * as pollCloseDate epoch seconds; 0 means
 * no scheduled close, so a legacy cache
 * never claims one. Positive-only: only an
 * open poll with a scheduled close is
 * named, never once it is closed. Shown as
 * a suffix on the poll badge. Display only;
 * rendering it never votes, closes the
 * poll, or marks anything read. Pure,
 * plain-JUnit testable.
 */
object PollCloseDateLabel {
    /**
     * Poll-badge suffix, e.g. " · Closes
     * Dec 25, 3:30 PM" -- or null when there
     * is no scheduled close or the poll is
     * already closed.
     */
    fun badgeSuffix(
        closeDateSeconds: Int,
        isClosed: Boolean,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): UiText? =
        if (closeDateSeconds > 0 && !isClosed) {
            UiText.resource(R.string.label_poll_close_date_closes, format(closeDateSeconds, timeZone))
        } else {
            null
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        closeDateSeconds: Int,
        isClosed: Boolean,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): UiText? =
        if (closeDateSeconds > 0 && !isClosed) {
            UiText.resource(R.string.label_poll_close_date_poll_closes, format(closeDateSeconds, timeZone))
        } else {
            null
        }

    private fun format(
        closeDateSeconds: Int,
        timeZone: TimeZone,
    ): String =
        SimpleDateFormat("MMM d, h:mm a", Locale.US)
            .apply { this.timeZone = timeZone }
            .format(Date(closeDateSeconds * 1000L))
}

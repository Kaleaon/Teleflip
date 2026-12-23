// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Added-date label for a poll option
 * (slice 570). TdApi.PollOption
 * .additionDate was dropped in every
 * poll mapping: options folded in text,
 * votes, id and author, but never when
 * the option was added, so an option
 * someone added later looked exactly
 * like one of the originals. Positive-
 * only -- 0 (original option, unknown,
 * legacy cache) renders nothing. Shown
 * as a suffix on the option's line in
 * the poll bubble. Display only;
 * rendering it never fetches, votes or
 * marks anything read. Pure, plain-
 * JUnit testable.
 */
object PollOptionAddedLabel {
    /** "added yyyy-MM-dd", or null when unknown. */
    fun addedLabel(additionDate: Int): String? {
        if (additionDate <= 0) return null
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(additionDate * 1000L))
        return "added $date"
    }

    /** Bubble-line suffix, or empty when unknown. */
    fun lineSuffix(additionDate: Int): String = addedLabel(additionDate)?.let { " · $it" } ?: ""
}

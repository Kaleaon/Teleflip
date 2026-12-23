// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Recent-voters label for a poll option
 * (slice 571). TdApi.PollOption
 * .recentVoterIds was dropped in every
 * poll mapping, so an option with
 * recent voters looked exactly like one
 * nobody had picked lately. Only the
 * count is kept -- raw voter ids are
 * never stored or shown. Positive-only:
 * 0 (none, unknown, legacy cache)
 * renders nothing. Shown as a suffix on
 * the option's line in the poll bubble.
 * Display only; rendering it never
 * fetches, votes or marks anything
 * read. Pure, plain-JUnit testable.
 */
object PollRecentVotersLabel {
    /** "N recent voter(s)", or null when none. */
    fun recentVotersLabel(recentVoterCount: Int): String? {
        if (recentVoterCount <= 0) return null
        val noun = if (recentVoterCount == 1) "voter" else "voters"
        return "$recentVoterCount recent $noun"
    }

    /** Bubble-line suffix, or empty when none. */
    fun lineSuffix(recentVoterCount: Int): String = recentVotersLabel(recentVoterCount)?.let { " · $it" } ?: ""
}

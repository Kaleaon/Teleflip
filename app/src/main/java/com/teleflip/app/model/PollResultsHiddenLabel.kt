// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Results-hidden label for a poll (slice 576).
 * TdApi.Poll.canSeeResults was dropped in
 * every poll mapping, so a poll whose
 * results stay hidden until Joe votes (or
 * it closes) looked exactly like one whose
 * standings he could already read -- on a
 * keypad phone he could not tell whether
 * voting was the only way to see where it
 * stands. Stored inverted as
 * pollResultsHidden so a legacy cache
 * defaults to not-hidden instead of
 * falsely claiming results are hidden.
 * Positive-only: only a poll whose results
 * cannot be seen yet is named. Shown as a
 * suffix on the poll badge. Display only;
 * rendering it never votes, fetches
 * results, or marks anything read. Pure,
 * plain-JUnit testable.
 */
object PollResultsHiddenLabel {
    /**
     * Poll-badge suffix, e.g. " · Results
     * hidden" -- or null when results can
     * already be seen.
     */
    fun badgeSuffix(resultsHidden: Boolean): UiText? = if (resultsHidden) UiText.resource(R.string.label_poll_results_hidden_results_hidden) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(resultsHidden: Boolean): UiText? =
        if (resultsHidden) {
            UiText.resource(R.string.label_poll_results_hidden_results_are_hidden_until_you)
        } else {
            null
        }
}

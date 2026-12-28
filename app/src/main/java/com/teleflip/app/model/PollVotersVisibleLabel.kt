// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Voters-visible label for a poll (slice 575).
 * TdApi.Poll.canGetVoters was dropped in
 * every poll mapping, so a poll whose voter
 * list anyone can inspect looked exactly
 * like one where who voted stays hidden --
 * on a keypad phone Joe could not tell
 * whether his own vote would be named to
 * the chat before he cast it. Positive-only:
 * only a poll whose voters can be seen is
 * named; it stays true after the poll
 * closes, so there is no closed gate. Shown
 * as a suffix on the poll badge. Display
 * only; rendering it never fetches the
 * voter list, votes, or marks anything
 * read. Pure, plain-JUnit testable.
 */
object PollVotersVisibleLabel {
    /**
     * Poll-badge suffix, e.g. " · Voters
     * visible" -- or null when the voter
     * list cannot be seen.
     */
    fun badgeSuffix(canGetVoters: Boolean): UiText? = if (canGetVoters) UiText.resource(R.string.label_poll_voters_visible_voters_visible) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(canGetVoters: Boolean): UiText? =
        if (canGetVoters) {
            UiText.resource(R.string.label_poll_voters_visible_voter_list_is_visible)
        } else {
            null
        }
}

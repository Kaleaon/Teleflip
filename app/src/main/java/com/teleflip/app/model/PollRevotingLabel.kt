// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Revoting label for a poll (slice 574).
 * TdApi.Poll.allowsRevoting was dropped in
 * every poll mapping, so a poll whose vote
 * can be changed looked exactly like one
 * where the first tap is final -- on a
 * keypad phone that invites hesitating over
 * a vote Joe could freely redo, or assuming
 * a mistaken vote can be taken back when
 * it cannot. Positive-only: only a poll
 * that allows revoting is named, and never
 * once it is closed. Shown as a suffix on
 * the poll badge. Display only; rendering
 * it never votes or marks anything read.
 * Pure, plain-JUnit testable.
 */
object PollRevotingLabel {
    /**
     * Poll-badge suffix, e.g. " · Can change
     * vote" -- or null when revoting is not
     * allowed or the poll is closed.
     */
    fun badgeSuffix(
        allowsRevoting: Boolean,
        isClosed: Boolean,
    ): UiText? = if (allowsRevoting && !isClosed) UiText.resource(R.string.label_poll_revoting_can_change_vote) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        allowsRevoting: Boolean,
        isClosed: Boolean,
    ): UiText? =
        if (allowsRevoting && !isClosed) {
            UiText.resource(R.string.label_poll_revoting_vote_can_be_changed)
        } else {
            null
        }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

/*
 * Vote-sending label for a poll option
 * (slice 572). TdApi.PollOption
 * .isBeingChosen was dropped in every
 * poll mapping, so an option whose vote
 * was still being sent looked exactly
 * like one nobody had picked -- on a
 * slow flip-phone connection that reads
 * as the tap not registering, and invites
 * a second tap. Positive-only: false
 * (not sending, unknown, legacy cache)
 * renders nothing. The flag is transient
 * and ChatCache never persists it, so a
 * restart cannot show a stale sending
 * state. Shown as a suffix on the
 * option's line in the poll bubble.
 * Display only; rendering it never
 * fetches, votes or marks anything
 * read. Pure, plain-JUnit testable.
 */
object PollBeingChosenLabel {
    /** "vote sending", or null when not sending. */
    fun beingChosenLabel(isBeingChosen: Boolean): UiText? = if (isBeingChosen) UiText.resource(R.string.label_poll_being_chosen_vote_sending) else null

    /** Bubble-line suffix, or empty when not sending. */
    fun lineSuffix(isBeingChosen: Boolean): UiText = beingChosenLabel(isBeingChosen)?.let { UiText.resource(R.string.label_meta_suffix, it) } ?: UiText.of("")
}

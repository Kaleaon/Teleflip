package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a members-only poll. TDLib carries
 * this in `Poll.membersOnly`; the flag was dropped
 * everywhere, so a poll restricted to chat members
 * looked like an ordinary poll and nothing explained
 * why a non-member could not vote in it. Display
 * only; rendering it never marks anything read.
 */
object PollMembersOnlyLabel {
    /**
     * Poll-badge suffix, e.g. " \u00b7 Members only"
     * \u2014 or null for an ordinary poll.
     */
    fun badgeSuffix(membersOnly: Boolean): UiText? = if (membersOnly) UiText.resource(R.string.label_poll_members_only_members_only) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(membersOnly: Boolean): UiText? =
        if (membersOnly) {
            UiText.resource(R.string.label_poll_members_only_members_only_poll)
        } else {
            null
        }
}

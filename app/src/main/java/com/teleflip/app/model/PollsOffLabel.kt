package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a group where the signed-in
 * user may not send polls.
 * `Chat.permissions.canSendPolls` was not read
 * anywhere in the chat list, so nothing warned
 * a keypad user before they tried to create a
 * poll and found the action unavailable. The
 * model stores the raw flag (groups only, and
 * only when basic messages are allowed, so it
 * never piles onto the read-only marker);
 * false renders nothing. Display only;
 * rendering it never marks anything read.
 */
object PollsOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isPollsOffGroup: Boolean): UiText? = if (isPollsOffGroup) UiText.resource(R.string.label_polls_off_no_polls) else null

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isPollsOffGroup: Boolean): UiText? =
        if (isPollsOffGroup) {
            UiText.resource(R.string.label_polls_off_you_cannot_send_polls_in)
        } else {
            null
        }
}

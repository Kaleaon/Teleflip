package com.teleflip.app.model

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
    fun metaSuffix(isPollsOffGroup: Boolean): String? = if (isPollsOffGroup) " · no polls" else null

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isPollsOffGroup: Boolean): String? =
        if (isPollsOffGroup) {
            "you cannot send polls in this group"
        } else {
            null
        }
}

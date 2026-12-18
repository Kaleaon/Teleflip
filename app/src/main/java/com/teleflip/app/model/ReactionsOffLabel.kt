package com.teleflip.app.model

/**
 * Display label for a group where the signed-in
 * user may not react to messages.
 * `Chat.permissions.canReactToMessages` was only
 * read by the admin permission editor, so nothing
 * in the chat list warned a keypad user before
 * they opened a group and found the reaction row
 * missing. The model stores the raw flag (groups
 * only, and only when basic messages are allowed,
 * so it never piles onto the read-only marker);
 * false renders nothing. Display only; rendering
 * it never marks anything read.
 */
object ReactionsOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isReactionsOffGroup: Boolean): String? = if (isReactionsOffGroup) " · no reactions" else null

    /** Spoken form for accessibility, or null when reactions are allowed. */
    fun contentDescription(isReactionsOffGroup: Boolean): String? =
        if (isReactionsOffGroup) {
            "reactions are turned off in this group"
        } else {
            null
        }
}

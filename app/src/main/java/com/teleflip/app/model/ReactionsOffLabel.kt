package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isReactionsOffGroup: Boolean): UiText? = if (isReactionsOffGroup) UiText.resource(R.string.label_reactions_off_no_reactions) else null

    /** Spoken form for accessibility, or null when reactions are allowed. */
    fun contentDescription(isReactionsOffGroup: Boolean): UiText? =
        if (isReactionsOffGroup) {
            UiText.resource(R.string.label_reactions_off_reactions_are_turned_off_in)
        } else {
            null
        }
}

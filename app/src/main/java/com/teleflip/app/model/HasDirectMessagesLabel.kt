package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup/channel that has a
 * direct messages group.
 * `TdApi.Supergroup.hasDirectMessagesGroup` was not
 * read anywhere, so a keypad user had no hint this
 * chat had a direct messages group attached.
 * Display only; rendering it never marks anything
 * read.
 */
object HasDirectMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasDirectMessagesGroup: Boolean): UiText? =
        if (hasDirectMessagesGroup) {
            UiText.resource(R.string.label_has_direct_messages_has_direct_messages)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasDirectMessagesGroup: Boolean): UiText? =
        if (hasDirectMessagesGroup) {
            UiText.resource(R.string.label_has_direct_messages_has_direct_messages_2)
        } else {
            null
        }
}

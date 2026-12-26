package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a channel's direct-messages
 * group. `TdApi.Supergroup.isDirectMessagesGroup`
 * was not read anywhere, so a keypad user had no
 * hint this group was a channel's direct-messages
 * inbox rather than an ordinary group. Display
 * only; rendering it never marks anything read.
 */
object DirectMessagesGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isDirectMessagesGroup: Boolean): UiText? {
        return if (isDirectMessagesGroup) {
            UiText.resource(R.string.label_direct_messages_group_direct_messages_group)
        } else {
            null
        }
    }

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isDirectMessagesGroup: Boolean): UiText? =
        if (isDirectMessagesGroup) {
            UiText.resource(R.string.label_direct_messages_group_direct_messages_group_2)
        } else {
            null
        }
}

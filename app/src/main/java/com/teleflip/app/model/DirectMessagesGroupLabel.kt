package com.teleflip.app.model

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
    fun metaSuffix(isDirectMessagesGroup: Boolean): String? {
        return if (isDirectMessagesGroup) {
            " \u00b7 direct messages group"
        } else {
            null
        }
    }

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isDirectMessagesGroup: Boolean): String? =
        if (isDirectMessagesGroup) {
            "direct messages group"
        } else {
            null
        }
}

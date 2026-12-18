package com.teleflip.app.model

/**
 * Display label for a supergroup or channel
 * with a linked discussion chat.
 * `TdApi.Supergroup.hasLinkedChat` was not
 * read anywhere, so a keypad user had no hint
 * that comments/discussion live in a linked
 * chat. Display only; rendering it never
 * marks anything read.
 */
object LinkedChatLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasLinkedChat: Boolean): String? = if (hasLinkedChat) " \u00b7 linked discussion" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasLinkedChat: Boolean): String? =
        if (hasLinkedChat) {
            "has a linked discussion chat"
        } else {
            null
        }
}

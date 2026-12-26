package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasLinkedChat: Boolean): UiText? = if (hasLinkedChat) UiText.resource(R.string.label_linked_chat_linked_discussion) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasLinkedChat: Boolean): UiText? =
        if (hasLinkedChat) {
            UiText.resource(R.string.label_linked_chat_has_a_linked_discussion_chat)
        } else {
            null
        }
}

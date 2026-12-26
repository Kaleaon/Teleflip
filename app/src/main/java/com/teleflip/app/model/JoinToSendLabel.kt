package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup where users
 * must join before sending messages.
 * `TdApi.Supergroup.joinToSendMessages` was
 * not read anywhere, so a keypad user browsing
 * a group they had not joined had no hint that
 * sending first requires joining. Display
 * only; rendering it never marks anything read.
 */
object JoinToSendLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(joinToSendMessages: Boolean): UiText? = if (joinToSendMessages) UiText.resource(R.string.label_join_to_send_join_to_send) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(joinToSendMessages: Boolean): UiText? =
        if (joinToSendMessages) {
            UiText.resource(R.string.label_join_to_send_you_must_join_before_sending)
        } else {
            null
        }
}

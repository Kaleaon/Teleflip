package com.teleflip.app.model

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
    fun metaSuffix(joinToSendMessages: Boolean): String? = if (joinToSendMessages) " \u00b7 join to send" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(joinToSendMessages: Boolean): String? =
        if (joinToSendMessages) {
            "you must join before sending messages"
        } else {
            null
        }
}

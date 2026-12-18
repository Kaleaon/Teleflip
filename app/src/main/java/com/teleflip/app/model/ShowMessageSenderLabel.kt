package com.teleflip.app.model

/**
 * Display label for a group that shows sender
 * names on its messages.
 * `TdApi.Supergroup.showMessageSender` was not
 * read anywhere, so a keypad user had no hint
 * messages here carry author names. Display
 * only; rendering it never marks anything read.
 */
object ShowMessageSenderLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(showMessageSender: Boolean): String? = if (showMessageSender) " \u00b7 sender names" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(showMessageSender: Boolean): String? = if (showMessageSender) "sender names shown" else null
}

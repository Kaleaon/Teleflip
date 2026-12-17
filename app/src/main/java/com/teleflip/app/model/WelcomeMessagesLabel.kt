package com.teleflip.app.model

/**
 * Display label for a chat carrying welcome messages.
 * TDLib carries the flag on `TdApi.Chat`
 * (`hasWelcomeMessages`) and keeps it live with
 * `UpdateChatHasWelcomeMessages`; it was dropped
 * everywhere, so nothing in the list said the chat
 * greets new members. Display only.
 */
object WelcomeMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(welcome: Boolean): String? = if (welcome) " · welcome messages" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(welcome: Boolean): String? = if (welcome) "has welcome messages" else null
}

package com.teleflip.app.model

/**
 * Display label for a chat carrying welcome messages.
 * TDLib carries the flag on `TdApi.Chat`
 * (`hasWelcomeMessages`) and keeps it live with
 * `UpdateChatHasWelcomeMessages`; it was dropped
 * everywhere, so nothing in the list said the chat
 * greets new members. Display only.
 *
 * Slice 491: the count functions below
 * read the size of the previously
 * undispatched
 * `UpdateChatWelcomeMessages.messages`
 * array, so a chat greeting new members
 * with several messages no longer looks
 * like one with a single greeting. The
 * contents are never stored or shown.
 */
object WelcomeMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(welcome: Boolean): String? = if (welcome) " · welcome messages" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(welcome: Boolean): String? = if (welcome) "has welcome messages" else null

    /** Meta-line suffix with the count, or null when none/unknown. */
    fun countMetaSuffix(count: Int): String? =
        when {
            count <= 0 -> null
            count == 1 -> " \u00b7 1 welcome message"
            else -> " \u00b7 $count welcome messages"
        }

    /** Spoken count form for accessibility, or null when none. */
    fun countContentDescription(count: Int): String? =
        when {
            count <= 0 -> null
            count == 1 -> "has 1 welcome message"
            else -> "has $count welcome messages"
        }
}

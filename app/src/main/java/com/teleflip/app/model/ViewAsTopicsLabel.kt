package com.teleflip.app.model

/**
 * Display label for a forum chat that opens as a topic list.
 * TDLib carries the flag on `TdApi.Chat` (`viewAsTopics`) and
 * keeps it live with `UpdateChatViewAsTopics`; it was dropped
 * everywhere, so a topics chat looked like any other chat in
 * the list until it opened differently. Display only.
 */
object ViewAsTopicsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(viewAsTopics: Boolean): String? = if (viewAsTopics) " · topics" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(viewAsTopics: Boolean): String? = if (viewAsTopics) "viewed as topics" else null
}

package com.teleflip.app.model

/**
 * Display label for a bot's long
 * description (slice 443).
 * TdApi.UserFullInfo.botInfo.description
 * was dropped everywhere: BotInfo was
 * only read for its short description
 * (slice 441) and command count (slice
 * 442) among its text, so the fuller
 * text a bot shows on its empty-chat
 * page was invisible before opening it.
 * On a keypad phone there is no
 * empty-chat page to glance at, so the
 * chat list/profile carries it as text,
 * distinct from the short description.
 * Positive-only -- unknown, not a bot,
 * or a blank description renders
 * nothing. Display only; rendering it
 * never marks anything read, never
 * opens the bot or chat, and never
 * sends anything.
 */
object BotDescriptionLabel {
    /** Stored description: trimmed, one line. */
    fun normalize(description: String?): String = description?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botDescription: String): String? = contentDescription(botDescription)?.let { " · $it" }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botDescription: String): String? =
        normalize(botDescription)
            .takeIf { it.isNotEmpty() }
            ?.let { "bot long description: $it" }
}

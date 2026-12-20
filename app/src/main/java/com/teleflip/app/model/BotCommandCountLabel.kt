package com.teleflip.app.model

/**
 * Display label for a bot's command
 * count (slice 442).
 * TdApi.UserFullInfo.botInfo.commands
 * was only read when the bot-commands
 * menu was opened, so the chat list
 * gave no hint that a bot had commands
 * to discover. On a keypad phone that
 * menu is not visible until summoned,
 * so the count is carried as text.
 * Positive-only -- unknown, not a bot,
 * or no commands renders nothing.
 * Display only; rendering it never
 * marks anything read, opens the menu,
 * or sends a command.
 */
object BotCommandCountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCommandCount: Int): String? = contentDescription(botCommandCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCommandCount: Int): String? =
        when {
            botCommandCount <= 0 -> null
            botCommandCount == 1 -> "1 bot command"
            else -> "$botCommandCount bot commands"
        }
}

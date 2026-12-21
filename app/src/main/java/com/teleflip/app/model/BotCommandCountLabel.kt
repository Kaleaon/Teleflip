package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for a bot's command
 * count (slice 442).
 * TdApi.UserFullInfo.botInfo.commands
 * was only read when the bot-commands
 * menu was opened, so the chat list
 * gave no hint that a bot had commands
 * to discover. Slice 482: a group's
 * TdApi.BasicGroupFullInfo.botCommands
 * / SupergroupFullInfo.botCommands were
 * likewise dropped, so a group full of
 * bot commands looked command-free.
 * On a keypad phone that
 * menu is not visible until summoned,
 * so the count is carried as text.
 * Positive-only -- unknown, not a bot,
 * or no commands renders nothing.
 * Display only; rendering it never
 * marks anything read, opens the menu,
 * or sends a command.
 */
object BotCommandCountLabel {
    /**
     * Total commands across every bot in a
     * group (slice 482); null/empty is 0.
     * Only the count is kept -- bot ids,
     * command names and descriptions are
     * never stored.
     */
    fun groupCount(botCommands: Array<TdApi.BotCommands>?): Int = botCommands.orEmpty().sumOf { it.commands.orEmpty().size }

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

package com.teleflip.app.model

/**
 * Display label for a bot that is managed
 * by another bot (slice 428).
 * TdApi.UserFullInfo.botInfo
 * .managerBotUserId was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL (slice 427), so
 * a bot controlled by a manager bot looked
 * exactly like a standalone bot. On a
 * keypad phone there is no bot profile
 * page to glance at before opening it, so
 * the chat list/profile carries the
 * marker. Positive-only -- unknown, not a
 * bot, or no manager renders nothing, and
 * the manager's raw user id is never
 * shown. Display only; rendering it never
 * marks anything read and never opens
 * either bot.
 */
object BotManagerLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasManager: Boolean): String? = if (botHasManager) " · bot has manager bot" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasManager: Boolean): String? = if (botHasManager) "bot has manager bot" else null
}

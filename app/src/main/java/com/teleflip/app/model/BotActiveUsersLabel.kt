package com.teleflip.app.model

/**
 * Display label for a bot's monthly active
 * user count (slice 424).
 * TdApi.UserTypeBot.activeUserCount was
 * dropped everywhere: only the other bot
 * markers (slices 413-423) were folded in,
 * so a widely used bot looked exactly like
 * an unused one. On a keypad phone there is
 * no bot profile page to glance at before
 * opening it, so the chat list/profile
 * carries the count. Positive-only --
 * unknown, not a bot, or no reported users
 * renders nothing, so no bot is falsely
 * sized. Display only; rendering it never
 * marks anything read and never opens the
 * bot.
 */
object BotActiveUsersLabel {
    /** Stored count: unknown/negative becomes 0. */
    fun normalize(activeUserCount: Int?): Int = (activeUserCount ?: 0).coerceAtLeast(0)

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botActiveUserCount: Int): String? = contentDescription(botActiveUserCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botActiveUserCount: Int): String? =
        when {
            botActiveUserCount <= 0 -> null
            botActiveUserCount == 1 -> "1 active user"
            else -> "$botActiveUserCount active users"
        }
}

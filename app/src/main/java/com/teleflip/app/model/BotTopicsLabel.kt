package com.teleflip.app.model

/**
 * Display label for a bot that has topics
 * (slice 418). TdApi.UserTypeBot.hasTopics was
 * dropped everywhere: only isBot (slice 344) and
 * the group/location/business/manage markers
 * (slices 413-417) were folded in, so a threaded
 * bot whose chat is split into topics looked
 * exactly like an ordinary single-thread bot. On
 * a keypad phone there is no bot profile page to
 * glance at before opening it, so the chat
 * list/profile carries the marker. Positive-only
 * -- unknown, not a bot, or no topics renders
 * nothing, so no bot is falsely marked. Display
 * only; rendering it never marks anything read,
 * never opens a topic, and never changes a
 * setting.
 */
object BotTopicsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasTopics: Boolean): String? = if (botHasTopics) " · bot has topics" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasTopics: Boolean): String? = if (botHasTopics) "bot has topics" else null
}

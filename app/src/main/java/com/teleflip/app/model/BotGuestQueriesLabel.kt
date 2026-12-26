package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a guest-queries bot
 * (slice 421). TdApi.UserTypeBot
 * .supportsGuestQueries was dropped
 * everywhere: only isBot (slice 344) and the
 * group/location/business/manage/topics/guard
 * markers (slices 413-420) were folded in, so
 * a bot that can answer guest queries in chats
 * it has not joined looked exactly like one
 * that cannot. On a keypad phone there is no
 * bot profile page to glance at before opening
 * it, so the chat list/profile carries the
 * marker. Positive-only -- unknown, not a
 * bot, or no guest queries renders nothing, so
 * no bot is falsely marked. Display only;
 * rendering it never marks anything read and
 * never sends a query.
 */
object BotGuestQueriesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botSupportsGuestQueries: Boolean): UiText? =
        if (botSupportsGuestQueries) {
            UiText.resource(R.string.label_bot_guest_queries_guest_queries)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botSupportsGuestQueries: Boolean): UiText? =
        if (botSupportsGuestQueries) {
            UiText.resource(R.string.label_bot_guest_queries_guest_queries_2)
        } else {
            null
        }
}

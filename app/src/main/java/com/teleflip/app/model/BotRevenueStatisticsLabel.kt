package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot whose revenue
 * statistics the user can view (slice
 * 446). TdApi.UserFullInfo.botInfo
 * .canGetRevenueStatistics was dropped
 * everywhere: the existing
 * canGetRevenueStatistics marker is fed
 * only from SupergroupFullInfo, so a bot
 * the user owns or manages looked like
 * one with no revenue view at all. On a
 * keypad phone there is no bot profile
 * page to glance at, so the chat
 * list/profile carries the marker.
 * Presence only -- no statistics are
 * stored, shown, or fetched.
 * Positive-only -- unknown, not a bot,
 * or no access renders nothing. Display
 * only; rendering it never marks
 * anything read and never opens the bot
 * or chat.
 */
object BotRevenueStatisticsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botRevenueStatistics: Boolean): UiText? =
        if (botRevenueStatistics) {
            UiText.resource(R.string.label_bot_revenue_statistics_bot_revenue_statistics_available)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botRevenueStatistics: Boolean): UiText? =
        if (botRevenueStatistics) {
            UiText.resource(R.string.label_bot_revenue_statistics_bot_revenue_statistics_available_2)
        } else {
            null
        }
}

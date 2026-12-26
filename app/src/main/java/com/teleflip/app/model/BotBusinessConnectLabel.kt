package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that can connect to a
 * business account (slice 416). TdApi.UserTypeBot
 * .canConnectToBusiness was dropped everywhere:
 * only isBot (slice 344) and the group/location
 * markers (slices 413-415) were folded in, so a
 * business-automation bot that can act for a
 * business account looked exactly like an ordinary
 * bot. On a keypad phone there is no bot profile
 * page to glance at before opening it, so the chat
 * list/profile carries the marker. Positive-only --
 * unknown, not a bot, or no business connection
 * renders nothing, so no bot is falsely marked.
 * Display only; rendering it never marks anything
 * read, never connects anything, and never changes
 * a setting.
 */
object BotBusinessConnectLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botConnectsToBusiness: Boolean): UiText? =
        if (botConnectsToBusiness) {
            UiText.resource(R.string.label_bot_business_connect_bot_can_connect_to_business)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botConnectsToBusiness: Boolean): UiText? =
        if (botConnectsToBusiness) {
            UiText.resource(R.string.label_bot_business_connect_bot_can_connect_to_business_2)
        } else {
            null
        }
}

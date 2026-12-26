package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that needs the user's
 * location to work (slice 415). TdApi.UserTypeBot
 * .needLocation was dropped everywhere: only
 * isBot (slice 344) and the group markers
 * (slices 413-414) were folded in, so a bot that
 * will ask where Joe is looked exactly like one
 * that never needs location. On a keypad phone
 * there is no bot profile page to glance at
 * before opening it, so the chat list/profile
 * carries the marker as a privacy heads-up.
 * Positive-only -- unknown, not a bot, or no
 * location needed renders nothing, so no bot is
 * falsely marked. Display only; rendering it
 * never marks anything read, never shares
 * location, and never changes a setting.
 */
object BotLocationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botNeedsLocation: Boolean): UiText? = if (botNeedsLocation) UiText.resource(R.string.label_bot_location_bot_may_ask_for_location) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botNeedsLocation: Boolean): UiText? =
        if (botNeedsLocation) {
            UiText.resource(R.string.label_bot_location_bot_may_ask_for_location_2)
        } else {
            null
        }
}

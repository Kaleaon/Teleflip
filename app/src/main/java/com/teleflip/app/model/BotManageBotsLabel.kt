package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that can manage other
 * bots (slice 417). TdApi.UserTypeBot
 * .canManageBots was dropped everywhere: only
 * isBot (slice 344) and the group/location/
 * business markers (slices 413-416) were folded
 * in, so a bot-manager bot that can create and
 * control other bots looked exactly like an
 * ordinary bot. On a keypad phone there is no bot
 * profile page to glance at before opening it, so
 * the chat list/profile carries the marker.
 * Positive-only -- unknown, not a bot, or cannot
 * manage bots renders nothing, so no bot is
 * falsely marked. Display only; rendering it
 * never marks anything read, never manages
 * anything, and never changes a setting.
 */
object BotManageBotsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanManageBots: Boolean): UiText? = if (botCanManageBots) UiText.resource(R.string.label_bot_manage_bots_bot_can_manage_bots) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanManageBots: Boolean): UiText? =
        if (botCanManageBots) {
            UiText.resource(R.string.label_bot_manage_bots_bot_can_manage_bots_2)
        } else {
            null
        }
}

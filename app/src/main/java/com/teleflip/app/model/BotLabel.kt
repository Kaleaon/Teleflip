package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat whose user is
 * a bot. `TdApi.User.type` being `UserTypeBot`
 * was dropped everywhere -- ChatType.BOT exists
 * but is never assigned (private chats all map
 * to DIRECT), so a bot looked exactly like a
 * person in the chat list, and on a keypad phone
 * there is no bot badge to glance at. Knowing
 * before opening matters: a bot is not someone
 * waiting on a reply, and an impersonator bot
 * is not the person it mimics. Display only;
 * rendering it never marks anything read.
 */
object BotLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isBot: Boolean): UiText? = if (isBot) UiText.resource(R.string.label_bot_bot) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isBot: Boolean): UiText? = if (isBot) UiText.resource(R.string.label_bot_bot_2) else null
}

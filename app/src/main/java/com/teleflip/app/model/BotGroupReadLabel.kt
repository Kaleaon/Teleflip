package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot whose privacy mode is
 * off (slice 413). TdApi.UserTypeBot
 * .canReadAllGroupMessages was dropped
 * everywhere: only isBot was folded in (slice
 * 344), so a bot that can read every message in
 * any group it joins looked exactly like one
 * that only sees messages addressed to it. On a
 * keypad phone there is no bot profile page to
 * glance at before adding one to a group, so
 * the chat list/profile carries the warning.
 * Positive-only -- unknown, not a bot, or
 * privacy mode on renders nothing, so no bot
 * is falsely marked as reading everything.
 * Display only; rendering it never marks
 * anything read and never changes a setting.
 */
object BotGroupReadLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botReadsAllGroupMessages: Boolean): UiText? =
        if (botReadsAllGroupMessages) {
            UiText.resource(R.string.label_bot_group_read_bot_reads_all_group_messages)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botReadsAllGroupMessages: Boolean): UiText? =
        if (botReadsAllGroupMessages) {
            UiText.resource(R.string.label_bot_group_read_bot_reads_all_group_messages_2)
        } else {
            null
        }
}

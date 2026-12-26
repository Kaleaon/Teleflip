package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that can be added to
 * groups (slice 414). TdApi.UserTypeBot
 * .canJoinGroups was dropped everywhere: only
 * isBot (slice 344) and the group-read marker
 * (slice 413) were folded in, so a bot Joe can
 * add to a group looked exactly like one that
 * only works in direct chat. On a keypad phone
 * there is no bot profile page to glance at
 * before trying, so the chat list/profile
 * carries the marker. Positive-only -- unknown,
 * not a bot, or cannot join groups renders
 * nothing, so no bot is falsely marked as
 * group-capable. Display only; rendering it
 * never marks anything read, never adds the
 * bot anywhere, and never changes a setting.
 */
object BotGroupJoinLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanJoinGroups: Boolean): UiText? = if (botCanJoinGroups) UiText.resource(R.string.label_bot_group_join_bot_can_join_groups) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanJoinGroups: Boolean): UiText? =
        if (botCanJoinGroups) {
            UiText.resource(R.string.label_bot_group_join_bot_can_join_groups_2)
        } else {
            null
        }
}

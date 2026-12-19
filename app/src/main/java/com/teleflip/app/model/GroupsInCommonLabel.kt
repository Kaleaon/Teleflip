package com.teleflip.app.model

/**
 * Display label for how many groups a direct-chat
 * partner shares with the user (slice 356).
 * TdApi.UserFullInfo.groupInCommonCount was
 * dropped everywhere: UpdateUserFullInfo only
 * extracted outgoing paid-message stars and the
 * unofficial-app flag, so a contact who shares
 * several groups with Joe looked exactly like a
 * total stranger in the chat list. That shared-
 * group count is the main identity context a
 * keypad user gets before opening a direct chat.
 * Zero (or unknown) renders nothing. Display
 * only; rendering it never marks anything read.
 */
object GroupsInCommonLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(groupInCommonCount: Int): String? = contentDescription(groupInCommonCount)?.let { " \u00b7 $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(groupInCommonCount: Int): String? =
        when {
            groupInCommonCount <= 0 -> null
            groupInCommonCount == 1 -> "1 group in common"
            else -> "$groupInCommonCount groups in common"
        }
}

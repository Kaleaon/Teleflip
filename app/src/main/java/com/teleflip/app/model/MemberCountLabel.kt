package com.teleflip.app.model

/**
 * Display label for a supergroup/channel size.
 * `TdApi.Supergroup.memberCount` was not read
 * anywhere, so a keypad user had no hint of a
 * group's size in the chat list. Display only;
 * rendering it never marks anything read.
 */
object MemberCountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(memberCount: Int): String? = contentDescription(memberCount)?.let { " \u00b7 $it" }

    /** Spoken form for accessibility, or null when unknown. */
    fun contentDescription(memberCount: Int): String? =
        when {
            memberCount <= 0 -> null
            memberCount == 1 -> "1 member"
            else -> "$memberCount members"
        }
}

package com.teleflip.app.model

/**
 * Display label for a group chat's online member
 * count. `UpdateChatOnlineMemberCount` was
 * dropped, so nothing in the chat list said
 * whether anyone in a group is around right now
 * before a keypad user opened it. The model
 * stores the raw count; 0 (or negative, which
 * TDLib should not send) renders nothing, since
 * "nobody reported online" and "not a group" look
 * the same from the list. Display only.
 */
object OnlineMembersLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(count: Int): String? =
        when {
            count == 1 -> " \u00b7 1 online"
            count > 1 -> " \u00b7 $count online"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(count: Int): String? =
        when {
            count == 1 -> "1 member online"
            count > 1 -> "$count members online"
            else -> null
        }
}

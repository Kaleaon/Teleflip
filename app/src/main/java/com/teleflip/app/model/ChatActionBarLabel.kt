package com.teleflip.app.model

/**
 * Display label for a chat's TDLib action bar.
 * `TdApi.Chat.actionBar` (null when no bar is
 * shown) and `UpdateChatActionBar` were both
 * dropped, so nothing in the list warned that a
 * chat is asking for an action — report spam,
 * add contact, share phone number, and the rest
 * are exactly the bars a keypad user needs to
 * know about before opening an unknown chat.
 * The model stores only the bar kind as a code
 * (see ChatModel.actionBarState). Display only;
 * the actions themselves are not wired here.
 */
object ChatActionBarLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(actionBarState: Int): String? =
        when (actionBarState) {
            1 -> " · report spam"
            2 -> " · add contact"
            3 -> " · share phone number"
            4 -> " · report or block"
            5 -> " · invite members"
            6 -> " · join request"
            7 -> " · bot invite"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(actionBarState: Int): String? =
        when (actionBarState) {
            1 -> "action bar: report spam"
            2 -> "action bar: add contact"
            3 -> "action bar: share phone number"
            4 -> "action bar: report, add or block"
            5 -> "action bar: invite members"
            6 -> "action bar: join request"
            7 -> "action bar: bot invite"
            else -> null
        }
}

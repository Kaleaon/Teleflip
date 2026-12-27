package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(actionBarState: Int): UiText? =
        when (actionBarState) {
            1 -> UiText.resource(R.string.label_chat_action_bar_report_spam)
            2 -> UiText.resource(R.string.label_chat_action_bar_add_contact)
            3 -> UiText.resource(R.string.label_chat_action_bar_share_phone_number)
            4 -> UiText.resource(R.string.label_chat_action_bar_report_or_block)
            5 -> UiText.resource(R.string.label_chat_action_bar_invite_members)
            6 -> UiText.resource(R.string.label_chat_action_bar_join_request)
            7 -> UiText.resource(R.string.label_chat_action_bar_bot_invite)
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(actionBarState: Int): UiText? =
        when (actionBarState) {
            1 -> UiText.resource(R.string.label_chat_action_bar_action_bar_report_spam)
            2 -> UiText.resource(R.string.label_chat_action_bar_action_bar_add_contact)
            3 -> UiText.resource(R.string.label_chat_action_bar_action_bar_share_phone_number)
            4 -> UiText.resource(R.string.label_chat_action_bar_action_bar_report_add_or)
            5 -> UiText.resource(R.string.label_chat_action_bar_action_bar_invite_members)
            6 -> UiText.resource(R.string.label_chat_action_bar_action_bar_join_request)
            7 -> UiText.resource(R.string.label_chat_action_bar_action_bar_bot_invite)
            else -> null
        }
}

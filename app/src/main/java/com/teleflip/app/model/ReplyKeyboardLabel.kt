package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat reply keyboard.
 * TDLib carries it on `TdApi.Chat`
 * (`replyMarkupMessageId`, 0 when none) and
 * keeps it live with `UpdateChatReplyMarkup`;
 * both were dropped, so nothing in the list
 * said a bot keyboard is waiting in the chat.
 * The model stores only whether one is set.
 * Display only.
 */
object ReplyKeyboardLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasReplyKeyboard: Boolean): UiText? = if (hasReplyKeyboard) UiText.resource(R.string.label_reply_keyboard_reply_keyboard) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasReplyKeyboard: Boolean): UiText? =
        if (hasReplyKeyboard) {
            UiText.resource(R.string.label_reply_keyboard_has_reply_keyboard)
        } else {
            null
        }
}

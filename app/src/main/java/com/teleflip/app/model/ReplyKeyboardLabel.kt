package com.teleflip.app.model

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
    fun metaSuffix(hasReplyKeyboard: Boolean): String? = if (hasReplyKeyboard) " · reply keyboard" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasReplyKeyboard: Boolean): String? = if (hasReplyKeyboard) "has reply keyboard" else null
}

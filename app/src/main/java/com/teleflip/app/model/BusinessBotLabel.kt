package com.teleflip.app.model

/**
 * Display label for a connected business bot.
 * TDLib carries it on `TdApi.Chat`
 * (`businessBotManageBar`, null when no business
 * bot manages the chat) and keeps it live with
 * `UpdateChatBusinessBotManageBar`; both were
 * dropped, so nothing in the list said a business
 * bot is connected here. The model stores only
 * whether the bar is present. Display only.
 */
object BusinessBotLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessBotManageBar: Boolean): String? = if (hasBusinessBotManageBar) " · business bot" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessBotManageBar: Boolean): String? = if (hasBusinessBotManageBar) "has business bot" else null
}

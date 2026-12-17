package com.teleflip.app.model

/**
 * Display label for a chat Telegram can translate.
 * TDLib carries the flag on `TdApi.Chat` (`isTranslatable`)
 * and keeps it live with `UpdateChatIsTranslatable`; it was
 * dropped everywhere, so nothing in the list said translation
 * was available for that chat. Display only.
 */
object TranslatableChatLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isTranslatable: Boolean): String? = if (isTranslatable) " · translatable" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(isTranslatable: Boolean): String? = if (isTranslatable) "translatable" else null
}

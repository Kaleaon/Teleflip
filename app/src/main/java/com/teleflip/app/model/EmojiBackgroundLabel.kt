package com.teleflip.app.model

/**
 * Display label for a custom emoji background.
 * TDLib carries it on `TdApi.Chat`
 * (`backgroundCustomEmojiId` and
 * `profileBackgroundCustomEmojiId`, 0 when none)
 * and keeps it live with
 * `UpdateChatAccentColors`; both were dropped,
 * so nothing in the list said the chat wears an
 * emoji background. The model stores only whether
 * either is set. Display only.
 */
object EmojiBackgroundLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasEmojiBackground: Boolean): String? = if (hasEmojiBackground) " · emoji background" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasEmojiBackground: Boolean): String? = if (hasEmojiBackground) "has emoji background" else null
}

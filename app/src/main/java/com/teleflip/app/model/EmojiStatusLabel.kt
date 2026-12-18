package com.teleflip.app.model

/**
 * Display label for a chat emoji status. TDLib
 * carries it on `TdApi.Chat` (`emojiStatus`,
 * null when none) and keeps it live with
 * `UpdateChatEmojiStatus`; it was dropped
 * everywhere, so nothing in the list said the
 * chat has one. The model stores only whether
 * one is set. Display only.
 */
object EmojiStatusLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasEmojiStatus: Boolean): String? = if (hasEmojiStatus) " · emoji status" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasEmojiStatus: Boolean): String? = if (hasEmojiStatus) "has emoji status" else null
}

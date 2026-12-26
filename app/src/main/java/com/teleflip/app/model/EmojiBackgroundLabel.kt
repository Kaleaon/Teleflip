package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasEmojiBackground: Boolean): UiText? = if (hasEmojiBackground) UiText.resource(R.string.label_emoji_background_emoji_background) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasEmojiBackground: Boolean): UiText? =
        if (hasEmojiBackground) {
            UiText.resource(R.string.label_emoji_background_has_emoji_background)
        } else {
            null
        }
}

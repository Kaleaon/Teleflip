package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup
 * with a custom emoji sticker set
 * (slice 401).
 * TdApi.SupergroupFullInfo
 * .customEmojiStickerSetId was
 * dropped everywhere: the FullInfo
 * fold only extracted a few flags,
 * so a group with a custom emoji
 * set looked exactly like one
 * without. Stored positive-only as
 * hasCustomEmojiStickerSet, so
 * unknown or no set renders
 * nothing and no group is falsely
 * marked. The set id itself is
 * never stored.
 * Display only; rendering it
 * never marks anything read.
 */
object CustomEmojiStickerSetLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasCustomEmojiStickerSet: Boolean): UiText? =
        if (hasCustomEmojiStickerSet) {
            UiText.resource(R.string.label_custom_emoji_sticker_set_custom_emoji_set)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasCustomEmojiStickerSet: Boolean): UiText? =
        if (hasCustomEmojiStickerSet) {
            UiText.resource(R.string.label_custom_emoji_sticker_set_has_a_custom_emoji_sticker)
        } else {
            null
        }
}

package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a custom bot-verification
 * icon, from `TdApi.VerificationStatus`
 * `.botVerificationIconCustomEmojiId`
 * (slice 463), folded by PresenceFlow for
 * supergroups and UserCacheFlow for direct
 * chats beside the verified flag. Only its
 * presence renders; the emoji id itself is
 * never stored or shown. Display only;
 * rendering it never marks read.
 */
object BotVerificationIconLabel {
    /** True when a custom verification icon exists. */
    fun hasIcon(botVerificationIconCustomEmojiId: Long?): Boolean = (botVerificationIconCustomEmojiId ?: 0L) != 0L

    /** Meta-line suffix for a custom icon, or null. */
    fun metaSuffix(hasBotVerificationIcon: Boolean): UiText? =
        if (hasBotVerificationIcon) {
            UiText.resource(R.string.label_bot_verification_icon_bot_verification_icon)
        } else {
            null
        }

    /** Spoken form for a custom icon, or null. */
    fun contentDescription(hasBotVerificationIcon: Boolean): UiText? =
        if (hasBotVerificationIcon) {
            UiText.resource(R.string.label_bot_verification_icon_has_a_custom_bot_verification)
        } else {
            null
        }
}

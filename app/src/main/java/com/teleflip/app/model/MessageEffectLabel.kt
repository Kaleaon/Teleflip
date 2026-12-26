package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a message effect (parity queue B13, slice 1:
 * display). TDLib carries only `Message.effectId`; the effect's
 * emoji and Premium flag come from a separate `GetMessageEffect`
 * lookup, so a message can render before its effect is resolved.
 *
 * The flip phone cannot play the full-screen effect animation, so
 * the effect is named in the message meta line instead: sparkles
 * plus the effect emoji once known, sparkles alone while the
 * lookup is in flight or if it failed. No effect (id 0) renders
 * nothing, keeping ordinary messages byte-identical.
 */
object MessageEffectLabel {
    /** Meta-line prefix, e.g. "✨❤️ " — or null when there is no effect. */
    fun metaPrefix(
        effectId: Long,
        effectEmoji: String,
    ): UiText? {
        if (effectId == 0L) return null
        val emoji = effectEmoji.trim()
        return if (emoji.isEmpty()) UiText.resource(R.string.label_message_effect_value) else UiText.resource(R.string.label_message_effect_value_2, emoji)
    }

    /** Spoken form for accessibility, or null when there is no effect. */
    fun contentDescription(
        effectId: Long,
        effectEmoji: String,
        isPremium: Boolean,
    ): UiText? {
        if (effectId == 0L) return null
        val emoji = effectEmoji.trim()
        val base =
            if (emoji.isEmpty()) {
                UiText.resource(R.string.label_message_effect_message_effect)
            } else {
                UiText.resource(
                    R.string.label_message_effect_message_effect_2,
                    emoji,
                )
            }
        return if (isPremium) UiText.resource(R.string.label_message_effect_premium, base) else base
    }
}

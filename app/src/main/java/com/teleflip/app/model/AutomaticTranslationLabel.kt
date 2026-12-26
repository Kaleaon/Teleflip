package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup or channel
 * whose messages are automatically translated.
 * `TdApi.Supergroup.hasAutomaticTranslation`
 * was not read anywhere, so a keypad user had
 * no hint that the wording they see (or hear)
 * may be a machine translation of the original.
 * Display only; rendering it never marks
 * anything read.
 */
object AutomaticTranslationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasAutomaticTranslation: Boolean): UiText? =
        if (hasAutomaticTranslation) {
            UiText.resource(R.string.label_automatic_translation_auto_translated)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasAutomaticTranslation: Boolean): UiText? =
        if (hasAutomaticTranslation) {
            UiText.resource(R.string.label_automatic_translation_messages_here_are_automatically_tran)
        } else {
            null
        }
}

package com.teleflip.app.model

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
    fun metaSuffix(hasAutomaticTranslation: Boolean): String? = if (hasAutomaticTranslation) " · auto-translated" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasAutomaticTranslation: Boolean): String? =
        if (hasAutomaticTranslation) {
            "messages here are automatically translated"
        } else {
            null
        }
}

package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat user's language.
 * `TdApi.User.languageCode` (slice 348) is the
 * IETF language tag TDLib reports for the user
 * (in practice bot accounts); it was dropped
 * everywhere, so the chat list could not hint
 * which language a bot answers in. Empty or
 * malformed tags stay silent. Display only;
 * rendering it never marks anything read.
 */
object UserLanguageLabel {
    /** Normalized language tag, or "" when unusable. */
    fun normalize(languageCode: String?): String {
        val tag = languageCode?.trim()?.lowercase().orEmpty()
        return if (isUsable(tag)) tag else ""
    }

    private fun isUsable(tag: String): Boolean {
        if (tag.isEmpty() || tag.length > 35) return false
        if (!tag.first().isLetter()) return false
        return tag.all { it.isLetterOrDigit() || it == '-' }
    }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(languageCode: String): UiText? =
        normalize(languageCode)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_meta_suffix, it) }

    /** Spoken form for accessibility, or null when unknown. */
    fun contentDescription(languageCode: String): UiText? =
        normalize(languageCode)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_user_language_language, it) }
}

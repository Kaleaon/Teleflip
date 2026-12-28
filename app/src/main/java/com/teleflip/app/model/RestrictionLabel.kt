package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a message restriction / sensitive-content
 * flag. TDLib carries it in `Message.restrictionInfo`
 * (restrictionReason plus hasSensitiveContent); it was
 * dropped everywhere, so a sensitive or restricted post
 * looked like any other message while scrolling with the
 * D-pad. No restriction renders nothing. Display only: this
 * never hides, blurs, or blocks the message.
 */
object RestrictionLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · sensitive" or " · restricted" — or null when the
     * message carries no restriction.
     */
    fun metaSuffix(
        hasSensitiveContent: Boolean,
        restrictionReason: String,
    ): UiText? =
        when {
            hasSensitiveContent -> UiText.resource(R.string.label_restriction_sensitive)
            flatten(restrictionReason) != null -> UiText.resource(R.string.label_restriction_restricted)
            else -> null
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        hasSensitiveContent: Boolean,
        restrictionReason: String,
    ): UiText? {
        val reason = flatten(restrictionReason)
        return when {
            hasSensitiveContent && reason != null ->
                UiText.resource(R.string.label_restriction_sensitive_content, reason)
            hasSensitiveContent -> UiText.resource(R.string.label_restriction_sensitive_content_2)
            reason != null -> UiText.resource(R.string.label_restriction_restricted_2, reason)
            else -> null
        }
    }

    private fun flatten(text: String): String? {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty()) return null
        return if (flat.length > MAX_REASON_LENGTH) {
            flat.take(MAX_REASON_LENGTH).trimEnd() + "…"
        } else {
            flat
        }
    }

    private const val MAX_REASON_LENGTH = 120
}

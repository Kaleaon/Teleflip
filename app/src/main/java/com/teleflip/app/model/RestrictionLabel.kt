package com.teleflip.app.model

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
    ): String? =
        when {
            hasSensitiveContent -> " · sensitive"
            flatten(restrictionReason) != null -> " · restricted"
            else -> null
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        hasSensitiveContent: Boolean,
        restrictionReason: String,
    ): String? {
        val reason = flatten(restrictionReason)
        return when {
            hasSensitiveContent && reason != null ->
                "sensitive content: $reason"
            hasSensitiveContent -> "sensitive content"
            reason != null -> "restricted: $reason"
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

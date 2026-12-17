package com.teleflip.app.model

/**
 * Display label for ephemeral message content. TDLib
 * carries it in `Message.ephemeralContent`: content
 * visible only to the signed-in user, which must be
 * shown instead of the regular content. It was dropped
 * everywhere, so such a message showed its regular
 * (placeholder) content with no sign the real content
 * was private to this user. Display only.
 */
object EphemeralLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · only visible to you" — or null when the
     * message has no ephemeral content.
     */
    fun metaSuffix(isEphemeral: Boolean): String? = if (isEphemeral) " · only visible to you" else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(isEphemeral: Boolean): String? = if (isEphemeral) "only visible to you" else null
}

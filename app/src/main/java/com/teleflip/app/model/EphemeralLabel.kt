package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isEphemeral: Boolean): UiText? = if (isEphemeral) UiText.resource(R.string.label_ephemeral_only_visible_to_you) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(isEphemeral: Boolean): UiText? = if (isEphemeral) UiText.resource(R.string.label_ephemeral_only_visible_to_you_2) else null
}

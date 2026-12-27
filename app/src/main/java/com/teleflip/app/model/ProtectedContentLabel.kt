package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for protected content that cannot be saved
 * locally or copied. TDLib carries this in
 * `Message.canBeSaved` (false = protected); the flag was
 * dropped everywhere, so protected content looked savable.
 * Display only.
 */
object ProtectedContentLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · protected" — or null when the content can be saved.
     */
    fun metaSuffix(canBeSaved: Boolean): UiText? = if (canBeSaved) null else UiText.resource(R.string.label_protected_content_protected)

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(canBeSaved: Boolean): UiText? =
        if (canBeSaved) {
            null
        } else {
            UiText.resource(R.string.label_protected_content_protected_content_that_cannot_be)
        }
}

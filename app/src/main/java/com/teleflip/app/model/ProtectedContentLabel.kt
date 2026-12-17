package com.teleflip.app.model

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
    fun metaSuffix(canBeSaved: Boolean): String? = if (canBeSaved) null else " · protected"

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(canBeSaved: Boolean): String? =
        if (canBeSaved) {
            null
        } else {
            "protected content that cannot be saved"
        }
}

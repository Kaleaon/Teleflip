package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a channel post's author signature. TDLib
 * carries it in `Message.authorSignature` when the channel signs
 * posts with the admin's name; it was dropped everywhere, so a
 * signed post showed only the channel title. Blank (the ordinary
 * case) renders nothing, and a signature that merely repeats the
 * sender name is suppressed so the meta line never says the same
 * name twice.
 */
object AuthorSignatureLabel {
    /** Meta-line suffix, e.g. " · Jane Admin" — or null if blank. */
    fun metaSuffix(
        authorSignature: String,
        senderName: String,
    ): UiText? {
        val signature = authorSignature.trim()
        if (signature.isEmpty()) return null
        if (signature.equals(senderName.trim(), ignoreCase = true)) return null
        return UiText.resource(R.string.label_meta_suffix, signature)
    }

    /** Spoken form for accessibility, or null if blank/duplicate. */
    fun contentDescription(
        authorSignature: String,
        senderName: String,
    ): UiText? {
        val signature = authorSignature.trim()
        if (signature.isEmpty()) return null
        if (signature.equals(senderName.trim(), ignoreCase = true)) return null
        return UiText.resource(R.string.label_author_signature_signed_by, signature)
    }
}

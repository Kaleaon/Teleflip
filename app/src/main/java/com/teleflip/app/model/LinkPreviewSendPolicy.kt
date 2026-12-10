package com.teleflip.app.model

/**
 * Compose-time link-preview choice (parity queue B2 step 2). Sending
 * used to pass linkPreviewOptions=null unconditionally, so TDLib
 * always generated a preview card for a shared link and there was no
 * way to send the bare link — other clients offer that choice. This
 * pure policy decides when the Send Options menu offers "Send Without
 * Link Preview": only for a fresh message (not an edit) whose draft
 * actually contains a link TDLib would preview.
 */
object LinkPreviewSendPolicy {
    // Conservative on purpose: an explicit scheme or a www. host.
    // Bare domains in ordinary sentences ("see example.com") are left
    // alone rather than guessing, and a false negative only hides a
    // menu row — the preview itself still generates as before.
    private val LINK_PATTERN =
        Regex("""(?i)\b(?:https?://|www\.)[^\s<>"']+""")

    fun containsPreviewableLink(text: String): Boolean = LINK_PATTERN.containsMatchIn(text)

    fun shouldOfferNoPreview(
        draft: String,
        isEditing: Boolean,
    ): Boolean = !isEditing && containsPreviewableLink(draft)
}

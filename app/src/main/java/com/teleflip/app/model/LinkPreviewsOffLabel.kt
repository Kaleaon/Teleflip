package com.teleflip.app.model

/**
 * Display label for a group where the signed-in
 * user may not add link previews.
 * `Chat.permissions.canAddLinkPreviews` was only
 * read by the admin permission editor, so nothing
 * in the chat list warned a keypad user before
 * they sent a link and found no preview attached.
 * The model stores the raw flag (groups only, and
 * only when basic messages are allowed, so it
 * never piles onto the read-only marker); false
 * renders nothing. Display only; rendering it
 * never marks anything read.
 */
object LinkPreviewsOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isLinkPreviewsOffGroup: Boolean): String? = if (isLinkPreviewsOffGroup) " · no link previews" else null

    /** Spoken form for accessibility, or null when previews are allowed. */
    fun contentDescription(isLinkPreviewsOffGroup: Boolean): String? =
        if (isLinkPreviewsOffGroup) {
            "link previews are turned off in this group"
        } else {
            null
        }
}

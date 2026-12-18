package com.teleflip.app.model

/**
 * Display label for a direct chat whose user is
 * in Joe's contacts. `TdApi.User.isContact`
 * reached only the profile screen; UserCacheFlow
 * folded `isMutualContact` (slice 336) but not
 * the plain contact flag, so the chat list could
 * not tell a one-way contact from a stranger.
 * Suppressed when mutual, since the stronger
 * mutual-contact marker already says it. Display
 * only; rendering it never marks anything read.
 */
object ContactLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        isContact: Boolean,
        isMutualContact: Boolean,
    ): String? = if (isContact && !isMutualContact) " · contact" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(
        isContact: Boolean,
        isMutualContact: Boolean,
    ): String? = if (isContact && !isMutualContact) "contact" else null
}

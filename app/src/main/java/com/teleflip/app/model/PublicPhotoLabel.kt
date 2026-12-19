package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who has a public photo
 * (slice 397).
 * TdApi.UserFullInfo
 * .publicPhoto was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner with a public photo
 * looked exactly like one
 * without. Stored positive-only
 * as hasPublicPhoto, so unknown
 * or no public photo renders
 * nothing and nobody is falsely
 * marked; the photo itself is
 * never stored or shown.
 * Display only; rendering it
 * never marks anything read.
 */
object PublicPhotoLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPublicPhoto: Boolean): String? = if (hasPublicPhoto) " · public photo" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasPublicPhoto: Boolean): String? = if (hasPublicPhoto) "public photo" else null
}

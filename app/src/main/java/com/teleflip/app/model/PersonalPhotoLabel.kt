package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who has a personal photo
 * (slice 398).
 * TdApi.UserFullInfo
 * .personalPhoto was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner with a personal photo
 * looked exactly like one
 * without. Stored positive-only
 * as hasPersonalPhoto, so unknown
 * or no personal photo renders
 * nothing and nobody is falsely
 * marked; the photo itself is
 * never stored or shown.
 * Display only; rendering it
 * never marks anything read.
 */
object PersonalPhotoLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPersonalPhoto: Boolean): String? = if (hasPersonalPhoto) " · personal photo" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasPersonalPhoto: Boolean): String? = if (hasPersonalPhoto) "personal photo" else null
}

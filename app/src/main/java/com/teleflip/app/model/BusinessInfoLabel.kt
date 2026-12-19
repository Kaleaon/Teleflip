package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who has business info
 * (slice 396).
 * TdApi.UserFullInfo
 * .businessInfo was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a business partner looked
 * exactly like an ordinary user.
 * Stored positive-only as
 * hasBusinessInfo, so unknown or
 * no business info renders
 * nothing and nobody is falsely
 * marked; the location and hours
 * are never stored or shown.
 * Display only; rendering it
 * never marks anything read.
 */
object BusinessInfoLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessInfo: Boolean): String? = if (hasBusinessInfo) " · business info" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessInfo: Boolean): String? = if (hasBusinessInfo) "business info" else null
}

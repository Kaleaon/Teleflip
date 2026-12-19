package com.teleflip.app.model

/**
 * Display label for a chat Telegram marks
 * verified. `verificationStatus.isVerified`
 * was dropped everywhere -- the scam/fake
 * half of the same object renders since
 * slices 309/342, but a verified channel,
 * group or user looked like any unverified
 * one in the chat list, and on a keypad
 * phone there is no checkmark to glance at.
 * Display only; rendering it never marks
 * anything read.
 */
object VerifiedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isVerified: Boolean): String? = if (isVerified) " · verified" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isVerified: Boolean): String? = if (isVerified) "verified" else null
}

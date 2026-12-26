package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isVerified: Boolean): UiText? = if (isVerified) UiText.resource(R.string.label_verified_verified) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isVerified: Boolean): UiText? = if (isVerified) UiText.resource(R.string.label_verified_verified_2) else null
}

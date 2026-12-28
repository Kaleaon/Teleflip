package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat Telegram has marked
 * as a scam or fake. Neither
 * `TdApi.Supergroup.verificationStatus` nor
 * `TdApi.User.verificationStatus` (slice 342)
 * was read, so a keypad user got no warning
 * before opening a chat Telegram itself flags.
 * The model stores a code (0 none, 1 scam,
 * 2 fake; scam wins if both are set, as the
 * stronger warning); other codes render
 * nothing. Display only; rendering it never
 * marks anything read.
 */
object VerificationWarningLabel {
    /** Model code for a verification status. */
    fun stateOf(
        isScam: Boolean,
        isFake: Boolean,
    ): Int =
        when {
            isScam -> 1
            isFake -> 2
            else -> 0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(verificationWarningState: Int): UiText? =
        when (verificationWarningState) {
            1 -> UiText.resource(R.string.label_verification_warning_scam_warning)
            2 -> UiText.resource(R.string.label_verification_warning_fake_warning)
            else -> null
        }

    /** Spoken form for accessibility, or null when unmarked. */
    fun contentDescription(verificationWarningState: Int): UiText? =
        when (verificationWarningState) {
            1 -> UiText.resource(R.string.label_verification_warning_warning_telegram_marked_this_chat)
            2 -> UiText.resource(R.string.label_verification_warning_warning_telegram_marked_this_chat_2)
            else -> null
        }
}

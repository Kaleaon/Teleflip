package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner where a phone-number
 * privacy exception is needed
 * (slice 389). TdApi.UserFullInfo
 * .needPhoneNumberPrivacyException
 * was dropped everywhere: the
 * FullInfo update only extracted a
 * few flags, so such a partner
 * looked exactly like one where no
 * exception is needed.
 * Positive-only -- not needed or
 * unknown renders nothing, so no
 * chat is falsely marked. Display
 * only; rendering it never marks
 * anything read or changes the
 * privacy rules.
 */
object PhonePrivacyExceptionLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(phonePrivacyException: Boolean): UiText? =
        if (phonePrivacyException) {
            UiText.resource(R.string.label_phone_privacy_exception_phone_privacy_exception_needed)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(phonePrivacyException: Boolean): UiText? =
        if (phonePrivacyException) {
            UiText.resource(R.string.label_phone_privacy_exception_a_phone_number_privacy_exception)
        } else {
            null
        }
}

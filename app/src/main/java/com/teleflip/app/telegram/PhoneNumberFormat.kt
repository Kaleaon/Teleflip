package com.teleflip.app.telegram

/**
 * Normalizes a raw device phone number to international form
 * ("+15551234567"), or null when nothing usable remains.
 *
 * Extracted from MainActivity's companion (CODE-01) so the
 * telephony getters' formatting is unit-testable off-Gradle;
 * MainActivity.cleanAndFormatPhoneNumber delegates here.
 */
object PhoneNumberFormat {
    fun cleanAndFormat(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(raw, true)
        if (clean.isNullOrBlank()) return null
        return if (clean.startsWith("+")) clean else "+$clean"
    }
}

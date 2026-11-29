package com.teleflip.app.input

/**
 * Cleans clipboard text before it is pasted into a login field.
 *
 * Keypad phones have no long-press, so pasting is the only way to enter a
 * login code or phone number copied from another app. Codes are digits
 * only (a copied "12 345" must become "12345"), phone numbers keep a
 * leading "+" and drop spaces/dashes, passwords go in untouched.
 */
object LoginPasteSanitizer {
    fun sanitize(
        text: String,
        digitsOnly: Boolean,
        allowLeadingPlus: Boolean,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        if (!digitsOnly) return trimmed
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (allowLeadingPlus && trimmed.startsWith("+")) "+$digits" else digits
    }
}

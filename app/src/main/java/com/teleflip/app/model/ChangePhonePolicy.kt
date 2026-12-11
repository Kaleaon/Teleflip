package com.teleflip.app.model

/**
 * Change the account's phone number (parity queue D1).
 *
 * TeleFlip could log in with a phone number but had no way to
 * move the account to a new one. TDLib core 0.1.3 has no
 * ChangePhoneNumber call; the current shape is
 * SendPhoneNumberCode(number, settings,
 * PhoneNumberCodeTypeChange) returning AuthenticationCodeInfo,
 * then CheckPhoneNumberCode(code) returning Ok, with
 * ResendPhoneNumberCode(ResendCodeReasonUserRequest) for a
 * fresh code (all javap-verified against the bundled core).
 *
 * The new number is typed on the numeric keypad (digits only,
 * no "+" key), so normalization mirrors the login path: strip
 * separators, then make sure the result starts with "+". The
 * full number is never logged and never shown back in full;
 * labels carry only the last four digits.
 */
object ChangePhonePolicy {
    /** E.164 allows at most 15 digits; real numbers run 7+. */
    const val MIN_DIGITS = 7
    const val MAX_DIGITS = 15

    /** Telegram login codes are 5 digits today; allow slack. */
    const val MIN_CODE_LENGTH = 4
    const val MAX_CODE_LENGTH = 8

    /**
     * Normalize a typed number to "+<digits>", or "" when the
     * input holds anything that is not a digit, a separator,
     * or one leading "+". A leading "00" international prefix
     * becomes "+".
     */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val body = trimmed.removePrefix("+")
        if (body.any { !it.isDigit() && it !in " -()." }) return ""
        var digits = body.filter { it.isDigit() }
        if (digits.startsWith("00")) digits = digits.drop(2)
        if (digits.isEmpty()) return ""
        return "+$digits"
    }

    /**
     * Plain-words reason the typed new number cannot be used,
     * or null when it can. [current] is the account's current
     * number as TDLib reports it (may be blank when unknown).
     */
    fun newNumberError(
        raw: String,
        current: String,
    ): String? {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) {
            return "Type the new number with its country code, " +
                "digits only. For example, a US number starts with 1."
        }
        val digits = normalized.drop(1)
        if (digits.length < MIN_DIGITS) {
            return "That number is too short. Include the country code " +
                "at the front, for example 1 for the US."
        }
        if (digits.length > MAX_DIGITS) {
            return "That number is too long. Check it and try again."
        }
        if (current.isNotBlank() && normalize(current) == normalized) {
            return "That is already this account's number."
        }
        return null
    }

    /** Last four digits only, for labels: "•••1234". */
    fun maskedLabel(number: String): String {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 4) return "•••"
        return "•••${digits.takeLast(4)}"
    }

    /** Settings button label, masked current number included. */
    fun settingsLabel(current: String): String =
        if (current.isBlank()) {
            "📞 Change Phone Number"
        } else {
            "📞 Phone Number ${maskedLabel(current)}: Change"
        }

    /** Plain-words confirm before a code is requested. */
    fun confirmMessage(newNumber: String): String =
        "Move this Telegram account to the number ending " +
            "${maskedLabel(newNumber)}?\n\n" +
            "Telegram will send a code to the NEW number. " +
            "Enter that code here to finish.\n\n" +
            "Your chats and contacts stay with the account. " +
            "After the change, the old number no longer works " +
            "for this account."

    /** Plain-words reason a typed code cannot be sent, or null. */
    fun codeError(raw: String): String? {
        val code = raw.trim()
        if (code.isEmpty() || code.any { !it.isDigit() }) {
            return "Type the code Telegram sent to the new number, digits only."
        }
        if (code.length < MIN_CODE_LENGTH || code.length > MAX_CODE_LENGTH) {
            return "That code does not look complete. Check it and try again."
        }
        return null
    }

    /**
     * Turn a TDLib error into plain words. Accepts both the raw
     * TDLib message ("PHONE_CODE_INVALID") and the sendQuery
     * wrapper ("TDLib Error [400]: PHONE_CODE_INVALID"). The
     * raw text is never echoed back for known errors, and the
     * fallback stays generic so no number can leak through it.
     */
    fun plainError(message: String?): String {
        val raw = message.orEmpty().substringAfter(": ").trim().uppercase()
        return when {
            raw.contains("PHONE_NUMBER_INVALID") ->
                "Telegram says that is not a valid phone number. " +
                    "Check the country code and try again."
            raw.contains("PHONE_NUMBER_OCCUPIED") ->
                "That number already has a Telegram account. " +
                    "It cannot also take this account."
            raw.contains("PHONE_NUMBER_BANNED") ->
                "Telegram has banned that number, so it cannot be used."
            raw.contains("PHONE_NUMBER_FLOOD") || raw.contains("FLOOD_WAIT") ->
                "Telegram is asking us to wait before trying again. " +
                    "Wait a while, then try once more."
            raw.contains("PHONE_CODE_INVALID") ->
                "That code is not right. Check the newest code " +
                    "sent to the new number and try again."
            raw.contains("PHONE_CODE_EXPIRED") ->
                "That code has expired. Ask for a new code and try again."
            raw.contains("PHONE_CODE_EMPTY") ->
                "No code was entered. Type the code sent to the new number."
            else -> "Telegram could not change the number. Try again in a bit."
        }
    }

    /** Plain-words success line, masked new number included. */
    fun successMessage(newNumber: String): String =
        "Done. This account now uses the number ending " +
            "${maskedLabel(newNumber)}."
}

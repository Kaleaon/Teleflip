package com.teleflip.app.model

import java.util.Locale

/**
 * Pure insufficient-Stars error matcher shared by payment policies and
 * TelegramManager. Kept free of Android and TDLib runtime dependencies
 * so JVM unit tests run without instrumentation.
 */
object StarsPaymentErrorMatcher {
    const val INSUFFICIENT_STARS_MESSAGE =
        "Insufficient Telegram Stars balance. Payment was not completed."

    private val INSUFFICIENT_STARS_ERROR_MARKERS =
        listOf(
            "BALANCE_TOO_LOW",
            "INSUFFICIENT_STARS",
            "INSUFFICIENT_BALANCE",
            "NOT_ENOUGH_STARS",
            "BALANCE TOO LOW",
            "INSUFFICIENT STARS",
            "INSUFFICIENT BALANCE",
            "NOT ENOUGH STARS",
        )

    private val ALLOW_PAYMENT_REQUIRED_MARKERS =
        listOf(
            "ALLOW_PAYMENT_REQUIRED",
            "ALLOW PAYMENT REQUIRED",
        )

    private val ALLOW_PAYMENT_REQUIRED_STARS_REGEX =
        Regex("""ALLOW_PAYMENT_REQUIRED_(\d+)""", RegexOption.IGNORE_CASE)

    fun isInsufficientStarsError(errorMessage: String?): Boolean {
        if (errorMessage.isNullOrBlank()) return false
        val normalized = errorMessage.uppercase(Locale.US)
        return INSUFFICIENT_STARS_ERROR_MARKERS.any { normalized.contains(it) }
    }

    fun isAllowPaymentRequiredError(errorMessage: String?): Boolean {
        if (errorMessage.isNullOrBlank()) return false
        val normalized = errorMessage.uppercase(Locale.US)
        return ALLOW_PAYMENT_REQUIRED_MARKERS.any { normalized.contains(it) }
    }

    fun extractRequiredStars(errorMessage: String?): Long? {
        if (errorMessage.isNullOrBlank()) return null
        return ALLOW_PAYMENT_REQUIRED_STARS_REGEX.find(errorMessage)
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
    }
}

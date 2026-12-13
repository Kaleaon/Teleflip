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

    fun isInsufficientStarsError(errorMessage: String?): Boolean {
        if (errorMessage.isNullOrBlank()) return false
        val normalized = errorMessage.uppercase(Locale.US)
        return INSUFFICIENT_STARS_ERROR_MARKERS.any { normalized.contains(it) }
    }
}

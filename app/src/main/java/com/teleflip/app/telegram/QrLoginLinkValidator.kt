// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.SessionModel

/**
 * Pure validation and formatting helpers for Telegram QR login links
 * (`tg://login?token=...`) and inactive session auto-termination TTLs.
 */
object QrLoginLinkValidator {
    private const val PREFIX = "tg://login?token="
    const val MIN_TTL_DAYS = 1
    const val MAX_TTL_DAYS = 366

    /** Standard Telegram presets for inactive session auto-termination. */
    val TTL_PRESETS: List<Pair<Int, String>> =
        listOf(
            7 to "1 week",
            30 to "1 month",
            90 to "3 months",
            180 to "6 months",
            365 to "1 year",
        )

    /**
     * Normalizes a candidate QR login link or returns null if it is not a valid
     * `tg://login?token=<non-empty-token>` URI.
     *
     * The scheme/host/query-key prefix is normalized to lowercase while preserving
     * the exact case of the base64url token.
     */
    fun normalize(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length <= PREFIX.length) return null
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val token = trimmed.substring(PREFIX.length)
        if (token.isBlank()) return null
        if (token.any { it.isWhitespace() }) return null
        return PREFIX + token
    }

    fun isValid(raw: String?): Boolean = normalize(raw) != null

    fun isValidTtlDays(days: Int): Boolean = days in MIN_TTL_DAYS..MAX_TTL_DAYS

    fun formatTtlDays(days: Int): String =
        when (days) {
            7 -> "1 week"
            30 -> "1 month"
            90 -> "3 months"
            180 -> "6 months"
            365, 366 -> "1 year"
            1 -> "1 day"
            in 2..MAX_TTL_DAYS -> "$days days"
            else -> "Default"
        }

    fun formatLinkedDeviceSummary(session: SessionModel): String {
        val device = session.deviceModel.ifBlank { session.appName.ifBlank { "Device" } }
        return if (session.country.isNotBlank()) {
            "$device (${session.country})"
        } else {
            device
        }
    }
}

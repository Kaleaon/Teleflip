// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.util.Locale

/**
 * Pure-Kotlin parsing, calendar validation, and formatting for profile
 * birthdates entered in EditProfileDialog (`YYYY-MM-DD` or `MM-DD`).
 */
object ProfileBirthdatePolicy {
    private const val MIN_YEAR = 1900
    private const val MAX_YEAR = 2100
    private const val MONTH_MIN = 1
    private const val MONTH_MAX = 12
    private const val FEB = 2
    private const val DAYS_30 = 30
    private const val DAYS_31 = 31
    private const val DAYS_FEB_COMMON = 28
    private const val DAYS_FEB_LEAP = 29

    private val FULL_DATE_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val MONTH_DAY_REGEX = Regex("^(\\d{2})-(\\d{2})$")

    sealed class ParseResult {
        data class Valid(val birthdate: ProfileBirthdate?) : ParseResult()

        data class Invalid(val message: String) : ParseResult()
    }

    fun parse(raw: String): ParseResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ParseResult.Valid(null)
        }

        val fullMatch = FULL_DATE_REGEX.matchEntire(trimmed)
        if (fullMatch != null) {
            val year = fullMatch.groupValues[1].toIntOrNull() ?: return invalidBounds()
            val month = fullMatch.groupValues[2].toIntOrNull() ?: return invalidBounds()
            val day = fullMatch.groupValues[3].toIntOrNull() ?: return invalidBounds()
            if (year !in MIN_YEAR..MAX_YEAR || month !in MONTH_MIN..MONTH_MAX) {
                return invalidBounds()
            }
            if (day !in 1..daysInMonth(year, month)) {
                return invalidBounds()
            }
            return ParseResult.Valid(ProfileBirthdate(day = day, month = month, year = year))
        }

        val monthDayMatch = MONTH_DAY_REGEX.matchEntire(trimmed)
        if (monthDayMatch != null) {
            val month = monthDayMatch.groupValues[1].toIntOrNull() ?: return invalidBounds()
            val day = monthDayMatch.groupValues[2].toIntOrNull() ?: return invalidBounds()
            if (month !in MONTH_MIN..MONTH_MAX) {
                return invalidBounds()
            }
            // Allow Feb 29 when year is omitted (matching Telegram / TDLib behavior).
            if (day !in 1..daysInMonth(year = 2000, month = month)) {
                return invalidBounds()
            }
            return ParseResult.Valid(ProfileBirthdate(day = day, month = month, year = 0))
        }

        return ParseResult.Invalid("Invalid birthdate format. Use YYYY-MM-DD or MM-DD.")
    }

    fun format(
        day: Int?,
        month: Int?,
        year: Int?,
    ): String {
        if (day == null || month == null) {
            return ""
        }
        if (day !in 1..DAYS_31 || month !in MONTH_MIN..MONTH_MAX) {
            return ""
        }
        return if (year != null && year > 0) {
            String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        } else {
            String.format(Locale.US, "%02d-%02d", month, day)
        }
    }

    fun fromProfile(profile: UserProfileModel?): ProfileBirthdate? {
        val day = profile?.birthdateDay ?: return null
        val month = profile.birthdateMonth ?: return null
        if (day !in 1..DAYS_31 || month !in MONTH_MIN..MONTH_MAX) return null
        val year = profile.birthdateYear?.takeIf { it > 0 } ?: 0
        return ProfileBirthdate(day = day, month = month, year = year)
    }

    private fun invalidBounds(): ParseResult.Invalid = ParseResult.Invalid("Invalid birthdate. Check month, day, and year (YYYY-MM-DD or MM-DD).")

    private fun daysInMonth(
        year: Int,
        month: Int,
    ): Int =
        when (month) {
            FEB -> if (isLeapYear(year)) DAYS_FEB_LEAP else DAYS_FEB_COMMON
            4, 6, 9, 11 -> DAYS_30
            else -> DAYS_31
        }

    private fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
}

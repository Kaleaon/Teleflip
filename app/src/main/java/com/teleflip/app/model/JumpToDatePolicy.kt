// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.util.Calendar
import java.util.TimeZone

/*
 * Jump-to-date (parity queue B7, Dec 10 2026). Other clients let
 * you jump a conversation to a calendar date; TeleFlip could only
 * scroll. The D-pad shape is a preset menu (yesterday … a year
 * ago) plus a numeric YYYYMMDD entry through the keypad dialog —
 * eight digits on the number keys, no T9 letters needed. This
 * policy turns a preset or the typed digits into the Unix-second
 * date TDLib's GetChatMessageByDate takes. Pure: no Android
 * classes, plain-JUnit testable.
 */
object JumpToDatePolicy {
    /** One preset menu row: label plus how far back it jumps. */
    data class Preset(
        val label: String,
        val daysAgo: Int,
    )

    /** Preset rows in menu order, nearest first. */
    val PRESETS: List<Preset> =
        listOf(
            Preset("Yesterday", 1),
            Preset("1 week ago", 7),
            Preset("1 month ago", 30),
            Preset("3 months ago", 90),
            Preset("6 months ago", 180),
            Preset("1 year ago", 365),
        )

    /** Telegram launched in 2013; nothing older can have messages. */
    const val MIN_YEAR: Int = 2013

    /**
     * Unix seconds for [preset] relative to [nowMillis]: the start
     * of that day in [timeZone], so the jump lands at the day's
     * first messages rather than mid-conversation.
     */
    fun presetEpochSec(
        preset: Preset,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Int {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.add(Calendar.DAY_OF_YEAR, -preset.daysAgo)
        return startOfDayEpochSec(calendar)
    }

    /**
     * Parse typed YYYYMMDD digits into Unix seconds at the start
     * of that day in [timeZone]. Null when the input is not eight
     * digits, is not a real calendar date (20260230), predates
     * [MIN_YEAR], or is in the future — the caller shows one
     * plain-language toast for all of them.
     */
    fun parseDateInput(
        input: String,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Int? {
        val digits = input.trim()
        if (digits.length != 8 || !digits.all { it.isDigit() }) return null
        val year = digits.substring(0, 4).toInt()
        val month = digits.substring(4, 6).toInt()
        val day = digits.substring(6, 8).toInt()
        if (year < MIN_YEAR || month !in 1..12 || day !in 1..31) return null
        val calendar = Calendar.getInstance(timeZone)
        calendar.isLenient = false
        calendar.clear()
        calendar.set(year, month - 1, day)
        val millis =
            try {
                calendar.timeInMillis
            } catch (_: IllegalArgumentException) {
                return null
            }
        if (millis > nowMillis) return null
        return (millis / 1000L).toInt()
    }

    private fun startOfDayEpochSec(calendar: Calendar): Int {
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return (calendar.timeInMillis / 1000L).toInt()
    }
}

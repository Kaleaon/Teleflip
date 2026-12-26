package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Scheduling policy for message, media, album, and poll sends.
 * TDLib rejects `MessageSchedulingStateSendWhenOnline` in groups,
 * channels, bots, and secret chats, so gate that row to non-secret
 * direct chats. Also validates numeric keypad YYYYMMDD + HHMM
 * schedule inputs without Android dependencies.
 */
object ScheduleSendPolicy {
    /** TDLib accepts scheduled messages up to 365 days in the future. */
    const val MAX_SCHEDULE_DAYS: Int = 365
    const val MAX_SCHEDULE_SECONDS: Long = MAX_SCHEDULE_DAYS * 24L * 60L * 60L

    sealed class DateTimeParseResult {
        data class Valid(val epochSec: Int) : DateTimeParseResult()

        data class Invalid(
            val message: String,
            val field: InvalidField = InvalidField.DATE,
        ) : DateTimeParseResult()
    }

    enum class InvalidField {
        DATE,
        TIME,
    }

    fun supportsSendWhenOnline(chat: ChatModel): Boolean = chat.chatType == ChatType.DIRECT && !chat.isSecretChat

    /**
     * Returns a valid future default `(YYYYMMDD, HHMM)` pair representing the
     * next whole hour in [timeZone] (rolling the date forward at 23:xx).
     */
    fun defaultDateTimeInputs(
        nowMillis: Long,
        timeZone: TimeZone,
    ): Pair<String, String> {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.add(Calendar.HOUR_OF_DAY, 1)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val dateStr =
            String.format(
                Locale.US,
                "%04d%02d%02d",
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH),
            )
        val timeStr =
            String.format(
                Locale.US,
                "%02d%02d",
                calendar.get(Calendar.HOUR_OF_DAY),
                calendar.get(Calendar.MINUTE),
            )
        return dateStr to timeStr
    }

    /**
     * Parses 8-digit `YYYYMMDD` and 4-digit 24-hour `HHMM` inputs in [timeZone]
     * using strict calendar validation. Rejects malformed inputs, impossible
     * calendar dates (such as `20260230`), nonexistent DST local times,
     * past/current timestamps, and timestamps beyond TDLib's 365-day window.
     */
    @Suppress("ReturnCount")
    fun parseDateTime(
        dateInput: String,
        timeInput: String,
        nowMillis: Long,
        timeZone: TimeZone,
    ): DateTimeParseResult {
        val dateDigits = dateInput.trim()
        val timeDigits = timeInput.trim()
        val parsedDate =
            parseCalendarDate(dateDigits)
                ?: return DateTimeParseResult.Invalid("Enter a valid date as YYYYMMDD", InvalidField.DATE)
        val parsedTime =
            parseClockTime(timeDigits)
                ?: return DateTimeParseResult.Invalid("Enter a valid 24-hour time as HHMM", InvalidField.TIME)

        val (year, month, day) = parsedDate
        val (hour, minute) = parsedTime
        val millis =
            resolveStrictMillis(year, month, day, hour, minute, timeZone)
                ?: return DateTimeParseResult.Invalid(
                    "Invalid date or time in local timezone",
                    if (resolveStrictMillis(year, month, day, 0, 0, timeZone) == null) InvalidField.DATE else InvalidField.TIME,
                )

        val epochSecLong = millis / 1000L
        val nowSec = nowMillis / 1000L
        if (epochSecLong <= nowSec) {
            return DateTimeParseResult.Invalid("Choose a future date and time", InvalidField.TIME)
        }
        if (epochSecLong - nowSec > MAX_SCHEDULE_SECONDS || epochSecLong > Int.MAX_VALUE) {
            return DateTimeParseResult.Invalid("Schedule up to 365 days ahead", InvalidField.DATE)
        }
        return DateTimeParseResult.Valid(epochSecLong.toInt())
    }

    /**
     * Formats the live preview banner string for the date-time dialog,
     * e.g. `Scheduled: Tue, Dec 22, 2026 · 08:30`.
     */
    fun formatPreview(
        dateInput: String,
        timeInput: String,
        timeZone: TimeZone,
        locale: Locale = Locale.getDefault(),
    ): String {
        val dateDigits = dateInput.trim()
        val timeDigits = timeInput.trim()

        val parsedDate = parseCalendarDate(dateDigits)
        val dateMillis =
            parsedDate?.let { (year, month, day) ->
                resolveStrictMillis(year, month, day, 12, 0, timeZone)
            }
        val formattedDate =
            if (dateMillis != null) {
                SimpleDateFormat("EEE, MMM d, yyyy", locale).apply {
                    this.timeZone = timeZone
                }.format(Date(dateMillis))
            } else {
                "YYYY-MM-DD"
            }

        val parsedTime = parseClockTime(timeDigits)
        val formattedTime =
            if (parsedTime != null) {
                String.format(Locale.US, "%02d:%02d", parsedTime.first, parsedTime.second)
            } else {
                "--:--"
            }

        return "Scheduled: $formattedDate · $formattedTime"
    }

    private fun parseCalendarDate(digits: String): Triple<Int, Int, Int>? {
        if (digits.length != 8 || !digits.all { it.isDigit() }) return null
        val year = digits.substring(0, 4).toInt()
        val month = digits.substring(4, 6).toInt()
        val day = digits.substring(6, 8).toInt()
        if (month !in 1..12 || day !in 1..31) return null
        return Triple(year, month, day)
    }

    private fun parseClockTime(digits: String): Pair<Int, Int>? {
        if (digits.length != 4 || !digits.all { it.isDigit() }) return null
        val hour = digits.substring(0, 2).toInt()
        val minute = digits.substring(2, 4).toInt()
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    @Suppress("LongParameterList")
    private fun resolveStrictMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        timeZone: TimeZone,
    ): Long? {
        val calendar = Calendar.getInstance(timeZone)
        calendar.isLenient = false
        calendar.clear()
        calendar.set(year, month - 1, day, hour, minute, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return try {
            calendar.timeInMillis
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

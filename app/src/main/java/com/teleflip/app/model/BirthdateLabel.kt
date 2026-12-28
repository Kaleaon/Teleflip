package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi
import java.util.Calendar

/**
 * Display label for a chat
 * partner's birthdate (slice
 * 411). TdApi.UserFullInfo
 * .birthdate was dropped
 * everywhere, so a partner who
 * shares their birthday looked
 * exactly like one who does not,
 * and nothing said when it is.
 * Stored positive-only as
 * birthdateCode (year * 10000 +
 * month * 100 + day, year 0 when
 * the partner hides it), so 0 =
 * unknown or not shared and
 * renders nothing. Display only;
 * rendering it never marks
 * anything read.
 */
object BirthdateLabel {
    /** Encoded birthdate, or 0 when none or invalid. */
    fun codeOf(birthdate: TdApi.Birthdate?): Int {
        if (birthdate == null) return 0
        val year = if (birthdate.year in 1900..2100) birthdate.year else 0
        return if (birthdate.month in 1..12 && birthdate.day in 1..31) {
            year * 10000 + birthdate.month * 100 + birthdate.day
        } else {
            0
        }
    }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        birthdateCode: Int,
        todayMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
        todayDay: Int = Calendar.getInstance().get(Calendar.DAY_OF_MONTH),
    ): UiText? {
        val parts = parts(birthdateCode) ?: return null
        return if (parts.month == todayMonth && parts.day == todayDay) {
            UiText.resource(R.string.label_birthdate_birthday_today)
        } else {
            UiText.resource(R.string.label_birthdate_birthday, SHORT_MONTHS[parts.month - 1], parts.day, yearSuffix(parts.year))
        }
    }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        birthdateCode: Int,
        todayMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
        todayDay: Int = Calendar.getInstance().get(Calendar.DAY_OF_MONTH),
    ): UiText? {
        val parts = parts(birthdateCode) ?: return null
        val date = UiText.resource(R.string.label_birthdate_value, FULL_MONTHS[parts.month - 1], parts.day, yearSuffix(parts.year))
        return if (parts.month == todayMonth && parts.day == todayDay) {
            UiText.resource(R.string.label_birthdate_birthday_today_2, date)
        } else {
            UiText.resource(R.string.label_birthdate_birthday_2, date)
        }
    }

    private fun yearSuffix(year: Int): String = if (year == 0) "" else ", $year"

    private class Parts(
        val year: Int,
        val month: Int,
        val day: Int,
    )

    private fun parts(birthdateCode: Int): Parts? {
        val year = birthdateCode / 10000
        val month = birthdateCode / 100 % 100
        val day = birthdateCode % 100
        val validYear = year == 0 || year in 1900..2100
        return if (validYear && month in 1..12 && day in 1..31) Parts(year, month, day) else null
    }

    private val SHORT_MONTHS =
        arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    private val FULL_MONTHS =
        arrayOf(
            "January",
            "February",
            "March",
            "April",
            "May",
            "June",
            "July",
            "August",
            "September",
            "October",
            "November",
            "December",
        )
}

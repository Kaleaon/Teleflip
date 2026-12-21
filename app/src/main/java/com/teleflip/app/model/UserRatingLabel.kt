package com.teleflip.app.model

import java.util.Calendar
import java.util.TimeZone

/**
 * Display label for a direct-chat
 * partner's Telegram rating level
 * (slice 400), including whether
 * that level is the maximum
 * (slice 429), any pending
 * rating level (slice 430) and
 * when that pending level takes
 * effect (slice 466).
 * TdApi.UserFullInfo.rating and
 * .pendingRating were dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a rated partner looked exactly
 * like an unrated one, a partner
 * at the maximum level looked like
 * one who could still climb, and
 * a pending level change was
 * invisible. Stored positive-only
 * as userRatingLevel,
 * ratingAtMaximumLevel and
 * pendingRatingLevel, so unknown
 * or unrated renders nothing and
 * nobody is falsely marked. A
 * pending level equal to the
 * current level (or none) stays
 * silent, and its effective date
 * (pendingRatingDate, epoch
 * seconds, 0 = unknown) shows
 * only beside a pending level.
 * The rating scores are never
 * stored.
 * Display only; rendering it
 * never marks anything read.
 */
object UserRatingLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
        pendingRatingDate: Int = 0,
    ): String? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        val date = pending?.let { dateText(pendingRatingDate, short = true) } ?: ""
        return when {
            userRatingLevel <= 0 -> pending?.let { " · rating level $it pending$date" }
            ratingAtMaximumLevel -> " · rating level $userRatingLevel (maximum)" + pendingText(pending, date)
            else -> " · rating level $userRatingLevel" + pendingText(pending, date)
        }
    }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
        pendingRatingDate: Int = 0,
    ): String? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        val date = pending?.let { dateText(pendingRatingDate, short = false) } ?: ""
        return when {
            userRatingLevel <= 0 -> pending?.let { "Telegram rating level $it pending$date" }
            ratingAtMaximumLevel -> "Telegram rating level $userRatingLevel, maximum level reached" + pendingText(pending, date)
            else -> "Telegram rating level $userRatingLevel" + pendingText(pending, date)
        }
    }

    private fun pendingLevel(
        userRatingLevel: Int,
        pendingRatingLevel: Int,
    ): Int? = pendingRatingLevel.takeIf { it > 0 && it != userRatingLevel }

    private fun pendingText(
        pending: Int?,
        date: String,
    ): String = pending?.let { ", level $it pending$date" } ?: ""

    private fun dateText(
        pendingRatingDate: Int,
        short: Boolean,
    ): String {
        if (pendingRatingDate <= 0) return ""
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = pendingRatingDate.toLong() * 1000L
        val month = calendar.get(Calendar.MONTH)
        val name = if (short) SHORT_MONTHS[month] else FULL_MONTHS[month]
        return " from $name ${calendar.get(Calendar.DAY_OF_MONTH)}, ${calendar.get(Calendar.YEAR)}"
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

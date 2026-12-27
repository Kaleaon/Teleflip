package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Calendar
import java.util.TimeZone

object UserRatingLabel {
    fun metaSuffix(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
        pendingRatingDate: Int = 0,
        ratingProgressPercent: Int = 0,
    ): UiText? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        val date = pending?.let { dateText(pendingRatingDate, short = true) } ?: UiText.of("")
        val progress = progressText(userRatingLevel, ratingAtMaximumLevel, ratingProgressPercent)
        return when {
            userRatingLevel <= 0 ->
                pending?.let { UiText.resource(R.string.label_user_rating_meta_pending, it, date) }
            ratingAtMaximumLevel ->
                UiText.resource(R.string.label_user_rating_meta_max, userRatingLevel, pendingText(pending, date))
            else ->
                UiText.resource(R.string.label_user_rating_meta, userRatingLevel, progress, pendingText(pending, date))
        }
    }

    fun contentDescription(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
        pendingRatingDate: Int = 0,
        ratingProgressPercent: Int = 0,
    ): UiText? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        val date = pending?.let { dateText(pendingRatingDate, short = false) } ?: UiText.of("")
        val progress = progressText(userRatingLevel, ratingAtMaximumLevel, ratingProgressPercent)
        return when {
            userRatingLevel <= 0 ->
                pending?.let { UiText.resource(R.string.label_user_rating_cd_pending, it, date) }
            ratingAtMaximumLevel ->
                UiText.resource(R.string.label_user_rating_cd_max, userRatingLevel, pendingText(pending, date))
            else ->
                UiText.resource(R.string.label_user_rating_cd, userRatingLevel, progress, pendingText(pending, date))
        }
    }

    fun progressPercentOf(
        rating: Long,
        currentLevelRating: Long,
        nextLevelRating: Long,
        isMaximumLevelReached: Boolean,
    ): Int {
        if (isMaximumLevelReached) return 0
        val span = nextLevelRating - currentLevelRating
        if (span <= 0L) return 0
        val done = rating - currentLevelRating
        if (done <= 0L) return 0
        return (done * 100L / span).toInt().coerceIn(0, 99)
    }

    private fun progressText(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        ratingProgressPercent: Int,
    ): UiText =
        if (userRatingLevel > 0 && !ratingAtMaximumLevel && ratingProgressPercent in 1..99) {
            UiText.resource(R.string.label_user_rating_progress, ratingProgressPercent)
        } else {
            UiText.of("")
        }

    private fun pendingLevel(
        userRatingLevel: Int,
        pendingRatingLevel: Int,
    ): Int? = pendingRatingLevel.takeIf { it > 0 && it != userRatingLevel }

    private fun pendingText(
        pending: Int?,
        date: UiText,
    ): UiText = pending?.let { UiText.resource(R.string.label_user_rating_pending_suffix, it, date) } ?: UiText.of("")

    private fun dateText(
        pendingRatingDate: Int,
        short: Boolean,
    ): UiText {
        if (pendingRatingDate <= 0) return UiText.of("")
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = pendingRatingDate.toLong() * 1000L
        val month = calendar.get(Calendar.MONTH)
        val name = if (short) SHORT_MONTHS[month] else FULL_MONTHS[month]
        return UiText.resource(
            R.string.label_user_rating_date_from,
            name,
            calendar.get(Calendar.DAY_OF_MONTH),
            calendar.get(Calendar.YEAR),
        )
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

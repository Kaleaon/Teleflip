package com.teleflip.app.model

import com.teleflip.app.R

object BusinessOpeningHoursLabel {
    fun stateOf(
        hasBusinessOpeningHours: Boolean,
        intervalCount: Int,
        daysCovered: Int = 0,
        weeklyQuarterHours: Int = 0,
    ): Int =
        if (!hasBusinessOpeningHours) {
            0
        } else {
            1 + intervalCount.coerceIn(0, 100_000) * 8 + daysCovered.coerceIn(0, 7) +
                800_008 * weeklyQuarterHours.coerceIn(0, 672)
        }

    fun intervalCountOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) % 800_008 / 8

    fun weeklyQuarterHoursOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) / 800_008

    fun weeklyQuarterHoursOf(intervals: List<Pair<Int, Int>>): Int = intervals.sumOf { (s, e) -> (e - s).coerceIn(0, 10_080) }.coerceAtMost(10_080) / 15

    fun daysCoveredOf(intervals: List<Pair<Int, Int>>): Int {
        val days = mutableSetOf<Int>()
        for ((start, end) in intervals) {
            if (end <= start) continue
            val firstDay = Math.floorDiv(start, 1440)
            val lastDay = Math.floorDiv(end - 1, 1440)
            if (lastDay - firstDay >= 6) return 7
            for (day in firstDay..lastDay) days += Math.floorMod(day, 7)
        }
        return days.size
    }

    fun metaSuffix(hasBusinessOpeningHours: Boolean): UiText? = if (hasBusinessOpeningHours) UiText.resource(R.string.label_business_hours_meta) else null

    fun daysContentDescription(daysCovered: Int): UiText? =
        when (daysCovered) {
            7 -> UiText.resource(R.string.label_business_hours_every_day)
            in 1..6 -> UiText.plural(R.plurals.label_business_hours_days, daysCovered, daysCovered)
            else -> null
        }

    fun weeklyContentDescription(weeklyQuarterHours: Int): UiText? =
        when {
            weeklyQuarterHours !in 1..672 -> null
            weeklyQuarterHours < 4 ->
                UiText.resource(R.string.label_business_hours_weekly_mins, weeklyQuarterHours * 15)
            weeklyQuarterHours % 4 == 0 -> {
                val hours = weeklyQuarterHours / 4
                UiText.plural(R.plurals.label_business_hours_weekly_hours, hours, hours)
            }
            else -> {
                val hours = weeklyQuarterHours / 4
                val mins = (weeklyQuarterHours % 4) * 15
                UiText.plural(R.plurals.label_business_hours_weekly_hours_mins, hours, hours, mins)
            }
        }

    fun timeZoneMetaSuffix(businessOpeningHoursTimeZoneId: String): UiText? =
        normalizeBusinessTimeZoneId(businessOpeningHoursTimeZoneId)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_business_hours_tz_meta, it) }

    fun intervalContentDescription(intervalCount: Int): UiText? =
        if (intervalCount > 0) {
            UiText.plural(R.plurals.label_business_hours_intervals, intervalCount, intervalCount)
        } else {
            null
        }
}

fun normalizeBusinessTimeZoneId(timeZoneId: String?): String = timeZoneId?.trim()?.replace(Regex("\\s+"), " ")?.take(64).orEmpty()

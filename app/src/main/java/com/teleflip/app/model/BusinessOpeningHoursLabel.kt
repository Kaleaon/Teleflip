package com.teleflip.app.model

/**
 * Display label for published business
 * opening hours (slice 474). TDLib
 * carries them on
 * `TdApi.UserFullInfo.businessInfo`
 * (`openingHours` in the business
 * time zone, `localOpeningHours` in
 * the user's); only the presence of
 * business info (slice 396) and of a
 * start page (slice 473) were folded,
 * so a business that publishes hours
 * looked exactly like one that does
 * not, and a flip-phone user had no
 * cue hours exist before opening the
 * chat. Slice 501 folds how many
 * weekly opening intervals are
 * published: presence alone never
 * said whether the business keeps
 * one weekly slot or many. Slice
 * 504 folds how many days of the
 * week those intervals cover:
 * seven intervals could be one a
 * day or seven in a single day,
 * and the count alone never said
 * which. Slice 508 folds the total
 * weekly open time (in quarter
 * hours): the count and days never
 * said whether those intervals add
 * up to a few hours or most of the
 * week. Slice 510 folds the
 * business time zone id
 * (`openingHours.timeZoneId`, in
 * the slot slice 509 freed): the
 * counts never said which zone
 * those hours are kept in. The
 * interval times and the
 * time-varying nextOpenIn /
 * nextCloseIn countdowns are never
 * stored (the countdowns would go
 * stale in the cache). Display only;
 * rendering it never marks anything
 * read.
 */
object BusinessOpeningHoursLabel {
    /**
     * Packed state for ChatModel.businessOpeningHoursState:
     * 0 none, else 1 + intervalCount * 8 + daysCovered
     * (slice 504; days 0 unknown, else 1..7) + 800008 *
     * weeklyQuarterHours (slice 508; 0 unknown, else
     * 1..672, so a zero weekly total keeps the slice-504
     * encoding byte-identical). The cache stores presence,
     * count, days, and weekly total as separate fields, so
     * re-encoding the in-memory state loses nothing
     * persisted.
     */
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

    /** Weekly interval count (0 unknown/none) from a packed state. */
    fun intervalCountOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) % 800_008 / 8

    /** Weekly open quarter-hours (0 unknown/none) from a packed state. */
    fun weeklyQuarterHoursOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) / 800_008

    /**
     * Total weekly open time in quarter hours from
     * minute-of-week intervals (slice 508), floored to a
     * whole quarter hour and capped at a full week.
     * Interval times themselves are never stored.
     */
    fun weeklyQuarterHoursOf(intervals: List<Pair<Int, Int>>): Int = intervals.sumOf { (s, e) -> (e - s).coerceIn(0, 10_080) }.coerceAtMost(10_080) / 15

    /**
     * Days of the week touched by minute-of-week intervals
     * (start to end, end exclusive; an interval may cross
     * midnight or the week boundary). Times never stored.
     */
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

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) " · business hours" else null

    /** Spoken days-covered form for accessibility, or null when unknown. */
    fun daysContentDescription(daysCovered: Int): String? =
        when (daysCovered) {
            1 -> "business hours on 1 day a week"
            7 -> "business hours every day"
            in 2..6 -> "business hours on $daysCovered days a week"
            else -> null
        }

    /** Spoken weekly open-time form (slice 508), or null when unknown. */
    fun weeklyContentDescription(weeklyQuarterHours: Int): String? =
        when {
            weeklyQuarterHours !in 1..672 -> null
            weeklyQuarterHours < 4 -> "open ${weeklyQuarterHours * 15} minutes a week"
            weeklyQuarterHours % 4 == 0 ->
                if (weeklyQuarterHours == 4) "open 1 hour a week" else "open ${weeklyQuarterHours / 4} hours a week"
            weeklyQuarterHours < 8 -> "open 1 hour ${(weeklyQuarterHours % 4) * 15} minutes a week"
            else -> "open ${weeklyQuarterHours / 4} hours ${(weeklyQuarterHours % 4) * 15} minutes a week"
        }

    /** Meta-line suffix for the business time zone (slice 510), or null. */
    fun timeZoneMetaSuffix(businessOpeningHoursTimeZoneId: String): String? =
        normalizeBusinessTimeZoneId(businessOpeningHoursTimeZoneId)
            .takeIf { it.isNotEmpty() }
            ?.let { " \u00b7 business hours time zone: $it" }

    /** Spoken interval-count form for accessibility, or null when unknown. */
    fun intervalContentDescription(intervalCount: Int): String? =
        when {
            intervalCount == 1 -> "business hours in 1 weekly interval"
            intervalCount > 1 -> "business hours in $intervalCount weekly intervals"
            else -> null
        }
}

/** Stored business time zone id (slice 510): trimmed, one line, capped. */
fun normalizeBusinessTimeZoneId(timeZoneId: String?): String = timeZoneId?.trim()?.replace(Regex("\\s+"), " ")?.take(64).orEmpty()

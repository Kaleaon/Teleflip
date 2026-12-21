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
 * which. The interval times, the
 * time zone id,
 * and the time-varying nextOpenIn /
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
     * (slice 504; days 0 unknown, else 1..7). The cache
     * stores presence, count, and days as separate fields,
     * so re-encoding the in-memory state loses nothing
     * persisted.
     */
    fun stateOf(
        hasBusinessOpeningHours: Boolean,
        intervalCount: Int,
        daysCovered: Int = 0,
    ): Int =
        if (!hasBusinessOpeningHours) {
            0
        } else {
            1 + intervalCount.coerceIn(0, 100_000) * 8 + daysCovered.coerceIn(0, 7)
        }

    /** Weekly interval count (0 unknown/none) from a packed state. */
    fun intervalCountOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) / 8

    /** Days of the week covered (0 unknown/none) from a packed state. */
    fun daysCoveredOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) % 8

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

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) "business hours" else null

    /** Meta-line suffix for the weekly interval count (slice 501), or null when unknown. */
    fun intervalMetaSuffix(intervalCount: Int): String? = intervalContentDescription(intervalCount)?.let { " \u00b7 $it" }

    /** Meta-line suffix for days covered (slice 504), or null when unknown. */
    fun daysMetaSuffix(daysCovered: Int): String? = daysContentDescription(daysCovered)?.let { " \u00b7 $it" }

    /** Spoken days-covered form for accessibility, or null when unknown. */
    fun daysContentDescription(daysCovered: Int): String? =
        when (daysCovered) {
            1 -> "business hours on 1 day a week"
            7 -> "business hours every day"
            in 2..6 -> "business hours on $daysCovered days a week"
            else -> null
        }

    /** Spoken interval-count form for accessibility, or null when unknown. */
    fun intervalContentDescription(intervalCount: Int): String? =
        when {
            intervalCount == 1 -> "business hours in 1 weekly interval"
            intervalCount > 1 -> "business hours in $intervalCount weekly intervals"
            else -> null
        }
}

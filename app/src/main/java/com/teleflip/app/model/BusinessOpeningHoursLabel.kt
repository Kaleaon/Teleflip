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
 * one weekly slot or many. The
 * interval times, the time zone id,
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
     * 0 none, 1 published (interval count unknown, e.g. a
     * legacy cache), n >= 2 = n - 1 weekly intervals.
     */
    fun stateOf(
        hasBusinessOpeningHours: Boolean,
        intervalCount: Int,
    ): Int =
        when {
            !hasBusinessOpeningHours -> 0
            intervalCount > 0 -> intervalCount + 1
            else -> 1
        }

    /** Weekly interval count (0 unknown/none) from a packed state. */
    fun intervalCountOf(businessOpeningHoursState: Int): Int = if (businessOpeningHoursState >= 2) businessOpeningHoursState - 1 else 0

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) " · business hours" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) "business hours" else null

    /** Meta-line suffix for the weekly interval count (slice 501), or null when unknown. */
    fun intervalMetaSuffix(intervalCount: Int): String? = intervalContentDescription(intervalCount)?.let { " \u00b7 $it" }

    /** Spoken interval-count form for accessibility, or null when unknown. */
    fun intervalContentDescription(intervalCount: Int): String? =
        when {
            intervalCount == 1 -> "business hours in 1 weekly interval"
            intervalCount > 1 -> "business hours in $intervalCount weekly intervals"
            else -> null
        }
}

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
 * chat. The model stores only whether
 * hours are published, so other chats
 * stay unmarked; the intervals and
 * the time-varying nextOpenIn /
 * nextCloseIn countdowns are never
 * stored (they would go stale in the
 * cache). Display only; rendering it
 * never marks anything read.
 */
object BusinessOpeningHoursLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) " · business hours" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessOpeningHours: Boolean): String? = if (hasBusinessOpeningHours) "business hours" else null
}

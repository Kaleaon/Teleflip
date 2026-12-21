package com.teleflip.app.model

/**
 * Display label for a published
 * business location (slice 475).
 * TDLib carries it on
 * `TdApi.UserFullInfo.businessInfo`
 * (`location`, a BusinessLocation
 * with address and coordinates);
 * only the presence of business
 * info (slice 396), of a start page
 * (slice 473), and of opening hours
 * (slice 474) were folded, so a
 * business that publishes where it
 * is looked exactly like one that
 * does not, and a flip-phone user
 * had no cue a location exists
 * before opening the chat. The
 * model stores only whether a
 * location is published, so other
 * chats stay unmarked; the address
 * and coordinates are never stored.
 * Display only; rendering it never
 * marks anything read.
 */
object BusinessLocationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessLocation: Boolean): String? = if (hasBusinessLocation) " · business location" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessLocation: Boolean): String? = if (hasBusinessLocation) "business location" else null
}

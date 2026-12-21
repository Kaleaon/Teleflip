package com.teleflip.app.model

/**
 * Display label for a business start
 * page (slice 473). TDLib carries it
 * on `TdApi.UserFullInfo.businessInfo`
 * (`startPage`); only the presence of
 * business info was folded (slice
 * 396), so a business that set up a
 * start page looked exactly like one
 * with plain location/hours info, and
 * a flip-phone user had no cue the
 * page exists before opening the
 * chat. The model stores only whether
 * one is set, so other chats stay
 * unmarked. Display only; rendering
 * it never marks anything read or
 * opens the page.
 */
object BusinessStartPageLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessStartPage: Boolean): String? = if (hasBusinessStartPage) " · business start page" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessStartPage: Boolean): String? = if (hasBusinessStartPage) "business start page" else null
}

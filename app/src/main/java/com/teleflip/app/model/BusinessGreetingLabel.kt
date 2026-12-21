package com.teleflip.app.model

/**
 * Display label for a business
 * greeting message (slice 476).
 * TDLib carries it on
 * `TdApi.UserFullInfo.businessInfo`
 * (`greetingMessageSettings`, a
 * BusinessGreetingMessageSettings
 * with a shortcut, recipients, and
 * an inactivity window); only the
 * presence of business info (slice
 * 396), of a start page (slice 473),
 * of opening hours (slice 474), and
 * of a location (slice 475) were
 * folded, so a business that greets
 * new chats automatically looked
 * exactly like one that does not,
 * and a flip-phone user had no cue
 * before opening the chat. The
 * model stores only whether a
 * greeting message is set, so other
 * chats stay unmarked; the message,
 * recipients, and inactivity window
 * are never stored. Display only;
 * rendering it never marks anything
 * read.
 */
object BusinessGreetingLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) " · business greeting" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) "business greeting" else null
}

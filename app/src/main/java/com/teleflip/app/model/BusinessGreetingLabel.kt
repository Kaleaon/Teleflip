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
 * greeting message is set (slice
 * 476) and, since slice 498, its
 * inactivity window in days, packed
 * into the same slot; the message
 * and recipients are never stored.
 * Display only;
 * rendering it never marks anything
 * read.
 */
object BusinessGreetingLabel {
    /** Packed state for ChatModel.businessGreetingState. */
    fun stateOf(
        hasBusinessGreetingMessage: Boolean,
        inactivityDays: Int,
    ): Int =
        when {
            !hasBusinessGreetingMessage -> 0
            inactivityDays > 0 -> inactivityDays + 1
            else -> 1
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) " · business greeting" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessGreetingMessage: Boolean): String? = if (hasBusinessGreetingMessage) "business greeting" else null

    /** Meta-line inactivity suffix, or null when unknown. */
    fun inactivityMetaSuffix(inactivityDays: Int): String? = if (inactivityDays > 0) " · greeting after ${inactivityDays}d inactive" else null

    /** Spoken inactivity form, or null when unknown. */
    fun inactivityContentDescription(inactivityDays: Int): String? = if (inactivityDays > 0) "business greeting after $inactivityDays days inactive" else null
}

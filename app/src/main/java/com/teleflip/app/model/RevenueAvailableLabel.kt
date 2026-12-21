package com.teleflip.app.model

/**
 * Display label for a chat with revenue
 * available to withdraw (slice 488).
 * ChatRevenueAmount.availableAmount was
 * dropped even after slice 487 dispatched
 * UpdateChatRevenueAmount for
 * withdrawalEnabled, so a chat with
 * withdrawable revenue looked exactly
 * like one with none. Positive-only --
 * none or unknown renders nothing; the
 * raw amount and currency are never
 * stored or shown. Display only;
 * rendering it never marks anything
 * read, opens the chat, or withdraws
 * anything.
 */
object RevenueAvailableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasAvailableRevenue: Boolean): String? = if (hasAvailableRevenue) " \u00b7 revenue available" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasAvailableRevenue: Boolean): String? = if (hasAvailableRevenue) "revenue is available to withdraw for this chat" else null
}

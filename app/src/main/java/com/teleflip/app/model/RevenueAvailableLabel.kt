package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasAvailableRevenue: Boolean): UiText? =
        if (hasAvailableRevenue) {
            UiText.resource(R.string.label_revenue_available_revenue_available)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasAvailableRevenue: Boolean): UiText? =
        if (hasAvailableRevenue) {
            UiText.resource(R.string.label_revenue_available_revenue_is_available_to_withdraw)
        } else {
            null
        }
}

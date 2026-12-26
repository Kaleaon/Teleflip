package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat holding a
 * revenue balance (slice 489).
 * ChatRevenueAmount.balanceAmount was
 * still dropped after slices 487-488
 * folded withdrawalEnabled and
 * availableAmount, so a chat with a
 * balance not yet available to withdraw
 * looked exactly like one with no
 * revenue at all. Positive-only -- none
 * or unknown renders nothing; the raw
 * amount and currency are never stored
 * or shown. Display only; rendering it
 * never marks anything read, opens the
 * chat, or withdraws anything.
 */
object RevenueBalanceLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasRevenueBalance: Boolean): UiText? = if (hasRevenueBalance) UiText.resource(R.string.label_revenue_balance_revenue_balance) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasRevenueBalance: Boolean): UiText? =
        if (hasRevenueBalance) {
            UiText.resource(R.string.label_revenue_balance_this_chat_has_a_revenue)
        } else {
            null
        }
}

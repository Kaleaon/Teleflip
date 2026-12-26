package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat whose revenue
 * withdrawal is enabled (slice 487).
 * TdApi.UpdateChatRevenueAmount was never
 * dispatched, so ChatRevenueAmount
 * .withdrawalEnabled was dropped
 * everywhere and a chat whose revenue can
 * be withdrawn looked exactly like one
 * whose cannot. Positive-only -- disabled
 * or unknown renders nothing. Display
 * only; rendering it never marks anything
 * read, opens the chat, or withdraws
 * anything.
 */
object RevenueWithdrawalLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(revenueWithdrawalEnabled: Boolean): UiText? =
        if (revenueWithdrawalEnabled) {
            UiText.resource(R.string.label_revenue_withdrawal_revenue_withdrawal_enabled)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when disabled. */
    fun contentDescription(revenueWithdrawalEnabled: Boolean): UiText? =
        if (revenueWithdrawalEnabled) {
            UiText.resource(R.string.label_revenue_withdrawal_revenue_withdrawal_is_enabled_for)
        } else {
            null
        }
}

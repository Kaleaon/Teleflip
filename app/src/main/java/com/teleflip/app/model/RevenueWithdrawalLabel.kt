package com.teleflip.app.model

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
    fun metaSuffix(revenueWithdrawalEnabled: Boolean): String? = if (revenueWithdrawalEnabled) " · revenue withdrawal enabled" else null

    /** Spoken form for accessibility, or null when disabled. */
    fun contentDescription(revenueWithdrawalEnabled: Boolean): String? = if (revenueWithdrawalEnabled) "revenue withdrawal is enabled for this chat" else null
}

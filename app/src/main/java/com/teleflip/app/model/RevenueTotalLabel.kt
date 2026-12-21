package com.teleflip.app.model

/**
 * Display label for a chat that has
 * earned revenue in total (slice 490).
 * ChatRevenueAmount.totalAmount was
 * still dropped after slices 487-489
 * folded withdrawalEnabled,
 * availableAmount and balanceAmount,
 * so a chat that earned revenue but
 * already withdrew it all looked
 * exactly like one that never earned
 * any. Positive-only -- none or
 * unknown renders nothing; the raw
 * amount and currency are never stored
 * or shown. Display only; rendering it
 * never marks anything read, opens the
 * chat, or withdraws anything.
 */
object RevenueTotalLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasRevenueTotal: Boolean): String? = if (hasRevenueTotal) " · revenue earned" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasRevenueTotal: Boolean): String? = if (hasRevenueTotal) "this chat has earned revenue" else null
}

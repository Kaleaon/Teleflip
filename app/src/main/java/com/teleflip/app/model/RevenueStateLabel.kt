package com.teleflip.app.model

/**
 * Packed revenue state for ChatModel (slice
 * 511). Slices 487-490 folded the four
 * `TdApi.ChatRevenueAmount` presence flags
 * (withdrawal enabled, available, balance,
 * earned total) as separate Boolean
 * ChatModel slots; with the synthetic
 * constructor at the JVM 255-slot limit,
 * the four now pack into one mask (bits
 * 1/2/4/8 in that order), freeing three
 * slots. The cache still stores the four
 * flags separately, so re-encoding the
 * in-memory state loses nothing persisted.
 * Raw amounts and currency are never stored
 * or shown. Display only; rendering never
 * withdraws anything or marks read.
 */
object RevenueStateLabel {
    /** Mask from the four slice 487-490 flags. */
    fun stateOf(
        withdrawalEnabled: Boolean,
        hasAvailable: Boolean,
        hasBalance: Boolean,
        hasTotal: Boolean,
    ): Int =
        (if (withdrawalEnabled) 1 else 0) +
            (if (hasAvailable) 2 else 0) +
            (if (hasBalance) 4 else 0) +
            (if (hasTotal) 8 else 0)

    /** Slice 487 withdrawal-enabled flag from a packed state. */
    fun withdrawalEnabledOf(revenueState: Int): Boolean = revenueState and 1 != 0

    /** Slice 488 available-to-withdraw flag from a packed state. */
    fun hasAvailableOf(revenueState: Int): Boolean = revenueState and 2 != 0

    /** Slice 489 balance-held flag from a packed state. */
    fun hasBalanceOf(revenueState: Int): Boolean = revenueState and 4 != 0

    /** Slice 490 earned-total flag from a packed state. */
    fun hasTotalOf(revenueState: Int): Boolean = revenueState and 8 != 0
}

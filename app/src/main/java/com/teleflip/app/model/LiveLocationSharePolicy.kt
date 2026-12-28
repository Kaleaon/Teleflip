package com.teleflip.app.model

/**
 * Outgoing live-location choices (parity queue B3 step 2).
 *
 * Durations match the set other Telegram clients offer (15 minutes,
 * 1 hour, 8 hours) so a share started here reads the same everywhere.
 * The refresh cadence is deliberately slow — once a minute — because
 * the Schok is an Android Go handset and every refresh can wake GPS;
 * a flip-phone user walking does not need a faster pin, and TDLib
 * only needs periodic edits to keep the share alive.
 */
object LiveLocationSharePolicy {
    /** Live periods offered in the send-location menu, in seconds. */
    val DURATIONS_SECONDS: List<Int> = listOf(15 * 60, 60 * 60, 8 * 60 * 60)

    /** How often an active share re-sends its position. */
    const val REFRESH_INTERVAL_SECONDS: Int = 60

    fun isOfferedDuration(livePeriodSeconds: Int): Boolean = livePeriodSeconds in DURATIONS_SECONDS

    /** Menu label for a duration: "Share live location for 15 minutes". */
    fun menuLabel(livePeriodSeconds: Int): UiText =
        when (livePeriodSeconds) {
            15 * 60 -> UiText.of("Share live location for 15 minutes")
            60 * 60 -> UiText.of("Share live location for 1 hour")
            8 * 60 * 60 -> UiText.of("Share live location for 8 hours")
            else ->
                UiText.joined(
                    listOf(UiText.of("Share live location for "), LiveLocationLabel.remaining(livePeriodSeconds)),
                    UiText.of(""),
                )
        }

    /**
     * Whether an active share is due a position refresh: at least one
     * interval since the last send, and not past its expiry (an
     * expired share is TDLib's to end, not ours to revive).
     */
    fun shouldRefresh(
        lastSentAtMillis: Long,
        expiresAtMillis: Long,
        nowMillis: Long,
    ): Boolean {
        if (nowMillis >= expiresAtMillis) return false
        return nowMillis - lastSentAtMillis >= REFRESH_INTERVAL_SECONDS * 1000L
    }
}

/** One of Joe's own live shares still running, as TDLib reports it. */
data class ActiveLiveShare(
    val chatId: Long,
    val messageId: Long,
    val expiresAtMillis: Long,
)

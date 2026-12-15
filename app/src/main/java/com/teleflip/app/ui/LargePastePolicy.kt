package com.teleflip.app.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure decision for outbound text that exceeds Telegram's
 * single-message limit (Joe, Dec 15, 2026): instead of the
 * send failing or the paste being truncated, offer to send
 * the full text as a .txt document. The compose flow asks
 * [isTooLarge] on the trimmed text that would be sent; the
 * file itself carries the raw paste exactly as composed.
 */
object LargePastePolicy {
    /** Telegram's per-message text limit, in characters. */
    const val MAX_TEXT_CHARS = 4096

    fun isTooLarge(text: String): Boolean = text.length > MAX_TEXT_CHARS

    /**
     * Timestamped attachment name, e.g. paste-20261215-154530.txt.
     * Seconds keep two pastes in the same minute from colliding
     * while the first is still uploading.
     */
    fun fileName(
        timestampMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val format = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        format.timeZone = timeZone
        return "paste-${format.format(Date(timestampMillis))}.txt"
    }
}

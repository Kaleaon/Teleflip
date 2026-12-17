package com.teleflip.app.model

/**
 * Display label for a paid message's Star price. TDLib carries
 * it in `Message.paidMessageStarCount` when the sender paid
 * Stars to send the message (paid direct messages); it was
 * dropped everywhere, so a paid message looked ordinary and
 * Joe could not tell it had cost the sender Stars. Zero (the
 * ordinary case) renders nothing. Display only: nothing here
 * can spend Stars.
 */
object PaidMessageLabel {
    /** Meta-line suffix, e.g. " · ⭐ 50" — or null if unpaid. */
    fun metaSuffix(paidMessageStarCount: Long): String? {
        if (paidMessageStarCount <= 0L) return null
        return " · ⭐ $paidMessageStarCount"
    }

    /** Spoken form for accessibility, or null if unpaid. */
    fun contentDescription(paidMessageStarCount: Long): String? {
        if (paidMessageStarCount <= 0L) return null
        val unit = if (paidMessageStarCount == 1L) "Star" else "Stars"
        return "paid message, $paidMessageStarCount $unit"
    }
}

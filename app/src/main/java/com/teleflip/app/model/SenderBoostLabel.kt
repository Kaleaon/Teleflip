package com.teleflip.app.model

/**
 * Display label for how many times the sender boosted this
 * chat. TDLib carries it in `Message.senderBoostCount` for
 * supergroup/channel messages; it was dropped everywhere, so
 * a member who boosted the chat looked like any other sender.
 * Zero (the ordinary case) renders nothing. Display only.
 */
object SenderBoostLabel {
    /** Meta-line suffix, e.g. " · 🚀 3" — or null if no boost. */
    fun metaSuffix(senderBoostCount: Int): String? {
        if (senderBoostCount <= 0) return null
        return " · 🚀 $senderBoostCount"
    }

    /** Spoken form for accessibility, or null if no boost. */
    fun contentDescription(senderBoostCount: Int): String? {
        if (senderBoostCount <= 0) return null
        val unit = if (senderBoostCount == 1) "time" else "times"
        return "sender boosted this chat $senderBoostCount $unit"
    }
}

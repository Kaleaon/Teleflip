package com.teleflip.app.model

/**
 * Display label for channel-post view/forward counts (parity queue
 * C7). TDLib carries them in `Message.interactionInfo`; ordinary
 * chats report zero, so zero renders nothing and those messages
 * stay byte-identical. Counts are compacted (1.2K, 3.4M) so the
 * meta line fits the flip phone's narrow screen.
 */
object ViewCountLabel {
    /** Meta-line suffix, e.g. " 👁️ 1.2K ↗️ 34" — or null at zero. */
    fun metaSuffix(
        viewCount: Int,
        forwardCount: Int,
    ): String? {
        if (viewCount <= 0 && forwardCount <= 0) return null
        return buildString {
            if (viewCount > 0) append(" 👁️ ${compact(viewCount)}")
            if (forwardCount > 0) append(" ↗️ ${compact(forwardCount)}")
        }
    }

    /** Spoken form for accessibility, or null at zero. */
    fun contentDescription(
        viewCount: Int,
        forwardCount: Int,
    ): String? {
        if (viewCount <= 0 && forwardCount <= 0) return null
        val parts = mutableListOf<String>()
        if (viewCount > 0) parts += "$viewCount views"
        if (forwardCount > 0) parts += "forwarded $forwardCount times"
        return parts.joinToString(", ")
    }

    /** 999 -> "999", 1234 -> "1.2K", 1234567 -> "1.2M". */
    fun compact(count: Int): String {
        if (count < 1000) return count.toString()
        val (value, suffix) =
            when {
                count >= 1_000_000 -> count / 1_000_000.0 to "M"
                else -> count / 1_000.0 to "K"
            }
        val rounded = Math.round(value * 10) / 10.0
        return if (rounded == rounded.toLong().toDouble()) {
            "${rounded.toLong()}$suffix"
        } else {
            "$rounded$suffix"
        }
    }
}

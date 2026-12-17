package com.teleflip.app.model

/**
 * Display label for channel-post view/forward/reply counts (parity
 * queue C7). TDLib carries them in `Message.interactionInfo` (the
 * reply count in its `replyInfo`); ordinary chats report zero, so
 * zero renders nothing and those messages stay byte-identical.
 * Counts are compacted (1.2K, 3.4M) so the meta line fits the flip
 * phone's narrow screen.
 */
object ViewCountLabel {
    /** Meta-line suffix, e.g. " 👁️ 1.2K ↗️ 34 💬 5" — or null at zero. */
    fun metaSuffix(
        viewCount: Int,
        forwardCount: Int,
        replyCount: Int = 0,
    ): String? {
        if (viewCount <= 0 && forwardCount <= 0 && replyCount <= 0) return null
        return buildString {
            if (viewCount > 0) append(" 👁️ ${compact(viewCount)}")
            if (forwardCount > 0) append(" ↗️ ${compact(forwardCount)}")
            if (replyCount > 0) append(" 💬 ${compact(replyCount)}")
        }
    }

    /** Spoken form for accessibility, or null at zero. */
    fun contentDescription(
        viewCount: Int,
        forwardCount: Int,
        replyCount: Int = 0,
    ): String? {
        if (viewCount <= 0 && forwardCount <= 0 && replyCount <= 0) return null
        val parts = mutableListOf<String>()
        if (viewCount > 0) parts += if (viewCount == 1) "1 view" else "$viewCount views"
        if (forwardCount > 0) {
            parts += if (forwardCount == 1) "forwarded once" else "forwarded $forwardCount times"
        }
        if (replyCount > 0) parts += if (replyCount == 1) "1 reply" else "$replyCount replies"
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

package com.teleflip.app.model

/**
 * Display label for a sender's tag in the chat. TDLib carries it
 * in `Message.senderTag` (the member tag/title a supergroup
 * assigns the sender); it was dropped everywhere, so a tagged
 * sender showed only their name. Blank (the ordinary case)
 * renders nothing, and a tag that merely repeats the sender name
 * is suppressed so the sender line never says the same name
 * twice.
 */
object SenderTagLabel {
    /** Sender-line suffix, e.g. " · Moderator" — or null if blank. */
    fun senderSuffix(
        senderTag: String,
        senderName: String,
    ): String? {
        val tag = senderTag.trim()
        if (tag.isEmpty()) return null
        if (tag.equals(senderName.trim(), ignoreCase = true)) return null
        return " · $tag"
    }

    /** Spoken form for accessibility, or null if blank/duplicate. */
    fun contentDescription(
        senderTag: String,
        senderName: String,
    ): String? {
        val tag = senderTag.trim()
        if (tag.isEmpty()) return null
        if (tag.equals(senderName.trim(), ignoreCase = true)) return null
        return "sender tagged $tag"
    }
}

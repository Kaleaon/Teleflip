package com.teleflip.app.model

/**
 * Link preview attached to a text message (parity queue B2). TDLib
 * already delivers the preview on MessageText.linkPreview and other
 * clients render it as a card; TeleFlip dropped it, so a shared link
 * showed only the raw URL. This is the pure, flip-screen-sized form:
 * site, title, a capped description, and author. The preview photo
 * and compose-time preview are later B2 steps.
 */
data class LinkPreviewSummary(
    val url: String = "",
    val displayUrl: String = "",
    val siteName: String = "",
    val title: String = "",
    val description: String = "",
    val author: String = "",
    val showAboveText: Boolean = false,
) {
    /** True when there is anything worth showing beyond the raw URL. */
    val hasContent: Boolean
        get() = siteName.isNotBlank() || title.isNotBlank() || description.isNotBlank()

    /**
     * The preview block rendered under (or above) the message text.
     * Blank fields are skipped; the description is capped so one
     * preview cannot push the whole chat off the flip screen.
     */
    fun blockText(): String {
        val lines = mutableListOf<String>()
        val heading =
            listOf(siteName.trim(), title.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" — ")
        if (heading.isNotEmpty()) lines += "🔗 $heading"
        val desc = description.trim().replace(WHITESPACE, " ")
        if (desc.isNotEmpty()) lines += cap(desc, MAX_DESCRIPTION_CHARS)
        val byline = author.trim()
        if (byline.isNotEmpty()) lines += "by $byline"
        if (lines.isEmpty()) {
            val fallback = displayUrl.trim().ifEmpty { url.trim() }
            if (fallback.isNotEmpty()) lines += "🔗 $fallback"
        }
        return lines.joinToString("\n")
    }

    companion object {
        const val MAX_DESCRIPTION_CHARS = 200

        private val WHITESPACE = Regex("\\s+")

        private fun cap(
            text: String,
            max: Int,
        ): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }
}

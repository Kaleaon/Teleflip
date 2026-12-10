package com.teleflip.app.model

/**
 * Link preview attached to a text message (parity queue B2). TDLib
 * already delivers the preview on MessageText.linkPreview and other
 * clients render it as a card; TeleFlip dropped it, so a shared link
 * showed only the raw URL. This is the pure, flip-screen-sized form:
 * site, title, a capped description, author, and the preview photo
 * (B2 step 3: a LinkPreviewTypePhoto's chosen size, downloaded under
 * the same auto-download gate as message photos). Compose-time
 * preview is a later B2 step.
 */
data class LinkPreviewSummary(
    val url: String = "",
    val displayUrl: String = "",
    val siteName: String = "",
    val title: String = "",
    val description: String = "",
    val author: String = "",
    val showAboveText: Boolean = false,
    val photoFileId: Int = 0,
    val photoFilePath: String? = null,
) {
    /** True when there is anything worth showing beyond the raw URL. */
    val hasContent: Boolean
        get() =
            siteName.isNotBlank() || title.isNotBlank() ||
                description.isNotBlank() || photoFileId > 0

    /** True once the preview photo is on disk and can be rendered. */
    val hasPhoto: Boolean
        get() = !photoFilePath.isNullOrBlank()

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

        /**
         * Width the preview photo is rendered at is ~160dp; fetching a
         * size at least twice that keeps it sharp without pulling the
         * full-resolution original onto a 48 MiB-heap flip phone.
         */
        const val TARGET_PHOTO_WIDTH = 320

        /**
         * Index of the photo size to fetch: the smallest at least
         * [TARGET_PHOTO_WIDTH] wide, else the widest available.
         * -1 when there are no sizes. Non-positive widths never win
         * over a real size.
         */
        fun choosePhotoSizeIndex(widths: List<Int>): Int {
            if (widths.isEmpty()) return -1
            val bigEnough =
                widths.indices
                    .filter { widths[it] >= TARGET_PHOTO_WIDTH }
                    .minByOrNull { widths[it] }
            return bigEnough ?: widths.indices.maxByOrNull { widths[it] } ?: -1
        }

        private val WHITESPACE = Regex("\\s+")

        private fun cap(
            text: String,
            max: Int,
        ): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }
}

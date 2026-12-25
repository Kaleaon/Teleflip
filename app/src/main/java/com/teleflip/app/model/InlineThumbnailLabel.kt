package com.teleflip.app.model

/**
 * Inline result thumbnail detail (slices 620, 622, 623, 624, 625, 626, 637, 661, 677).
 * Article, contact, location, venue, sticker, audio
 * album-cover, video, photo, document, animation and game
 * preview thumbnails carry dimensions, a file size and a
 * format (jpeg, png, webp, mpeg4, gif, tgs or webm) that were
 * dropped at mapping, so every thumbnail read as a bare
 * "with thumbnail" before sending. Defaults keep old rows
 * identical; non-positive dimensions, an unknown format and
 * unknown or non-positive size add nothing. Slice 661: the
 * thumbnail file's own downloaded/downloading state was also
 * dropped, so an already-local thumbnail read like one still
 * remote; downloaded wins when both are set. Slice 677: the
 * thumbnail file's downloaded byte count was likewise dropped,
 * so a downloading thumbnail showed a bare "downloading" with
 * no progress, unlike the main media rows since slices
 * 669-676; percent only with a known total, capped at 99.
 * Display only;
 * the thumbnail is never fetched.
 */
object InlineThumbnailLabel {
    @Suppress("LongParameterList")
    fun label(
        hasThumbnail: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        noun: String = "thumbnail",
        format: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): String? {
        if (!hasThumbnail) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val kind = format.trim().lowercase()
        if (kind in FORMATS) details += kind
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        when {
            isDownloaded -> details += "downloaded"
            isDownloading -> details += downloadingLabel(sizeBytes, downloadedBytes)
        }
        return if (details.isEmpty()) "with $noun" else "$noun " + details.joinToString(", ")
    }

    // Percent only with a known total and some bytes in; capped
    // at 99 while still downloading so it never reads complete.
    private fun downloadingLabel(
        sizeBytes: Long,
        downloadedBytes: Long,
    ): String {
        if (sizeBytes <= 0L || downloadedBytes <= 0L) return "downloading"
        val percent = (minOf(downloadedBytes, sizeBytes) * 100L / sizeBytes).coerceIn(0L, 99L)
        return "downloading $percent%"
    }

    private val FORMATS = setOf("jpeg", "png", "webp", "mpeg4", "gif", "tgs", "webm")
}

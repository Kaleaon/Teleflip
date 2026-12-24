package com.teleflip.app.model

/**
 * Inline result thumbnail detail (slices 620, 622, 623, 624, 625, 626, 637).
 * Article, contact, location, venue, sticker, audio
 * album-cover, video, photo, document, animation and game
 * preview thumbnails carry dimensions, a file size and a
 * format (jpeg, png, webp, mpeg4, gif, tgs or webm) that were
 * dropped at mapping, so every thumbnail read as a bare
 * "with thumbnail" before sending. Defaults keep old rows
 * identical; non-positive dimensions, an unknown format and
 * unknown or non-positive size add nothing. Display only; the
 * thumbnail is never fetched.
 */
object InlineThumbnailLabel {
    fun label(
        hasThumbnail: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        noun: String = "thumbnail",
        format: String = "",
    ): String? {
        if (!hasThumbnail) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val kind = format.trim().lowercase()
        if (kind in FORMATS) details += kind
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        return if (details.isEmpty()) "with $noun" else "$noun " + details.joinToString(", ")
    }

    private val FORMATS = setOf("jpeg", "png", "webp", "mpeg4", "gif", "tgs", "webm")
}

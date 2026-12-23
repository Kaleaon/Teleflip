package com.teleflip.app.model

/**
 * Inline result thumbnail detail (slice 620). Article, contact,
 * location and venue thumbnails carry dimensions and a file
 * size that were dropped at mapping, so every thumbnail read
 * as a bare "with thumbnail" before sending. Defaults keep
 * old rows identical; non-positive dimensions and unknown or
 * non-positive size add nothing. Display only; the thumbnail
 * is never fetched.
 */
object InlineThumbnailLabel {
    fun label(
        hasThumbnail: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
    ): String? {
        if (!hasThumbnail) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        return if (details.isEmpty()) "with thumbnail" else "thumbnail " + details.joinToString(", ")
    }
}

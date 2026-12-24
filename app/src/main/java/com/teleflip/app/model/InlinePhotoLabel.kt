package com.teleflip.app.model

/**
 * Inline photo result subtitle (slices 604, 619, 625, 635, 636). The
 * photo's largest size dimensions and file size, how many
 * sizes it carries, whether that size loads progressively, sticker
 * overlay flag, and minithumbnail presence (now with its
 * dimensions and embedded data size) were dropped at
 * mapping, so the drawer row showed
 * only the description — a tiny thumbnail read exactly like a
 * full-resolution image before sending. Defaults keep old rows
 * identical; non-positive dimensions and unknown/non-positive
 * size add nothing. Display only; nothing is opened or fetched.
 */
object InlinePhotoLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        description: String,
        width: Int = 0,
        height: Int = 0,
        hasStickers: Boolean = false,
        hasMinithumbnail: Boolean = false,
        sizeBytes: Long = 0L,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
        previewSizeBytes: Long = 0L,
        sizesCount: Int = 0,
        hasProgressiveSizes: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        if (width > 0 && height > 0) parts += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (sizesCount > 1) parts += "$sizesCount sizes"
        if (hasProgressiveSizes) parts += "progressive"
        if (hasStickers) parts += "with stickers"
        InlineThumbnailLabel.label(hasMinithumbnail, previewWidth, previewHeight, previewSizeBytes, "preview")
            ?.let { parts += it }
        return parts.joinToString(" • ")
    }
}

package com.teleflip.app.model

/**
 * Inline sticker result subtitle (slices 608, 619, 622). The
 * subtitle was the constant "Sticker" while the sticker's
 * dimensions and file size,
 * format (animated, video, or static), kind (custom emoji or
 * mask), and thumbnail presence (now with its dimensions and
 * file size) were dropped at mapping, so
 * every drawer row looked identical before sending. Defaults
 * keep the old constant row; non-positive dimensions and
 * unknown/non-positive size add nothing. Display only;
 * nothing is opened or fetched.
 */
object InlineStickerLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        width: Int = 0,
        height: Int = 0,
        isAnimated: Boolean = false,
        isVideo: Boolean = false,
        isCustomEmoji: Boolean = false,
        isMask: Boolean = false,
        hasThumbnail: Boolean = false,
        sizeBytes: Long = 0L,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        thumbnailSizeBytes: Long = 0L,
    ): String {
        val parts = mutableListOf<String>()
        if (width > 0 && height > 0) parts += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (isAnimated) {
            parts += "animated"
        } else if (isVideo) {
            parts += "video"
        }
        if (isCustomEmoji) {
            parts += "custom emoji"
        } else if (isMask) {
            parts += "mask"
        }
        InlineThumbnailLabel.label(hasThumbnail, thumbnailWidth, thumbnailHeight, thumbnailSizeBytes, "preview")
            ?.let { parts += it }
        return parts.joinToString(" • ").ifEmpty { "Sticker" }
    }
}

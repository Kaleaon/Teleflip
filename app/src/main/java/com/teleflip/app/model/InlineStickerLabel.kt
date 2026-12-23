package com.teleflip.app.model

/**
 * Inline sticker result subtitle (slice 608). The subtitle was
 * the constant "Sticker" while the sticker's dimensions,
 * format (animated, video, or static), kind (custom emoji or
 * mask), and thumbnail presence were dropped at mapping, so
 * every drawer row looked identical before sending. Defaults
 * keep the old constant row; non-positive dimensions add
 * nothing. Display only; nothing is opened or fetched.
 */
object InlineStickerLabel {
    fun subtitle(
        width: Int = 0,
        height: Int = 0,
        isAnimated: Boolean = false,
        isVideo: Boolean = false,
        isCustomEmoji: Boolean = false,
        isMask: Boolean = false,
        hasThumbnail: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        if (width > 0 && height > 0) parts += "$width×$height"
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
        if (hasThumbnail) parts += "with preview"
        return parts.joinToString(" • ").ifEmpty { "Sticker" }
    }
}

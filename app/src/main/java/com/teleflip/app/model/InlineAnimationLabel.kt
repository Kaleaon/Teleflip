package com.teleflip.app.model

/**
 * Inline animation result subtitle (slice 610). The row showed
 * only the duration (or the file name) while the animation's
 * dimensions, mime type, sticker presence, and preview presence
 * were dropped at mapping, so a large stickered GIF read exactly
 * like a small bare one before sending. Defaults keep the old
 * duration-or-filename row. Display only; nothing is opened,
 * fetched, or marked read.
 */
object InlineAnimationLabel {
    fun subtitle(
        durationSeconds: Int = 0,
        width: Int = 0,
        height: Int = 0,
        mimeType: String = "",
        hasStickers: Boolean = false,
        hasPreview: Boolean = false,
        fileName: String = "",
    ): String {
        val parts = mutableListOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        if (width > 0 && height > 0) parts += "$width×$height"
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        if (hasStickers) parts += "with stickers"
        if (hasPreview) parts += "with preview"
        if (parts.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) parts += name
        }
        return parts.joinToString(" • ")
    }
}

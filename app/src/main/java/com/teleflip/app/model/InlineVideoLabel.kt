package com.teleflip.app.model

/**
 * Inline video result subtitle (slice 605). The video's
 * duration was hidden whenever a description existed, and its
 * dimensions, sticker overlay flag, streaming support, and
 * preview presence were dropped at mapping, so the drawer row
 * gave no hint whether a clip was seconds or an hour, tiny or
 * full-resolution, before sending. Defaults keep old rows
 * identical; non-positive duration or dimensions add nothing.
 * Display only; nothing is opened or fetched.
 */
object InlineVideoLabel {
    fun subtitle(
        description: String,
        durationSeconds: Int = 0,
        width: Int = 0,
        height: Int = 0,
        hasStickers: Boolean = false,
        supportsStreaming: Boolean = false,
        hasPreview: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        if (width > 0 && height > 0) parts += "$width×$height"
        if (hasStickers) parts += "with stickers"
        if (supportsStreaming) parts += "streamable"
        if (hasPreview) parts += "with preview"
        return parts.joinToString(" • ")
    }
}

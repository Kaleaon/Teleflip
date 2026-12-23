package com.teleflip.app.model

/**
 * Inline video result subtitle (slice 605). The video's
 * duration was hidden whenever a description existed, and its
 * dimensions, sticker overlay flag, streaming support, and
 * preview presence were dropped at mapping, so the drawer row
 * gave no hint whether a clip was seconds or an hour, tiny or
 * full-resolution, before sending. Slice 611 adds the video's
 * file name and mime type, likewise dropped (unlike animation,
 * audio, and document rows). Defaults keep old rows
 * identical; non-positive duration or dimensions add nothing.
 * Display only; nothing is opened or fetched.
 */
object InlineVideoLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        description: String,
        durationSeconds: Int = 0,
        width: Int = 0,
        height: Int = 0,
        hasStickers: Boolean = false,
        supportsStreaming: Boolean = false,
        hasPreview: Boolean = false,
        fileName: String = "",
        mimeType: String = "",
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        if (width > 0 && height > 0) parts += "$width×$height"
        val name = fileName.trim()
        if (name.isNotEmpty() && name !in parts) parts += name
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        if (hasStickers) parts += "with stickers"
        if (supportsStreaming) parts += "streamable"
        if (hasPreview) parts += "with preview"
        return parts.joinToString(" • ")
    }
}

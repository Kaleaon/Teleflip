package com.teleflip.app.model

/**
 * Inline game artwork detail (slices 621, 631, 632). A game's
 * photo and animation carried dimensions, duration, file sizes,
 * sticker presence, and the animation's mime type and file name
 * that were dropped at mapping, so every game
 * read as a bare
 * "with photo" / "with animation" before sending on a metered
 * flip phone. Defaults keep old rows identical; non-positive
 * dimensions, duration, and unknown or non-positive size add
 * nothing. Display only; artwork is never fetched.
 */
object InlineGameArtworkLabel {
    fun photoLabel(
        hasPhoto: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        hasStickers: Boolean = false,
    ): String? {
        if (!hasPhoto) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        if (hasStickers) details += "with stickers"
        return if (details.isEmpty()) "with photo" else "photo " + details.joinToString(", ")
    }

    @Suppress("LongParameterList")
    fun animationLabel(
        hasAnimation: Boolean,
        width: Int = 0,
        height: Int = 0,
        durationSeconds: Int = 0,
        sizeBytes: Long = 0L,
        hasStickers: Boolean = false,
        mimeType: String = "",
        fileName: String = "",
    ): String? {
        if (!hasAnimation) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) details += duration
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in details) details += mime
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        if (hasStickers) details += "with stickers"
        if (details.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) details += name
        }
        return if (details.isEmpty()) "with animation" else "animation " + details.joinToString(", ")
    }
}

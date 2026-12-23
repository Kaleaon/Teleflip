package com.teleflip.app.model

/**
 * Inline game artwork detail (slice 621). A game's photo and
 * animation carried dimensions, duration, and file sizes that
 * were dropped at mapping, so every game read as a bare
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
    ): String? {
        if (!hasPhoto) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        return if (details.isEmpty()) "with photo" else "photo " + details.joinToString(", ")
    }

    @Suppress("LongParameterList")
    fun animationLabel(
        hasAnimation: Boolean,
        width: Int = 0,
        height: Int = 0,
        durationSeconds: Int = 0,
        sizeBytes: Long = 0L,
    ): String? {
        if (!hasAnimation) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) details += duration
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        return if (details.isEmpty()) "with animation" else "animation " + details.joinToString(", ")
    }
}

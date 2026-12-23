package com.teleflip.app.model

/**
 * Inline photo result subtitle (slice 604). The photo's largest
 * size dimensions, sticker overlay flag, and minithumbnail
 * presence were dropped at mapping, so the drawer row showed
 * only the description — a tiny thumbnail read exactly like a
 * full-resolution image before sending. Defaults keep old rows
 * identical; non-positive dimensions add nothing. Display
 * only; nothing is opened or fetched.
 */
object InlinePhotoLabel {
    fun subtitle(
        description: String,
        width: Int = 0,
        height: Int = 0,
        hasStickers: Boolean = false,
        hasMinithumbnail: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        if (width > 0 && height > 0) parts += "$width×$height"
        if (hasStickers) parts += "with stickers"
        if (hasMinithumbnail) parts += "with preview"
        return parts.joinToString(" • ")
    }
}

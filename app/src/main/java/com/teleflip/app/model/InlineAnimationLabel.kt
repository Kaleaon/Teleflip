package com.teleflip.app.model

/**
 * Inline animation result subtitle (slices 610, 617, 627, 647, 654, 667). The row
 * showed only the duration (or the file name) while the
 * animation's dimensions, mime type, file size, sticker
 * presence, preview presence (now with its dimensions
 * and file size), and downloaded state (or actively
downloading, slice 654) were dropped at mapping, so a
 * large stickered GIF read exactly like a small bare one before
 * sending on a metered flip phone; slice 667: the preview
 * thumbnail's own downloaded/downloading state was likewise
 * dropped, so an already-local preview read like one still
 * remote. Defaults keep the old
 * duration-or-filename row; unknown/non-positive size adds
 * nothing. Display only; nothing is opened, fetched, or marked
 * read.
 */
object InlineAnimationLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        durationSeconds: Int = 0,
        width: Int = 0,
        height: Int = 0,
        mimeType: String = "",
        hasStickers: Boolean = false,
        hasPreview: Boolean = false,
        fileName: String = "",
        sizeBytes: Long = 0L,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
        previewSizeBytes: Long = 0L,
        previewFormat: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        previewIsDownloaded: Boolean = false,
        previewIsDownloading: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        if (width > 0 && height > 0) parts += "$width×$height"
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (hasStickers) parts += "with stickers"
        InlineThumbnailLabel.label(
            hasPreview,
            previewWidth,
            previewHeight,
            previewSizeBytes,
            "preview",
            previewFormat,
            previewIsDownloaded,
            previewIsDownloading,
        )
            ?.let { parts += it }
        // Downloaded wins if TDLib ever reports both states.
        when {
            isDownloaded -> parts += "downloaded"
            isDownloading -> parts += "downloading"
        }
        if (parts.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) parts += name
        }
        return parts.joinToString(" • ")
    }
}

package com.teleflip.app.model

/**
 * Inline game artwork detail (slices 621, 631, 632, 633, 635, 636, 639, 645, 660, 668).
 * A game's photo and animation carried dimensions, duration,
 * file sizes, how many sizes the photo carries and whether its
 * largest size loads progressively (and in how many steps)
 * and its size type,
 * sticker presence, downloaded/downloading state (slice 660;
 * inline photo/animation rows show it since slices 647/652/654/659),
 * preview presence (the photo's minithumbnail
 * and the animation's thumbnail or minithumbnail, with preview
 * dimensions and size), and the animation's mime type and file name
 * that were dropped at mapping, so every game
 * read as a bare
 * "with photo" / "with animation" before sending on a metered
 * flip phone. Defaults keep old rows identical; non-positive
 * dimensions, duration, and unknown or non-positive size add
 * nothing. Display only; artwork is never fetched.
 */
object InlineGameArtworkLabel {
    @Suppress("LongParameterList")
    fun photoLabel(
        hasPhoto: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        hasStickers: Boolean = false,
        hasPreview: Boolean = false,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
        previewSizeBytes: Long = 0L,
        sizesCount: Int = 0,
        hasProgressiveSizes: Boolean = false,
        sizeType: String = "",
        progressiveSizesCount: Int = 0,
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
    ): String? {
        if (!hasPhoto) return null
        val details = mutableListOf<String>()
        if (width > 0 && height > 0) details += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += size
        if (sizesCount > 1) details += "$sizesCount sizes"
        InlinePhotoLabel.progressivePart(hasProgressiveSizes, progressiveSizesCount)?.let { details += it }
        InlinePhotoLabel.sizeTypePart(sizeType)?.let { details += it }
        if (hasStickers) details += "with stickers"
        InlineThumbnailLabel.label(hasPreview, previewWidth, previewHeight, previewSizeBytes, "preview")
            ?.let { details += it }
        downloadState(isDownloaded, isDownloading)?.let { details += it }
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
        hasPreview: Boolean = false,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
        previewSizeBytes: Long = 0L,
        previewFormat: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        previewIsDownloaded: Boolean = false,
        previewIsDownloading: Boolean = false,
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
        InlineThumbnailLabel.label(
            hasPreview,
            previewWidth,
            previewHeight,
            previewSizeBytes,
            "preview",
            previewFormat,
            previewIsDownloaded,
            previewIsDownloading,
        )?.let { details += it }
        downloadState(isDownloaded, isDownloading)?.let { details += it }
        if (details.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) details += name
        }
        return if (details.isEmpty()) "with animation" else "animation " + details.joinToString(", ")
    }

    private fun downloadState(
        isDownloaded: Boolean,
        isDownloading: Boolean,
    ): String? =
        when {
            isDownloaded -> "downloaded"
            isDownloading -> "downloading"
            else -> null
        }
}

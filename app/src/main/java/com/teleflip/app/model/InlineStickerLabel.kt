package com.teleflip.app.model

import java.util.Locale

/**
 * Inline sticker result subtitle (slices 608, 619, 622, 629, 634, 644, 646, 653, 663, 670, 678, 683). The
 * subtitle was the constant "Sticker" while the sticker's
 * dimensions and file size,
 * format (animated, video, or static), kind (custom emoji or
 * mask), and thumbnail presence (now with its dimensions and
 * file size) were dropped at mapping; the full-type detail
 * (a regular sticker's premium animation and its file size, a
 * custom emoji that repaints to the text color, and which face
 * point a mask sticker sits on, now with its placement
 * shift/scale when they differ from the unshifted 1x default)
 * and whether the sticker
 * belongs to a sticker set (presence only; the raw set ID
 * is never stored or shown) and whether the sticker file
 * is already downloaded on this device (or is actively
 * downloading, slice 653; slice 663 adds the thumbnail
 * file's own downloaded/downloading state; slice 670: the
 * sticker file's downloaded byte count, so a downloading
 * sticker showed a bare "downloading" with no progress; slice
 * 678: the thumbnail file's downloaded byte count likewise,
 * so a downloading preview showed a bare "downloading";
 * slice 683: the premium animation file's own downloaded/
 * downloading state and downloaded byte count, so its size
 * showed with no sign whether it was on the device) were
 * likewise dropped, so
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
        hasPremiumAnimation: Boolean = false,
        premiumAnimationSizeBytes: Long = 0L,
        needsRepainting: Boolean = false,
        maskPoint: String = "",
        hasStickerSet: Boolean = false,
        thumbnailFormat: String = "",
        maskXShift: Double = 0.0,
        maskYShift: Double = 0.0,
        maskScale: Double = 0.0,
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        thumbnailIsDownloaded: Boolean = false,
        thumbnailIsDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
        thumbnailDownloadedBytes: Long = 0L,
        premiumAnimationIsDownloaded: Boolean = false,
        premiumAnimationIsDownloading: Boolean = false,
        premiumAnimationDownloadedBytes: Long = 0L,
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
            if (needsRepainting) parts += "repaints to text color"
        } else if (isMask) {
            val point = maskPoint.trim().lowercase(Locale.US)
            parts += if (point in MASK_POINTS) "mask for $point" else "mask"
            parts.addAll(maskPlacementParts(maskXShift, maskYShift, maskScale))
        } else if (hasPremiumAnimation) {
            parts +=
                premiumAnimationPart(
                    premiumAnimationSizeBytes,
                    premiumAnimationIsDownloaded,
                    premiumAnimationIsDownloading,
                    premiumAnimationDownloadedBytes,
                )
        }
        parts.addAll(setLabels(hasStickerSet, isDownloaded, isDownloading, sizeBytes, downloadedBytes))
        InlineThumbnailLabel.label(
            hasThumbnail,
            thumbnailWidth,
            thumbnailHeight,
            thumbnailSizeBytes,
            "preview",
            thumbnailFormat,
            thumbnailIsDownloaded,
            thumbnailIsDownloading,
            thumbnailDownloadedBytes,
        )
            ?.let { parts += it }
        return parts.joinToString(" • ").ifEmpty { "Sticker" }
    }

    // Slice 683: premium animation download state rides its
    // size part; downloaded wins, percent capped like the
    // sticker file's own downloading label.
    private fun premiumAnimationPart(
        sizeBytes: Long,
        isDownloaded: Boolean,
        isDownloading: Boolean,
        downloadedBytes: Long,
    ): String {
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        val base = if (size.isEmpty()) "with premium animation" else "premium animation $size"
        val state =
            when {
                isDownloaded -> "downloaded"
                isDownloading -> downloadingLabel(sizeBytes, downloadedBytes)
                else -> null
            }
        return if (state == null) base else "$base, $state"
    }

    // Slice 644: MaskPosition shift/scale were dropped, so a
    // shifted or scaled mask read like a default one. Only a
    // finite non-zero shift and a finite positive non-1x scale
    // add detail; defaults keep old rows identical.
    private fun maskPlacementParts(
        xShift: Double,
        yShift: Double,
        scale: Double,
    ): List<String> {
        val parts = mutableListOf<String>()
        val shifted = xShift.isFinite() && yShift.isFinite() && (xShift != 0.0 || yShift != 0.0)
        if (shifted) parts += String.format(Locale.US, "shift %.2f, %.2f", xShift, yShift)
        val scaled = scale.isFinite() && scale > 0.0 && scale != 1.0
        if (scaled) {
            parts += String.format(Locale.US, "scale %.2f×", scale)
        }
        return parts
    }

    private fun setLabels(
        hasStickerSet: Boolean,
        isDownloaded: Boolean,
        isDownloading: Boolean,
        sizeBytes: Long,
        downloadedBytes: Long,
    ): List<String> =
        listOfNotNull(
            if (hasStickerSet) "in a sticker set" else null,
            // Downloaded wins if TDLib ever reports both states.
            when {
                isDownloaded -> "downloaded"
                isDownloading -> downloadingLabel(sizeBytes, downloadedBytes)
                else -> null
            },
        )

    // Percent only with a known total and some bytes in; capped
    // at 99 while still downloading so it never reads complete.
    private fun downloadingLabel(
        sizeBytes: Long,
        downloadedBytes: Long,
    ): String {
        if (sizeBytes <= 0L || downloadedBytes <= 0L) return "downloading"
        val percent = (minOf(downloadedBytes, sizeBytes) * 100L / sizeBytes).coerceIn(0L, 99L)
        return "downloading $percent%"
    }

    private val MASK_POINTS = setOf("forehead", "eyes", "mouth", "chin")
}

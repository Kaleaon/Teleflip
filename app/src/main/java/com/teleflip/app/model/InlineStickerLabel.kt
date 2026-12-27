package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Locale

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
    ): UiText {
        val parts = mutableListOf<UiText>()
        if (width > 0 && height > 0) parts += UiText.resource(R.string.label_inline_dimensions, width, height)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) parts += UiText.of(size)
        if (isAnimated) {
            parts += UiText.resource(R.string.label_inline_sticker_animated)
        } else if (isVideo) {
            parts += UiText.resource(R.string.label_inline_sticker_video)
        }
        if (isCustomEmoji) {
            parts += UiText.resource(R.string.label_inline_sticker_custom_emoji)
            if (needsRepainting) parts += UiText.resource(R.string.label_inline_sticker_repaints)
        } else if (isMask) {
            val point = maskPoint.trim().lowercase(Locale.US)
            parts +=
                if (point in MASK_POINTS) {
                    UiText.resource(R.string.label_inline_sticker_mask_for, point)
                } else {
                    UiText.resource(R.string.label_inline_sticker_mask)
                }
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
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasThumbnail,
            width = thumbnailWidth,
            height = thumbnailHeight,
            sizeBytes = thumbnailSizeBytes,
            noun = UiText.resource(R.string.label_inline_noun_preview),
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return if (parts.isEmpty()) {
            UiText.resource(R.string.label_inline_sticker_fallback)
        } else {
            UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
        }
    }

    private fun premiumAnimationPart(
        sizeBytes: Long,
        isDownloaded: Boolean,
        isDownloading: Boolean,
        downloadedBytes: Long,
    ): UiText {
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        val base =
            if (size.isEmpty()) {
                UiText.resource(R.string.label_inline_sticker_with_premium)
            } else {
                UiText.resource(R.string.label_inline_sticker_premium_size, size)
            }
        val state = InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)
        return if (state == null) base else UiText.resource(R.string.label_inline_pair_comma, base, state)
    }

    private fun maskPlacementParts(
        xShift: Double,
        yShift: Double,
        scale: Double,
    ): List<UiText> {
        val parts = mutableListOf<UiText>()
        val shifted = xShift.isFinite() && yShift.isFinite() && (xShift != 0.0 || yShift != 0.0)
        if (shifted) {
            parts +=
                UiText.resource(
                    R.string.label_inline_sticker_shift,
                    String.format(Locale.US, "%.2f", xShift),
                    String.format(Locale.US, "%.2f", yShift),
                )
        }
        val scaled = scale.isFinite() && scale > 0.0 && scale != 1.0
        if (scaled) {
            parts += UiText.resource(R.string.label_inline_sticker_scale, String.format(Locale.US, "%.2f", scale))
        }
        return parts
    }

    private fun setLabels(
        hasStickerSet: Boolean,
        isDownloaded: Boolean,
        isDownloading: Boolean,
        sizeBytes: Long,
        downloadedBytes: Long,
    ): List<UiText> =
        listOfNotNull(
            if (hasStickerSet) UiText.resource(R.string.label_inline_sticker_in_set) else null,
            InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes),
        )

    private val MASK_POINTS = setOf("forehead", "eyes", "mouth", "chin")
}

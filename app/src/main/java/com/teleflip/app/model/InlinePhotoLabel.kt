package com.teleflip.app.model

import com.teleflip.app.R

object InlinePhotoLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        description: String,
        width: Int = 0,
        height: Int = 0,
        hasStickers: Boolean = false,
        hasMinithumbnail: Boolean = false,
        sizeBytes: Long = 0L,
        previewWidth: Int = 0,
        previewHeight: Int = 0,
        previewSizeBytes: Long = 0L,
        sizesCount: Int = 0,
        hasProgressiveSizes: Boolean = false,
        sizeType: String = "",
        progressiveSizesCount: Int = 0,
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        val about = description.trim()
        if (about.isNotEmpty() && rawSeen.add(about)) parts += UiText.of(about)
        if (width > 0 && height > 0) parts += UiText.resource(R.string.label_inline_dimensions, width, height)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && rawSeen.add(size)) parts += UiText.of(size)
        if (sizesCount > 1) parts += UiText.plural(R.plurals.label_inline_sizes, sizesCount, sizesCount)
        progressivePart(hasProgressiveSizes, progressiveSizesCount)?.let { parts += it }
        sizeTypePart(sizeType)?.let { parts += it }
        if (hasStickers) parts += UiText.resource(R.string.label_inline_with_stickers)
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasMinithumbnail,
            width = previewWidth,
            height = previewHeight,
            sizeBytes = previewSizeBytes,
            noun = UiText.resource(R.string.label_inline_noun_preview),
        )?.let { parts += it }
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }

    fun progressivePart(
        hasProgressiveSizes: Boolean,
        progressiveSizesCount: Int,
    ): UiText? =
        when {
            progressiveSizesCount > 1 ->
                UiText.plural(R.plurals.label_inline_progressive_steps, progressiveSizesCount, progressiveSizesCount)
            hasProgressiveSizes || progressiveSizesCount == 1 ->
                UiText.resource(R.string.label_inline_progressive)
            else -> null
        }

    fun sizeTypePart(sizeType: String): UiText? {
        val type = sizeType.trim().lowercase()
        return if (type.length == 1 && type[0] in 'a'..'z') {
            UiText.resource(R.string.label_inline_size_type, type)
        } else {
            null
        }
    }
}

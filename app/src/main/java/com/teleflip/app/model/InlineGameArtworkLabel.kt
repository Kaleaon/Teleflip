package com.teleflip.app.model

import com.teleflip.app.R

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
        downloadedBytes: Long = 0L,
    ): UiText? {
        if (!hasPhoto) return null
        val details = mutableListOf<UiText>()
        if (width > 0 && height > 0) details += UiText.resource(R.string.label_inline_dimensions, width, height)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += UiText.of(size)
        if (sizesCount > 1) details += UiText.plural(R.plurals.label_inline_sizes, sizesCount, sizesCount)
        InlinePhotoLabel.progressivePart(hasProgressiveSizes, progressiveSizesCount)?.let { details += it }
        InlinePhotoLabel.sizeTypePart(sizeType)?.let { details += it }
        if (hasStickers) details += UiText.resource(R.string.label_inline_with_stickers)
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasPreview,
            width = previewWidth,
            height = previewHeight,
            sizeBytes = previewSizeBytes,
            noun = UiText.resource(R.string.label_inline_noun_preview),
        )?.let { details += it }
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { details += it }
        return if (details.isEmpty()) {
            UiText.resource(R.string.label_inline_with_photo)
        } else {
            UiText.resource(
                R.string.label_inline_photo_details,
                UiText.joined(details, UiText.resource(R.string.label_list_separator)),
            )
        }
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
        downloadedBytes: Long = 0L,
        previewDownloadedBytes: Long = 0L,
    ): UiText? {
        if (!hasAnimation) return null
        val details = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        if (width > 0 && height > 0) details += UiText.resource(R.string.label_inline_dimensions, width, height)
        addUnique(details, rawSeen, InlineBotPolicy.formatDuration(durationSeconds))
        addUnique(details, rawSeen, mimeType.trim())
        addUnique(details, rawSeen, SharedMediaPolicy.sizeLabel(sizeBytes))
        if (hasStickers) details += UiText.resource(R.string.label_inline_with_stickers)
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasPreview,
            width = previewWidth,
            height = previewHeight,
            sizeBytes = previewSizeBytes,
            noun = UiText.resource(R.string.label_inline_noun_preview),
            format = previewFormat,
            isDownloaded = previewIsDownloaded,
            isDownloading = previewIsDownloading,
            downloadedBytes = previewDownloadedBytes,
        )?.let { details += it }
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { details += it }
        if (details.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) details += UiText.of(name)
        }
        return if (details.isEmpty()) {
            UiText.resource(R.string.label_inline_with_animation)
        } else {
            UiText.resource(
                R.string.label_inline_animation_details,
                UiText.joined(details, UiText.resource(R.string.label_list_separator)),
            )
        }
    }

    private fun addUnique(
        details: MutableList<UiText>,
        seen: MutableSet<String>,
        value: String,
    ) {
        if (value.isNotEmpty() && seen.add(value)) details += UiText.of(value)
    }
}

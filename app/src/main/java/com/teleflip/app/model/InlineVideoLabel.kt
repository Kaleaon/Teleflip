package com.teleflip.app.model

import com.teleflip.app.R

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
        sizeBytes: Long = 0L,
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
    ): UiText {
        val parts = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        addUnique(parts, rawSeen, description.trim())
        addUnique(parts, rawSeen, InlineBotPolicy.formatDuration(durationSeconds))
        if (width > 0 && height > 0) parts += UiText.resource(R.string.label_inline_dimensions, width, height)
        addUnique(parts, rawSeen, fileName.trim())
        addUnique(parts, rawSeen, mimeType.trim())
        addUnique(parts, rawSeen, SharedMediaPolicy.sizeLabel(sizeBytes))
        if (hasStickers) parts += UiText.resource(R.string.label_inline_with_stickers)
        if (supportsStreaming) parts += UiText.resource(R.string.label_inline_streamable)
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { parts += it }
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
        )?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }

    private fun addUnique(
        parts: MutableList<UiText>,
        seen: MutableSet<String>,
        value: String,
    ) {
        if (value.isNotEmpty() && seen.add(value)) parts += UiText.of(value)
    }
}

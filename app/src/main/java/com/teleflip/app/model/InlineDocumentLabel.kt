package com.teleflip.app.model

import com.teleflip.app.R

object InlineDocumentLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        description: String,
        fileName: String = "",
        mimeType: String = "",
        hasPreview: Boolean = false,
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
        for (part in listOf(description, fileName, mimeType)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && rawSeen.add(trimmed)) parts += UiText.of(trimmed)
        }
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && rawSeen.add(size)) parts += UiText.of(size)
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
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }
}

package com.teleflip.app.model

import com.teleflip.app.R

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
        downloadedBytes: Long = 0L,
        previewDownloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty() && rawSeen.add(duration)) parts += UiText.of(duration)
        if (width > 0 && height > 0) parts += UiText.resource(R.string.label_inline_dimensions, width, height)
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && rawSeen.add(mime)) parts += UiText.of(mime)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && rawSeen.add(size)) parts += UiText.of(size)
        if (hasStickers) parts += UiText.resource(R.string.label_inline_with_stickers)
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
        if (parts.isEmpty()) {
            val name = fileName.trim()
            if (name.isNotEmpty()) parts += UiText.of(name)
        }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }
}

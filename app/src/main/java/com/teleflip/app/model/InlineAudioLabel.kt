package com.teleflip.app.model

import com.teleflip.app.R

object InlineAudioLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        performer: String,
        durationSeconds: Int = 0,
        fileName: String = "",
        mimeType: String = "",
        hasAlbumCover: Boolean = false,
        sizeBytes: Long = 0L,
        coverWidth: Int = 0,
        coverHeight: Int = 0,
        coverSizeBytes: Long = 0L,
        externalCoverCount: Int = 0,
        coverFormat: String = "",
        externalCoverWidth: Int = 0,
        externalCoverHeight: Int = 0,
        externalCoverSizeBytes: Long = 0L,
        externalCoverFormat: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        coverIsDownloaded: Boolean = false,
        coverIsDownloading: Boolean = false,
        externalCoverIsDownloaded: Boolean = false,
        externalCoverIsDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
        coverDownloadedBytes: Long = 0L,
        externalCoverDownloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        for (part in listOf(performer, InlineBotPolicy.formatDuration(durationSeconds), fileName, mimeType, size)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && rawSeen.add(trimmed)) parts += UiText.of(trimmed)
        }
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasAlbumCover,
            width = coverWidth,
            height = coverHeight,
            sizeBytes = coverSizeBytes,
            noun = UiText.resource(R.string.label_inline_noun_album_cover),
            format = coverFormat,
            isDownloaded = coverIsDownloaded,
            isDownloading = coverIsDownloading,
            downloadedBytes = coverDownloadedBytes,
        )?.let { parts += it }
        if (externalCoverCount > 0) {
            parts += UiText.plural(R.plurals.label_inline_external_covers, externalCoverCount, externalCoverCount)
            val noun =
                UiText.resource(
                    if (externalCoverCount == 1) {
                        R.string.label_inline_noun_external_cover
                    } else {
                        R.string.label_inline_noun_largest_external_cover
                    },
                )
            InlineThumbnailLabel.labelUiText(
                hasThumbnail = true,
                width = externalCoverWidth,
                height = externalCoverHeight,
                sizeBytes = externalCoverSizeBytes,
                noun = noun,
                format = externalCoverFormat,
                isDownloaded = externalCoverIsDownloaded,
                isDownloading = externalCoverIsDownloading,
                downloadedBytes = externalCoverDownloadedBytes,
            )?.takeUnless { it is UiText.StringResource && it.resId == R.string.label_inline_with_noun }
                ?.let { parts += it }
        }
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }
}

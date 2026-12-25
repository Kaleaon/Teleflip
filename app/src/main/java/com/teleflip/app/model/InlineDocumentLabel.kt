package com.teleflip.app.model

/**
 * Inline document result subtitle (slices 606, 614, 626, 650, 657, 666, 673, 679). The
 * document's mime type was hidden whenever a description
 * existed, its file name was hidden whenever a title existed,
 * and its preview presence (now with its dimensions and file
 * size) was dropped at mapping, so the drawer row gave no hint what kind of file would be sent;
 * its file size was likewise dropped, so a huge download read
 * exactly like a tiny one before sending on a metered flip
 * phone, unlike shared-media document rows; whether the
 * document is already downloaded was likewise dropped
 * (slice 650, like sticker/animation/video/audio rows),
 * as was whether it is actively downloading (slice 657);
 * slice 666: the preview thumbnail's own
 * downloaded/downloading state was likewise dropped, so an
 * already-local preview read like one still remote;
 * slice 673: the document file's downloaded byte count, so a
 * downloading document showed a bare "downloading" with no
 * progress (audio rows since slice 672); slice 679: the
 * preview thumbnail's downloaded byte count likewise, with
 * percent only when mapping knows the thumbnail file size
 * (never against the minithumbnail-size fallback).
 * Defaults keep old
 * rows identical; duplicate parts are shown once and unknown
 * or non-positive size adds nothing. Display only; nothing is
 * opened or fetched.
 */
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
    ): String {
        val parts = mutableListOf<String>()
        for (part in listOf(description, fileName, mimeType)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && trimmed !in parts) parts += trimmed
        }
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        InlineThumbnailLabel.label(
            hasPreview,
            previewWidth,
            previewHeight,
            previewSizeBytes,
            "preview",
            previewFormat,
            previewIsDownloaded,
            previewIsDownloading,
            previewDownloadedBytes,
        )
            ?.let { parts += it }
        // Downloaded wins if TDLib ever reports both states.
        when {
            isDownloaded -> parts += "downloaded"
            isDownloading -> parts += downloadingLabel(sizeBytes, downloadedBytes)
        }
        return parts.joinToString(" • ")
    }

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
}

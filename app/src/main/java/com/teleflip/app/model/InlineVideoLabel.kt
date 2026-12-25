package com.teleflip.app.model

/**
 * Inline video result subtitle (slices 605, 611, 615, 624, 648, 655, 664, 671, 679). The
 * video's duration was hidden whenever a description existed,
 * and its dimensions, sticker overlay flag, streaming support,
 * and preview presence (now with its dimensions and file
 * size) were dropped at mapping, as was whether the clip is
 * already downloaded (slice 648, like sticker/animation rows)
 * or actively downloading (slice 655),
 * so the drawer
 * row gave no hint whether a clip was seconds or an hour, tiny
 * or full-resolution, before sending; its file name, mime type,
 * and file size were likewise dropped, so a huge clip read
 * exactly like a tiny one before sending on a metered flip
 * phone; slice 664: the preview thumbnail's own downloaded/
 * downloading state was likewise dropped, so an already-local
 * preview read like one still remote; slice 671: the video
 * file's downloaded byte count, so a downloading clip showed
 * a bare "downloading" with no progress; slice 679: the
 * preview thumbnail's downloaded byte count likewise, with
 * percent only when mapping knows the thumbnail file size
 * (never against the minithumbnail-size fallback). Defaults
 * keep old rows
 * identical; non-positive
 * duration, dimensions, or size add nothing. Display only;
 * nothing is opened or fetched.
 */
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
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        if (width > 0 && height > 0) parts += "$width×$height"
        val name = fileName.trim()
        if (name.isNotEmpty() && name !in parts) parts += name
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (hasStickers) parts += "with stickers"
        parts.addAll(flagLabels(supportsStreaming, isDownloaded, isDownloading, sizeBytes, downloadedBytes))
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
        return parts.joinToString(" • ")
    }

    private fun flagLabels(
        supportsStreaming: Boolean,
        isDownloaded: Boolean,
        isDownloading: Boolean,
        sizeBytes: Long,
        downloadedBytes: Long,
    ): List<String> {
        // Downloaded wins if TDLib ever reports both states.
        val state =
            when {
                isDownloaded -> "downloaded"
                isDownloading -> downloadingLabel(sizeBytes, downloadedBytes)
                else -> null
            }
        return listOfNotNull(if (supportsStreaming) "streamable" else null, state)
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

package com.teleflip.app.model

/**
 * Inline audio result subtitle (slices 607, 616, 623, 638, 649, 656, 665, 672, 680). The
 * track duration was hidden whenever a performer existed, its
 * file name was hidden whenever a title existed, and its mime
 * type, file size, and album cover presence were dropped at
 * mapping, so the drawer row gave no hint how long the track
 * was, what kind of file would be sent, or whether it was a
 * small clip or a huge download on a metered flip phone; the
 * cover's dimensions and file size and the external covers
 * count were likewise dropped; the largest external cover's
 * dimensions, format and file size were dropped too, so a
 * count alone hid whether a usable cover was among them;
 * whether the track is already downloaded was likewise
 * dropped (slice 649, like sticker/animation/video rows),
 * as was whether it is actively downloading (slice 656);
 * slice 665: the album cover's and largest external cover's
 * own downloaded/downloading state was likewise dropped, so
 * an already-local cover read like one still remote;
 * slice 672: the audio file's downloaded byte count, so a
 * downloading track showed a bare "downloading" with no
 * progress (video rows since slice 671); slice 680: the
 * album cover's and largest external cover's downloaded
 * byte counts, so a downloading cover likewise showed a
 * bare "downloading" (preview rows since slices 677-679).
 * Defaults keep old rows identical; duplicate parts are
 * shown once, non-positive
 * dimensions/count and unknown/non-positive size add nothing.
 * Display only; nothing is opened, fetched, or marked read.
 */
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
    ): String {
        val parts = mutableListOf<String>()
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        for (part in listOf(performer, InlineBotPolicy.formatDuration(durationSeconds), fileName, mimeType, size)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && trimmed !in parts) parts += trimmed
        }
        InlineThumbnailLabel.label(
            hasAlbumCover,
            coverWidth,
            coverHeight,
            coverSizeBytes,
            "album cover",
            coverFormat,
            coverIsDownloaded,
            coverIsDownloading,
            coverDownloadedBytes,
        )
            ?.let { parts += it }
        if (externalCoverCount > 0) {
            parts += if (externalCoverCount == 1) "1 external cover" else "$externalCoverCount external covers"
            val noun = if (externalCoverCount == 1) "external cover" else "largest external cover"
            InlineThumbnailLabel.label(
                true,
                externalCoverWidth,
                externalCoverHeight,
                externalCoverSizeBytes,
                noun,
                externalCoverFormat,
                externalCoverIsDownloaded,
                externalCoverIsDownloading,
                externalCoverDownloadedBytes,
            )
                ?.takeUnless { it.startsWith("with ") }
                ?.let { parts += it }
        }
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

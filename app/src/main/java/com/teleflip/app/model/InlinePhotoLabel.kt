package com.teleflip.app.model

/**
 * Inline photo result subtitle (slices 604, 619, 625, 635, 636, 639, 645, 652, 659, 675). The
 * photo's largest size dimensions and file size, how many
 * sizes it carries, whether that size loads progressively
 * and in how many steps, its
 * Telegram size type, sticker
 * overlay flag, and minithumbnail presence (now with its
 * dimensions and embedded data size) were dropped at
 * mapping, so the drawer row showed
 * only the description — a tiny thumbnail read exactly like a
 * full-resolution image before sending. Defaults keep old rows
 * identical; non-positive dimensions and unknown/non-positive
 * size add nothing. Display only; nothing is opened or fetched.
 * Slice 675: the largest size's downloaded byte count was
 * dropped too, so a downloading photo showed a bare
 * "downloading" with no progress (voice-note rows since
 * slice 674).
 */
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
    ): String {
        val parts = mutableListOf<String>()
        val about = description.trim()
        if (about.isNotEmpty()) parts += about
        if (width > 0 && height > 0) parts += "$width×$height"
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (sizesCount > 1) parts += "$sizesCount sizes"
        progressivePart(hasProgressiveSizes, progressiveSizesCount)?.let { parts += it }
        sizeTypePart(sizeType)?.let { parts += it }
        if (hasStickers) parts += "with stickers"
        InlineThumbnailLabel.label(hasMinithumbnail, previewWidth, previewHeight, previewSizeBytes, "preview")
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

    // Slice 645: progressiveSizes is the int[] of progressive
    // step offsets; only its presence was shown, so a two-step
    // and a ten-step load read identically. Count only; the
    // offsets themselves are never shown.
    fun progressivePart(
        hasProgressiveSizes: Boolean,
        progressiveSizesCount: Int,
    ): String? =
        when {
            progressiveSizesCount > 1 -> "progressive ($progressiveSizesCount steps)"
            hasProgressiveSizes || progressiveSizesCount == 1 -> "progressive"
            else -> null
        }

    // Telegram photo size types are single letters (s/m/x/y/w/a/b/c/d);
    // anything else is unknown and adds nothing.
    fun sizeTypePart(sizeType: String): String? {
        val type = sizeType.trim().lowercase()
        return if (type.length == 1 && type[0] in 'a'..'z') "size type $type" else null
    }
}

package com.teleflip.app.model

import com.teleflip.app.R

object InlineThumbnailLabel {
    @Suppress("LongParameterList")
    fun label(
        hasThumbnail: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        noun: String = "thumbnail",
        format: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): UiText? =
        labelUiText(
            hasThumbnail = hasThumbnail,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            noun = resolveNoun(noun),
            format = format,
            isDownloaded = isDownloaded,
            isDownloading = isDownloading,
            downloadedBytes = downloadedBytes,
        )

    @Suppress("LongParameterList")
    internal fun labelUiText(
        hasThumbnail: Boolean,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        noun: UiText = UiText.resource(R.string.label_inline_noun_thumbnail),
        format: String = "",
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): UiText? {
        if (!hasThumbnail) return null
        val details = mutableListOf<UiText>()
        if (width > 0 && height > 0) details += UiText.resource(R.string.label_inline_dimensions, width, height)
        val kind = format.trim().lowercase()
        if (kind in FORMATS) details += UiText.of(kind)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty()) details += UiText.of(size)
        downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { details += it }
        return if (details.isEmpty()) {
            UiText.resource(R.string.label_inline_with_noun, noun)
        } else {
            UiText.resource(
                R.string.label_inline_noun_details,
                noun,
                UiText.joined(details, UiText.resource(R.string.label_list_separator)),
            )
        }
    }

    internal fun downloadState(
        isDownloaded: Boolean,
        isDownloading: Boolean,
        sizeBytes: Long,
        downloadedBytes: Long,
    ): UiText? =
        when {
            isDownloaded -> UiText.resource(R.string.label_inline_downloaded)
            isDownloading -> downloadingLabel(sizeBytes, downloadedBytes)
            else -> null
        }

    internal fun downloadingLabel(
        sizeBytes: Long,
        downloadedBytes: Long,
    ): UiText {
        if (sizeBytes <= 0L || downloadedBytes <= 0L) {
            return UiText.resource(R.string.label_inline_downloading)
        }
        val percent = (minOf(downloadedBytes, sizeBytes) * 100L / sizeBytes).coerceIn(0L, 99L)
        return UiText.resource(R.string.label_inline_downloading_percent, percent)
    }

    private fun resolveNoun(noun: String): UiText =
        when (noun) {
            "thumbnail" -> UiText.resource(R.string.label_inline_noun_thumbnail)
            "preview" -> UiText.resource(R.string.label_inline_noun_preview)
            "album cover" -> UiText.resource(R.string.label_inline_noun_album_cover)
            "external cover" -> UiText.resource(R.string.label_inline_noun_external_cover)
            "largest external cover" -> UiText.resource(R.string.label_inline_noun_largest_external_cover)
            else -> UiText.of(noun)
        }

    private val FORMATS = setOf("jpeg", "png", "webp", "mpeg4", "gif", "tgs", "webm")
}

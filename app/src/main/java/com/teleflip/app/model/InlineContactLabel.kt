package com.teleflip.app.model

import com.teleflip.app.R

object InlineContactLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        phoneNumber: String,
        hasTelegramAccount: Boolean = false,
        hasVcard: Boolean = false,
        hasThumbnail: Boolean = false,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        thumbnailSizeBytes: Long = 0L,
        thumbnailFormat: String = "",
        thumbnailIsDownloaded: Boolean = false,
        thumbnailIsDownloading: Boolean = false,
        thumbnailDownloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val phone = phoneNumber.trim()
        if (phone.isNotEmpty()) parts += UiText.of(phone)
        if (hasTelegramAccount) parts += UiText.resource(R.string.label_inline_on_telegram)
        if (hasVcard) parts += UiText.resource(R.string.label_inline_with_vcard)
        InlineThumbnailLabel.labelUiText(
            hasThumbnail = hasThumbnail,
            width = thumbnailWidth,
            height = thumbnailHeight,
            sizeBytes = thumbnailSizeBytes,
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }
}

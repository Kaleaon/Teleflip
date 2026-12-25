package com.teleflip.app.model

/**
 * Inline contact result subtitle (slices 602, 662, 677). Whether the
 * contact is on Telegram, carries a vCard, or has a thumbnail
 * was dropped at mapping, so the drawer row showed only the
 * phone number before sending. The raw user id and vCard
 * contents are never shown. Slice 662: the thumbnail file's
 * downloaded/downloading state was also dropped, unlike article
 * rows since slice 661. Defaults keep old rows identical.
 * Display only; nothing is opened or fetched.
 */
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
    ): String {
        val parts = mutableListOf<String>()
        val phone = phoneNumber.trim()
        if (phone.isNotEmpty()) parts += phone
        if (hasTelegramAccount) parts += "on Telegram"
        if (hasVcard) parts += "with vCard"
        InlineThumbnailLabel.label(
            hasThumbnail,
            thumbnailWidth,
            thumbnailHeight,
            thumbnailSizeBytes,
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return parts.joinToString(" • ")
    }
}

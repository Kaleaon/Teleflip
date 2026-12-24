package com.teleflip.app.model

/**
 * Inline contact result subtitle (slice 602). Whether the
 * contact is on Telegram, carries a vCard, or has a thumbnail
 * was dropped at mapping, so the drawer row showed only the
 * phone number before sending. The raw user id and vCard
 * contents are never shown. Defaults keep old rows identical.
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
    ): String {
        val parts = mutableListOf<String>()
        val phone = phoneNumber.trim()
        if (phone.isNotEmpty()) parts += phone
        if (hasTelegramAccount) parts += "on Telegram"
        if (hasVcard) parts += "with vCard"
        InlineThumbnailLabel.label(hasThumbnail, thumbnailWidth, thumbnailHeight, thumbnailSizeBytes, format = thumbnailFormat)
            ?.let { parts += it }
        return parts.joinToString(" • ")
    }
}

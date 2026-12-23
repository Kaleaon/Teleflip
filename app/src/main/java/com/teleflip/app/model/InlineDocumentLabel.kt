package com.teleflip.app.model

/**
 * Inline document result subtitle (slice 606). The document's
 * mime type was hidden whenever a description existed, its file
 * name was hidden whenever a title existed, and its preview
 * presence was dropped at mapping, so the drawer row gave no
 * hint what kind of file would be sent. Defaults keep old rows
 * identical; duplicate parts are shown once. Display only;
 * nothing is opened or fetched.
 */
object InlineDocumentLabel {
    fun subtitle(
        description: String,
        fileName: String = "",
        mimeType: String = "",
        hasPreview: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        for (part in listOf(description, fileName, mimeType)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && trimmed !in parts) parts += trimmed
        }
        if (hasPreview) parts += "with preview"
        return parts.joinToString(" • ")
    }
}

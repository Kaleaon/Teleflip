package com.teleflip.app.model

/**
 * Inline audio result subtitle (slices 607, 616). The track
 * duration was hidden whenever a performer existed, its file
 * name was hidden whenever a title existed, and its mime type,
 * file size, and album cover presence were dropped at mapping,
 * so the drawer row gave no hint how long the track was, what
 * kind of file would be sent, or whether it was a small clip
 * or a huge download on a metered flip phone. Defaults keep
 * old rows identical; duplicate parts are shown once and
 * unknown/non-positive size adds nothing. Display only;
 * nothing is opened, fetched, or marked read.
 */
object InlineAudioLabel {
    fun subtitle(
        performer: String,
        durationSeconds: Int = 0,
        fileName: String = "",
        mimeType: String = "",
        hasAlbumCover: Boolean = false,
        sizeBytes: Long = 0L,
    ): String {
        val parts = mutableListOf<String>()
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        for (part in listOf(performer, InlineBotPolicy.formatDuration(durationSeconds), fileName, mimeType, size)) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty() && trimmed !in parts) parts += trimmed
        }
        if (hasAlbumCover) parts += "with album cover"
        return parts.joinToString(" • ")
    }
}

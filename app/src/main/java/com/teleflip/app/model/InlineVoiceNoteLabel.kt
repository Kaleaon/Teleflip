package com.teleflip.app.model

/**
 * Inline voice-note result subtitle (slice 609). The row showed
 * only the duration while the note's mime type, waveform
 * presence, and transcript presence were dropped at mapping, so
 * a transcribed note read exactly like a bare one before
 * sending. Defaults keep old rows identical; the transcript
 * text itself is never shown. Display only; nothing is opened,
 * fetched, or marked read.
 */
object InlineVoiceNoteLabel {
    fun subtitle(
        durationSeconds: Int = 0,
        mimeType: String = "",
        hasWaveform: Boolean = false,
        hasTranscript: Boolean = false,
    ): String {
        val parts = mutableListOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        if (hasWaveform) parts += "with waveform"
        if (hasTranscript) parts += "with transcript"
        return parts.joinToString(" • ")
    }
}

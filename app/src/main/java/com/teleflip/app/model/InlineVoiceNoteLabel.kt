package com.teleflip.app.model

/**
 * Inline voice-note result subtitle (slices 609, 618, 630). The row
 * showed only the duration while the note's mime type, file
 * size, waveform presence, and transcript presence were dropped
 * at mapping, so a large transcribed note read exactly like a
 * small bare one before sending. Defaults keep old rows
 * identical; unknown/non-positive size adds nothing; the transcript
 * text itself is never shown. Slice 630: pending/partial/failed
 * speech-recognition states were dropped too, so a note still being
 * transcribed (or whose transcription failed) read like one with no
 * transcript at all; only the state shows, never partial text or the
 * error. Display only; nothing is opened,
 * fetched, or marked read.
 */
object InlineVoiceNoteLabel {
    fun subtitle(
        durationSeconds: Int = 0,
        mimeType: String = "",
        hasWaveform: Boolean = false,
        // "", "complete", "partial", "pending", or "failed".
        transcriptState: String = "",
        sizeBytes: Long = 0L,
    ): String {
        val parts = mutableListOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (hasWaveform) parts += "with waveform"
        when (transcriptState) {
            "complete" -> parts += "with transcript"
            "partial" -> parts += "partial transcript"
            "pending" -> parts += "transcript pending"
            "failed" -> parts += "transcript failed"
        }
        return parts.joinToString(" • ")
    }
}

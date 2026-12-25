package com.teleflip.app.model

/**
 * Inline voice-note result subtitle (slices 609, 618, 630, 642, 651, 658, 674). The row
 * showed only the duration while the note's mime type, file
 * size, waveform, and transcript presence were dropped
 * at mapping, so a large transcribed note read exactly like a
 * small bare one before sending. Defaults keep old rows
 * identical; unknown/non-positive size adds nothing; the transcript
 * text itself is never shown. Slice 630: pending/partial/failed
 * speech-recognition states were dropped too, so a note still being
 * transcribed (or whose transcription failed) read like one with no
 * transcript at all; only the state shows, never partial text or the
 * error. Slice 642: the waveform was presence-only, so a coarse
 * waveform read like a detailed one; its byte count now shows
 * (the array is 5-bit packed, so bytes, not points). Display only; nothing is opened,
 * fetched, or marked read. Slice 651: whether the note is already downloaded was dropped too
 * (like sticker/animation/video/audio/document rows), as was whether
 * it is actively downloading (slice 658); slice 674: the
 * voice file's downloaded byte count, so a downloading note
 * showed a bare "downloading" with no progress (document
 * rows since slice 673).
 */
object InlineVoiceNoteLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        durationSeconds: Int = 0,
        mimeType: String = "",
        waveformBytes: Int = 0,
        // "", "complete", "partial", "pending", or "failed".
        transcriptState: String = "",
        sizeBytes: Long = 0L,
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): String {
        val parts = mutableListOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty()) parts += duration
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && mime !in parts) parts += mime
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && size !in parts) parts += size
        if (waveformBytes > 0) parts += "with waveform ($waveformBytes ${if (waveformBytes == 1) "byte" else "bytes"})"
        when (transcriptState) {
            "complete" -> parts += "with transcript"
            "partial" -> parts += "partial transcript"
            "pending" -> parts += "transcript pending"
            "failed" -> parts += "transcript failed"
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

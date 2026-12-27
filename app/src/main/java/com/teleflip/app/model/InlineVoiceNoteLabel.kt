package com.teleflip.app.model

import com.teleflip.app.R

object InlineVoiceNoteLabel {
    @Suppress("LongParameterList")
    fun subtitle(
        durationSeconds: Int = 0,
        mimeType: String = "",
        waveformBytes: Int = 0,
        transcriptState: String = "",
        sizeBytes: Long = 0L,
        isDownloaded: Boolean = false,
        isDownloading: Boolean = false,
        downloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val rawSeen = mutableSetOf<String>()
        val duration = InlineBotPolicy.formatDuration(durationSeconds)
        if (duration.isNotEmpty() && rawSeen.add(duration)) parts += UiText.of(duration)
        val mime = mimeType.trim()
        if (mime.isNotEmpty() && rawSeen.add(mime)) parts += UiText.of(mime)
        val size = SharedMediaPolicy.sizeLabel(sizeBytes)
        if (size.isNotEmpty() && rawSeen.add(size)) parts += UiText.of(size)
        if (waveformBytes > 0) {
            parts += UiText.plural(R.plurals.label_inline_waveform_bytes, waveformBytes, waveformBytes)
        }
        when (transcriptState) {
            "complete" -> parts += UiText.resource(R.string.label_inline_transcript_complete)
            "partial" -> parts += UiText.resource(R.string.label_inline_transcript_partial)
            "pending" -> parts += UiText.resource(R.string.label_inline_transcript_pending)
            "failed" -> parts += UiText.resource(R.string.label_inline_transcript_failed)
        }
        InlineThumbnailLabel.downloadState(isDownloaded, isDownloading, sizeBytes, downloadedBytes)?.let { parts += it }
        return UiText.joined(parts, UiText.resource(R.string.label_bullet_separator))
    }
}

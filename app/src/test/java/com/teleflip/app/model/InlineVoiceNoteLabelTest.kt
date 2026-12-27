package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineVoiceNoteLabelTest {
    @Test
    fun `voiceNoteSubtitle folds duration mime size waveform and transcript presence`() {
        assertEquals("", InlineVoiceNoteLabel.subtitle().resolveForTest())
        assertEquals("0:09", InlineVoiceNoteLabel.subtitle(durationSeconds = 9).resolveForTest())
        assertEquals(
            "0:09 • audio/ogg • 512 KB • with waveform (64 bytes) • with transcript • downloaded",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                mimeType = "audio/ogg",
                waveformBytes = 64,
                transcriptState = "complete",
                sizeBytes = 524_288L,
                isDownloaded = true,
            ).resolveForTest(),
        )
        assertEquals("audio/ogg", InlineVoiceNoteLabel.subtitle(mimeType = " audio/ogg ").resolveForTest())
        assertEquals("", InlineVoiceNoteLabel.subtitle(durationSeconds = -5, mimeType = " ", sizeBytes = -1L).resolveForTest())
        assertEquals("partial transcript", InlineVoiceNoteLabel.subtitle(transcriptState = "partial").resolveForTest())
        assertEquals("transcript pending", InlineVoiceNoteLabel.subtitle(transcriptState = "pending").resolveForTest())
        assertEquals("transcript failed", InlineVoiceNoteLabel.subtitle(transcriptState = "failed").resolveForTest())
        assertEquals("", InlineVoiceNoteLabel.subtitle(transcriptState = "unknown").resolveForTest())
        assertEquals("with waveform (1 byte)", InlineVoiceNoteLabel.subtitle(waveformBytes = 1).resolveForTest())
        assertEquals("", InlineVoiceNoteLabel.subtitle(waveformBytes = -3).resolveForTest())
        assertEquals("0:09 • downloading", InlineVoiceNoteLabel.subtitle(durationSeconds = 9, isDownloading = true).resolveForTest())
        assertEquals(
            "0:09 • 128 KB • downloading 25%",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ).resolveForTest(),
        )
        assertEquals(
            "0:09 • 128 KB • downloading 99%",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 999_999L,
            ).resolveForTest(),
        )
        assertEquals("downloading", InlineVoiceNoteLabel.subtitle(isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals(
            "128 KB • downloading",
            InlineVoiceNoteLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 0L).resolveForTest(),
        )
        assertEquals("downloaded", InlineVoiceNoteLabel.subtitle(isDownloaded = true, isDownloading = true).resolveForTest())
    }
}

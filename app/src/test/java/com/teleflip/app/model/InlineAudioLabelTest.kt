package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineAudioLabelTest {
    @Test
    fun `audioSubtitle folds duration file name mime type and album cover`() {
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist").resolveForTest())
        assertEquals("2:05", InlineAudioLabel.subtitle("", durationSeconds = 125).resolveForTest())
        assertEquals(
            "Artist • 2:05 • track.mp3 • audio/mpeg • 5.0 MB • with album cover",
            InlineAudioLabel.subtitle(
                "Artist",
                durationSeconds = 125,
                fileName = "track.mp3",
                mimeType = "audio/mpeg",
                hasAlbumCover = true,
                sizeBytes = 5_242_880L,
            ).resolveForTest(),
        )
        assertEquals("track.mp3", InlineAudioLabel.subtitle("track.mp3", fileName = "track.mp3").resolveForTest())
        assertEquals("", InlineAudioLabel.subtitle("  ", durationSeconds = 0, fileName = " ", mimeType = " ").resolveForTest())
        assertEquals("", InlineAudioLabel.subtitle("", durationSeconds = -5).resolveForTest())
        assertEquals("512 B", InlineAudioLabel.subtitle("", sizeBytes = 512L).resolveForTest())
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", sizeBytes = 0L).resolveForTest())
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", sizeBytes = -1L).resolveForTest())
        assertEquals(
            "album cover 320×320, jpeg, 24 KB • 2 external covers",
            InlineAudioLabel.subtitle(
                "",
                hasAlbumCover = true,
                coverWidth = 320,
                coverHeight = 320,
                coverSizeBytes = 24_576L,
                externalCoverCount = 2,
                coverFormat = "jpeg",
            ).resolveForTest(),
        )
        assertEquals("album cover 40×40", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = 40, coverHeight = 40).resolveForTest())
        assertEquals("1 external cover", InlineAudioLabel.subtitle("", externalCoverCount = 1).resolveForTest())
        assertEquals(
            "2 external covers • largest external cover 320×180, jpeg, 24 KB",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 2,
                externalCoverWidth = 320,
                externalCoverHeight = 180,
                externalCoverSizeBytes = 24_576L,
                externalCoverFormat = "jpeg",
            ).resolveForTest(),
        )
        assertEquals(
            "1 external cover • external cover 320×180",
            InlineAudioLabel.subtitle("", externalCoverCount = 1, externalCoverWidth = 320, externalCoverHeight = 180).resolveForTest(),
        )
        assertEquals(
            "2 external covers",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 2,
                externalCoverWidth = -1,
                externalCoverSizeBytes = -1L,
                externalCoverFormat = "bmp",
            ).resolveForTest(),
        )
        assertEquals("", InlineAudioLabel.subtitle("", externalCoverWidth = 320, externalCoverHeight = 180, externalCoverFormat = "jpeg").resolveForTest())
        assertEquals("with album cover", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = -1, coverSizeBytes = -1L).resolveForTest())
        assertEquals("", InlineAudioLabel.subtitle("", coverWidth = 320, coverHeight = 320, externalCoverCount = -1).resolveForTest())
    }

    @Test
    fun `audioSubtitle folds download states for track and covers`() {
        assertEquals("Artist • downloaded", InlineAudioLabel.subtitle("Artist", isDownloaded = true).resolveForTest())
        assertEquals("Artist • downloading", InlineAudioLabel.subtitle("Artist", isDownloading = true).resolveForTest())
        assertEquals(
            "Artist • 128 KB • downloading 25%",
            InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L).resolveForTest(),
        )
        assertEquals(
            "Artist • 128 KB • downloading 99%",
            InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L).resolveForTest(),
        )
        assertEquals("Artist • 128 KB • downloading", InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L).resolveForTest())
        assertEquals("downloading", InlineAudioLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals("downloaded", InlineAudioLabel.subtitle("", isDownloaded = true, isDownloading = true).resolveForTest())
        assertEquals(
            "album cover 320×320, downloaded",
            InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = 320, coverHeight = 320, coverIsDownloaded = true).resolveForTest(),
        )
        assertEquals("album cover downloading", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverIsDownloading = true).resolveForTest())
        assertEquals(
            "album cover downloaded",
            InlineAudioLabel.subtitle(
                "",
                hasAlbumCover = true,
                coverIsDownloaded = true,
                coverIsDownloading = true,
            ).resolveForTest(),
        )
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", coverIsDownloaded = true).resolveForTest())
        assertEquals(
            "1 external cover • external cover downloaded",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 1,
                externalCoverIsDownloaded = true,
            ).resolveForTest(),
        )
        assertEquals(
            "2 external covers • largest external cover 320×180, downloading",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 2,
                externalCoverWidth = 320,
                externalCoverHeight = 180,
                externalCoverIsDownloading = true,
            ).resolveForTest(),
        )
        assertEquals(
            "1 external cover • external cover downloaded",
            InlineAudioLabel.subtitle("", externalCoverCount = 1, externalCoverIsDownloaded = true, externalCoverIsDownloading = true).resolveForTest(),
        )
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineMediaLabelsTest {
    @Test
    fun `photoSubtitle folds dimensions size stickers and preview presence`() {
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc"))
        assertEquals(
            "Photo Desc • 1280×960 • 2.0 MB • with stickers • with preview • downloaded",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                width = 1280,
                height = 960,
                hasStickers = true,
                hasMinithumbnail = true,
                sizeBytes = 2_097_152L,
                isDownloaded = true,
            ),
        )
        assertEquals("1280×960", InlinePhotoLabel.subtitle("", width = 1280, height = 960))
        assertEquals("", InlinePhotoLabel.subtitle("  ", width = 0, height = 960))
        assertEquals("", InlinePhotoLabel.subtitle("", width = -1, height = -1))
        assertEquals("512 B", InlinePhotoLabel.subtitle("", sizeBytes = 512L))
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc", sizeBytes = -1L))
        assertEquals(
            "Photo Desc • preview 40×30, 2 KB",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                hasMinithumbnail = true,
                previewWidth = 40,
                previewHeight = 30,
                previewSizeBytes = 2_048L,
            ),
        )
        assertEquals("with preview", InlinePhotoLabel.subtitle("", hasMinithumbnail = true, previewWidth = -1, previewSizeBytes = -1L))
        assertEquals(
            "1280×960 • 3 sizes • progressive (4 steps) • size type x",
            InlinePhotoLabel.subtitle("", 1280, 960, sizesCount = 3, sizeType = " x ", progressiveSizesCount = 4),
        )
        assertEquals("1280×960 • progressive", InlinePhotoLabel.subtitle("", width = 1280, height = 960, sizeType = "xx", progressiveSizesCount = 1))
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc", sizesCount = -1, sizeType = "1", progressiveSizesCount = -2))
        assertEquals("Photo Desc • downloading", InlinePhotoLabel.subtitle("Photo Desc", isDownloading = true))
        assertEquals(
            "Photo Desc • 128 KB • downloading 25%",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ),
        )
        assertEquals(
            "Photo Desc • 128 KB • downloading 99%",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 999_999L,
            ),
        )
        assertEquals("downloading", InlinePhotoLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L))
        assertEquals("128 KB • downloading", InlinePhotoLabel.subtitle("", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 0L))
        assertEquals("downloaded", InlinePhotoLabel.subtitle("", isDownloaded = true, isDownloading = true))
    }

    @Test
    fun `videoSubtitle folds duration dimensions stickers streaming and preview`() {
        assertEquals("Video Desc", InlineVideoLabel.subtitle("Video Desc"))
        assertEquals(
            "Video Desc • 1:30 • 1280×720 • with stickers • streamable • with preview",
            InlineVideoLabel.subtitle(
                "Video Desc",
                durationSeconds = 90,
                width = 1280,
                height = 720,
                hasStickers = true,
                supportsStreaming = true,
                hasPreview = true,
            ),
        )
        assertEquals("0:09", InlineVideoLabel.subtitle("", durationSeconds = 9))
        assertEquals("", InlineVideoLabel.subtitle("  ", durationSeconds = 0, width = 0, height = 720))
        assertEquals(
            "Clip • 0:30 • 640×360 • clip.mkv • video/x-matroska",
            InlineVideoLabel.subtitle(
                "Clip",
                durationSeconds = 30,
                width = 640,
                height = 360,
                fileName = " clip.mkv ",
                mimeType = " video/x-matroska ",
            ),
        )
        assertEquals("video/mp4", InlineVideoLabel.subtitle("", mimeType = "video/mp4"))
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", fileName = "Clip", mimeType = " "))
        assertEquals("Clip • 10.0 MB • streamable", InlineVideoLabel.subtitle("Clip", supportsStreaming = true, sizeBytes = 10_485_760L))
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", sizeBytes = 0L))
        assertEquals(
            "Clip • preview 160×160, webm, 8 KB",
            InlineVideoLabel.subtitle("Clip", hasPreview = true, previewWidth = 160, previewHeight = 160, previewSizeBytes = 8_192L, previewFormat = "webm"),
        )
        assertEquals("with preview", InlineVideoLabel.subtitle("", hasPreview = true, previewWidth = -1, previewSizeBytes = -1L))
        assertEquals("Clip • streamable • downloaded", InlineVideoLabel.subtitle("Clip", supportsStreaming = true, isDownloaded = true))
        assertEquals("Clip • downloading", InlineVideoLabel.subtitle("Clip", isDownloading = true))
        assertEquals(
            "Clip • 128 KB • downloading 25%",
            InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L),
        )
        assertEquals(
            "Clip • 128 KB • downloading 99%",
            InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L),
        )
        assertEquals("Clip • 128 KB • downloading", InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L))
        assertEquals("downloading", InlineVideoLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L))
        assertEquals("downloaded", InlineVideoLabel.subtitle("", isDownloaded = true, isDownloading = true))
        assertEquals(
            "Clip • preview 160×160, downloaded",
            InlineVideoLabel.subtitle("Clip", hasPreview = true, previewWidth = 160, previewHeight = 160, previewIsDownloaded = true),
        )
        assertEquals("preview downloading", InlineVideoLabel.subtitle("", hasPreview = true, previewIsDownloading = true))
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineVideoLabel.subtitle(
                "",
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ),
        )
        assertEquals("preview downloading", InlineVideoLabel.subtitle("", hasPreview = true, previewIsDownloading = true, previewDownloadedBytes = 2_048L))
        assertEquals("preview downloaded", InlineVideoLabel.subtitle("", hasPreview = true, previewIsDownloaded = true, previewIsDownloading = true))
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", previewIsDownloaded = true))
    }

    @Test
    fun `documentSubtitle folds file name mime type and preview presence`() {
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc"))
        assertEquals(
            "PDF doc • spec.pdf • application/pdf • with preview",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                fileName = "spec.pdf",
                mimeType = "application/pdf",
                hasPreview = true,
            ),
        )
        assertEquals("application/pdf", InlineDocumentLabel.subtitle("", mimeType = "application/pdf"))
        assertEquals("spec.pdf", InlineDocumentLabel.subtitle("spec.pdf", fileName = "spec.pdf"))
        assertEquals("", InlineDocumentLabel.subtitle("  ", fileName = " ", mimeType = " "))
        assertEquals(
            "PDF doc • spec.pdf • application/pdf • 2.5 MB • with preview",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                fileName = "spec.pdf",
                mimeType = "application/pdf",
                hasPreview = true,
                sizeBytes = 2_621_440L,
            ),
        )
        assertEquals("512 B", InlineDocumentLabel.subtitle("", sizeBytes = 512L))
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", sizeBytes = 0L))
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", sizeBytes = -1L))
        assertEquals(
            "PDF doc • preview 160×160, tgs, 8 KB",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "tgs",
            ),
        )
        assertEquals("with preview", InlineDocumentLabel.subtitle("", hasPreview = true, previewWidth = -1, previewSizeBytes = -1L))
        assertEquals("PDF doc • downloaded", InlineDocumentLabel.subtitle("PDF doc", isDownloaded = true))
        assertEquals("PDF doc • downloading", InlineDocumentLabel.subtitle("PDF doc", isDownloading = true))
        assertEquals(
            "PDF doc • 128 KB • downloading 25%",
            InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L),
        )
        assertEquals(
            "PDF doc • 128 KB • downloading 99%",
            InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L),
        )
        assertEquals("PDF doc • 128 KB • downloading", InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L))
        assertEquals("downloading", InlineDocumentLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L))
        assertEquals("downloaded", InlineDocumentLabel.subtitle("", isDownloaded = true, isDownloading = true))
        assertEquals(
            "PDF doc • preview 160×160, jpeg, 8 KB, downloaded",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "jpeg",
                previewIsDownloaded = true,
            ),
        )
        assertEquals("preview downloading", InlineDocumentLabel.subtitle("", hasPreview = true, previewIsDownloading = true))
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineDocumentLabel.subtitle(
                "",
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ),
        )
        assertEquals(
            "preview downloading",
            InlineDocumentLabel.subtitle("", hasPreview = true, previewIsDownloading = true, previewDownloadedBytes = 2_048L),
        )
        assertEquals("preview downloaded", InlineDocumentLabel.subtitle("", hasPreview = true, previewIsDownloaded = true, previewIsDownloading = true))
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", previewIsDownloaded = true))
    }

    @Test
    fun `audioSubtitle folds duration file name mime type and album cover`() {
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist"))
        assertEquals("2:05", InlineAudioLabel.subtitle("", durationSeconds = 125))
        assertEquals(
            "Artist • 2:05 • track.mp3 • audio/mpeg • 5.0 MB • with album cover",
            InlineAudioLabel.subtitle(
                "Artist",
                durationSeconds = 125,
                fileName = "track.mp3",
                mimeType = "audio/mpeg",
                hasAlbumCover = true,
                sizeBytes = 5_242_880L,
            ),
        )
        assertEquals("track.mp3", InlineAudioLabel.subtitle("track.mp3", fileName = "track.mp3"))
        assertEquals("", InlineAudioLabel.subtitle("  ", durationSeconds = 0, fileName = " ", mimeType = " "))
        assertEquals("", InlineAudioLabel.subtitle("", durationSeconds = -5))
        assertEquals("512 B", InlineAudioLabel.subtitle("", sizeBytes = 512L))
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", sizeBytes = 0L))
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", sizeBytes = -1L))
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
            ),
        )
        assertEquals("album cover 40×40", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = 40, coverHeight = 40))
        assertEquals("1 external cover", InlineAudioLabel.subtitle("", externalCoverCount = 1))
        assertEquals(
            "2 external covers • largest external cover 320×180, jpeg, 24 KB",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 2,
                externalCoverWidth = 320,
                externalCoverHeight = 180,
                externalCoverSizeBytes = 24_576L,
                externalCoverFormat = "jpeg",
            ),
        )
        assertEquals(
            "1 external cover • external cover 320×180",
            InlineAudioLabel.subtitle("", externalCoverCount = 1, externalCoverWidth = 320, externalCoverHeight = 180),
        )
        assertEquals(
            "2 external covers",
            InlineAudioLabel.subtitle("", externalCoverCount = 2, externalCoverWidth = -1, externalCoverSizeBytes = -1L, externalCoverFormat = "bmp"),
        )
        assertEquals("", InlineAudioLabel.subtitle("", externalCoverWidth = 320, externalCoverHeight = 180, externalCoverFormat = "jpeg"))
        assertEquals("with album cover", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = -1, coverSizeBytes = -1L))
        assertEquals("", InlineAudioLabel.subtitle("", coverWidth = 320, coverHeight = 320, externalCoverCount = -1))
        assertEquals("Artist • downloaded", InlineAudioLabel.subtitle("Artist", isDownloaded = true))
        assertEquals("Artist • downloading", InlineAudioLabel.subtitle("Artist", isDownloading = true))
        assertEquals(
            "Artist • 128 KB • downloading 25%",
            InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L),
        )
        assertEquals(
            "Artist • 128 KB • downloading 99%",
            InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L),
        )
        assertEquals("Artist • 128 KB • downloading", InlineAudioLabel.subtitle("Artist", isDownloading = true, sizeBytes = 131_072L))
        assertEquals("downloading", InlineAudioLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L))
        assertEquals("downloaded", InlineAudioLabel.subtitle("", isDownloaded = true, isDownloading = true))
        assertEquals(
            "album cover 320×320, downloaded",
            InlineAudioLabel.subtitle("", hasAlbumCover = true, coverWidth = 320, coverHeight = 320, coverIsDownloaded = true),
        )
        assertEquals("album cover downloading", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverIsDownloading = true))
        assertEquals("album cover downloaded", InlineAudioLabel.subtitle("", hasAlbumCover = true, coverIsDownloaded = true, coverIsDownloading = true))
        assertEquals("Artist", InlineAudioLabel.subtitle("Artist", coverIsDownloaded = true))
        assertEquals("1 external cover • external cover downloaded", InlineAudioLabel.subtitle("", externalCoverCount = 1, externalCoverIsDownloaded = true))
        assertEquals(
            "2 external covers • largest external cover 320×180, downloading",
            InlineAudioLabel.subtitle(
                "",
                externalCoverCount = 2,
                externalCoverWidth = 320,
                externalCoverHeight = 180,
                externalCoverIsDownloading = true,
            ),
        )
        assertEquals(
            "1 external cover • external cover downloaded",
            InlineAudioLabel.subtitle("", externalCoverCount = 1, externalCoverIsDownloaded = true, externalCoverIsDownloading = true),
        )
    }

    @Test
    fun `audioCoverSubtitle shows downloading progress percent`() {
        with(InlineAudioLabel) {
            assertEquals(
                "album cover 8 KB, downloading 25%" to "album cover downloading",
                subtitle("", hasAlbumCover = true, coverSizeBytes = 8_192L, coverIsDownloading = true, coverDownloadedBytes = 2_048L) to
                    subtitle("", hasAlbumCover = true, coverIsDownloading = true, coverDownloadedBytes = 2_048L),
            )
            assertEquals(
                "album cover downloaded",
                subtitle("", hasAlbumCover = true, coverIsDownloaded = true, coverIsDownloading = true, coverDownloadedBytes = 2_048L),
            )
            assertEquals(
                "1 external cover • external cover 8 KB, downloading 25%",
                subtitle("", externalCoverCount = 1, externalCoverSizeBytes = 8_192L, externalCoverIsDownloading = true, externalCoverDownloadedBytes = 2_048L),
            )
            assertEquals(
                "1 external cover • external cover downloading",
                subtitle("", externalCoverCount = 1, externalCoverIsDownloading = true, externalCoverDownloadedBytes = 2_048L),
            )
        }
    }

    @Test
    fun `stickerSubtitle folds dimensions size format kind and preview presence`() {
        assertEquals("Sticker", InlineStickerLabel.subtitle())
        assertEquals("512×512", InlineStickerLabel.subtitle(width = 512, height = 512))
        assertEquals(
            "512×512 • 128 KB • animated • custom emoji • with preview",
            InlineStickerLabel.subtitle(
                width = 512,
                height = 512,
                isAnimated = true,
                isCustomEmoji = true,
                hasThumbnail = true,
                sizeBytes = 131_072L,
            ),
        )
        assertEquals("video • mask", InlineStickerLabel.subtitle(isVideo = true, isMask = true))
        assertEquals("animated", InlineStickerLabel.subtitle(isAnimated = true, isVideo = true))
        with(InlineStickerLabel) { assertEquals("Sticker" to "Sticker", subtitle(width = 0, height = 512) to subtitle(width = -1, height = -1)) }
        with(InlineStickerLabel) { assertEquals("512 B" to "Sticker", subtitle(sizeBytes = 512L) to subtitle(sizeBytes = -1L)) }
        assertEquals(
            "preview 160×160, webp, 8 KB",
            InlineStickerLabel.subtitle(
                hasThumbnail = true,
                thumbnailWidth = 160,
                thumbnailHeight = 160,
                thumbnailSizeBytes = 8_192L,
                thumbnailFormat = "webp",
            ),
        )
        assertEquals("with preview", InlineStickerLabel.subtitle(hasThumbnail = true, thumbnailWidth = -1, thumbnailSizeBytes = -1L))
        assertEquals("Sticker", InlineStickerLabel.subtitle(thumbnailWidth = 160, thumbnailHeight = 160, thumbnailSizeBytes = 8_192L))
        assertEquals("with premium animation", InlineStickerLabel.subtitle(hasPremiumAnimation = true))
        assertEquals("premium animation 32 KB", InlineStickerLabel.subtitle(hasPremiumAnimation = true, premiumAnimationSizeBytes = 32_768L))
        assertEquals("Sticker", InlineStickerLabel.subtitle(premiumAnimationSizeBytes = 32_768L))
        with(InlineStickerLabel) {
            assertEquals(
                "premium animation 1 KB, downloaded",
                subtitle(hasPremiumAnimation = true, premiumAnimationSizeBytes = 1_024L, premiumAnimationIsDownloaded = true),
            )
            assertEquals(
                "premium animation 1 KB, downloading 25%",
                subtitle(
                    hasPremiumAnimation = true,
                    premiumAnimationSizeBytes = 1_024L,
                    premiumAnimationIsDownloading = true,
                    premiumAnimationDownloadedBytes = 256L,
                ),
            )
            assertEquals(
                "with premium animation, downloading" to "Sticker",
                subtitle(hasPremiumAnimation = true, premiumAnimationIsDownloading = true, premiumAnimationDownloadedBytes = 256L) to
                    subtitle(premiumAnimationIsDownloaded = true),
            )
        }
        assertEquals("custom emoji • repaints to text color", InlineStickerLabel.subtitle(isCustomEmoji = true, needsRepainting = true))
        assertEquals("custom emoji", InlineStickerLabel.subtitle(isCustomEmoji = true, hasPremiumAnimation = true))
        assertEquals("mask for eyes", InlineStickerLabel.subtitle(isMask = true, maskPoint = "Eyes"))
        assertEquals("mask", InlineStickerLabel.subtitle(isMask = true, maskPoint = "nose"))
        assertEquals(
            "mask for eyes • shift 0.25, -0.10 • scale 1.50×",
            InlineStickerLabel.subtitle(isMask = true, maskPoint = "eyes", maskXShift = 0.25, maskYShift = -0.1, maskScale = 1.5),
        )
        assertEquals("mask for eyes", InlineStickerLabel.subtitle(isMask = true, maskPoint = "eyes", maskScale = 1.0))
        assertEquals("mask", InlineStickerLabel.subtitle(isMask = true, maskXShift = Double.NaN, maskScale = -2.0))
        assertEquals("Sticker", InlineStickerLabel.subtitle(maskXShift = 0.25, maskScale = 1.5))
        assertEquals("Sticker", InlineStickerLabel.subtitle(maskPoint = "eyes", needsRepainting = true))
        assertEquals("in a sticker set • downloaded", InlineStickerLabel.subtitle(hasStickerSet = true, isDownloaded = true))
        assertEquals("downloading", InlineStickerLabel.subtitle(isDownloading = true))
        assertEquals(
            "128 KB • downloading 25%",
            InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L),
        )
        assertEquals(
            "128 KB • downloading 99%",
            InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L),
        )
        assertEquals("128 KB • downloading", InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L))
        assertEquals("downloading", InlineStickerLabel.subtitle(isDownloading = true, downloadedBytes = 32_768L))
        assertEquals(
            "128 KB • downloaded",
            InlineStickerLabel.subtitle(
                isDownloaded = true,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ),
        )
        assertEquals("downloaded", InlineStickerLabel.subtitle(isDownloaded = true, isDownloading = true))
        stickerPreviewAsserts()
    }

    private fun stickerPreviewAsserts() {
        assertEquals(
            "512×512 • in a sticker set • with preview",
            InlineStickerLabel.subtitle(width = 512, height = 512, hasStickerSet = true, hasThumbnail = true),
        )
        assertEquals(
            "preview 160×160, webp, 8 KB, downloaded",
            InlineStickerLabel.subtitle(
                hasThumbnail = true,
                thumbnailWidth = 160,
                thumbnailHeight = 160,
                thumbnailSizeBytes = 8_192L,
                thumbnailFormat = "webp",
                thumbnailIsDownloaded = true,
                thumbnailIsDownloading = true,
            ),
        )
        assertEquals("preview downloading", InlineStickerLabel.subtitle(hasThumbnail = true, thumbnailIsDownloading = true))
        with(InlineStickerLabel) {
            assertEquals(
                "preview 8 KB, downloading 25%" to "preview 8 KB, downloading 99%",
                subtitle(hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true, thumbnailDownloadedBytes = 2_048L) to
                    subtitle(hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true, thumbnailDownloadedBytes = 99_999L),
            )
            assertEquals(
                "preview 8 KB, downloading" to "preview downloading",
                subtitle(hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true) to
                    subtitle(hasThumbnail = true, thumbnailIsDownloading = true, thumbnailDownloadedBytes = 2_048L),
            )
            assertEquals(
                "preview 8 KB, downloaded",
                subtitle(
                    hasThumbnail = true,
                    thumbnailSizeBytes = 8_192L,
                    thumbnailIsDownloaded = true,
                    thumbnailIsDownloading = true,
                    thumbnailDownloadedBytes = 2_048L,
                ),
            )
        }
        assertEquals("Sticker", InlineStickerLabel.subtitle(thumbnailIsDownloaded = true))
    }

    @Test
    fun `voiceNoteSubtitle folds duration mime size waveform and transcript presence`() {
        assertEquals("", InlineVoiceNoteLabel.subtitle())
        assertEquals("0:09", InlineVoiceNoteLabel.subtitle(durationSeconds = 9))
        assertEquals(
            "0:09 • audio/ogg • 512 KB • with waveform (64 bytes) • with transcript • downloaded",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                mimeType = "audio/ogg",
                waveformBytes = 64,
                transcriptState = "complete",
                sizeBytes = 524_288L,
                isDownloaded = true,
            ),
        )
        assertEquals("audio/ogg", InlineVoiceNoteLabel.subtitle(mimeType = " audio/ogg "))
        assertEquals("", InlineVoiceNoteLabel.subtitle(durationSeconds = -5, mimeType = " ", sizeBytes = -1L))
        assertEquals("partial transcript", InlineVoiceNoteLabel.subtitle(transcriptState = "partial"))
        assertEquals("transcript pending", InlineVoiceNoteLabel.subtitle(transcriptState = "pending"))
        assertEquals("transcript failed", InlineVoiceNoteLabel.subtitle(transcriptState = "failed"))
        assertEquals("", InlineVoiceNoteLabel.subtitle(transcriptState = "unknown"))
        assertEquals("with waveform (1 byte)", InlineVoiceNoteLabel.subtitle(waveformBytes = 1))
        assertEquals("", InlineVoiceNoteLabel.subtitle(waveformBytes = -3))
        assertEquals("0:09 • downloading", InlineVoiceNoteLabel.subtitle(durationSeconds = 9, isDownloading = true))
        assertEquals(
            "0:09 • 128 KB • downloading 25%",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ),
        )
        assertEquals(
            "0:09 • 128 KB • downloading 99%",
            InlineVoiceNoteLabel.subtitle(
                durationSeconds = 9,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 999_999L,
            ),
        )
        assertEquals("downloading", InlineVoiceNoteLabel.subtitle(isDownloading = true, downloadedBytes = 32_768L))
        assertEquals(
            "128 KB • downloading",
            InlineVoiceNoteLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 0L),
        )
        assertEquals("downloaded", InlineVoiceNoteLabel.subtitle(isDownloaded = true, isDownloading = true))
    }

    @Test
    fun `animationSubtitle folds duration dimensions mime size stickers and preview presence`() {
        assertEquals("", InlineAnimationLabel.subtitle())
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = " cat.gif "))
        assertEquals("0:03", InlineAnimationLabel.subtitle(durationSeconds = 3, fileName = "cat.gif"))
        assertEquals(
            "0:03 • 480×270 • video/mp4 • 3.0 MB • with stickers • preview 160×160, mpeg4, 8 KB",
            InlineAnimationLabel.subtitle(
                durationSeconds = 3, width = 480, height = 270, mimeType = "video/mp4",
                hasStickers = true,
                hasPreview = true,
                fileName = "cat.gif",
                sizeBytes = 3_145_728L,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L, previewFormat = "mpeg4",
            ),
        )
        assertEquals("with preview", InlineAnimationLabel.subtitle(hasPreview = true, previewWidth = -1, previewSizeBytes = -1L))
        assertEquals("image/gif", InlineAnimationLabel.subtitle(mimeType = " image/gif "))
        assertEquals("", InlineAnimationLabel.subtitle(durationSeconds = -5, width = 0, height = 270, mimeType = " "))
        assertEquals("512 B • downloaded", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloaded = true))
        assertEquals("512 B • downloading", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloading = true))
        assertEquals(
            "1 KB • downloading 25%",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloading = true, downloadedBytes = 256L),
        )
        assertEquals(
            "1 KB • downloading 99%",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloading = true, downloadedBytes = 4096L),
        )
        assertEquals("downloading", InlineAnimationLabel.subtitle(isDownloading = true, downloadedBytes = 256L))
        assertEquals(
            "1 KB • downloaded",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloaded = true, downloadedBytes = 256L),
        )
        assertEquals("downloaded", InlineAnimationLabel.subtitle(isDownloaded = true, isDownloading = true))
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = 0L))
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = -1L))
        assertEquals(
            "preview 160×160, mpeg4, 8 KB, downloaded",
            InlineAnimationLabel.subtitle(
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "mpeg4",
                previewIsDownloaded = true,
            ),
        )
        assertEquals(
            "preview downloading",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloading = true),
        )
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineAnimationLabel.subtitle(
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ),
        )
        assertEquals(
            "preview downloading",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloading = true, previewDownloadedBytes = 2_048L),
        )
        assertEquals(
            "preview downloaded",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloaded = true, previewIsDownloading = true),
        )
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", previewIsDownloaded = true))
    }

    @Test
    fun `formatDuration formats positive seconds only`() {
        assertEquals("", InlineBotPolicy.formatDuration(0))
        assertEquals("", InlineBotPolicy.formatDuration(-5))
        assertEquals("0:09", InlineBotPolicy.formatDuration(9))
        assertEquals("2:05", InlineBotPolicy.formatDuration(125))
    }
}

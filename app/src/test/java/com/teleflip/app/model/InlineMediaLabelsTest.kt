// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineMediaLabelsTest {
    @Test
    fun `photoSubtitle folds dimensions size stickers and preview presence`() {
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc").resolveForTest())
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
            ).resolveForTest(),
        )
        assertEquals("1280×960", InlinePhotoLabel.subtitle("", width = 1280, height = 960).resolveForTest())
        assertEquals("", InlinePhotoLabel.subtitle("  ", width = 0, height = 960).resolveForTest())
        assertEquals("", InlinePhotoLabel.subtitle("", width = -1, height = -1).resolveForTest())
        assertEquals("512 B", InlinePhotoLabel.subtitle("", sizeBytes = 512L).resolveForTest())
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc", sizeBytes = -1L).resolveForTest())
        assertEquals(
            "Photo Desc • preview 40×30, 2 KB",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                hasMinithumbnail = true,
                previewWidth = 40,
                previewHeight = 30,
                previewSizeBytes = 2_048L,
            ).resolveForTest(),
        )
        assertEquals("with preview", InlinePhotoLabel.subtitle("", hasMinithumbnail = true, previewWidth = -1, previewSizeBytes = -1L).resolveForTest())
        assertEquals(
            "1280×960 • 3 sizes • progressive (4 steps) • size type x",
            InlinePhotoLabel.subtitle("", 1280, 960, sizesCount = 3, sizeType = " x ", progressiveSizesCount = 4).resolveForTest(),
        )
        assertEquals(
            "1280×960 • progressive",
            InlinePhotoLabel.subtitle(
                "",
                width = 1280,
                height = 960,
                sizeType = "xx",
                progressiveSizesCount = 1,
            ).resolveForTest(),
        )
        assertEquals("Photo Desc", InlinePhotoLabel.subtitle("Photo Desc", sizesCount = -1, sizeType = "1", progressiveSizesCount = -2).resolveForTest())
        assertEquals("Photo Desc • downloading", InlinePhotoLabel.subtitle("Photo Desc", isDownloading = true).resolveForTest())
        assertEquals(
            "Photo Desc • 128 KB • downloading 25%",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ).resolveForTest(),
        )
        assertEquals(
            "Photo Desc • 128 KB • downloading 99%",
            InlinePhotoLabel.subtitle(
                "Photo Desc",
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 999_999L,
            ).resolveForTest(),
        )
        assertEquals("downloading", InlinePhotoLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals("128 KB • downloading", InlinePhotoLabel.subtitle("", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 0L).resolveForTest())
        assertEquals("downloaded", InlinePhotoLabel.subtitle("", isDownloaded = true, isDownloading = true).resolveForTest())
    }

    @Test
    fun `videoSubtitle folds duration dimensions stickers streaming and preview`() {
        assertEquals("Video Desc", InlineVideoLabel.subtitle("Video Desc").resolveForTest())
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
            ).resolveForTest(),
        )
        assertEquals("0:09", InlineVideoLabel.subtitle("", durationSeconds = 9).resolveForTest())
        assertEquals("", InlineVideoLabel.subtitle("  ", durationSeconds = 0, width = 0, height = 720).resolveForTest())
        assertEquals(
            "Clip • 0:30 • 640×360 • clip.mkv • video/x-matroska",
            InlineVideoLabel.subtitle(
                "Clip",
                durationSeconds = 30,
                width = 640,
                height = 360,
                fileName = " clip.mkv ",
                mimeType = " video/x-matroska ",
            ).resolveForTest(),
        )
        assertEquals("video/mp4", InlineVideoLabel.subtitle("", mimeType = "video/mp4").resolveForTest())
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", fileName = "Clip", mimeType = " ").resolveForTest())
        assertEquals("Clip • 10.0 MB • streamable", InlineVideoLabel.subtitle("Clip", supportsStreaming = true, sizeBytes = 10_485_760L).resolveForTest())
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", sizeBytes = 0L).resolveForTest())
        assertEquals(
            "Clip • preview 160×160, webm, 8 KB",
            InlineVideoLabel.subtitle(
                "Clip",
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "webm",
            ).resolveForTest(),
        )
        assertEquals("with preview", InlineVideoLabel.subtitle("", hasPreview = true, previewWidth = -1, previewSizeBytes = -1L).resolveForTest())
        assertEquals("Clip • streamable • downloaded", InlineVideoLabel.subtitle("Clip", supportsStreaming = true, isDownloaded = true).resolveForTest())
        assertEquals("Clip • downloading", InlineVideoLabel.subtitle("Clip", isDownloading = true).resolveForTest())
        assertEquals(
            "Clip • 128 KB • downloading 25%",
            InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L).resolveForTest(),
        )
        assertEquals(
            "Clip • 128 KB • downloading 99%",
            InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L).resolveForTest(),
        )
        assertEquals("Clip • 128 KB • downloading", InlineVideoLabel.subtitle("Clip", isDownloading = true, sizeBytes = 131_072L).resolveForTest())
        assertEquals("downloading", InlineVideoLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals("downloaded", InlineVideoLabel.subtitle("", isDownloaded = true, isDownloading = true).resolveForTest())
        assertEquals(
            "Clip • preview 160×160, downloaded",
            InlineVideoLabel.subtitle("Clip", hasPreview = true, previewWidth = 160, previewHeight = 160, previewIsDownloaded = true).resolveForTest(),
        )
        assertEquals("preview downloading", InlineVideoLabel.subtitle("", hasPreview = true, previewIsDownloading = true).resolveForTest())
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineVideoLabel.subtitle(
                "",
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ).resolveForTest(),
        )
        assertEquals(
            "preview downloading",
            InlineVideoLabel.subtitle(
                "",
                hasPreview = true,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ).resolveForTest(),
        )
        assertEquals(
            "preview downloaded",
            InlineVideoLabel.subtitle(
                "",
                hasPreview = true,
                previewIsDownloaded = true,
                previewIsDownloading = true,
            ).resolveForTest(),
        )
        assertEquals("Clip", InlineVideoLabel.subtitle("Clip", previewIsDownloaded = true).resolveForTest())
    }

    @Test
    fun `documentSubtitle folds file name mime type and preview presence`() {
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc").resolveForTest())
        assertEquals(
            "PDF doc • spec.pdf • application/pdf • with preview",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                fileName = "spec.pdf",
                mimeType = "application/pdf",
                hasPreview = true,
            ).resolveForTest(),
        )
        assertEquals("application/pdf", InlineDocumentLabel.subtitle("", mimeType = "application/pdf").resolveForTest())
        assertEquals("spec.pdf", InlineDocumentLabel.subtitle("spec.pdf", fileName = "spec.pdf").resolveForTest())
        assertEquals("", InlineDocumentLabel.subtitle("  ", fileName = " ", mimeType = " ").resolveForTest())
        assertEquals(
            "PDF doc • spec.pdf • application/pdf • 2.5 MB • with preview",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                fileName = "spec.pdf",
                mimeType = "application/pdf",
                hasPreview = true,
                sizeBytes = 2_621_440L,
            ).resolveForTest(),
        )
        assertEquals("512 B", InlineDocumentLabel.subtitle("", sizeBytes = 512L).resolveForTest())
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", sizeBytes = 0L).resolveForTest())
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", sizeBytes = -1L).resolveForTest())
        assertEquals(
            "PDF doc • preview 160×160, tgs, 8 KB",
            InlineDocumentLabel.subtitle(
                "PDF doc",
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "tgs",
            ).resolveForTest(),
        )
        assertEquals("with preview", InlineDocumentLabel.subtitle("", hasPreview = true, previewWidth = -1, previewSizeBytes = -1L).resolveForTest())
        assertEquals("PDF doc • downloaded", InlineDocumentLabel.subtitle("PDF doc", isDownloaded = true).resolveForTest())
        assertEquals("PDF doc • downloading", InlineDocumentLabel.subtitle("PDF doc", isDownloading = true).resolveForTest())
        assertEquals(
            "PDF doc • 128 KB • downloading 25%",
            InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L).resolveForTest(),
        )
        assertEquals(
            "PDF doc • 128 KB • downloading 99%",
            InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L).resolveForTest(),
        )
        assertEquals("PDF doc • 128 KB • downloading", InlineDocumentLabel.subtitle("PDF doc", isDownloading = true, sizeBytes = 131_072L).resolveForTest())
        assertEquals("downloading", InlineDocumentLabel.subtitle("", isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals("downloaded", InlineDocumentLabel.subtitle("", isDownloaded = true, isDownloading = true).resolveForTest())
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
            ).resolveForTest(),
        )
        assertEquals("preview downloading", InlineDocumentLabel.subtitle("", hasPreview = true, previewIsDownloading = true).resolveForTest())
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineDocumentLabel.subtitle(
                "",
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ).resolveForTest(),
        )
        assertEquals(
            "preview downloading",
            InlineDocumentLabel.subtitle("", hasPreview = true, previewIsDownloading = true, previewDownloadedBytes = 2_048L).resolveForTest(),
        )
        assertEquals(
            "preview downloaded",
            InlineDocumentLabel.subtitle(
                "",
                hasPreview = true,
                previewIsDownloaded = true,
                previewIsDownloading = true,
            ).resolveForTest(),
        )
        assertEquals("PDF doc", InlineDocumentLabel.subtitle("PDF doc", previewIsDownloaded = true).resolveForTest())
    }

    @Test
    fun `audioCoverSubtitle shows downloading progress percent`() {
        with(InlineAudioLabel) {
            assertEquals(
                "album cover 8 KB, downloading 25%" to "album cover downloading",
                subtitle("", hasAlbumCover = true, coverSizeBytes = 8_192L, coverIsDownloading = true, coverDownloadedBytes = 2_048L).resolveForTest() to
                    subtitle("", hasAlbumCover = true, coverIsDownloading = true, coverDownloadedBytes = 2_048L).resolveForTest(),
            )
            assertEquals(
                "album cover downloaded",
                subtitle("", hasAlbumCover = true, coverIsDownloaded = true, coverIsDownloading = true, coverDownloadedBytes = 2_048L).resolveForTest(),
            )
            assertEquals(
                "1 external cover • external cover 8 KB, downloading 25%",
                subtitle(
                    "",
                    externalCoverCount = 1,
                    externalCoverSizeBytes = 8_192L,
                    externalCoverIsDownloading = true,
                    externalCoverDownloadedBytes = 2_048L,
                ).resolveForTest(),
            )
            assertEquals(
                "1 external cover • external cover downloading",
                subtitle("", externalCoverCount = 1, externalCoverIsDownloading = true, externalCoverDownloadedBytes = 2_048L).resolveForTest(),
            )
        }
    }

    @Test
    fun `stickerSubtitle folds dimensions size format kind and preview presence`() {
        assertEquals("Sticker", InlineStickerLabel.subtitle().resolveForTest())
        assertEquals("512×512", InlineStickerLabel.subtitle(width = 512, height = 512).resolveForTest())
        assertEquals(
            "512×512 • 128 KB • animated • custom emoji • with preview",
            InlineStickerLabel.subtitle(
                width = 512,
                height = 512,
                isAnimated = true,
                isCustomEmoji = true,
                hasThumbnail = true,
                sizeBytes = 131_072L,
            ).resolveForTest(),
        )
        assertEquals("video • mask", InlineStickerLabel.subtitle(isVideo = true, isMask = true).resolveForTest())
        assertEquals("animated", InlineStickerLabel.subtitle(isAnimated = true, isVideo = true).resolveForTest())
        with(InlineStickerLabel) {
            assertEquals(
                "Sticker" to "Sticker",
                subtitle(width = 0, height = 512).resolveForTest() to subtitle(width = -1, height = -1).resolveForTest(),
            )
        }
        with(InlineStickerLabel) {
            assertEquals(
                "512 B" to "Sticker",
                subtitle(sizeBytes = 512L).resolveForTest() to subtitle(sizeBytes = -1L).resolveForTest(),
            )
        }
        assertEquals(
            "preview 160×160, webp, 8 KB",
            InlineStickerLabel.subtitle(
                hasThumbnail = true,
                thumbnailWidth = 160,
                thumbnailHeight = 160,
                thumbnailSizeBytes = 8_192L,
                thumbnailFormat = "webp",
            ).resolveForTest(),
        )
        assertEquals("with preview", InlineStickerLabel.subtitle(hasThumbnail = true, thumbnailWidth = -1, thumbnailSizeBytes = -1L).resolveForTest())
        assertEquals("Sticker", InlineStickerLabel.subtitle(thumbnailWidth = 160, thumbnailHeight = 160, thumbnailSizeBytes = 8_192L).resolveForTest())
        assertEquals("with premium animation", InlineStickerLabel.subtitle(hasPremiumAnimation = true).resolveForTest())
        assertEquals("premium animation 32 KB", InlineStickerLabel.subtitle(hasPremiumAnimation = true, premiumAnimationSizeBytes = 32_768L).resolveForTest())
        assertEquals("Sticker", InlineStickerLabel.subtitle(premiumAnimationSizeBytes = 32_768L).resolveForTest())
        with(InlineStickerLabel) {
            assertEquals(
                "premium animation 1 KB, downloaded",
                subtitle(hasPremiumAnimation = true, premiumAnimationSizeBytes = 1_024L, premiumAnimationIsDownloaded = true).resolveForTest(),
            )
            assertEquals(
                "premium animation 1 KB, downloading 25%",
                subtitle(
                    hasPremiumAnimation = true,
                    premiumAnimationSizeBytes = 1_024L,
                    premiumAnimationIsDownloading = true,
                    premiumAnimationDownloadedBytes = 256L,
                ).resolveForTest(),
            )
            assertEquals(
                "with premium animation, downloading" to "Sticker",
                subtitle(hasPremiumAnimation = true, premiumAnimationIsDownloading = true, premiumAnimationDownloadedBytes = 256L).resolveForTest() to
                    subtitle(premiumAnimationIsDownloaded = true).resolveForTest(),
            )
        }
        assertEquals("custom emoji • repaints to text color", InlineStickerLabel.subtitle(isCustomEmoji = true, needsRepainting = true).resolveForTest())
        assertEquals("custom emoji", InlineStickerLabel.subtitle(isCustomEmoji = true, hasPremiumAnimation = true).resolveForTest())
        assertEquals("mask for eyes", InlineStickerLabel.subtitle(isMask = true, maskPoint = "Eyes").resolveForTest())
        assertEquals("mask", InlineStickerLabel.subtitle(isMask = true, maskPoint = "nose").resolveForTest())
        assertEquals(
            "mask for eyes • shift 0.25, -0.10 • scale 1.50×",
            InlineStickerLabel.subtitle(isMask = true, maskPoint = "eyes", maskXShift = 0.25, maskYShift = -0.1, maskScale = 1.5).resolveForTest(),
        )
        assertEquals("mask for eyes", InlineStickerLabel.subtitle(isMask = true, maskPoint = "eyes", maskScale = 1.0).resolveForTest())
        assertEquals("mask", InlineStickerLabel.subtitle(isMask = true, maskXShift = Double.NaN, maskScale = -2.0).resolveForTest())
        assertEquals("Sticker", InlineStickerLabel.subtitle(maskXShift = 0.25, maskScale = 1.5).resolveForTest())
        assertEquals("Sticker", InlineStickerLabel.subtitle(maskPoint = "eyes", needsRepainting = true).resolveForTest())
        assertEquals("in a sticker set • downloaded", InlineStickerLabel.subtitle(hasStickerSet = true, isDownloaded = true).resolveForTest())
        assertEquals("downloading", InlineStickerLabel.subtitle(isDownloading = true).resolveForTest())
        assertEquals(
            "128 KB • downloading 25%",
            InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 32_768L).resolveForTest(),
        )
        assertEquals(
            "128 KB • downloading 99%",
            InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L, downloadedBytes = 999_999L).resolveForTest(),
        )
        assertEquals("128 KB • downloading", InlineStickerLabel.subtitle(isDownloading = true, sizeBytes = 131_072L).resolveForTest())
        assertEquals("downloading", InlineStickerLabel.subtitle(isDownloading = true, downloadedBytes = 32_768L).resolveForTest())
        assertEquals(
            "128 KB • downloaded",
            InlineStickerLabel.subtitle(
                isDownloaded = true,
                isDownloading = true,
                sizeBytes = 131_072L,
                downloadedBytes = 32_768L,
            ).resolveForTest(),
        )
        assertEquals("downloaded", InlineStickerLabel.subtitle(isDownloaded = true, isDownloading = true).resolveForTest())
        stickerPreviewAsserts()
    }

    private fun stickerPreviewAsserts() {
        assertEquals(
            "512×512 • in a sticker set • with preview",
            InlineStickerLabel.subtitle(width = 512, height = 512, hasStickerSet = true, hasThumbnail = true).resolveForTest(),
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
            ).resolveForTest(),
        )
        assertEquals("preview downloading", InlineStickerLabel.subtitle(hasThumbnail = true, thumbnailIsDownloading = true).resolveForTest())
        with(InlineStickerLabel) {
            assertEquals(
                "preview 8 KB, downloading 25%" to "preview 8 KB, downloading 99%",
                subtitle(hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true, thumbnailDownloadedBytes = 2_048L).resolveForTest() to
                    subtitle(
                        hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true,
                        thumbnailDownloadedBytes = 99_999L,
                    ).resolveForTest(),
            )
            assertEquals(
                "preview 8 KB, downloading" to "preview downloading",
                subtitle(hasThumbnail = true, thumbnailSizeBytes = 8_192L, thumbnailIsDownloading = true).resolveForTest() to
                    subtitle(hasThumbnail = true, thumbnailIsDownloading = true, thumbnailDownloadedBytes = 2_048L).resolveForTest(),
            )
            assertEquals(
                "preview 8 KB, downloaded",
                subtitle(
                    hasThumbnail = true,
                    thumbnailSizeBytes = 8_192L,
                    thumbnailIsDownloaded = true,
                    thumbnailIsDownloading = true,
                    thumbnailDownloadedBytes = 2_048L,
                ).resolveForTest(),
            )
        }
        assertEquals("Sticker", InlineStickerLabel.subtitle(thumbnailIsDownloaded = true).resolveForTest())
    }

    @Test
    fun `animationSubtitle folds duration dimensions mime size stickers and preview presence`() {
        assertEquals("", InlineAnimationLabel.subtitle().resolveForTest())
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = " cat.gif ").resolveForTest())
        assertEquals("0:03", InlineAnimationLabel.subtitle(durationSeconds = 3, fileName = "cat.gif").resolveForTest())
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
            ).resolveForTest(),
        )
        assertEquals("with preview", InlineAnimationLabel.subtitle(hasPreview = true, previewWidth = -1, previewSizeBytes = -1L).resolveForTest())
        assertEquals("image/gif", InlineAnimationLabel.subtitle(mimeType = " image/gif ").resolveForTest())
        assertEquals("", InlineAnimationLabel.subtitle(durationSeconds = -5, width = 0, height = 270, mimeType = " ").resolveForTest())
        assertEquals("512 B • downloaded", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloaded = true).resolveForTest())
        assertEquals("512 B • downloading", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloading = true).resolveForTest())
        assertEquals(
            "1 KB • downloading 25%",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloading = true, downloadedBytes = 256L).resolveForTest(),
        )
        assertEquals(
            "1 KB • downloading 99%",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloading = true, downloadedBytes = 4096L).resolveForTest(),
        )
        assertEquals("downloading", InlineAnimationLabel.subtitle(isDownloading = true, downloadedBytes = 256L).resolveForTest())
        assertEquals(
            "1 KB • downloaded",
            InlineAnimationLabel.subtitle(sizeBytes = 1024L, isDownloaded = true, downloadedBytes = 256L).resolveForTest(),
        )
        assertEquals("downloaded", InlineAnimationLabel.subtitle(isDownloaded = true, isDownloading = true).resolveForTest())
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = 0L).resolveForTest())
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = -1L).resolveForTest())
        assertEquals(
            "preview 160×160, mpeg4, 8 KB, downloaded",
            InlineAnimationLabel.subtitle(
                hasPreview = true,
                previewWidth = 160,
                previewHeight = 160,
                previewSizeBytes = 8_192L,
                previewFormat = "mpeg4",
                previewIsDownloaded = true,
            ).resolveForTest(),
        )
        assertEquals(
            "preview downloading",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloading = true).resolveForTest(),
        )
        assertEquals(
            "preview 8 KB, downloading 25%",
            InlineAnimationLabel.subtitle(
                hasPreview = true,
                previewSizeBytes = 8_192L,
                previewIsDownloading = true,
                previewDownloadedBytes = 2_048L,
            ).resolveForTest(),
        )
        assertEquals(
            "preview downloading",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloading = true, previewDownloadedBytes = 2_048L).resolveForTest(),
        )
        assertEquals(
            "preview downloaded",
            InlineAnimationLabel.subtitle(hasPreview = true, previewIsDownloaded = true, previewIsDownloading = true).resolveForTest(),
        )
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", previewIsDownloaded = true).resolveForTest())
    }

    @Test
    fun `formatDuration formats positive seconds only`() {
        assertEquals("", InlineBotPolicy.formatDuration(0))
        assertEquals("", InlineBotPolicy.formatDuration(-5))
        assertEquals("0:09", InlineBotPolicy.formatDuration(9))
        assertEquals("2:05", InlineBotPolicy.formatDuration(125))
    }
}

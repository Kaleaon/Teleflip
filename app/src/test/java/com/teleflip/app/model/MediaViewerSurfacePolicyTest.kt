package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaViewerSurfacePolicyTest {
    private fun baseMessage(mediaType: MediaType): MessageModel =
        MessageModel(
            id = 1L,
            chatId = 100L,
            senderName = "Tester",
            text = "",
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
        )

    @Test
    fun animationGifUsesImageSurfaceWithLoopBadge() {
        val lower =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = "/cache/cat.gif"),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, lower.surface)
        assertFalse(lower.isVideo)
        assertTrue(lower.isLooping)
        assertEquals("🎞️ GIF Viewer", lower.title)
        assertEquals("LOOP", lower.defaultBadge)

        val upper =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = "/cache/pending"),
                resolvedFilePath = "/cache/CAT.GIF",
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, upper.surface)
        assertTrue(upper.isLooping)
        assertEquals("LOOP", upper.defaultBadge)
    }

    @Test
    fun animationNonGifAndUnresolvedUseVideoSurface() {
        val mp4 =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = "/cache/cat.mp4"),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, mp4.surface)
        assertTrue(mp4.isVideo)
        assertTrue(mp4.isLooping)
        assertEquals("🎞️ GIF Viewer", mp4.title)
        assertEquals("LOOP", mp4.defaultBadge)

        val webm =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = "/cache/cat.webm"),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, webm.surface)
        assertTrue(webm.isLooping)

        val unresolved =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = null, text = "funny.gif"),
                resolvedFilePath = null,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, unresolved.surface)
        assertTrue(unresolved.isLooping)
        assertEquals("LOOP", unresolved.defaultBadge)
    }

    @Test
    fun animationCodecFallbackSwitchesToImageSurface() {
        val fallback =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.ANIMATION).copy(mediaFilePath = "/cache/cat.mp4"),
                resolvedFilePath = "/cache/cat.mp4",
                codecFallbackToImage = true,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, fallback.surface)
        assertFalse(fallback.isVideo)
        assertTrue(fallback.isLooping)
        assertEquals("🎞️ GIF Viewer", fallback.title)
        assertEquals("GIF ▶", fallback.defaultBadge)
    }

    @Test
    fun documentKindsResolveAppropriateSurface() {
        val docVideo =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "video/mp4",
                        mediaFilePath = "/cache/clip.mp4",
                    ),
                documentKind = DocumentMediaPolicy.Kind.VIDEO,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, docVideo.surface)
        assertFalse(docVideo.isLooping)
        assertEquals("📹 Video Player", docVideo.title)
        assertNull(docVideo.defaultBadge)

        val docGifFile =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/gif",
                        mediaFilePath = "/cache/anim.gif",
                    ),
                documentKind = DocumentMediaPolicy.Kind.GIF,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, docGifFile.surface)
        assertTrue(docGifFile.isLooping)
        assertEquals("🎞️ GIF Viewer", docGifFile.title)
        assertEquals("LOOP", docGifFile.defaultBadge)

        val docGifMp4 =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/gif",
                        mediaFilePath = "/cache/anim.mp4",
                    ),
                documentKind = DocumentMediaPolicy.Kind.GIF,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, docGifMp4.surface)
        assertTrue(docGifMp4.isLooping)
        assertEquals("🎞️ GIF Viewer", docGifMp4.title)
        assertEquals("LOOP", docGifMp4.defaultBadge)

        val docGifUnresolvedFilename =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/gif",
                        mediaFilePath = null,
                        text = "dance.gif",
                    ),
                documentKind = DocumentMediaPolicy.Kind.GIF,
                resolvedFilePath = null,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, docGifUnresolvedFilename.surface)
        assertTrue(docGifUnresolvedFilename.isLooping)

        val docGifUnresolvedNoExt =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/gif",
                        mediaFilePath = null,
                        text = "",
                    ),
                documentKind = DocumentMediaPolicy.Kind.GIF,
                resolvedFilePath = null,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, docGifUnresolvedNoExt.surface)
        assertTrue(docGifUnresolvedNoExt.isLooping)

        val docGifFallback =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/gif",
                        mediaFilePath = "/cache/anim.webm",
                    ),
                documentKind = DocumentMediaPolicy.Kind.GIF,
                resolvedFilePath = "/cache/anim.webm",
                codecFallbackToImage = true,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, docGifFallback.surface)
        assertTrue(docGifFallback.isLooping)
        assertEquals("GIF ▶", docGifFallback.defaultBadge)

        val docImage =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.DOCUMENT).copy(
                        mediaMimeType = "image/png",
                        mediaFilePath = "/cache/pic.png",
                    ),
                documentKind = DocumentMediaPolicy.Kind.IMAGE,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, docImage.surface)
        assertFalse(docImage.isLooping)
        assertEquals("📷 Photo Viewer", docImage.title)
        assertNull(docImage.defaultBadge)
    }

    @Test
    fun stickersPreserveWebmAndStaticBehavior() {
        val webm =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.STICKER).copy(stickerFormat = "webm", stickerEmoji = "🔥"),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, webm.surface)
        assertTrue(webm.isLooping)
        assertEquals("🎨 🔥 Viewer", webm.title)
        assertNull(webm.defaultBadge)

        val webmFallback =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.STICKER).copy(stickerFormat = "webm", stickerEmoji = "🔥"),
                codecFallbackToImage = true,
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, webmFallback.surface)
        assertTrue(webmFallback.isLooping)
        assertEquals("GIF ▶", webmFallback.defaultBadge)

        val staticSticker =
            MediaViewerSurfacePolicy.resolve(
                message = baseMessage(MediaType.STICKER).copy(stickerFormat = "webp", stickerEmoji = ""),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, staticSticker.surface)
        assertFalse(staticSticker.isLooping)
        assertEquals("🎨 Sticker Viewer", staticSticker.title)
        assertNull(staticSticker.defaultBadge)
    }

    @Test
    fun paidMediaAndStandardPhotoVideoPreserveBehavior() {
        val locked =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.PAID_MEDIA).copy(
                        mediaMimeType = "video/mp4",
                        isPaidMediaLocked = true,
                        starCount = 50L,
                    ),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, locked.surface)
        assertFalse(locked.isLooping)
        assertEquals("🔒 Locked Media (⭐ 50 Stars)", locked.title)
        assertNull(locked.defaultBadge)

        val unlockedVideo =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.PAID_MEDIA).copy(
                        mediaMimeType = "video/mp4",
                        isPaidMediaLocked = false,
                    ),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, unlockedVideo.surface)
        assertFalse(unlockedVideo.isLooping)
        assertEquals("🔓 Unlocked Paid Media", unlockedVideo.title)

        val unlockedPhoto =
            MediaViewerSurfacePolicy.resolve(
                message =
                    baseMessage(MediaType.PAID_MEDIA).copy(
                        mediaMimeType = "image/jpeg",
                        isPaidMediaLocked = false,
                    ),
            )
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, unlockedPhoto.surface)
        assertFalse(unlockedPhoto.isLooping)
        assertEquals("🔓 Unlocked Paid Media", unlockedPhoto.title)

        val photo = MediaViewerSurfacePolicy.resolve(baseMessage(MediaType.PHOTO))
        assertEquals(MediaViewerSurfacePolicy.Surface.IMAGE_VIEW, photo.surface)
        assertEquals("📷 Photo Viewer", photo.title)

        val video = MediaViewerSurfacePolicy.resolve(baseMessage(MediaType.VIDEO))
        assertEquals(MediaViewerSurfacePolicy.Surface.VIDEO_VIEW, video.surface)
        assertEquals("📹 Video Player", video.title)
    }
}

package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineBotPolicyTest {
    @Test
    fun `parseComposePrefix requires valid username followed by space`() {
        assertNull(InlineBotPolicy.parseComposePrefix("hello world"))
        assertNull(InlineBotPolicy.parseComposePrefix("@gif"))
        assertNull(InlineBotPolicy.parseComposePrefix("@a query"))
        assertNull(InlineBotPolicy.parseComposePrefix("@123 query"))
        assertNull(InlineBotPolicy.parseComposePrefix("mention @gif cat"))

        assertEquals(ParsedInlineQuery(username = "gif", query = ""), InlineBotPolicy.parseComposePrefix("@gif "))
        assertEquals(ParsedInlineQuery(username = "wiki", query = "kotlin coroutines"), InlineBotPolicy.parseComposePrefix("@wiki kotlin coroutines"))
    }

    @Test
    fun `normalizeUsername and formatSwitchInlineDraft normalize prefixes`() {
        assertEquals("wikibot", InlineBotPolicy.normalizeUsername(" @WikiBot "))
        assertEquals("@vid ", InlineBotPolicy.formatSwitchInlineDraft("@vid", ""))
        assertEquals("@vid cats", InlineBotPolicy.formatSwitchInlineDraft("vid", "  cats"))
    }

    @Test
    fun `switchInlineTargetMatches respects chat types and excludes secret chats`() {
        assertTrue(
            InlineBotPolicy.switchInlineTargetMatches(
                allowUserChats = true,
                allowBotChats = false,
                allowGroupChats = false,
                allowChannelChats = false,
                chatType = ChatType.DIRECT,
                isSecretChat = false,
            ),
        )
        assertFalse(
            InlineBotPolicy.switchInlineTargetMatches(
                allowUserChats = true,
                allowBotChats = true,
                allowGroupChats = true,
                allowChannelChats = true,
                chatType = ChatType.DIRECT,
                isSecretChat = true,
            ),
        )
        assertTrue(
            InlineBotPolicy.switchInlineTargetMatches(
                allowUserChats = false,
                allowBotChats = true,
                allowGroupChats = false,
                allowChannelChats = false,
                chatType = ChatType.BOT,
                isSecretChat = false,
            ),
        )
        assertTrue(
            InlineBotPolicy.switchInlineTargetMatches(
                allowUserChats = false,
                allowBotChats = false,
                allowGroupChats = true,
                allowChannelChats = false,
                chatType = ChatType.GROUP,
                isSecretChat = false,
            ),
        )
        assertTrue(
            InlineBotPolicy.switchInlineTargetMatches(
                allowUserChats = false,
                allowBotChats = false,
                allowGroupChats = false,
                allowChannelChats = true,
                chatType = ChatType.CHANNEL,
                isSecretChat = false,
            ),
        )
    }

    @Test
    fun `drawerMaxHeightPx caps height for 240x320 and 320x533 flip phone screens`() {
        val smallScreenHeight = InlineBotPolicy.drawerMaxHeightPx(screenHeightPx = 320, density = 1f)
        assertTrue("Expected >= 72px on 240x320, got $smallScreenHeight", smallScreenHeight >= 72)
        assertTrue("Expected <= 100px on 240x320, got $smallScreenHeight", smallScreenHeight <= 100)

        val largeScreenHeight = InlineBotPolicy.drawerMaxHeightPx(screenHeightPx = 800, density = 1.5f)
        assertTrue("Expected <= 222px (148dp) on 320x533, got $largeScreenHeight", largeScreenHeight <= 222)
        assertTrue("Expected >= 108px (72dp) on 320x533, got $largeScreenHeight", largeScreenHeight >= 108)
    }

    @Test
    fun `gameSubtitle folds text short name and artwork presence`() {
        assertEquals("Play chess", InlineBotPolicy.gameSubtitle("Chess", "Play chess"))
        assertEquals("", InlineBotPolicy.gameSubtitle("Chess", ""))
        assertEquals(
            "Play chess • Beat the bot • chess_game • with photo and animation",
            InlineBotPolicy.gameSubtitle(
                title = "Chess",
                description = "Play chess",
                text = "Beat the bot",
                shortName = "chess_game",
                hasPhoto = true,
                hasAnimation = true,
            ),
        )
        assertEquals("chess_game • with photo", InlineBotPolicy.gameSubtitle("Chess", "", shortName = "chess_game", hasPhoto = true))
        assertEquals("Chess • with animation", InlineBotPolicy.gameSubtitle("Chess", "Chess", text = "Chess", shortName = "chess", hasAnimation = true))
        assertEquals(
            "Play chess • photo 800×600, 120 KB • animation 320×240, 0:03, 1.0 MB",
            InlineBotPolicy.gameSubtitle(
                title = "Chess",
                description = "Play chess",
                hasPhoto = true,
                hasAnimation = true,
                photoWidth = 800, photoHeight = 600,
                photoSizeBytes = 122_880L,
                animationWidth = 320, animationHeight = 240,
                animationDurationSeconds = 3,
                animationSizeBytes = 1_048_576L,
            ),
        )
        assertEquals(
            "photo with stickers • animation with stickers",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                hasAnimation = true,
                photoHasStickers = true,
                animationHasStickers = true,
            ),
        )
        assertEquals(
            "with photo • animation 320×240",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                hasAnimation = true,
                animationWidth = 320,
                animationHeight = 240,
            ),
        )
        assertEquals(
            "animation 320×240, 0:03, image/gif, 1.0 MB, with stickers",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationWidth = 320,
                animationHeight = 240,
                animationDurationSeconds = 3,
                animationSizeBytes = 1_048_576L,
                animationHasStickers = true,
                animationMimeType = " image/gif ",
                animationFileName = "chess.gif",
            ),
        )
        assertEquals("animation chess.gif", InlineBotPolicy.gameSubtitle("Chess", "", hasAnimation = true, animationFileName = " chess.gif "))
        assertEquals("with animation", InlineBotPolicy.gameSubtitle("Chess", "", hasAnimation = true, animationMimeType = " ", animationFileName = " "))
        assertEquals("Beat the bot • 1 text entity", InlineBotPolicy.gameSubtitle("Chess", "", text = "Beat the bot", textEntitiesCount = 1))
        assertEquals("Beat the bot • 3 text entities", InlineBotPolicy.gameSubtitle("Chess", "", text = "Beat the bot", textEntitiesCount = 3))
        assertEquals("Beat the bot", InlineBotPolicy.gameSubtitle("Chess", "", text = "Beat the bot", textEntitiesCount = 0))
        assertEquals("Beat the bot", InlineBotPolicy.gameSubtitle("Chess", "", text = "Beat the bot", textEntitiesCount = -2))
        assertEquals("", InlineBotPolicy.gameSubtitle("Chess", "", text = " ", textEntitiesCount = 2))
    }

    @Test
    fun `gameSubtitle folds artwork preview presence`() {
        assertEquals(
            "photo 800×600, with stickers, preview 40×30, 2 KB • " +
                "animation 320×240, preview mpeg4",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                hasAnimation = true,
                photoWidth = 800,
                photoHeight = 600,
                photoHasStickers = true,
                photoHasPreview = true,
                photoPreviewWidth = 40,
                photoPreviewHeight = 30,
                photoPreviewSizeBytes = 2_048L,
                animationWidth = 320,
                animationHeight = 240,
                animationHasPreview = true, animationPreviewFormat = "mpeg4",
            ),
        )
        assertEquals("photo size type x, with preview", InlineBotPolicy.gameSubtitle("Chess", "", hasPhoto = true, photoHasPreview = true, photoSizeType = "x"))
        assertEquals(
            "photo 800×600, 3 sizes, progressive (4 steps)",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                photoWidth = 800,
                photoHeight = 600,
                photoSizesCount = 3,
                photoHasProgressiveSizes = true,
                photoProgressiveSizesCount = 4,
            ),
        )
        assertEquals("photo 800×600", InlineBotPolicy.gameSubtitle("Chess", "", hasPhoto = true, photoWidth = 800, photoHeight = 600, photoSizesCount = 1))
    }

    @Test
    fun `articleSubtitle folds url and thumbnail presence`() {
        assertEquals("Desc", InlineBotPolicy.articleSubtitle("Desc"))
        assertEquals("https://example.com", InlineBotPolicy.articleSubtitle("", url = "https://example.com"))
        assertEquals("Desc • https://example.com • with thumbnail", InlineBotPolicy.articleSubtitle("Desc", url = "https://example.com", hasThumbnail = true))
        assertEquals("Desc • with thumbnail", InlineBotPolicy.articleSubtitle("Desc", url = "Desc", hasThumbnail = true))
        assertEquals(
            "Desc • thumbnail 320×180, jpeg, 24 KB",
            InlineBotPolicy.articleSubtitle(
                "Desc",
                hasThumbnail = true,
                thumbnailWidth = 320,
                thumbnailHeight = 180,
                thumbnailSizeBytes = 24_576L,
                thumbnailFormat = " JPEG ",
            ),
        )
        assertEquals(
            "Desc • thumbnail 24 KB",
            InlineBotPolicy.articleSubtitle("Desc", hasThumbnail = true, thumbnailSizeBytes = 24_576L, thumbnailFormat = "bmp"),
        )
        assertEquals("", InlineBotPolicy.articleSubtitle("", url = ""))
    }

    @Test
    fun `venueSubtitle folds provider type and thumbnail presence`() {
        assertEquals("123 Main St", InlineBotPolicy.venueSubtitle("123 Main St"))
        assertEquals(
            "123 Main St • foursquare • cafe • with thumbnail",
            InlineBotPolicy.venueSubtitle("123 Main St", provider = "foursquare", venueType = "cafe", hasThumbnail = true),
        )
        assertEquals("Cafe • with thumbnail", InlineBotPolicy.venueSubtitle("", provider = "Cafe", venueType = "cafe", hasThumbnail = true))
        assertEquals("", InlineBotPolicy.venueSubtitle("", provider = "", venueType = ""))
        assertEquals(
            "123 Main St • thumbnail 320×180, png, 24 KB",
            InlineBotPolicy.venueSubtitle(
                "123 Main St",
                hasThumbnail = true,
                thumbnailWidth = 320,
                thumbnailHeight = 180,
                thumbnailSizeBytes = 24_576L,
                thumbnailFormat = "png",
            ),
        )
        assertEquals(
            "123 Main St • 37.7749, -122.4194 • ±25 m • foursquare • cafe • with thumbnail",
            InlineBotPolicy.venueSubtitle(
                "123 Main St",
                provider = "foursquare",
                venueType = "cafe",
                hasThumbnail = true,
                coordinates = "37.7749, -122.4194",
                accuracyMeters = 25.0,
            ),
        )
        assertEquals(
            "37.7749, -122.4194",
            InlineBotPolicy.venueSubtitle("37.7749, -122.4194", coordinates = "37.7749, -122.4194", accuracyMeters = Double.NaN),
        )
        assertEquals("123 Main St • foursquare • listed place", InlineBotPolicy.venueSubtitle("123 Main St", provider = "foursquare", hasVenueId = true))
        assertEquals("listed place", InlineBotPolicy.venueSubtitle("", hasVenueId = true))
        assertEquals("123 Main St", InlineBotPolicy.venueSubtitle("123 Main St", hasVenueId = false))
    }

    @Test
    fun `locationSubtitle folds accuracy and thumbnail presence`() {
        assertEquals("37.7749, -122.4194", InlineBotPolicy.locationSubtitle("37.7749, -122.4194"))
        assertEquals(
            "37.7749, -122.4194 • ±25 m • with thumbnail",
            InlineBotPolicy.locationSubtitle("37.7749, -122.4194", accuracyMeters = 25.0, hasThumbnail = true),
        )
        assertEquals("±1.5 km", InlineBotPolicy.locationSubtitle("", accuracyMeters = 1500.0))
        assertEquals("with thumbnail", InlineBotPolicy.locationSubtitle("", accuracyMeters = Double.NaN, hasThumbnail = true))
        assertEquals(
            "37.7749, -122.4194 • thumbnail 160×160, webp, 8 KB",
            InlineBotPolicy.locationSubtitle(
                "37.7749, -122.4194",
                hasThumbnail = true,
                thumbnailWidth = 160,
                thumbnailHeight = 160,
                thumbnailSizeBytes = 8_192L,
                thumbnailFormat = "webp",
            ),
        )
        assertEquals("", InlineBotPolicy.locationSubtitle("", accuracyMeters = 0.0))
    }

    @Test
    fun `contactSubtitle folds telegram vcard and thumbnail presence`() {
        assertEquals("+15551234", InlineContactLabel.subtitle("+15551234"))
        assertEquals(
            "+15551234 • on Telegram • with vCard • with thumbnail",
            InlineContactLabel.subtitle(
                "+15551234",
                hasTelegramAccount = true,
                hasVcard = true,
                hasThumbnail = true,
            ),
        )
        assertEquals("on Telegram", InlineContactLabel.subtitle("", hasTelegramAccount = true))
        assertEquals(
            "+15551234 • thumbnail 160×160, gif, 8 KB",
            InlineContactLabel.subtitle(
                "+15551234",
                hasThumbnail = true,
                thumbnailWidth = 160,
                thumbnailHeight = 160,
                thumbnailSizeBytes = 8_192L,
                thumbnailFormat = "gif",
            ),
        )
        assertEquals("", InlineContactLabel.subtitle("  "))
    }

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
        assertEquals("downloaded", InlineVideoLabel.subtitle("", isDownloaded = true, isDownloading = true))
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
        assertEquals("downloaded", InlineDocumentLabel.subtitle("", isDownloaded = true, isDownloading = true))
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
        assertEquals("downloaded", InlineAudioLabel.subtitle("", isDownloaded = true, isDownloading = true))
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
        assertEquals("downloaded", InlineStickerLabel.subtitle(isDownloaded = true, isDownloading = true))
        assertEquals(
            "512×512 • in a sticker set • with preview",
            InlineStickerLabel.subtitle(width = 512, height = 512, hasStickerSet = true, hasThumbnail = true),
        )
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
                hasStickers = true, hasPreview = true,
                fileName = "cat.gif", sizeBytes = 3_145_728L,
                previewWidth = 160, previewHeight = 160,
                previewSizeBytes = 8_192L, previewFormat = "mpeg4",
            ),
        )
        assertEquals("with preview", InlineAnimationLabel.subtitle(hasPreview = true, previewWidth = -1, previewSizeBytes = -1L))
        assertEquals("image/gif", InlineAnimationLabel.subtitle(mimeType = " image/gif "))
        assertEquals("", InlineAnimationLabel.subtitle(durationSeconds = -5, width = 0, height = 270, mimeType = " "))
        assertEquals("512 B • downloaded", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloaded = true))
        assertEquals("512 B • downloading", InlineAnimationLabel.subtitle(sizeBytes = 512L, isDownloading = true))
        assertEquals("downloaded", InlineAnimationLabel.subtitle(isDownloaded = true, isDownloading = true))
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = 0L))
        assertEquals("cat.gif", InlineAnimationLabel.subtitle(fileName = "cat.gif", sizeBytes = -1L))
    }

    @Test
    fun `formatDuration formats positive seconds only`() {
        assertEquals("", InlineBotPolicy.formatDuration(0))
        assertEquals("", InlineBotPolicy.formatDuration(-5))
        assertEquals("0:09", InlineBotPolicy.formatDuration(9))
        assertEquals("2:05", InlineBotPolicy.formatDuration(125))
    }
}

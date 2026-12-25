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
                photoWidth = 800,
                photoHeight = 600,
                photoSizeBytes = 122_880L,
                animationWidth = 320,
                animationHeight = 240,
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
            "animation preview mpeg4, downloaded",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationHasPreview = true,
                animationPreviewFormat = "mpeg4",
                animationPreviewIsDownloaded = true,
            ),
        )
        assertEquals(
            "animation preview downloading",
            InlineBotPolicy.gameSubtitle("Chess", "", hasAnimation = true, animationHasPreview = true, animationPreviewIsDownloading = true),
        )
        assertEquals(
            "animation preview downloaded",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationHasPreview = true,
                animationPreviewIsDownloaded = true,
                animationPreviewIsDownloading = true,
            ),
        )
        assertEquals(
            "with animation",
            InlineBotPolicy.gameSubtitle("Chess", "", hasAnimation = true, animationPreviewIsDownloaded = true),
        )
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
        assertEquals(
            "photo downloaded • animation downloading",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                hasAnimation = true,
                photoIsDownloaded = true,
                animationIsDownloading = true,
            ),
        )
        assertEquals(
            "photo downloaded",
            InlineBotPolicy.gameSubtitle("Chess", "", hasPhoto = true, photoIsDownloaded = true, photoIsDownloading = true),
        )
        assertEquals(
            "animation downloaded",
            InlineBotPolicy.gameSubtitle("Chess", "", hasAnimation = true, animationIsDownloaded = true, animationIsDownloading = true),
        )
    }

    @Test
    fun `gameSubtitle folds artwork downloading progress`() {
        assertEquals(
            "photo 128 KB, downloading 25% • animation 256 KB, downloading 99%",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasPhoto = true,
                hasAnimation = true,
                photoSizeBytes = 131_072L,
                photoIsDownloading = true,
                photoDownloadedBytes = 32_768L,
                animationSizeBytes = 262_144L,
                animationIsDownloading = true,
                animationDownloadedBytes = 262_144L,
            ),
        )
        assertEquals(
            "photo downloading",
            InlineBotPolicy.gameSubtitle("Chess", "", hasPhoto = true, photoIsDownloading = true, photoDownloadedBytes = 32_768L),
        )
        assertEquals(
            "animation 256 KB, downloading",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationSizeBytes = 262_144L,
                animationIsDownloading = true,
                animationDownloadedBytes = 0L,
            ),
        )
        assertEquals(
            "animation preview 8 KB, downloading 25%",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationHasPreview = true,
                animationPreviewSizeBytes = 8_192L,
                animationPreviewIsDownloading = true,
                animationPreviewDownloadedBytes = 2_048L,
            ),
        )
        assertEquals(
            "animation preview downloading",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationHasPreview = true,
                animationPreviewIsDownloading = true,
                animationPreviewDownloadedBytes = 2_048L,
            ),
        )
        assertEquals(
            "animation preview 8 KB, downloaded",
            InlineBotPolicy.gameSubtitle(
                "Chess",
                "",
                hasAnimation = true,
                animationHasPreview = true,
                animationPreviewSizeBytes = 8_192L,
                animationPreviewIsDownloaded = true,
                animationPreviewIsDownloading = true,
                animationPreviewDownloadedBytes = 2_048L,
            ),
        )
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
        assertEquals(
            "Desc • thumbnail downloaded",
            InlineBotPolicy.articleSubtitle("Desc", hasThumbnail = true, thumbnailIsDownloaded = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "Desc • thumbnail 320×180, downloading",
            InlineBotPolicy.articleSubtitle("Desc", hasThumbnail = true, thumbnailWidth = 320, thumbnailHeight = 180, thumbnailIsDownloading = true),
        )
        assertEquals(
            "Desc • thumbnail 24 KB, downloading 50%",
            InlineBotPolicy.articleSubtitle(
                "Desc",
                hasThumbnail = true,
                thumbnailSizeBytes = 24_576L,
                thumbnailIsDownloading = true,
                thumbnailDownloadedBytes = 12_288L,
            ),
        )
        assertEquals(
            "Desc • thumbnail 24 KB, downloading 99%",
            InlineBotPolicy.articleSubtitle(
                "Desc",
                hasThumbnail = true,
                thumbnailSizeBytes = 24_576L,
                thumbnailIsDownloading = true,
                thumbnailDownloadedBytes = 24_576L,
            ),
        )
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
            InlineBotPolicy.venueSubtitle(
                "37.7749, -122.4194",
                coordinates = "37.7749, -122.4194",
                accuracyMeters = Double.NaN,
            ),
        )
        assertEquals("123 Main St • foursquare • listed place", InlineBotPolicy.venueSubtitle("123 Main St", provider = "foursquare", hasVenueId = true))
        assertEquals("listed place", InlineBotPolicy.venueSubtitle("", hasVenueId = true))
        assertEquals("123 Main St", InlineBotPolicy.venueSubtitle("123 Main St", hasVenueId = false))
        assertEquals(
            "123 Main St • thumbnail downloaded",
            InlineBotPolicy.venueSubtitle("123 Main St", hasThumbnail = true, thumbnailIsDownloaded = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "123 Main St • thumbnail downloading",
            InlineBotPolicy.venueSubtitle("123 Main St", hasThumbnail = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "123 Main St • thumbnail 24 KB, downloading 25%",
            InlineBotPolicy.venueSubtitle(
                "123 Main St",
                hasThumbnail = true,
                thumbnailSizeBytes = 24_576L,
                thumbnailIsDownloading = true,
                thumbnailDownloadedBytes = 6_144L,
            ),
        )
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
        assertEquals(
            "37.7749, -122.4194 • thumbnail downloaded",
            InlineBotPolicy.locationSubtitle("37.7749, -122.4194", hasThumbnail = true, thumbnailIsDownloaded = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "37.7749, -122.4194 • thumbnail downloading",
            InlineBotPolicy.locationSubtitle("37.7749, -122.4194", hasThumbnail = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "37.7749, -122.4194 • thumbnail 8 KB, downloading 50%",
            InlineBotPolicy.locationSubtitle(
                "37.7749, -122.4194",
                hasThumbnail = true,
                thumbnailSizeBytes = 8_192L,
                thumbnailIsDownloading = true,
                thumbnailDownloadedBytes = 4_096L,
            ),
        )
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
        assertEquals(
            "+15551234 • thumbnail downloaded",
            InlineContactLabel.subtitle("+15551234", hasThumbnail = true, thumbnailIsDownloaded = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "+15551234 • thumbnail downloading",
            InlineContactLabel.subtitle("+15551234", hasThumbnail = true, thumbnailIsDownloading = true),
        )
        assertEquals(
            "+15551234 • thumbnail 8 KB, downloading 75%",
            InlineContactLabel.subtitle(
                "+15551234",
                hasThumbnail = true,
                thumbnailSizeBytes = 8_192L,
                thumbnailIsDownloading = true,
                thumbnailDownloadedBytes = 6_144L,
            ),
        )
    }
}

package com.teleflip.app.telegram

import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.resolveForTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineBotEngineTest {
    @Test
    fun `resolves inline bot once and caches user id across queries`() {
        var searchCalls = 0
        var getUserCalls = 0
        val receivedOffsets = mutableListOf<String>()

        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.SearchPublicChat -> {
                            searchCalls++
                            cb(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(42L) })
                        }
                        is TdApi.GetUser -> {
                            getUserCalls++
                            cb(
                                TdApi.User().apply {
                                    id = 42L
                                    type = TdApi.UserTypeBot().apply { isInline = true }
                                },
                            )
                        }
                        is TdApi.GetInlineQueryResults -> {
                            receivedOffsets.add(req.offset)
                            cb(
                                TdApi.InlineQueryResults(
                                    9001L,
                                    TdApi.InlineQueryResultsButton(
                                        "Configure @wiki",
                                        TdApi.InlineQueryResultsButtonTypeStartBot("setup_1"),
                                    ),
                                    arrayOf(
                                        TdApi.InlineQueryResultArticle(
                                            "art1",
                                            "https://en.wikipedia.org/wiki/Kotlin",
                                            "Kotlin",
                                            "Programming language",
                                            null,
                                        ),
                                    ),
                                    "page_2",
                                ),
                            )
                        }
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )

        var firstOutcome: InlineQueryOutcome? = null
        engine.queryInlineBot("wiki", chatId = 100L, query = "kotlin", offset = "") { firstOutcome = it }
        var secondOutcome: InlineQueryOutcome? = null
        engine.queryInlineBot("WIKI", chatId = 100L, query = "kotlin", offset = "page_2") { secondOutcome = it }

        assertEquals(1, searchCalls)
        assertEquals(1, getUserCalls)
        assertEquals(listOf("", "page_2"), receivedOffsets)

        val page = (firstOutcome as InlineQueryOutcome.Success).page
        assertEquals(42L, page.botUserId)
        assertEquals(9001L, page.queryId)
        assertEquals("page_2", page.nextOffset)
        assertEquals("Configure @wiki", page.switchPm?.text)
        assertEquals("setup_1", page.switchPm?.parameter)
        assertEquals(1, page.items.size)
        assertEquals("Kotlin", page.items[0].title)
        assertEquals(InlineBotResultType.ARTICLE, page.items[0].type)
        assertTrue(secondOutcome is InlineQueryOutcome.Success)
    }

    @Test
    fun `web app results button surfaces as webAppUrl not switch pm`() {
        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.SearchPublicChat -> cb(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(42L) })
                        is TdApi.GetUser ->
                            cb(TdApi.User().apply { type = TdApi.UserTypeBot().apply { isInline = true } })
                        is TdApi.GetInlineQueryResults ->
                            cb(
                                TdApi.InlineQueryResults(
                                    9002L,
                                    TdApi.InlineQueryResultsButton(
                                        "Open shop",
                                        TdApi.InlineQueryResultsButtonTypeWebApp("https://shop.example/app"),
                                    ),
                                    emptyArray(),
                                    "",
                                ),
                            )
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )
        var outcome: InlineQueryOutcome? = null
        engine.queryInlineBot("shopbot", chatId = 100L, query = "") { outcome = it }
        val page = (outcome as InlineQueryOutcome.Success).page
        assertEquals("Open shop", page.switchPm?.text)
        assertEquals("https://shop.example/app", page.switchPm?.webAppUrl)
        assertEquals("", page.switchPm?.parameter)
    }

    @Test
    fun `non-inline username fails quietly with NotInlineBot`() {
        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.SearchPublicChat -> cb(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(77L) })
                        is TdApi.GetUser ->
                            cb(
                                TdApi.User().apply {
                                    id = 77L
                                    type = TdApi.UserTypeRegular()
                                },
                            )
                        else -> cb(TdApi.Error(400, "Should not query inline results"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )

        var outcome: InlineQueryOutcome? = null
        engine.queryInlineBot("regular_user", chatId = 10L, query = "hello") { outcome = it }
        assertEquals(InlineQueryOutcome.NotInlineBot, outcome)
    }

    @Test
    fun `explicit TDLib errors propagate as InlineQueryOutcome Error`() {
        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.SearchPublicChat -> cb(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(55L) })
                        is TdApi.GetUser ->
                            cb(
                                TdApi.User().apply {
                                    id = 55L
                                    type = TdApi.UserTypeBot().apply { isInline = true }
                                },
                            )
                        is TdApi.GetInlineQueryResults -> cb(TdApi.Error(504, "BOT_RESPONSE_TIMEOUT"))
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )

        var outcome: InlineQueryOutcome? = null
        engine.queryInlineBot("slowbot", chatId = 10L, query = "test") { outcome = it }
        assertEquals(InlineQueryOutcome.Error("BOT_RESPONSE_TIMEOUT"), outcome)
    }

    @Test
    fun `maps all supported inline query result subtypes into unified list`() {
        val downloadedIds = mutableListOf<Int>()
        val engine = InlineBotEngine(send = { _, _ -> }, requestFileDownload = { id, _ -> downloadedIds.add(id) })

        val animFile = TdApi.File(303, 1024L, 3_145_728L, TdApi.LocalFile().apply { isDownloadingCompleted = false }, null)
        val audioFile = TdApi.File(0, 1024L, 5_242_880L, null, null)
        val photoFile = TdApi.File(0, 1024L, 2_097_152L, null, null)
        val stickerFile = TdApi.File(0, 1024L, 131_072L, null, null)
        val thumb320 = TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 180, TdApi.File(0, 1024L, 24_576L, null, null))
        val thumb160 = TdApi.Thumbnail(TdApi.ThumbnailFormatWebp(), 160, 160, TdApi.File(0, 1024L, 8_192L, null, null))
        val covers = arrayOf(thumb320, thumb160)
        val audio = TdApi.Audio(125, "Track", "Artist", "track.mp3", "audio/mpeg", TdApi.Minithumbnail(40, 40, null), thumb160, covers, audioFile)
        val rawResults =
            listOf<TdApi.InlineQueryResult>(
                TdApi.InlineQueryResultArticle("1", "https://example.com", "Article Title", "Desc", thumb320),
                TdApi.InlineQueryResultPhoto(
                    "2",
                    TdApi.Photo(true, TdApi.Minithumbnail(40, 30, ByteArray(2_048)), photoSizes(photoFile)),
                    "Photo Title",
                    "Photo Desc",
                ),
                TdApi.InlineQueryResultAnimation("3", TdApi.Animation(4, 0, 0, "cat.mp4", null, false, null, thumb160, animFile), "Cat GIF"),
                TdApi.InlineQueryResultVideo(
                    "4",
                    TdApi.Video(
                        90, 1280, 720, "clip.mp4", "video/mp4", true, true,
                        TdApi.Minithumbnail(40, 40, null), thumb160, TdApi.File(0, 1024L, 10_485_760L, null, null),
                    ),
                    "Video Title",
                    "Video Desc",
                ),
                TdApi.InlineQueryResultDocument(
                    "5",
                    TdApi.Document("spec.pdf", "application/pdf", TdApi.Minithumbnail(), thumb160, TdApi.File(0, 1024L, 2_621_440L, null, null)),
                    "Spec",
                    "PDF doc",
                ),
                TdApi.InlineQueryResultAudio("6", audio),
                TdApi.InlineQueryResultVoiceNote("7", TdApi.VoiceNote(12, null, "audio/ogg", null, TdApi.File(0, 1024L, 524_288L, null, null)), "Memo"),
                TdApi.InlineQueryResultSticker("8", TdApi.Sticker(0L, 0L, 512, 512, "🔥", null, null, thumb160, stickerFile)),
                TdApi.InlineQueryResultContact("9", TdApi.Contact("+15551234", "Jane", "Doe", "BEGIN:VCARD", 99L), thumb160),
                TdApi.InlineQueryResultLocation("10", TdApi.Location(37.7749, -122.4194, 25.0), "SF", thumb160),
                TdApi.InlineQueryResultVenue(
                    "11",
                    TdApi.Venue().apply {
                        title = "Cafe"
                        address = "123 Main St"
                        provider = "foursquare"
                        type = "cafe"
                    },
                    thumb320,
                ),
                TdApi.InlineQueryResultGame(
                    "12",
                    TdApi.Game().apply {
                        title = "Chess"
                        description = "Play chess"
                        text = TdApi.FormattedText("Beat the bot", arrayOf(TdApi.TextEntity(0, 4, null), TdApi.TextEntity(5, 3, null)))
                        shortName = "chess_game"
                        photo = TdApi.Photo(true, TdApi.Minithumbnail(40, 30, ByteArray(2_048)), gamePhotoSizes())
                        animation = TdApi.Animation(3, 320, 240, "chess.gif", "image/gif", true, null, thumb160, gameAnimFile())
                    },
                ),
            )

        val mapped = rawResults.mapNotNull { engine.mapResult(it, queryId = 500L) }
        assertEquals(12, mapped.size)
        assertEquals(
            listOf(
                InlineBotResultType.ARTICLE, InlineBotResultType.PHOTO, InlineBotResultType.ANIMATION, InlineBotResultType.VIDEO,
                InlineBotResultType.DOCUMENT, InlineBotResultType.AUDIO, InlineBotResultType.VOICE_NOTE, InlineBotResultType.STICKER,
                InlineBotResultType.CONTACT, InlineBotResultType.LOCATION, InlineBotResultType.VENUE, InlineBotResultType.GAME,
            ),
            mapped.map { it.type },
        )
        assertEquals(listOf(303), downloadedIds)
        assertMappedSubtitles(mapped)
    }

    private fun assertMappedSubtitles(mapped: List<com.teleflip.app.model.InlineBotResult>) {
        assertEquals("Desc • https://example.com • thumbnail 320×180, jpeg, 24 KB", mapped[0].subtitle.resolveForTest())
        assertEquals(
            "Photo Desc • 1280×960 • 2.0 MB • 3 sizes • progressive (2 steps) • size type x • with stickers • preview 40×30, 2 KB",
            mapped[1].subtitle.resolveForTest(),
        )
        assertEquals("Cat GIF" to "0:04 • 3.0 MB • preview 160×160, webp, 8 KB", mapped[2].title to mapped[2].subtitle.resolveForTest())
        assertEquals(
            "Video Desc • 1:30 • 1280×720 • clip.mp4 • video/mp4 • 10.0 MB • with stickers • streamable • preview 160×160, webp, 8 KB",
            mapped[3].subtitle.resolveForTest(),
        )
        val audioRow =
            "Track" to "Artist • 2:05 • track.mp3 • audio/mpeg • 5.0 MB • album cover 160×160, webp, 8 KB • " +
                "2 external covers • largest external cover 320×180, jpeg, 24 KB"
        assertEquals(audioRow, mapped[5].title to mapped[5].subtitle.resolveForTest())
        assertEquals(
            "Spec" to "PDF doc • spec.pdf • application/pdf • 2.5 MB • preview 160×160, webp, 8 KB",
            mapped[4].title to mapped[4].subtitle.resolveForTest(),
        )
        assertEquals("Memo" to "0:12 • audio/ogg • 512 KB", mapped[6].title to mapped[6].subtitle.resolveForTest())
        assertEquals("🔥" to "512×512 • 128 KB • preview 160×160, webp, 8 KB", mapped[7].title to mapped[7].subtitle.resolveForTest())
        assertEquals(
            "Jane Doe" to "+15551234 • on Telegram • with vCard • thumbnail 160×160, webp, 8 KB",
            mapped[8].title to mapped[8].subtitle.resolveForTest(),
        )
        assertEquals("37.7749, -122.4194 • ±25 m • thumbnail 160×160, webp, 8 KB", mapped[9].subtitle.resolveForTest())
        assertEquals("Cafe" to "123 Main St • foursquare • cafe • thumbnail 320×180, jpeg, 24 KB", mapped[10].title to mapped[10].subtitle.resolveForTest())
        val gameRow =
            "Chess" to "Play chess • Beat the bot • 2 text entities • chess_game • photo 800×600, 120 KB, 2 sizes, progressive (2 steps), size type x, " +
                "with stickers, preview 40×30, 2 KB • animation 320×240, 0:03, image/gif, 1.0 MB, with stickers, preview 160×160, webp, 8 KB"
        assertEquals(gameRow, mapped[11].title to mapped[11].subtitle.resolveForTest())
    }

    @Test
    fun `minithumbnail-only previews keep their inline data size`() {
        val engine = InlineBotEngine(send = { _, _ -> }, requestFileDownload = { _, _ -> })
        val mini = TdApi.Minithumbnail(40, 30, ByteArray(2_048))
        val rows =
            listOf<TdApi.InlineQueryResult>(
                TdApi.InlineQueryResultVideo("v", TdApi.Video(9, 0, 0, null, null, false, false, mini, null, null), "V", null),
                TdApi.InlineQueryResultDocument("d", TdApi.Document("a.pdf", null, mini, null, null), "D", null),
                TdApi.InlineQueryResultAnimation("a", TdApi.Animation(2, 0, 0, null, null, false, mini, null, null), "A"),
                TdApi.InlineQueryResultAudio("u", TdApi.Audio(30, "T", null, null, null, mini, null, null, null)),
            )
        val subtitles = rows.mapNotNull { engine.mapResult(it, queryId = 1L)?.subtitle?.resolveForTest() }
        assertEquals(
            listOf(
                "0:09 • preview 40×30, 2 KB",
                "a.pdf • preview 40×30, 2 KB",
                "0:02 • preview 40×30, 2 KB",
                "0:30 • album cover 40×30, 2 KB",
            ),
            subtitles,
        )
    }

    @Test
    fun `resolveBotUsername caches username and openSwitchPmChat sends start parameter`() {
        var sentStartParam: String? = null
        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.GetUser ->
                            cb(
                                TdApi.User().apply {
                                    id = 88L
                                    usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("vid") }
                                    type = TdApi.UserTypeBot().apply { isInline = true }
                                },
                            )
                        is TdApi.CreatePrivateChat -> cb(TdApi.Chat().apply { id = 880L })
                        is TdApi.SendBotStartMessage -> {
                            sentStartParam = req.parameter
                            cb(TdApi.Message())
                        }
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )

        var resolved: Result<String>? = null
        engine.resolveBotUsername(88L) { resolved = it }
        assertEquals("vid", resolved?.getOrNull())

        var chatResult: Result<TdApi.Chat>? = null
        engine.openSwitchPmChat(88L, "auth_token") { chatResult = it }
        assertNotNull(chatResult?.getOrNull())
        assertEquals("auth_token", sentStartParam)
    }

    @Test
    fun `clearCache evicts cached bots and re-resolves cleanly on next lookup`() {
        var searchCalls = 0
        var getUserCalls = 0
        val engine =
            InlineBotEngine(
                send = { req, cb ->
                    when (req) {
                        is TdApi.SearchPublicChat -> {
                            searchCalls++
                            cb(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(42L) })
                        }
                        is TdApi.GetUser -> {
                            getUserCalls++
                            cb(
                                TdApi.User().apply {
                                    id = 42L
                                    usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("wiki") }
                                    type = TdApi.UserTypeBot().apply { isInline = true }
                                },
                            )
                        }
                        is TdApi.GetInlineQueryResults -> {
                            cb(TdApi.InlineQueryResults(1L, null, emptyArray(), ""))
                        }
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
                requestFileDownload = { _, _ -> },
            )

        var firstOutcome: InlineQueryOutcome? = null
        engine.queryInlineBot("wiki", chatId = 10L, query = "a") { firstOutcome = it }
        assertTrue(firstOutcome is InlineQueryOutcome.Success)
        assertEquals(1, searchCalls)
        assertEquals(1, getUserCalls)

        engine.clearCache()

        var secondOutcome: InlineQueryOutcome? = null
        engine.queryInlineBot("wiki", chatId = 10L, query = "b") { secondOutcome = it }
        assertTrue(secondOutcome is InlineQueryOutcome.Success)
        assertEquals(2, searchCalls)
        assertEquals(2, getUserCalls)

        engine.clearCache()

        var usernameResult: Result<String>? = null
        engine.resolveBotUsername(42L) { usernameResult = it }
        assertEquals("wiki", usernameResult?.getOrNull())
        assertEquals(3, getUserCalls)
    }

    @Test
    fun `sticker full type detail reaches the subtitle`() {
        val engine = InlineBotEngine(send = { _, _ -> }, requestFileDownload = { _, _ -> })

        fun sticker(fullType: TdApi.StickerFullType): TdApi.InlineQueryResultSticker =
            TdApi.InlineQueryResultSticker(
                "s",
                TdApi.Sticker().apply {
                    emoji = "x"
                    this.fullType = fullType
                },
            )
        val premium =
            TdApi.StickerFullTypeRegular(TdApi.File().apply { expectedSize = 32_768L })
        assertEquals("premium animation 32 KB", engine.mapResult(sticker(premium), 1L)?.subtitle.resolveForTest())
        val repainting = TdApi.StickerFullTypeCustomEmoji(7L, true)
        assertEquals(
            "custom emoji • repaints to text color",
            engine.mapResult(sticker(repainting), 1L)?.subtitle.resolveForTest(),
        )
        val mask =
            TdApi.StickerFullTypeMask(TdApi.MaskPosition(TdApi.MaskPointEyes(), 0.0, 0.0, 1.0))
        assertEquals("mask for eyes", engine.mapResult(sticker(mask), 1L)?.subtitle.resolveForTest())
        val inSet =
            TdApi.InlineQueryResultSticker(
                "s",
                TdApi.Sticker().apply {
                    emoji = "x"
                    setId = 987_654L
                },
            )
        assertEquals("in a sticker set", engine.mapResult(inSet, 1L)?.subtitle.resolveForTest())
    }

    @Test
    fun `voice note speech recognition state reaches the subtitle`() {
        val engine = InlineBotEngine(send = { _, _ -> }, requestFileDownload = { _, _ -> })

        fun voice(speech: TdApi.SpeechRecognitionResult?): TdApi.InlineQueryResultVoiceNote =
            TdApi.InlineQueryResultVoiceNote(
                "v",
                TdApi.VoiceNote().apply { speechRecognitionResult = speech },
                "Memo",
            )
        assertEquals("", engine.mapResult(voice(null), 1L)?.subtitle.resolveForTest())
        assertEquals(
            "with transcript",
            engine.mapResult(voice(TdApi.SpeechRecognitionResultText("hello")), 1L)?.subtitle.resolveForTest(),
        )
        assertEquals(
            "partial transcript",
            engine.mapResult(voice(TdApi.SpeechRecognitionResultPending("hel")), 1L)?.subtitle.resolveForTest(),
        )
        assertEquals(
            "transcript pending",
            engine.mapResult(voice(TdApi.SpeechRecognitionResultPending("")), 1L)?.subtitle.resolveForTest(),
        )
        assertEquals(
            "transcript failed",
            engine.mapResult(
                voice(TdApi.SpeechRecognitionResultError(TdApi.Error(400, "nope"))),
                1L,
            )?.subtitle.resolveForTest(),
        )
    }

    private fun gamePhotoSizes(): Array<TdApi.PhotoSize> =
        arrayOf(
            TdApi.PhotoSize("s", TdApi.File(0, 1024L, 30_720L, null, null), 320, 240, null),
            TdApi.PhotoSize("x", TdApi.File(0, 1024L, 122_880L, null, null), 800, 600, intArrayOf(10_240, 61_440)),
        )

    private fun photoSizes(file: TdApi.File): Array<TdApi.PhotoSize> =
        arrayOf(
            TdApi.PhotoSize("s", file, 320, 240, null),
            TdApi.PhotoSize("m", file, 800, 600, null),
            TdApi.PhotoSize("x", file, 1280, 960, intArrayOf(10_240, 524_288)),
        )

    private fun gameAnimFile(): TdApi.File = TdApi.File(0, 1024L, 1_048_576L, null, null)
}

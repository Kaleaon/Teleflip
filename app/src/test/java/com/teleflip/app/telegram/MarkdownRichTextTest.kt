package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.MessageFormatting
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.File

class MarkdownRichTextTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
    }

    @Test
    fun parseFormattedTextReturnsPlainWhenClientUninitialized() {
        val manager = TelegramManager(mockContext)
        val parsed = manager.parseFormattedText("*bold* and ||spoiler||")
        assertEquals("*bold* and ||spoiler||", parsed.text)
        assertEquals(0, parsed.entities.size)
    }

    @Test
    fun parseFormattedTextUsesMarkdownV2AndReturnsNestedEntities() {
        val manager = TelegramManager(mockContext)
        var capturedRequest: TdApi.ParseTextEntities? = null
        val expected =
            TdApi.FormattedText(
                "👋 bold italic spoiler link",
                arrayOf(
                    TdApi.TextEntity(3, 11, TdApi.TextEntityTypeBold()),
                    TdApi.TextEntity(8, 6, TdApi.TextEntityTypeItalic()),
                    TdApi.TextEntity(15, 7, TdApi.TextEntityTypeSpoiler()),
                    TdApi.TextEntity(23, 4, TdApi.TextEntityTypeTextUrl("https://example.com")),
                ),
            )
        manager.textEntityParserForTesting = { req ->
            capturedRequest = req
            expected
        }

        val input = "👋 *bold _italic_* ||spoiler|| [link](https://example.com)"
        val parsed = manager.parseFormattedText(input)

        assertNotNull(capturedRequest)
        assertEquals(input, capturedRequest!!.text)
        val mode = capturedRequest!!.parseMode as TdApi.TextParseModeMarkdown
        assertEquals(2, mode.version)
        assertEquals(expected.text, parsed.text)
        assertEquals(4, parsed.entities.size)
        assertTrue(parsed.entities[0].type is TdApi.TextEntityTypeBold)
        assertTrue(parsed.entities[1].type is TdApi.TextEntityTypeItalic)
        assertTrue(parsed.entities[2].type is TdApi.TextEntityTypeSpoiler)
        assertTrue(parsed.entities[3].type is TdApi.TextEntityTypeTextUrl)
    }

    @Test
    fun parseFormattedTextFallsBackToPlainTextOnErrorOrException() {
        val manager = TelegramManager(mockContext)
        val literalPunctuation = "my_file_name * 2 = 4"

        manager.textEntityParserForTesting = { TdApi.Error(400, "Can't parse entities") }
        val fromError = manager.parseFormattedText(literalPunctuation)
        assertEquals(literalPunctuation, fromError.text)
        assertEquals(0, fromError.entities.size)

        manager.textEntityParserForTesting = { throw IllegalStateException("unbalanced delimiter") }
        val fromException = manager.parseFormattedText(literalPunctuation)
        assertEquals(literalPunctuation, fromException.text)
        assertEquals(0, fromException.entities.size)
    }

    @Test
    fun sendMessageEditAndDraftRouteThroughParser() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)
        val parsedSample =
            TdApi.FormattedText(
                "hello secret link",
                arrayOf(
                    TdApi.TextEntity(0, 5, TdApi.TextEntityTypeBold()),
                    TdApi.TextEntity(6, 6, TdApi.TextEntityTypeSpoiler()),
                    TdApi.TextEntity(13, 4, TdApi.TextEntityTypeTextUrl("https://example.com")),
                ),
            )
        manager.textEntityParserForTesting = { parsedSample }

        val futureSec = (System.currentTimeMillis() / 1000).toInt() + 600
        manager.sendMessage(
            chatId = 10L,
            text = "*hello* ||secret|| [link](https://example.com)",
            disableNotification = true,
            schedulingState = TdApi.MessageSchedulingStateSendAtDate(futureSec, 0),
        )
        manager.editMessageText(chatId = 10L, messageId = 100L, newText = "*hello* ||secret|| [link](https://example.com)")
        manager.editMessageCaption(chatId = 10L, messageId = 101L, newCaption = "*hello* ||secret|| [link](https://example.com)")
        manager.saveChatDraft(chatId = 10L, draftText = "*hello* ||secret|| [link](https://example.com)")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        val sendText = (sendReq.inputMessageContent as TdApi.InputMessageText).text
        assertEquals("hello secret link", sendText.text)
        assertEquals(3, sendText.entities.size)
        assertTrue(sendReq.options.disableNotification)
        assertEquals(futureSec, (sendReq.options.schedulingState as TdApi.MessageSchedulingStateSendAtDate).sendDate)

        val editTextReq = captor.allValues.filterIsInstance<TdApi.EditMessageText>().first()
        val editedText = (editTextReq.inputMessageContent as TdApi.InputMessageText).text
        assertEquals("hello secret link", editedText.text)
        assertEquals(3, editedText.entities.size)

        val editCaptionReq = captor.allValues.filterIsInstance<TdApi.EditMessageCaption>().first()
        assertEquals("hello secret link", editCaptionReq.caption.text)
        assertEquals(3, editCaptionReq.caption.entities.size)

        val draftReq =
            captor.allValues
                .filterIsInstance<TdApi.SetChatDraftMessage>()
                .last { it.draftMessage != null }
        val draftContent = draftReq.draftMessage.content as TdApi.DraftMessageContentText
        assertEquals("hello secret link", draftContent.text.text)
        assertEquals(3, draftContent.text.entities.size)
    }

    @Test
    fun mediaCaptionSendersRouteThroughParser() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)
        val parsedCaption =
            TdApi.FormattedText(
                "styled caption",
                arrayOf(TdApi.TextEntity(0, 6, TdApi.TextEntityTypeBold())),
            )
        manager.textEntityParserForTesting = { parsedCaption }

        manager.sendPhoto(chatId = 1L, filePath = "/tmp/p.jpg", caption = "*styled* caption")
        manager.sendDocument(chatId = 1L, filePath = "/tmp/d.pdf", caption = "*styled* caption")
        manager.sendSavedAnimation(chatId = 1L, animFileId = 7, caption = "*styled* caption")
        manager.sendVideo(chatId = 1L, filePath = "/tmp/v.mp4", caption = "*styled* caption")
        manager.sendAnimation(chatId = 1L, filePath = "/tmp/a.gif", caption = "*styled* caption")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendMessages = captor.allValues.filterIsInstance<TdApi.SendMessage>()
        assertEquals(5, sendMessages.size)

        val photoCaption = (sendMessages[0].inputMessageContent as TdApi.InputMessagePhoto).caption
        val docCaption = (sendMessages[1].inputMessageContent as TdApi.InputMessageDocument).caption
        val savedAnimCaption = (sendMessages[2].inputMessageContent as TdApi.InputMessageAnimation).caption
        val videoCaption = (sendMessages[3].inputMessageContent as TdApi.InputMessageVideo).caption
        val animCaption = (sendMessages[4].inputMessageContent as TdApi.InputMessageAnimation).caption

        listOf(photoCaption, docCaption, savedAnimCaption, videoCaption, animCaption).forEach { caption ->
            assertEquals("styled caption", caption.text)
            assertEquals(1, caption.entities.size)
            assertTrue(caption.entities[0].type is TdApi.TextEntityTypeBold)
        }
    }

    @Test
    fun telegramFeaturesRoutesEditCaptionReplyToThreadAndSendAlbumThroughParser() {
        val requests = mutableListOf<TdApi.Function<*>>()
        val parsed =
            TdApi.FormattedText(
                "bold caption",
                arrayOf(TdApi.TextEntity(0, 4, TdApi.TextEntityTypeBold())),
            )
        val features =
            TelegramFeatures(
                send = { req, done ->
                    requests.add(req)
                    done(if (req is TdApi.SendMessageAlbum) TdApi.Messages() else TdApi.Message())
                },
                parseFormattedText = { text ->
                    if (text.isEmpty()) TdApi.FormattedText("", emptyArray()) else parsed
                },
            )

        features.editCaption(1L, 2L, "*bold* caption") { assertTrue(it.isSuccess) }
        val threadInfo =
            TdApi.MessageThreadInfo().apply {
                chatId = 3L
                messageThreadId = 4L
            }
        features.replyToThread(threadInfo, 5L, "*bold* caption") { assertTrue(it.isSuccess) }

        val tempPhoto = File.createTempFile("teleflip-album", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            features.sendAlbum(6L, listOf(tempPhoto.path, tempPhoto.path), "*bold* caption", 0L) {
                assertTrue(it.isSuccess)
            }
        } finally {
            tempPhoto.delete()
        }

        val editCap = requests[0] as TdApi.EditMessageCaption
        assertEquals("bold caption", editCap.caption.text)
        assertEquals(1, editCap.caption.entities.size)

        val threadReply = requests[1] as TdApi.SendMessage
        val threadText = (threadReply.inputMessageContent as TdApi.InputMessageText).text
        assertEquals("bold caption", threadText.text)
        assertEquals(1, threadText.entities.size)

        val album = requests[2] as TdApi.SendMessageAlbum
        val firstCaption = (album.inputMessageContents[0] as TdApi.InputMessagePhoto).caption
        val secondCaption = (album.inputMessageContents[1] as TdApi.InputMessagePhoto).caption
        assertEquals("bold caption", firstCaption.text)
        assertEquals(1, firstCaption.entities.size)
        assertEquals("", secondCaption.text)
        assertEquals(0, secondCaption.entities.size)
    }

    @Test
    fun serializerPreservesPlainTextWhenNoFormatting() {
        assertEquals("Hello! file_name.txt", MarkdownEntitySerializer.serialize("Hello! file_name.txt", emptyList()))
    }

    @Test
    fun serializerHandlesAllStylesAndNestedEntities() {
        val text = "bold italic under strike code spoiler link"
        val formatting =
            listOf(
                MessageFormatting(0, 4, "bold"),
                MessageFormatting(5, 6, "italic"),
                MessageFormatting(12, 5, "underline"),
                MessageFormatting(18, 6, "strike"),
                MessageFormatting(25, 4, "code"),
                MessageFormatting(30, 7, "spoiler"),
                MessageFormatting(38, 4, "url", "https://example.com/a(b)"),
            )
        val markdown = MarkdownEntitySerializer.serialize(text, formatting)
        assertEquals(
            "*bold* _italic_ __under__ ~strike~ `code` ||spoiler|| [link](https://example.com/a(b\\))",
            markdown,
        )

        val nestedText = "very important secret!"
        val nestedFormatting =
            listOf(
                MessageFormatting(0, 21, "spoiler"),
                MessageFormatting(5, 9, "bold"),
            )
        assertEquals(
            "||very *important* secret||\\!",
            MarkdownEntitySerializer.serialize(nestedText, nestedFormatting),
        )
    }

    @Test
    fun serializerRespectsUtf16SurrogatePairsAndMultilinePre() {
        // "👋" occupies 2 UTF-16 code units (indices 0..1), space is index 2, "secret" is offset 3 length 6.
        val emojiText = "👋 secret 🎉"
        val formatting = listOf(MessageFormatting(3, 6, "spoiler"))
        assertEquals("👋 ||secret|| 🎉", MarkdownEntitySerializer.serialize(emojiText, formatting))

        val preText = "Code:\nval x = 1\nval y = 2"
        val preFormatting = listOf(MessageFormatting(6, 19, "code"))
        assertEquals(
            "Code:\n```\nval x = 1\nval y = 2\n```",
            MarkdownEntitySerializer.serialize(preText, preFormatting),
        )
    }

    @Test
    fun serializerIgnoresMalformedAndOutOfBoundsEntities() {
        val text = "hello world"
        val malformed =
            listOf(
                MessageFormatting(-1, 3, "bold"),
                MessageFormatting(0, 0, "italic"),
                MessageFormatting(5, 99, "underline"),
                MessageFormatting(0, 5, "bold"),
                // Partially overlapping span should not emit broken crossed delimiters
                MessageFormatting(3, 5, "italic"),
            )
        assertEquals("*hello* world", MarkdownEntitySerializer.serialize(text, malformed))
    }
}

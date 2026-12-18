package com.teleflip.app.telegram

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class MessageEditMediaTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(testDispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlow(
        client: Client?,
        messages: MutableStateFlow<Map<Long, List<MessageModel>>> = MutableStateFlow(emptyMap()),
        onContentUpdated: (Long, Long, TdApi.MessageContent?) -> Unit = { _, _, _ -> },
        onError: (String) -> Unit = {},
    ): MessageEditFlow =
        MessageEditFlow(
            scope = scope,
            tdClient = { client },
            messages = messages,
            mutateChat = { _, _ -> false },
            parseFormattedText = { text -> TdApi.FormattedText(text, emptyArray()) },
            handleMessageContentUpdated = onContentUpdated,
            reportOperationError = onError,
            tag = "MessageEditMediaTest",
            sendQuery = { TdApi.Ok() },
        )

    private fun stubClientSend(
        client: Client,
        response: TdApi.Object,
        captured: MutableList<TdApi.Function<*>>,
    ) {
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            captured.add(req)
            handler.onResult(response)
            null
        }.`when`(client).send(any(), any())
    }

    @Test
    fun editMessageMedia_photo_sendsEditMessageMediaWithPreservedCaptionAndSpoiler() {
        val client = mock(Client::class.java)
        val captured = mutableListOf<TdApi.Function<*>>()
        val updatedContent = TdApi.MessagePhoto()
        val responseMsg = TdApi.Message().apply { content = updatedContent }
        stubClientSend(client, responseMsg, captured)

        var contentUpdateCount = 0
        var updatedChatId = 0L
        var updatedMsgId = 0L
        val flow =
            createFlow(
                client = client,
                onContentUpdated = { chatId, msgId, content ->
                    contentUpdateCount++
                    updatedChatId = chatId
                    updatedMsgId = msgId
                    assertEquals(updatedContent, content)
                },
            )

        var callbackOk: Boolean? = null
        var callbackErr: String? = "unset"
        flow.editMessageMedia(
            chatId = 42L,
            messageId = 99L,
            mediaType = MediaType.PHOTO,
            filePath = "/tmp/new_photo.jpg",
            caption = "  Keep **this** caption  ",
            hasSpoiler = true,
        ) { ok, err ->
            callbackOk = ok
            callbackErr = err
        }

        assertEquals(1, captured.size)
        val req = captured.single() as TdApi.EditMessageMedia
        assertEquals(42L, req.chatId)
        assertEquals(99L, req.messageId)
        val photoContent = req.inputMessageContent as TdApi.InputMessagePhoto
        val localFile = photoContent.photo.photo as TdApi.InputFileLocal
        assertEquals("/tmp/new_photo.jpg", localFile.path)
        assertEquals("Keep **this** caption", photoContent.caption.text)
        assertTrue(photoContent.hasSpoiler)

        assertEquals(1, contentUpdateCount)
        assertEquals(42L, updatedChatId)
        assertEquals(99L, updatedMsgId)
        assertEquals(true, callbackOk)
        assertNull(callbackErr)
    }

    @Test
    fun editMessageMedia_videoAndDocument_buildMatchingInputMessageContent() {
        val client = mock(Client::class.java)
        val captured = mutableListOf<TdApi.Function<*>>()
        stubClientSend(client, TdApi.Ok(), captured)

        val flow = createFlow(client = client)
        flow.editMessageMedia(
            chatId = 10L,
            messageId = 20L,
            mediaType = MediaType.VIDEO,
            filePath = "/tmp/clip.mp4",
            caption = "Video caption",
            hasSpoiler = true,
        )
        flow.editMessageMedia(
            chatId = 10L,
            messageId = 21L,
            mediaType = MediaType.DOCUMENT,
            filePath = "/tmp/report.pdf",
            caption = "Doc caption",
            hasSpoiler = true,
        )

        assertEquals(2, captured.size)
        val videoReq = captured[0] as TdApi.EditMessageMedia
        val videoContent = videoReq.inputMessageContent as TdApi.InputMessageVideo
        assertEquals("/tmp/clip.mp4", (videoContent.video.video as TdApi.InputFileLocal).path)
        assertEquals("Video caption", videoContent.caption.text)
        assertTrue(videoContent.hasSpoiler)

        val docReq = captured[1] as TdApi.EditMessageMedia
        val docContent = docReq.inputMessageContent as TdApi.InputMessageDocument
        assertEquals("/tmp/report.pdf", (docContent.document.document as TdApi.InputFileLocal).path)
        assertEquals("Doc caption", docContent.caption.text)
    }

    @Test
    fun editMessageMedia_tdError_reportsErrorAndLeavesOriginalMessageUnchanged() {
        val client = mock(Client::class.java)
        val captured = mutableListOf<TdApi.Function<*>>()
        stubClientSend(client, TdApi.Error(400, "MESSAGE_EDIT_TIME_EXPIRED"), captured)

        val original =
            MessageModel(
                id = 77L,
                chatId = 10L,
                senderName = "You",
                text = "Photo",
                time = "12:00",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Original caption",
                mediaFilePath = "/tmp/original.jpg",
            )
        val messages = MutableStateFlow(mapOf(10L to listOf(original)))
        val reportedErrors = mutableListOf<String>()
        var contentUpdated = false

        val flow =
            createFlow(
                client = client,
                messages = messages,
                onContentUpdated = { _, _, _ -> contentUpdated = true },
                onError = { reportedErrors.add(it) },
            )

        var callbackOk: Boolean? = null
        var callbackErr: String? = null
        flow.editMessageMedia(
            chatId = 10L,
            messageId = 77L,
            mediaType = MediaType.PHOTO,
            filePath = "/tmp/replacement.jpg",
            caption = "Original caption",
        ) { ok, err ->
            callbackOk = ok
            callbackErr = err
        }

        assertEquals(false, callbackOk)
        assertEquals("MESSAGE_EDIT_TIME_EXPIRED", callbackErr)
        assertEquals(listOf("MESSAGE_EDIT_TIME_EXPIRED"), reportedErrors)
        assertFalse(contentUpdated)
        assertEquals(original, messages.value[10L]?.single())
    }

    @Test
    fun editMessageMedia_invalidInputs_failFastWithoutSending() {
        val client = mock(Client::class.java)
        val captured = mutableListOf<TdApi.Function<*>>()
        stubClientSend(client, TdApi.Ok(), captured)

        val flow = createFlow(client = client)
        var blankResult: Pair<Boolean, String?>? = null
        flow.editMessageMedia(1L, 2L, MediaType.PHOTO, "   ", "cap") { ok, err ->
            blankResult = ok to err
        }
        assertEquals(false, blankResult?.first)
        assertNotNull(blankResult?.second)

        var unsupportedResult: Pair<Boolean, String?>? = null
        flow.editMessageMedia(1L, 2L, MediaType.VOICE, "/tmp/voice.ogg", "cap") { ok, err ->
            unsupportedResult = ok to err
        }
        assertEquals(false, unsupportedResult?.first)
        assertNotNull(unsupportedResult?.second)

        val disconnectedFlow = createFlow(client = null)
        var disconnectedResult: Pair<Boolean, String?>? = null
        disconnectedFlow.editMessageMedia(1L, 2L, MediaType.PHOTO, "/tmp/a.jpg", "cap") { ok, err ->
            disconnectedResult = ok to err
        }
        assertEquals(false, disconnectedResult?.first)
        assertNotNull(disconnectedResult?.second)
        assertTrue(captured.isEmpty())
    }
}

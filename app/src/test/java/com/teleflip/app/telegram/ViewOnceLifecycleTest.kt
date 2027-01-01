package com.teleflip.app.telegram

import com.teleflip.app.media.VoiceWaveformEncoder
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.concurrent.CopyOnWriteArrayList

class ViewOnceLifecycleTest {
    private val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })

    private fun createModelFlow(messages: MutableStateFlow<Map<Long, List<MessageModel>>> = MutableStateFlow(emptyMap())): MessageModelFlow =
        MessageModelFlow(
            messages = messages,
            findChatById = { null },
            availableMessageEffectIds = MutableStateFlow(emptyList()),
            messageExtractFlow = extractFlow,
            extractMediaFileInfo = { Pair(0, null) },
            extractLinkPreview = { null },
            fileReferenceIndex = FileReferenceIndex(),
            downloadedFilePaths = BoundedCache(16),
            userCache = BoundedCache(16),
            messageEffectCache = BoundedCache(16),
            messageEffectPending = mutableSetOf(),
            lastReadOutboxIds = BoundedCache(16),
            replacedMessageIds = BoundedCache(16),
            pollMessageIds = BoundedCache(16),
            tdClient = { null },
            resultHandler = Client.ResultHandler {},
            getSenderDisplayName = { "Alex" },
            formatTime = { "19:43" },
        )

    @Test
    fun toMessageModelMapsImmediateSelfDestructAndTimerSeparately() {
        val modelFlow = createModelFlow()

        val viewOnceMsg =
            TdApi.Message().apply {
                id = 101L
                chatId = 50L
                content =
                    TdApi.MessagePhoto().apply {
                        photo = TdApi.Photo()
                        caption = TdApi.FormattedText()
                    }
                selfDestructType = TdApi.MessageSelfDestructTypeImmediately()
            }
        val mappedViewOnce = modelFlow.toMessageModel(viewOnceMsg)
        assertTrue(mappedViewOnce.isViewOnce)
        assertEquals(0, mappedViewOnce.selfDestructSeconds)
        assertFalse(mappedViewOnce.isExpiredMedia)

        val timerMsg =
            TdApi.Message().apply {
                id = 102L
                chatId = 50L
                content =
                    TdApi.MessagePhoto().apply {
                        photo = TdApi.Photo()
                        caption = TdApi.FormattedText()
                    }
                selfDestructType = TdApi.MessageSelfDestructTypeTimer(15)
            }
        val mappedTimer = modelFlow.toMessageModel(timerMsg)
        assertFalse(mappedTimer.isViewOnce)
        assertEquals(15, mappedTimer.selfDestructSeconds)
    }

    @Test
    fun extractFlowHandlesAllExpiredMediaTypesWithoutMarkingEdited() {
        val cases =
            listOf(
                TdApi.MessageExpiredPhoto() to "📷 [Photo expired]",
                TdApi.MessageExpiredVideo() to "📹 [Video expired]",
                TdApi.MessageExpiredVoiceNote() to "🎤 [Voice message expired]",
                TdApi.MessageExpiredVideoNote() to "📹 [Video message expired]",
            )

        cases.forEach { (content, expectedLabel) ->
            assertEquals(expectedLabel, extractFlow.extractMessageText(content))
            assertTrue(extractFlow.isNonEditContentUpdate(content))
            assertTrue(extractFlow.isExpiredMediaContent(content))
        }
    }

    @Test
    fun handleMessageContentUpdatedExpiresMediaClearsPathAndPreservesIsEdited() {
        val initial =
            MessageModel(
                id = 200L,
                chatId = 77L,
                senderName = "Alex",
                text = "🎤 [Voice Note]",
                time = "19:43",
                isOutbound = false,
                mediaType = MediaType.VOICE,
                mediaFileId = 42,
                mediaFilePath = "/tmp/voice.ogg",
                isViewOnce = true,
                isEdited = false,
            )
        val messages = MutableStateFlow(mapOf(77L to listOf(initial)))
        val modelFlow = createModelFlow(messages)

        modelFlow.handleMessageContentUpdated(77L, 200L, TdApi.MessageExpiredVoiceNote())

        val updated = messages.value[77L]!!.single()
        assertTrue(updated.isExpiredMedia)
        assertEquals("🎤 [Voice message expired]", updated.text)
        assertEquals(MediaType.NONE, updated.mediaType)
        assertEquals(0, updated.mediaFileId)
        assertNull(updated.mediaFilePath)
        assertFalse(updated.isEdited)
    }

    @Test
    fun handleMessageContentOpenedMarksOutboundViewOnceAsRead() {
        val outbound =
            MessageModel(
                id = 300L,
                chatId = 88L,
                senderName = "You",
                text = "📷 [Photo]",
                time = "19:44",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                isViewOnce = true,
            )
        val messages = MutableStateFlow(mapOf(88L to listOf(outbound)))
        val modelFlow = createModelFlow(messages)

        modelFlow.handleMessageContentOpened(88L, 300L)

        val updated = messages.value[88L]!!.single()
        assertEquals(MessageStatus.READ, updated.status)
    }

    @Test
    fun sendPhotoAndVideoSetSelfDestructTypeImmediatelyOnlyWhenViewOnce() {
        val dispatched = CopyOnWriteArrayList<TdApi.SendMessage>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val mediaSendFlow =
            MediaSendFlow(
                scope = scope,
                tdClient = { null },
                tag = "Test",
                inlineBots = mock(InlineBotEngine::class.java),
                chatMap = mutableMapOf(),
                dispatchMessage = { dispatched.add(it) },
                createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
                parseFormattedText = { TdApi.FormattedText(it, emptyArray()) },
                sendChatAction = { _, _ -> },
                resultHandler = Client.ResultHandler {},
                reportOperationError = {},
            )

        mediaSendFlow.sendPhoto(chatId = 10L, filePath = "/tmp/p1.jpg", isViewOnce = true)
        mediaSendFlow.sendPhoto(chatId = 10L, filePath = "/tmp/p2.jpg", isViewOnce = false)
        mediaSendFlow.sendVideo(chatId = 10L, filePath = "/tmp/v1.mp4", isViewOnce = true)
        mediaSendFlow.sendVideo(chatId = 10L, filePath = "/tmp/v2.mp4", isViewOnce = false)

        assertEquals(4, dispatched.size)
        val photoViewOnce = dispatched[0].inputMessageContent as TdApi.InputMessagePhoto
        val photoNormal = dispatched[1].inputMessageContent as TdApi.InputMessagePhoto
        val videoViewOnce = dispatched[2].inputMessageContent as TdApi.InputMessageVideo
        val videoNormal = dispatched[3].inputMessageContent as TdApi.InputMessageVideo

        assertTrue(photoViewOnce.selfDestructType is TdApi.MessageSelfDestructTypeImmediately)
        assertNull(photoNormal.selfDestructType)
        assertTrue(videoViewOnce.selfDestructType is TdApi.MessageSelfDestructTypeImmediately)
        assertNull(videoNormal.selfDestructType)
    }

    @Test
    fun sendVoiceNoteAndVideoNoteSetSelfDestructTypeImmediatelyOnlyWhenViewOnce() {
        val dispatched = CopyOnWriteArrayList<TdApi.SendMessage>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val mediaNoteFlow =
            MediaNoteFlow(
                scope = scope,
                tag = "Test",
                sendQuery = { TdApi.Ok() },
                createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
                sendChatAction = { _, _ -> },
                dispatchMessage = { dispatched.add(it) },
                reportOperationError = {},
            )

        mediaNoteFlow.sendVoiceNote(chatId = 10L, filePath = "/tmp/a1.ogg", durationSeconds = 5, isViewOnce = true)
        mediaNoteFlow.sendVoiceNote(chatId = 10L, filePath = "/tmp/a2.ogg", durationSeconds = 5, isViewOnce = false)
        mediaNoteFlow.sendVideoNote(chatId = 10L, filePath = "/tmp/vn1.mp4", durationSeconds = 5, length = 240, isViewOnce = true)
        mediaNoteFlow.sendVideoNote(chatId = 10L, filePath = "/tmp/vn2.mp4", durationSeconds = 5, length = 240, isViewOnce = false)

        assertEquals(4, dispatched.size)
        val voiceViewOnce = dispatched[0].inputMessageContent as TdApi.InputMessageVoiceNote
        val voiceNormal = dispatched[1].inputMessageContent as TdApi.InputMessageVoiceNote
        val videoNoteViewOnce = dispatched[2].inputMessageContent as TdApi.InputMessageVideoNote
        val videoNoteNormal = dispatched[3].inputMessageContent as TdApi.InputMessageVideoNote

        assertTrue(voiceViewOnce.selfDestructType is TdApi.MessageSelfDestructTypeImmediately)
        assertNull(voiceNormal.selfDestructType)
        assertTrue(videoNoteViewOnce.selfDestructType is TdApi.MessageSelfDestructTypeImmediately)
        assertNull(videoNoteNormal.selfDestructType)
    }

    @Test
    fun sendVoiceNoteForwardsWaveformBytesAndDefaultsToEmpty() {
        val dispatched = CopyOnWriteArrayList<TdApi.SendMessage>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val mediaNoteFlow =
            MediaNoteFlow(
                scope = scope,
                tag = "Test",
                sendQuery = { TdApi.Ok() },
                createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
                sendChatAction = { _, _ -> },
                dispatchMessage = { dispatched.add(it) },
                reportOperationError = {},
            )

        val expectedWaveform = VoiceWaveformEncoder.encode(listOf(0, 8_000, 16_000, 32_000))
        mediaNoteFlow.sendVoiceNote(
            chatId = 10L,
            filePath = "/tmp/with_wave.m4a",
            durationSeconds = 4,
            waveform = expectedWaveform,
        )
        mediaNoteFlow.sendVoiceNote(
            chatId = 10L,
            filePath = "/tmp/default_wave.m4a",
            durationSeconds = 2,
        )

        assertEquals(2, dispatched.size)
        val withWaveform = dispatched[0].inputMessageContent as TdApi.InputMessageVoiceNote
        val defaultWaveform = dispatched[1].inputMessageContent as TdApi.InputMessageVoiceNote
        assertTrue("Expected non-empty waveform bytes", withWaveform.voiceNote.waveform.isNotEmpty())
        assertTrue(
            "Expected exact waveform bytes forwarded to InputVoiceNote",
            expectedWaveform.contentEquals(withWaveform.voiceNote.waveform),
        )
        assertEquals(0, defaultWaveform.voiceNote.waveform.size)
    }

    @Test
    fun chatCacheCodecRoundTripsViewOnceFlagsAndDefaultsLegacyJsonToFalse() {
        val model =
            MessageModel(
                id = 500L,
                chatId = 99L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:45",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                isViewOnce = true,
                isExpiredMedia = true,
            )
        val encoded = ChatCacheCodec.encodeMessage(CachedMessage.fromModel(model))
        val decoded = ChatCacheCodec.decodeMessage(encoded)
        assertNotNull(decoded)
        assertTrue(decoded!!.isViewOnce)
        assertTrue(decoded.isExpiredMedia)
        assertTrue(decoded.toModel().isViewOnce)
        assertTrue(decoded.toModel().isExpiredMedia)

        val legacyJson =
            """{"id":501,"chatId":99,"senderName":"Alex","text":"Hello","time":"19:46","isOutbound":false,"status":"SENT","mediaType":"NONE"}"""
        val legacyDecoded = ChatCacheCodec.decodeMessage(legacyJson)
        assertNotNull(legacyDecoded)
        assertFalse(legacyDecoded!!.isViewOnce)
        assertFalse(legacyDecoded.isExpiredMedia)
    }

    @Test
    fun chatOpsFlowOpenMessageContentSendsTdApiOpenMessageContent() {
        val mockClient = mock(Client::class.java)
        val captured = mutableListOf<TdApi.Function<*>>()
        org.mockito.Mockito.doAnswer { inv ->
            captured.add(inv.getArgument(0))
            null
        }.`when`(mockClient).send(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val chatOps =
            ChatOpsFlow(
                context = mock(android.content.Context::class.java),
                scope = scope,
                tag = "Test",
                tdClient = { mockClient },
                mutateChat = { _, _ -> false },
                messages = MutableStateFlow(emptyMap()),
                resultHandler = Client.ResultHandler {},
            )

        chatOps.openMessageContent(chatId = 123L, messageId = 456L)

        assertEquals(1, captured.size)
        val req = captured.single() as TdApi.OpenMessageContent
        assertEquals(123L, req.chatId)
        assertEquals(456L, req.messageId)
    }
}

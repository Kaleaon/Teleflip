package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

class TelegramManagerSendOptionsTest {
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
    fun testSendMessageDefaultOptions() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendMessage(chatId = 123L, text = "Hello World")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull("options should not be null", sendReq.options)
        assertEquals(false, sendReq.options.disableNotification)
        assertNull("schedulingState should be null for immediate delivery", sendReq.options.schedulingState)
    }

    @Test
    fun testSendMessageSendSilently() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendMessage(
            chatId = 123L,
            text = "Silent Message",
            disableNotification = true,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull("options should not be null", sendReq.options)
        assertEquals(true, sendReq.options.disableNotification)
        assertNull(sendReq.options.schedulingState)
    }

    @Test
    fun testSendMessageScheduledFutureDate() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val futureSec = (System.currentTimeMillis() / 1000).toInt() + 3600 // 1 hour in future
        val schedulingState = TdApi.MessageSchedulingStateSendAtDate(futureSec, 0)

        manager.sendMessage(
            chatId = 123L,
            text = "Future Scheduled Message",
            schedulingState = schedulingState,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull("options should not be null", sendReq.options)
        val optionsSched = sendReq.options.schedulingState
        assertNotNull("schedulingState should be present for future schedule", optionsSched)
        assertTrue(optionsSched is TdApi.MessageSchedulingStateSendAtDate)
        val sendAtDate = optionsSched as TdApi.MessageSchedulingStateSendAtDate
        assertEquals(futureSec, sendAtDate.sendDate)
    }

    @Test
    fun testSendMessageScheduledPastDateFallbackToImmediate() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val pastSec = (System.currentTimeMillis() / 1000).toInt() - 600 // 10 minutes in past
        val schedulingState = TdApi.MessageSchedulingStateSendAtDate(pastSec, 0)

        manager.sendMessage(
            chatId = 123L,
            text = "Past Scheduled Message",
            schedulingState = schedulingState,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull("options should not be null", sendReq.options)
        assertNull(
            "Past scheduled date must fall back to immediate delivery (null schedulingState)",
            sendReq.options.schedulingState,
        )
    }

    @Test
    fun testSendPhotoAndDocumentWithOptions() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val futureSec = (System.currentTimeMillis() / 1000).toInt() + 1800
        val schedulingState = TdApi.MessageSchedulingStateSendAtDate(futureSec, 0)

        manager.sendPhoto(
            chatId = 456L,
            filePath = "/tmp/test.jpg",
            caption = "Test Photo",
            disableNotification = true,
            schedulingState = schedulingState,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull(sendReq.options)
        assertEquals(true, sendReq.options.disableNotification)
        assertNotNull(sendReq.options.schedulingState)
        val photoSched = sendReq.options.schedulingState as TdApi.MessageSchedulingStateSendAtDate
        assertEquals(futureSec, photoSched.sendDate)
    }

    @Test
    fun testSendMessageReplyWithSilentAndScheduledOptions() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val futureSec = (System.currentTimeMillis() / 1000).toInt() + 7200
        val schedulingState = TdApi.MessageSchedulingStateSendAtDate(futureSec, 0)

        manager.sendMessage(
            chatId = 789L,
            text = "Replying with options",
            replyToMessageId = 1001L,
            effectId = 42L,
            disableNotification = true,
            schedulingState = schedulingState,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        assertNotNull(sendReq.options)
        assertEquals(true, sendReq.options.disableNotification)
        assertNotNull(sendReq.options.schedulingState)
        val replySched = sendReq.options.schedulingState as TdApi.MessageSchedulingStateSendAtDate
        assertEquals(futureSec, replySched.sendDate)
        assertEquals(42L, sendReq.options.effectId)
    }

    @Test
    fun testSendMessageSerializesMentionNameEntities() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val entities =
            listOf(
                TdApi.TextEntity(4, 9, TdApi.TextEntityTypeMentionName(998877L)),
            )
        manager.sendMessage(
            chatId = 123L,
            text = "Hey Bob Jones!",
            entities = entities,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReq = captor.allValues.filterIsInstance<TdApi.SendMessage>().first()
        val inputText = sendReq.inputMessageContent as TdApi.InputMessageText
        assertEquals("Hey Bob Jones!", inputText.text.text)
        assertEquals(1, inputText.text.entities.size)
        val entity = inputText.text.entities[0]
        assertEquals(4, entity.offset)
        assertEquals(9, entity.length)
        assertTrue(entity.type is TdApi.TextEntityTypeMentionName)
        assertEquals(998877L, (entity.type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun testSendMediaPropagatesHasSpoiler() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendPhoto(chatId = 10L, filePath = "/tmp/a.jpg", hasSpoiler = true)
        manager.sendVideo(chatId = 10L, filePath = "/tmp/b.mp4", hasSpoiler = true)
        manager.sendAnimation(chatId = 10L, filePath = "/tmp/c.gif", hasSpoiler = true)
        manager.sendSavedAnimation(chatId = 10L, animFileId = 77, hasSpoiler = true)
        manager.sendPhoto(chatId = 10L, filePath = "/tmp/plain.jpg")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReqs = captor.allValues.filterIsInstance<TdApi.SendMessage>()
        val photoSpoiler = sendReqs[0].inputMessageContent as TdApi.InputMessagePhoto
        val videoSpoiler = sendReqs[1].inputMessageContent as TdApi.InputMessageVideo
        val animSpoiler = sendReqs[2].inputMessageContent as TdApi.InputMessageAnimation
        val savedAnimSpoiler = sendReqs[3].inputMessageContent as TdApi.InputMessageAnimation
        val photoPlain = sendReqs[4].inputMessageContent as TdApi.InputMessagePhoto

        assertTrue(photoSpoiler.hasSpoiler)
        assertTrue(videoSpoiler.hasSpoiler)
        assertTrue(animSpoiler.hasSpoiler)
        assertTrue(savedAnimSpoiler.hasSpoiler)
        assertFalse(photoPlain.hasSpoiler)
    }

    @Test
    fun testSendMediaPropagatesShowCaptionAboveMedia() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendPhoto(chatId = 10L, filePath = "/tmp/a.jpg", caption = "Top photo", showCaptionAboveMedia = true)
        manager.sendVideo(chatId = 10L, filePath = "/tmp/b.mp4", caption = "Top video", showCaptionAboveMedia = true)
        manager.sendAnimation(chatId = 10L, filePath = "/tmp/c.gif", caption = "Top gif", showCaptionAboveMedia = true)
        manager.sendPhoto(chatId = 10L, filePath = "/tmp/plain.jpg", caption = "Bottom photo")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReqs = captor.allValues.filterIsInstance<TdApi.SendMessage>()
        val photoTop = sendReqs[0].inputMessageContent as TdApi.InputMessagePhoto
        val videoTop = sendReqs[1].inputMessageContent as TdApi.InputMessageVideo
        val animTop = sendReqs[2].inputMessageContent as TdApi.InputMessageAnimation
        val photoBottom = sendReqs[3].inputMessageContent as TdApi.InputMessagePhoto

        assertTrue(photoTop.showCaptionAboveMedia)
        assertTrue(videoTop.showCaptionAboveMedia)
        assertTrue(animTop.showCaptionAboveMedia)
        assertFalse(photoBottom.showCaptionAboveMedia)
    }

    @Test
    fun testSendMediaCarriesReplyTo() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendAnimation(chatId = 10L, filePath = "/tmp/c.gif", replyToMessageId = 4242L)
        manager.sendSavedAnimation(chatId = 10L, animFileId = 77, replyToMessageId = 4242L)
        manager.sendPhoto(chatId = 10L, filePath = "/tmp/a.jpg", replyToMessageId = 4242L)
        manager.sendVideo(chatId = 10L, filePath = "/tmp/b.mp4", replyToMessageId = 4242L)
        manager.sendDocument(chatId = 10L, filePath = "/tmp/d.bin", replyToMessageId = 4242L)
        manager.sendSticker(chatId = 10L, stickerFileId = 55, replyToMessageId = 4242L)
        manager.sendVoiceNote(chatId = 10L, filePath = "/tmp/v.ogg", durationSeconds = 3, replyToMessageId = 4242L)
        manager.sendVideoNote(chatId = 10L, filePath = "/tmp/n.mp4", durationSeconds = 3, length = 240, replyToMessageId = 4242L)
        manager.sendAnimation(chatId = 10L, filePath = "/tmp/plain.gif")

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReqs = captor.allValues.filterIsInstance<TdApi.SendMessage>()
        assertEquals(9, sendReqs.size)
        sendReqs.dropLast(1).forEach { req ->
            val replyTo = req.replyTo as TdApi.InputMessageReplyToMessage
            assertEquals(4242L, replyTo.messageId)
        }
        assertNull(sendReqs.last().replyTo)
    }

    @Test
    fun testExtractHasSpoilerMapsPhotoVideoAndAnimation() {
        val manager = TelegramManager(mockContext)

        val photoSpoiler = TdApi.MessagePhoto().apply { hasSpoiler = true }
        val videoSpoiler = TdApi.MessageVideo().apply { hasSpoiler = true }
        val animSpoiler = TdApi.MessageAnimation().apply { hasSpoiler = true }
        val photoPlain = TdApi.MessagePhoto().apply { hasSpoiler = false }

        assertTrue(manager.extractHasSpoiler(photoSpoiler))
        assertTrue(manager.extractHasSpoiler(videoSpoiler))
        assertTrue(manager.extractHasSpoiler(animSpoiler))
        assertFalse(manager.extractHasSpoiler(photoPlain))
        assertFalse(manager.extractHasSpoiler(TdApi.MessageText()))
        assertFalse(manager.extractHasSpoiler(null))
    }

    @Test
    fun testSendDocumentSetsDisableContentTypeDetectionWhenRequested() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.sendDocument(chatId = 10L, filePath = "/tmp/default.pdf")
        manager.sendDocument(
            chatId = 10L,
            filePath = "/tmp/receipt.png",
            caption = "Original",
            disableNotification = true,
            replyToMessageId = 99L,
            paidMessageStarCount = 5L,
            disableContentTypeDetection = true,
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())

        val sendReqs = captor.allValues.filterIsInstance<TdApi.SendMessage>()
        assertEquals(2, sendReqs.size)
        val defaultDoc = sendReqs[0].inputMessageContent as TdApi.InputMessageDocument
        val uncompressedDoc = sendReqs[1].inputMessageContent as TdApi.InputMessageDocument
        assertFalse(defaultDoc.document.disableContentTypeDetection)
        assertTrue(uncompressedDoc.document.disableContentTypeDetection)
        assertEquals("/tmp/receipt.png", (uncompressedDoc.document.document as TdApi.InputFileLocal).path)
        assertEquals("Original", uncompressedDoc.caption.text)
        assertTrue(sendReqs[1].options.disableNotification)
        assertEquals(5L, sendReqs[1].options.paidMessageStarCount)
        assertEquals(99L, (sendReqs[1].replyTo as TdApi.InputMessageReplyToMessage).messageId)
    }
}

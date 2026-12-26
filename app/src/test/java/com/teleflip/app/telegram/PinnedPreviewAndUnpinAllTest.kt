package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PinnedMessagePreview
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

class PinnedPreviewAndUnpinAllTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private lateinit var telegramManager: TelegramManager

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

        telegramManager = TelegramManager(mockContext)
        telegramManager.setTdClientForTesting(mockClient)
    }

    @Test
    fun pinnedPreviewCacheEnforcesChatAndPerChatBounds() {
        val cache = PinnedPreviewCache(maxChats = 2, maxPreviewsPerChat = 2)
        cache.put(1L, PinnedMessagePreview(10L, "A", "First", 100))
        cache.put(1L, PinnedMessagePreview(11L, "B", "Second", 200))
        cache.put(1L, PinnedMessagePreview(12L, "C", "Third", 300))

        assertNull("Oldest per-chat entry should be evicted", cache.get(1L, 10L))
        assertNotNull(cache.get(1L, 11L))
        assertNotNull(cache.get(1L, 12L))

        cache.put(2L, PinnedMessagePreview(20L, "D", "Chat 2", 400))
        cache.put(3L, PinnedMessagePreview(30L, "E", "Chat 3", 500))

        assertNull("Least recently used chat should be evicted", cache.get(1L, 11L))
        assertNotNull(cache.get(2L, 20L))
        assertNotNull(cache.get(3L, 30L))
    }

    @Test
    fun requestPinnedMessageSeedStoresPreviewMetadataInCache() {
        val chatId = 500L
        val chat = ChatModel(chatId, "Design Team", "Hi", "10:00", 0, ChatType.GROUP, "DT")
        telegramManager.setChatsForTesting(listOf(chat))

        val sender =
            TdApi.User().apply {
                id = 77L
                firstName = "Alex"
                lastName = "Chen"
            }
        telegramManager.onResult(sender)

        telegramManager.loadMessages(chatId, fromMessageId = 0L, limit = 30)

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, atLeastOnce()).send(fnCaptor.capture(), handlerCaptor.capture())

        val searchIdx = fnCaptor.allValues.indexOfFirst { it is TdApi.SearchChatMessages }
        assertTrue("Expected SearchChatMessages pinned seed request", searchIdx >= 0)

        val pinnedTdMsg =
            TdApi.Message().apply {
                id = 9001L
                this.chatId = chatId
                senderId = TdApi.MessageSenderUser(77L)
                date = 1700001234
                isPinned = true
                content = TdApi.MessageText(TdApi.FormattedText("Release checklist for v1.4", emptyArray()), null, null)
            }
        handlerCaptor.allValues[searchIdx].onResult(TdApi.FoundChatMessages(1, arrayOf(pinnedTdMsg), 0L))
        telegramManager.flushChatListNowForTesting()

        val preview = telegramManager.getPinnedMessagePreview(chatId, 9001L)
        assertNotNull("Pinned seed should populate preview cache", preview)
        assertEquals("Alex Chen", preview!!.senderName)
        assertEquals("Release checklist for v1.4", preview.snippet)
        assertEquals(1700001234, preview.timestampSeconds)

        val updatedChat = telegramManager.chats.value.first { it.id == chatId }
        assertEquals(listOf(9001L), updatedChat.getEffectivePinnedMessageIds())
    }

    @Test
    fun livePinAndUpdateMessageIsPinnedSyncAndRemovePreviewCache() {
        val chatId = 501L
        val chat = ChatModel(chatId, "Group", "Hi", "10:00", 0, ChatType.GROUP, "GR")
        val msg =
            MessageModel(
                id = 301L,
                chatId = chatId,
                senderName = "Priya",
                text = "Staging credentials rotated",
                time = "11:00",
                isOutbound = false,
                status = MessageStatus.READ,
                dateSeconds = 1700005000,
            )
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.setMessagesForTesting(mapOf(chatId to listOf(msg)))

        telegramManager.togglePinMessage(chatId, 301L, currentPinned = false)
        val cachedOnPin = telegramManager.getPinnedMessagePreview(chatId, 301L)
        assertNotNull(cachedOnPin)
        assertEquals("Priya", cachedOnPin!!.senderName)
        assertEquals("Staging credentials rotated", cachedOnPin.snippet)

        telegramManager.onResult(TdApi.UpdateMessageIsPinned(chatId, 301L, false))
        assertNull("Unpin update should remove cached preview", telegramManager.getPinnedMessagePreview(chatId, 301L))

        telegramManager.onResult(TdApi.UpdateMessageIsPinned(chatId, 301L, true))
        val cachedOnUpdate = telegramManager.getPinnedMessagePreview(chatId, 301L)
        assertNotNull("Pin update should re-populate cached preview", cachedOnUpdate)
        assertEquals("Staging credentials rotated", cachedOnUpdate!!.snippet)
    }

    @Test
    fun unpinAllMessagesOptimisticallyClearsAndRollsBackOnError() {
        val chatId = 600L
        val chat =
            ChatModel(
                id = chatId,
                title = "Engineering",
                lastMessage = "Latest",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "EN",
                pinnedMessageId = 402L,
                pinnedMessageIds = listOf(401L, 402L),
            )
        val msg1 = MessageModel(401L, chatId, "Alice", "Pin 1", "10:00", false, MessageStatus.READ, isPinned = true)
        val msg2 = MessageModel(402L, chatId, "Bob", "Pin 2", "11:00", false, MessageStatus.READ, isPinned = true)
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.setMessagesForTesting(mapOf(chatId to listOf(msg1, msg2)))
        telegramManager.putPinnedMessagePreviewForTesting(chatId, PinnedMessagePreview(401L, "Alice", "Pin 1", 1000))
        telegramManager.putPinnedMessagePreviewForTesting(chatId, PinnedMessagePreview(402L, "Bob", "Pin 2", 2000))

        var callbackSuccess: Boolean? = null
        var callbackError: String? = null
        telegramManager.unpinAllMessages(chatId) { success, error ->
            callbackSuccess = success
            callbackError = error
        }
        telegramManager.flushChatListNowForTesting()

        // Optimistically cleared immediately
        val clearedChat = telegramManager.chats.value.first { it.id == chatId }
        assertTrue(clearedChat.getEffectivePinnedMessageIds().isEmpty())
        assertTrue(telegramManager.messages.value[chatId]!!.none { it.isPinned })
        assertNull(telegramManager.getPinnedMessagePreview(chatId, 401L))
        assertNull(telegramManager.getPinnedMessagePreview(chatId, 402L))

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(fnCaptor.capture(), handlerCaptor.capture())
        val req = fnCaptor.value as TdApi.UnpinAllChatMessages
        assertEquals(chatId, req.chatId)

        // Simulate TDLib refusal -> full rollback
        handlerCaptor.value.onResult(TdApi.Error(403, "CHAT_ADMIN_REQUIRED"))
        telegramManager.flushChatListNowForTesting()

        val restoredChat = telegramManager.chats.value.first { it.id == chatId }
        assertEquals(listOf(401L, 402L), restoredChat.getEffectivePinnedMessageIds())
        assertTrue(telegramManager.messages.value[chatId]!!.all { it.isPinned })
        assertEquals("Pin 1", telegramManager.getPinnedMessagePreview(chatId, 401L)?.snippet)
        assertEquals("Pin 2", telegramManager.getPinnedMessagePreview(chatId, 402L)?.snippet)
        assertFalse(callbackSuccess ?: true)
        assertEquals("CHAT_ADMIN_REQUIRED", callbackError)
    }

    @Test
    fun unpinAllMessagesSucceedsOnTdOk() {
        val chatId = 601L
        val chat =
            ChatModel(
                id = chatId,
                title = "Saved Messages",
                lastMessage = "Note",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "SM",
                pinnedMessageIds = listOf(701L),
                isSavedMessages = true,
            )
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.putPinnedMessagePreviewForTesting(chatId, PinnedMessagePreview(701L, "You", "Saved note", 1000))

        var callbackSuccess: Boolean? = null
        telegramManager.unpinAllMessages(chatId) { success, _ -> callbackSuccess = success }

        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(any(), handlerCaptor.capture())
        handlerCaptor.value.onResult(TdApi.Ok())
        telegramManager.flushChatListNowForTesting()

        assertTrue(callbackSuccess == true)
        assertTrue(telegramManager.chats.value.first { it.id == chatId }.getEffectivePinnedMessageIds().isEmpty())
        assertNull(telegramManager.getPinnedMessagePreview(chatId, 701L))
    }
}

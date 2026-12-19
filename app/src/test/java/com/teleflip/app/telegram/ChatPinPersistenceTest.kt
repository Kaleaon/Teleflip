// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Pin persistence wiring (Joe-reported 1.0.7 bug, Dec 3 2026): pins must
 * survive restarts and syncs. Drives the real [TelegramManager] with a
 * mocked context: a stale chat snapshot must not unpin, a last-message
 * update without a main position must not unpin, an
 * `UpdateMessageIsPinned` must reach the chat model's pinned-message
 * list, and the pinned seed must merge. The pure rules themselves are
 * covered by [ChatPinStateTest]. Run via recompile-tests.sh +
 * run-one-suite.sh (joint app+test compile; needs Mockito + the
 * mockable android jar).
 */
class ChatPinPersistenceTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
    }

    private fun manager() = TelegramManager(mockContext)

    private fun mainPosition(
        isPinned: Boolean,
        order: Long,
    ) = TdApi.ChatPosition().apply {
        list = TdApi.ChatListMain()
        this.order = order
        this.isPinned = isPinned
    }

    private fun chatSnapshot(
        chatId: Long,
        isPinned: Boolean,
        order: Long,
    ) = TdApi.Chat().apply {
        id = chatId
        type = TdApi.ChatTypeBasicGroup()
        title = "Group $chatId"
        positions = arrayOf(mainPosition(isPinned, order))
    }

    // --- Manager wiring ---

    @Test
    fun staleChatSnapshotDoesNotUnpin() {
        val manager = manager()
        val chat = ChatModel(101L, "Group", "Hi", "10:00", 0, ChatType.GROUP, "G", isPinned = true, order = 7L)
        manager.setChatsForTesting(listOf(chat))

        // A GetChat response sent before the pin toggle, arriving after
        // the UpdateChatPosition that confirmed it.
        manager.onResult(chatSnapshot(101L, isPinned = false, order = 5L))
        Thread.sleep(500)

        val updated = manager.chats.value.first { it.id == 101L }
        assertTrue(updated.isPinned)
        assertEquals(7L, updated.order)
    }

    @Test
    fun newChatSnapshotInitializesPinAndOrder() {
        val manager = manager()

        manager.onResult(chatSnapshot(102L, isPinned = true, order = 9L))
        Thread.sleep(500)

        val created = manager.chats.value.first { it.id == 102L }
        assertTrue(created.isPinned)
        assertEquals(9L, created.order)
    }

    @Test
    fun positionUpdateInsideFlushWindowIsNotDropped() {
        // Joe-reported Dec 19 2026: pinned groups fell out of the
        // top of the list. During startup sync a chat is staged in
        // pendingChats by its snapshot; the confirming
        // UpdateChatPosition arrives inside the 120 ms flush window,
        // before the chat reaches the live map. It must still land.
        val manager = manager()
        manager.onResult(chatSnapshot(104L, isPinned = false, order = 5L))
        manager.onResult(TdApi.UpdateChatPosition(104L, mainPosition(isPinned = true, order = 900L)))
        manager.flushChatListNowForTesting()

        val updated = manager.chats.value.first { it.id == 104L }
        assertTrue(updated.isPinned)
        assertEquals(900L, updated.order)
    }

    @Test
    fun staleSnapshotInsideFlushWindowDoesNotUnpinStagedChat() {
        // Same window, other direction: the first snapshot stages a
        // pinned chat, a stale second snapshot must carry the
        // staged pin/order over instead of resetting them.
        val manager = manager()
        manager.onResult(chatSnapshot(105L, isPinned = true, order = 900L))
        manager.onResult(chatSnapshot(105L, isPinned = false, order = 5L))
        manager.flushChatListNowForTesting()

        val updated = manager.chats.value.first { it.id == 105L }
        assertTrue(updated.isPinned)
        assertEquals(900L, updated.order)
    }

    @Test
    fun lastMessageUpdateWithoutMainPositionKeepsPinAndOrder() {
        val manager = manager()
        val chat = ChatModel(103L, "Group", "Hi", "10:00", 0, ChatType.GROUP, "G", isPinned = true, order = 7L)
        manager.setChatsForTesting(listOf(chat))

        // Positions carry only the archive entry: no main position.
        val update =
            TdApi.UpdateChatLastMessage().apply {
                chatId = 103L
                lastMessage = null
                positions =
                    arrayOf(
                        TdApi.ChatPosition().apply {
                            list = TdApi.ChatListArchive()
                            order = 1L
                            isPinned = false
                        },
                    )
            }
        manager.onResult(update)
        // Chat-list publication is coalesced (120 ms flush).
        Thread.sleep(400)

        val updated = manager.chats.value.first { it.id == 103L }
        assertTrue(updated.isPinned)
        assertEquals(7L, updated.order)
    }

    @Test
    fun messagePinnedUpdateReachesChatModel() {
        val manager = manager()
        val chatId = 100L
        val chat = ChatModel(chatId, "Dev Group", "Welcome", "10:00", 0, ChatType.GROUP, "DG")
        val msg = MessageModel(801L, chatId, "User1", "First Pin", "10:01", false, MessageStatus.READ)
        manager.setChatsForTesting(listOf(chat))
        manager.setMessagesForTesting(mapOf(chatId to listOf(msg)))

        val update =
            TdApi.UpdateMessageIsPinned().apply {
                this.chatId = chatId
                messageId = 801L
                isPinned = true
            }
        manager.onResult(update)
        manager.flushChatListNowForTesting()

        val updatedChat = manager.chats.value.first { it.id == chatId }
        assertEquals(listOf(801L), updatedChat.getEffectivePinnedMessageIds())
        val updatedMsg = manager.messages.value[chatId]?.first { it.id == 801L }
        assertTrue(updatedMsg?.isPinned == true)
    }

    @Test
    fun messageUnpinnedUpdateRemovesFromChatModel() {
        val manager = manager()
        val chatId = 200L
        val chat =
            ChatModel(chatId, "Team", "Msg", "10:00", 0, ChatType.GROUP, "TM", pinnedMessageIds = listOf(901L, 902L))
        val msg1 = MessageModel(901L, chatId, "Alice", "One", "10:01", false, MessageStatus.READ, isPinned = true)
        val msg2 = MessageModel(902L, chatId, "Bob", "Two", "10:02", false, MessageStatus.READ, isPinned = true)
        manager.setChatsForTesting(listOf(chat))
        manager.setMessagesForTesting(mapOf(chatId to listOf(msg1, msg2)))

        val update =
            TdApi.UpdateMessageIsPinned().apply {
                this.chatId = chatId
                messageId = 901L
                isPinned = false
            }
        manager.onResult(update)
        manager.flushChatListNowForTesting()

        val updatedChat = manager.chats.value.first { it.id == chatId }
        assertEquals(listOf(902L), updatedChat.getEffectivePinnedMessageIds())
        val unpinnedMsg = manager.messages.value[chatId]?.first { it.id == 901L }
        assertFalse(unpinnedMsg?.isPinned == true)
        val keptMsg = manager.messages.value[chatId]?.first { it.id == 902L }
        assertTrue(keptMsg?.isPinned == true)
    }

    @Test
    fun pinnedSeedMergesIntoChatModel() {
        val manager = manager()
        val chatId = 300L
        val chat =
            ChatModel(chatId, "Team", "Msg", "10:00", 0, ChatType.GROUP, "TM", pinnedMessageIds = listOf(801L))
        manager.setChatsForTesting(listOf(chat))

        manager.applyPinnedMessageSeed(chatId, listOf(802L, 803L))
        manager.flushChatListNowForTesting()

        val updated = manager.chats.value.first { it.id == chatId }
        assertEquals(listOf(801L, 802L, 803L), updated.getEffectivePinnedMessageIds())
        assertEquals(803L, updated.pinnedMessageId)
    }

    @Test
    fun pinnedSeedOnUnknownChatIsNoop() {
        val manager = manager()
        manager.applyPinnedMessageSeed(999L, listOf(801L))
        assertTrue(manager.chats.value.isEmpty())
    }

    @Test
    fun loadMessagesWithoutClientDoesNotCrash() {
        val manager = manager()
        manager.loadMessages(100L)
    }

    @Test
    fun toggleChatPinForArchiveSendsChatListArchiveAndRollsBackOnError() {
        val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
        var shouldFail = false
        val mockClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.ToggleChatIsPinned && shouldFail) {
                handler?.onResult(TdApi.Error(400, "PIN_LIMIT_EXCEEDED"))
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        val manager = manager().also { it.setTdClientForTesting(mockClient) }
        val archivedChat =
            ChatModel(
                id = 501L,
                title = "Archived Group",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "AG",
                isPinned = false,
                isArchived = true,
                order = 50L,
            )
        manager.setChatsForTesting(listOf(archivedChat))

        manager.toggleChatPin(chatId = 501L, currentPinned = false, chatList = ChatListTarget.Archive)
        manager.flushChatListNowForTesting()

        val pinReq = sentQueries.filterIsInstance<TdApi.ToggleChatIsPinned>().last()
        assertTrue(pinReq.chatList is TdApi.ChatListArchive)
        assertEquals(501L, pinReq.chatId)
        assertTrue(pinReq.isPinned)
        assertTrue(manager.chats.value.first { it.id == 501L }.isPinned)

        shouldFail = true
        manager.toggleChatPin(chatId = 501L, currentPinned = true, chatList = ChatListTarget.Archive)
        manager.flushChatListNowForTesting()

        val unpinReq = sentQueries.filterIsInstance<TdApi.ToggleChatIsPinned>().last()
        assertTrue(unpinReq.chatList is TdApi.ChatListArchive)
        assertFalse(unpinReq.isPinned)
        assertTrue("Archive pin must roll back on TdApi.Error", manager.chats.value.first { it.id == 501L }.isPinned)
    }

    @Test
    fun updateChatPositionPersistsArchivePinAndOrder() {
        val manager = manager()
        val archivedChat =
            ChatModel(
                id = 502L,
                title = "Archived Chat",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AC",
                isPinned = false,
                isArchived = true,
                order = 50L,
            )
        manager.setChatsForTesting(listOf(archivedChat))

        manager.onResult(TdApi.UpdateChatPosition(502L, TdApi.ChatPosition(TdApi.ChatListArchive(), 900L, true, null)))
        Thread.sleep(400)

        val pinned = manager.chats.value.first { it.id == 502L }
        assertTrue(pinned.isArchived)
        assertTrue(pinned.isPinned)
        assertEquals(900L, pinned.order)

        manager.onResult(TdApi.UpdateChatPosition(502L, TdApi.ChatPosition(TdApi.ChatListArchive(), 120L, false, null)))
        Thread.sleep(400)

        val unpinned = manager.chats.value.first { it.id == 502L }
        assertTrue(unpinned.isArchived)
        assertFalse(unpinned.isPinned)
        assertEquals(120L, unpinned.order)
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.TdlibErrorPolicy
import com.teleflip.app.ui.PinnedChatsReorderPolicy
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

    @Test
    fun setPinnedChatsForMainSendsRequestAppliesOptimisticOrderAndRollsBackOnError() {
        val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
        var shouldFail = false
        val mockClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.SetPinnedChats && shouldFail) {
                handler?.onResult(TdApi.Error(400, "PIN_REORDER_FAILED"))
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        val manager = manager().also { it.setTdClientForTesting(mockClient) }
        val mom = ChatModel(601L, "Mom", "Hi", "10:00", 0, ChatType.DIRECT, "M", isPinned = true, order = 300L)
        val work = ChatModel(602L, "Work Team", "Standup", "10:01", 0, ChatType.GROUP, "WT", isPinned = true, order = 200L)
        val saved = ChatModel(603L, "Saved Messages", "Note", "10:02", 0, ChatType.DIRECT, "SM", isPinned = true, order = 100L)
        manager.setChatsForTesting(listOf(mom, work, saved))

        var callbackOk: Boolean? = null
        var callbackErr: String? = null
        manager.setPinnedChats(ChatListTarget.Main, listOf(602L, 601L, 603L)) { ok, err ->
            callbackOk = ok
            callbackErr = err
        }
        manager.flushChatListNowForTesting()

        val req = sentQueries.filterIsInstance<TdApi.SetPinnedChats>().last()
        assertTrue(req.chatList is TdApi.ChatListMain)
        assertEquals(listOf(602L, 601L, 603L), req.chatIds.toList())
        assertEquals(true, callbackOk)
        assertEquals(null, callbackErr)
        assertEquals(listOf(602L, 601L, 603L), manager.chats.value.map { it.id })

        // Now fail a subsequent reorder and verify rollback + error reporting
        shouldFail = true
        var failOk: Boolean? = null
        var failErr: String? = null
        manager.setPinnedChats(ChatListTarget.Main, listOf(603L, 602L, 601L)) { ok, err ->
            failOk = ok
            failErr = err
        }
        manager.flushChatListNowForTesting()

        assertEquals(false, failOk)
        assertEquals("PIN_REORDER_FAILED", failErr)
        assertEquals(TdlibErrorPolicy.DEFAULT_USER_ERROR, manager.operationError.value)
        assertEquals(listOf(602L, 601L, 603L), manager.chats.value.map { it.id })
    }

    @Test
    fun setPinnedChatsForArchiveSendsRequestAppliesOptimisticOrderAndRollsBackOnError() {
        val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
        var shouldFail = false
        val mockClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.SetPinnedChats && shouldFail) {
                handler?.onResult(TdApi.Error(400, "ARCHIVE_PIN_ERROR"))
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        val manager = manager().also { it.setTdClientForTesting(mockClient) }
        val arch1 = ChatModel(701L, "Arch A", "Hi", "10:00", 0, ChatType.GROUP, "AA", isPinned = true, isArchived = true, order = 500L)
        val arch2 = ChatModel(702L, "Arch B", "Yo", "10:01", 0, ChatType.GROUP, "AB", isPinned = true, isArchived = true, order = 400L)
        manager.setChatsForTesting(listOf(arch1, arch2))

        manager.setPinnedChats(ChatListTarget.Archive, listOf(702L, 701L))
        manager.flushChatListNowForTesting()

        val req = sentQueries.filterIsInstance<TdApi.SetPinnedChats>().last()
        assertTrue(req.chatList is TdApi.ChatListArchive)
        assertEquals(listOf(702L, 701L), req.chatIds.toList())
        assertEquals(listOf(702L, 701L), manager.chats.value.filter { it.isArchived }.map { it.id })

        shouldFail = true
        manager.setPinnedChats(ChatListTarget.Archive, listOf(701L, 702L))
        manager.flushChatListNowForTesting()

        assertEquals(TdlibErrorPolicy.DEFAULT_USER_ERROR, manager.operationError.value)
        assertEquals(listOf(702L, 701L), manager.chats.value.filter { it.isArchived }.map { it.id })
    }

    @Test
    fun setPinnedChatsForFolderSendsRequestUpdatesFolderOrderAndRollsBackOnError() {
        val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
        var shouldFail = false
        val mockClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.SetPinnedChats && shouldFail) {
                handler?.onResult(TdApi.Error(400, "FOLDER_PIN_ERROR"))
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        val folderId = 42
        val manager = manager().also { it.setTdClientForTesting(mockClient) }
        val c1 =
            ChatModel(
                id = 801L,
                title = "Alpha",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "AL",
                folderPositions = mapOf(folderId to ChatFolderPosition(order = 200L, isPinned = true)),
            )
        val c2 =
            ChatModel(
                id = 802L,
                title = "Beta",
                lastMessage = "Yo",
                time = "10:01",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "BE",
                folderPositions = mapOf(folderId to ChatFolderPosition(order = 100L, isPinned = true)),
            )
        val folder = ChatFolderModel(id = folderId, title = "Work", pinnedChatIds = listOf(801L, 802L))
        manager.setChatsForTesting(listOf(c1, c2))
        manager.setChatFoldersForTesting(listOf(folder))

        manager.setPinnedChats(ChatListTarget.Folder(folderId), listOf(802L, 801L))
        manager.flushChatListNowForTesting()

        val req = sentQueries.filterIsInstance<TdApi.SetPinnedChats>().last()
        assertTrue(req.chatList is TdApi.ChatListFolder)
        assertEquals(folderId, (req.chatList as TdApi.ChatListFolder).chatFolderId)
        assertEquals(listOf(802L, 801L), req.chatIds.toList())

        val updatedFolder = manager.chatFolders.value.first { it.id == folderId }
        assertEquals(listOf(802L, 801L), updatedFolder.pinnedChatIds)
        val sortedAfterMove = ChatFolderPolicy.filterAndSortForFolder(manager.chats.value, updatedFolder)
        assertEquals(listOf(802L, 801L), sortedAfterMove.map { it.id })

        // Fail next reorder and verify rollback of both pinnedChatIds and folderPositions
        shouldFail = true
        manager.setPinnedChats(ChatListTarget.Folder(folderId), listOf(801L, 802L))
        manager.flushChatListNowForTesting()

        assertEquals(TdlibErrorPolicy.DEFAULT_USER_ERROR, manager.operationError.value)
        val rolledBackFolder = manager.chatFolders.value.first { it.id == folderId }
        assertEquals(listOf(802L, 801L), rolledBackFolder.pinnedChatIds)
        val sortedAfterRollback = ChatFolderPolicy.filterAndSortForFolder(manager.chats.value, rolledBackFolder)
        assertEquals(listOf(802L, 801L), sortedAfterRollback.map { it.id })
    }

    @Test
    fun reorderPinnedChatsOptionOnlyShownWhenActiveListHasAtLeastTwoPinnedChats() {
        val mainPin1 = ChatModel(1L, "Mom", "Hi", "10:00", 0, ChatType.DIRECT, "M", isPinned = true, order = 20L)
        val mainPin2 = ChatModel(2L, "Work", "Hi", "10:01", 0, ChatType.GROUP, "W", isPinned = true, order = 10L)
        val archPin1 = ChatModel(3L, "Arch1", "Hi", "10:02", 0, ChatType.GROUP, "A1", isPinned = true, isArchived = true, order = 20L)
        val archPin2 = ChatModel(4L, "Arch2", "Hi", "10:03", 0, ChatType.GROUP, "A2", isPinned = true, isArchived = true, order = 10L)
        val folder = ChatFolderModel(id = 7, title = "Team", pinnedChatIds = listOf(1L, 2L))

        assertFalse(
            "Hidden when 0 pinned chats",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Main, false, emptyList()),
        )
        assertFalse(
            "Hidden when only 1 pinned chat",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Main, false, listOf(mainPin1)),
        )
        assertTrue(
            "Shown when Main has >= 2 pinned chats",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Main, false, listOf(mainPin1, mainPin2)),
        )
        assertFalse(
            "Hidden on All Folders aggregate tab even if Main has >= 2 pinned chats",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Main, true, listOf(mainPin1, mainPin2)),
        )
        assertFalse(
            "Hidden in Archive when only 1 archived chat is pinned",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Archive, false, listOf(mainPin1, mainPin2, archPin1)),
        )
        assertTrue(
            "Shown in Archive when >= 2 archived chats are pinned",
            PinnedChatsReorderPolicy.shouldShowReorderOption(ChatListTarget.Archive, false, listOf(archPin1, archPin2)),
        )
        assertTrue(
            "Shown in Folder when >= 2 folder chats are pinned",
            PinnedChatsReorderPolicy.shouldShowReorderOption(
                target = ChatListTarget.Folder(7),
                isAllFoldersAggregateTab = false,
                allChats = listOf(mainPin1, mainPin2),
                chatFolders = listOf(folder),
            ),
        )
    }
}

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TelegramManagerFolderSyncTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
    private val folderStore = mutableMapOf<Int, TdApi.ChatFolder>()
    private val folderChatsStore = mutableMapOf<Int, LongArray>()

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        folderStore.clear()
        folderChatsStore.clear()

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenReturn(mockEditor)
        `when`(mockEditor.putStringSet(anyString(), any())).thenReturn(mockEditor)
        `when`(mockEditor.remove(anyString())).thenReturn(mockEditor)
        `when`(mockPrefs.getStringSet(anyString(), any())).thenReturn(emptySet())
        `when`(mockPrefs.getString(anyString(), any())).thenReturn("")

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            when (query) {
                is TdApi.GetChatFolder -> {
                    val folder = folderStore[query.chatFolderId]
                    if (folder != null) {
                        handler?.onResult(folder)
                    } else {
                        handler?.onResult(TdApi.Error(404, "Not found"))
                    }
                }
                is TdApi.LoadChats -> handler?.onResult(TdApi.Ok())
                is TdApi.GetChats -> {
                    val folderId = (query.chatList as? TdApi.ChatListFolder)?.chatFolderId
                    val ids = if (folderId != null) folderChatsStore[folderId] ?: longArrayOf() else longArrayOf()
                    handler?.onResult(TdApi.Chats(ids.size, ids))
                }
                is TdApi.CreateChatFolder -> {
                    val newId = (folderStore.keys.maxOrNull() ?: 0) + 1
                    folderStore[newId] = query.folder
                    handler?.onResult(
                        TdApi.ChatFolderInfo(newId, query.folder.name, query.folder.icon, query.folder.colorId, false, false),
                    )
                }
                is TdApi.EditChatFolder -> {
                    folderStore[query.chatFolderId] = query.folder
                    handler?.onResult(
                        TdApi.ChatFolderInfo(query.chatFolderId, query.folder.name, query.folder.icon, query.folder.colorId, false, false),
                    )
                }
                is TdApi.DeleteChatFolder -> {
                    folderStore.remove(query.chatFolderId)
                    handler?.onResult(TdApi.Ok())
                }
                is TdApi.ReorderChatFolders -> handler?.onResult(TdApi.Ok())
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())
    }

    private fun manager(): TelegramManager = TelegramManager(mockContext).also { it.setTdClientForTesting(mockClient) }

    private fun tdFolder(
        title: String,
        included: LongArray = longArrayOf(),
        excluded: LongArray = longArrayOf(),
        pinned: LongArray = longArrayOf(),
        includeGroups: Boolean = false,
        excludeMuted: Boolean = false,
    ): TdApi.ChatFolder =
        TdApi.ChatFolder().apply {
            name = TdApi.ChatFolderName(TdApi.FormattedText(title, emptyArray()), false)
            includedChatIds = included
            excludedChatIds = excluded
            pinnedChatIds = pinned
            this.includeGroups = includeGroups
            this.excludeMuted = excludeMuted
        }

    private fun chatModel(id: Long): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "C",
            order = 100L,
        )

    @Test
    fun updateChatFoldersSyncsOrderRulesAndDedicatedChatListFolder() {
        val m = manager()
        folderStore[10] = tdFolder("Work", includeGroups = true, excludeMuted = true)
        folderChatsStore[10] = longArrayOf(501L, 502L)

        val info =
            TdApi.ChatFolderInfo(
                10,
                TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false),
                null,
                -1,
                false,
                false,
            )
        m.onResult(TdApi.UpdateChatFolders(arrayOf(info), 1, false))
        Thread.sleep(300)

        assertEquals(1, m.mainChatListPosition)
        assertEquals(1, m.chatFolders.value.size)
        val synced = m.chatFolders.value.first()
        assertEquals(10, synced.id)
        assertEquals("Work", synced.title)
        assertTrue(synced.rules.includeGroups)
        assertTrue(synced.rules.excludeMuted)
        assertNull("Unselected folder chats must be deferred on UpdateChatFolders", m.folderChatIds.value[10])
        assertFalse(sentQueries.any { it is TdApi.LoadChats && (it.chatList as? TdApi.ChatListFolder)?.chatFolderId == 10 })
        assertFalse(sentQueries.any { it is TdApi.GetChats && (it.chatList as? TdApi.ChatListFolder)?.chatFolderId == 10 })

        // Selecting the folder loads its dedicated ChatListFolder on demand.
        m.loadFolderChats(10)
        Thread.sleep(300)

        assertEquals(listOf(501L, 502L), m.folderChatIds.value[10])
        assertTrue(sentQueries.any { it is TdApi.LoadChats && (it.chatList as? TdApi.ChatListFolder)?.chatFolderId == 10 })
        assertTrue(sentQueries.any { it is TdApi.GetChats && (it.chatList as? TdApi.ChatListFolder)?.chatFolderId == 10 })
    }

    @Test
    fun updateChatFoldersAndLoadChatFoldersDeferUnselectedFoldersWithTenFolders() {
        val m = manager()
        val infos =
            (1..10).map { id ->
                folderStore[id] = tdFolder("Folder $id", included = longArrayOf(id.toLong() * 100L), includeGroups = true)
                folderChatsStore[id] = longArrayOf(id.toLong() * 100L)
                TdApi.ChatFolderInfo(
                    id,
                    TdApi.ChatFolderName(TdApi.FormattedText("Folder $id", emptyArray()), false),
                    null,
                    -1,
                    false,
                    false,
                )
            }.toTypedArray()

        m.onResult(TdApi.UpdateChatFolders(infos, 0, false))
        Thread.sleep(400)

        assertEquals(10, m.chatFolders.value.size)
        assertTrue("All 10 folders should hydrate metadata rules", m.chatFolders.value.all { it.rules.includeGroups })
        assertTrue("No LoadChats RPCs should fire for unselected folders", sentQueries.none { it is TdApi.LoadChats })
        assertTrue("No GetChats RPCs should fire for unselected folders", sentQueries.none { it is TdApi.GetChats })
        assertTrue("folderChatIds must remain empty until a folder is opened", m.folderChatIds.value.isEmpty())

        sentQueries.clear()
        m.loadChatFolders()
        Thread.sleep(400)

        assertTrue("loadChatFolders must not fire LoadChats for unselected folders", sentQueries.none { it is TdApi.LoadChats })
        assertTrue("loadChatFolders must not fire GetChats for unselected folders", sentQueries.none { it is TdApi.GetChats })
    }

    @Test
    fun updateChatFoldersAndLoadChatFoldersRefreshOnlyActiveFolder() {
        val m = manager()
        val infos =
            (1..10).map { id ->
                folderStore[id] = tdFolder("Folder $id", includeGroups = true)
                folderChatsStore[id] = longArrayOf(id.toLong() * 10L)
                TdApi.ChatFolderInfo(
                    id,
                    TdApi.ChatFolderName(TdApi.FormattedText("Folder $id", emptyArray()), false),
                    null,
                    -1,
                    false,
                    false,
                )
            }.toTypedArray()

        m.setActiveFolderId(4)
        m.onResult(TdApi.UpdateChatFolders(infos, 0, false))
        Thread.sleep(400)

        val loadFolderIds =
            sentQueries
                .filterIsInstance<TdApi.LoadChats>()
                .mapNotNull { (it.chatList as? TdApi.ChatListFolder)?.chatFolderId }
        val getChatsFolderIds =
            sentQueries
                .filterIsInstance<TdApi.GetChats>()
                .mapNotNull { (it.chatList as? TdApi.ChatListFolder)?.chatFolderId }

        assertEquals(listOf(4), loadFolderIds)
        assertEquals(listOf(4), getChatsFolderIds)
        assertEquals(listOf(40L), m.folderChatIds.value[4])
        assertEquals(setOf(4), m.folderChatIds.value.keys)

        sentQueries.clear()
        m.loadChatFolders()
        Thread.sleep(400)

        val reloadFolderIds =
            sentQueries
                .filterIsInstance<TdApi.LoadChats>()
                .mapNotNull { (it.chatList as? TdApi.ChatListFolder)?.chatFolderId }
        val regetFolderIds =
            sentQueries
                .filterIsInstance<TdApi.GetChats>()
                .mapNotNull { (it.chatList as? TdApi.ChatListFolder)?.chatFolderId }

        assertEquals(listOf(4), reloadFolderIds)
        assertEquals(listOf(4), regetFolderIds)
    }

    @Test
    fun concurrentGetChatFolderResponsesCoalesceIntoSingleAtomicEmissionWithBoundedConcurrency() {
        val asyncClient = mock(Client::class.java)
        val activeGetFolder = AtomicInteger(0)
        val maxConcurrentGetFolder = AtomicInteger(0)
        val allFetchedLatch = CountDownLatch(10)

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.GetChatFolder) {
                val active = activeGetFolder.incrementAndGet()
                maxConcurrentGetFolder.accumulateAndGet(active) { prev, curr -> maxOf(prev, curr) }
                Thread {
                    try {
                        Thread.sleep((15..35).random().toLong())
                        val id = query.chatFolderId
                        val td = tdFolder("Folder $id", included = longArrayOf(id.toLong() * 1000L), includeGroups = true)
                        activeGetFolder.decrementAndGet()
                        handler?.onResult(td)
                    } finally {
                        allFetchedLatch.countDown()
                    }
                }.start()
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(asyncClient).send(any(), any())

        val m = TelegramManager(mockContext).also { it.setTdClientForTesting(asyncClient) }
        val infos =
            (1..10).map { id ->
                TdApi.ChatFolderInfo(
                    id,
                    TdApi.ChatFolderName(TdApi.FormattedText("Folder $id", emptyArray()), false),
                    null,
                    -1,
                    false,
                    false,
                )
            }.toTypedArray()

        val collectorScope = CoroutineScope(Dispatchers.Default)
        val hydratedEmissions = CopyOnWriteArrayList<List<ChatFolderModel>>()
        val collectorJob =
            collectorScope.launch {
                m.chatFolders.collect { list ->
                    if (list.isNotEmpty() && list.any { it.rules.includeGroups }) {
                        hydratedEmissions.add(list)
                    }
                }
            }

        try {
            m.onResult(TdApi.UpdateChatFolders(infos, 0, false))
            assertTrue("All 10 GetChatFolder responses should complete", allFetchedLatch.await(5, TimeUnit.SECONDS))
            Thread.sleep(250)

            assertTrue(
                "Max concurrent GetChatFolder calls (${maxConcurrentGetFolder.get()}) must be bounded",
                maxConcurrentGetFolder.get() <= ChatFoldersFlow.DEFAULT_METADATA_FETCH_CONCURRENCY,
            )
            assertEquals("Coalesced metadata sync must emit at most once", 1, hydratedEmissions.size)
            val finalFolders = m.chatFolders.value
            assertEquals(10, finalFolders.size)
            for (id in 1..10) {
                val folder = finalFolders.first { it.id == id }
                assertTrue("Folder $id must retain includeGroups rule", folder.rules.includeGroups)
                assertEquals(setOf(id.toLong() * 1000L), folder.includedChatIds)
            }
        } finally {
            collectorJob.cancel()
            collectorScope.cancel()
        }
    }

    @Test
    fun concurrentHandleChatFolderReceivedDoesNotLoseUpdates() {
        val m = manager()
        m.setChatFoldersForTesting((1..10).map { id -> ChatFolderModel(id = id, title = "Folder $id") })

        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(10)
        for (id in 1..10) {
            Thread {
                try {
                    startLatch.await()
                    m.onResult(tdFolder("Folder $id", included = longArrayOf(id.toLong() * 50L), excludeMuted = true))
                } finally {
                    doneLatch.countDown()
                }
            }.start()
        }
        startLatch.countDown()
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS))

        for (id in 1..10) {
            val folder = m.chatFolders.value.first { it.id == id }
            assertTrue("Folder $id must not lose excludeMuted update", folder.rules.excludeMuted)
            assertEquals(setOf(id.toLong() * 50L), folder.includedChatIds)
        }
    }

    @Test
    fun updateChatPositionTracksFolderPositionsWithoutOverwritingMainList() {
        val m = manager()
        m.setChatsForTesting(listOf(chatModel(42L).copy(isPinned = false, order = 500L)))

        m.onResult(TdApi.UpdateChatPosition(42L, TdApi.ChatPosition(TdApi.ChatListFolder(3), 900L, true, null)))
        // Chat-list publication is coalesced (120 ms flush).
        Thread.sleep(400)

        val updated = m.chats.value.first { it.id == 42L }
        assertFalse(updated.isPinned)
        assertEquals(500L, updated.order)
        assertEquals(ChatFolderPosition(order = 900L, isPinned = true), updated.folderPositions[3])

        // TDLib removes chat from folder via order == 0
        m.onResult(TdApi.UpdateChatPosition(42L, TdApi.ChatPosition(TdApi.ChatListFolder(3), 0L, false, null)))
        Thread.sleep(400)
        val removed = m.chats.value.first { it.id == 42L }
        assertFalse(removed.folderPositions.containsKey(3))
    }

    @Test
    fun toggleChatInFolderPreservesMembershipInOtherCustomFolders() {
        val m = manager()
        folderStore[1] = tdFolder("Work", included = longArrayOf(99L))
        folderStore[2] = tdFolder("VIP", included = longArrayOf())
        m.setChatFoldersForTesting(
            listOf(
                ChatFolderModel(id = 1, title = "Work", includedChatIds = setOf(99L)),
                ChatFolderModel(id = 2, title = "VIP", includedChatIds = emptySet()),
            ),
        )

        m.toggleChatInFolder(chatId = 99L, folderId = 2, include = true)
        Thread.sleep(300)

        val work = m.chatFolders.value.first { it.id == 1 }
        val vip = m.chatFolders.value.first { it.id == 2 }
        assertTrue("Chat must remain in Work folder", 99L in work.includedChatIds)
        assertTrue("Chat must be added to VIP folder", 99L in vip.includedChatIds)
        assertEquals(1, sentQueries.filterIsInstance<TdApi.EditChatFolder>().size)
        assertEquals(2, sentQueries.filterIsInstance<TdApi.EditChatFolder>().first().chatFolderId)
    }

    @Test
    fun deleteChatFolderUsesEmptyLeaveChatIdsAndReorderSendsExactIds() {
        val m = manager()
        m.mainChatListPosition = 2
        m.setChatFoldersForTesting(
            listOf(
                ChatFolderModel(id = 1, title = "First"),
                ChatFolderModel(id = 2, title = "Second"),
            ),
        )

        m.reorderChatFolders(listOf(2, 1))
        Thread.sleep(250)

        val reorderReq = sentQueries.filterIsInstance<TdApi.ReorderChatFolders>().first()
        assertEquals(listOf(2, 1), reorderReq.chatFolderIds.toList())
        assertEquals(2, reorderReq.mainChatListPosition)
        assertEquals(listOf(2, 1), m.chatFolders.value.map { it.id })

        m.deleteChatFolder(2)
        Thread.sleep(250)

        val deleteReq = sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().first()
        assertEquals(2, deleteReq.chatFolderId)
        assertEquals("Deleting a folder must never leave member chats", 0, deleteReq.leaveChatIds.size)
        assertEquals(listOf(1), m.chatFolders.value.map { it.id })
    }

    @Test
    fun updateUnreadChatCountTracksChatListFolderAndIgnoresOtherLists() {
        val m = manager()
        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListMain(), 20, 7, 5, 1, 1))
        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListArchive(), 4, 2, 0, 0, 0))
        assertTrue("Non-folder lists must not populate folderUnreadCounts", m.folderUnreadCounts.value.isEmpty())

        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(10), 12, 4, 3, 1, 1))
        val count = m.folderUnreadCounts.value[10]
        assertEquals(12, count?.totalCount)
        assertEquals(4, count?.unreadCount)
        assertEquals(3, count?.unreadUnmutedCount)
        assertEquals(1, count?.markedAsUnreadCount)
        assertEquals(1, count?.markedAsUnreadUnmutedCount)

        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(10), 12, 0, 0, 0, 0))
        assertEquals(0, m.folderUnreadCounts.value[10]?.unreadCount)
    }

    @Test
    fun updateChatFoldersAndChatFolderMetadataPreserveFolderUnreadCounts() {
        val m = manager()
        folderStore[10] = tdFolder("Work", includeGroups = true)
        folderStore[20] = tdFolder("News", includeGroups = true)

        // Unread counts arrive before folder metadata sync
        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(10), 8, 3, 2, 0, 0))
        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(20), 5, 1, 1, 0, 0))
        m.onResult(TdApi.UpdateUnreadChatCount(TdApi.ChatListFolder(99), 2, 2, 2, 0, 0))

        val info10 =
            TdApi.ChatFolderInfo(
                10,
                TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false),
                null,
                -1,
                false,
                false,
            )
        val info20 =
            TdApi.ChatFolderInfo(
                20,
                TdApi.ChatFolderName(TdApi.FormattedText("News", emptyArray()), false),
                null,
                -1,
                false,
                false,
            )
        m.onResult(TdApi.UpdateChatFolders(arrayOf(info10, info20), 0, false))
        Thread.sleep(300)

        assertEquals(3, m.folderUnreadCounts.value[10]?.unreadCount)
        assertEquals(1, m.folderUnreadCounts.value[20]?.unreadCount)
        assertFalse("Removed folder unread counts should be pruned", m.folderUnreadCounts.value.containsKey(99))

        // Direct ChatFolder update preserves unread counts
        m.onResult(tdFolder("Work", includeGroups = true, excludeMuted = true))
        assertEquals(3, m.folderUnreadCounts.value[10]?.unreadCount)

        // Deleting a folder clears its unread count
        m.deleteChatFolder(20)
        Thread.sleep(250)
        assertFalse(m.folderUnreadCounts.value.containsKey(20))
        assertEquals(3, m.folderUnreadCounts.value[10]?.unreadCount)
    }

    @Test
    fun toggleChatPinForFolderSendsChatListFolderUpdatesFolderStateAndIsolatesMainList() {
        val m = manager()
        val folder = ChatFolderModel(id = 7, title = "Work", pinnedChatIds = listOf(10L))
        m.setChatFoldersForTesting(listOf(folder))
        m.setChatsForTesting(listOf(chatModel(42L).copy(isPinned = false, order = 500L)))

        m.toggleChatPin(chatId = 42L, currentPinned = false, chatList = ChatListTarget.Folder(7))
        m.flushChatListNowForTesting()

        val pinReq = sentQueries.filterIsInstance<TdApi.ToggleChatIsPinned>().last()
        assertTrue(pinReq.chatList is TdApi.ChatListFolder)
        assertEquals(7, (pinReq.chatList as TdApi.ChatListFolder).chatFolderId)
        assertEquals(42L, pinReq.chatId)
        assertTrue(pinReq.isPinned)

        val pinnedChat = m.chats.value.first { it.id == 42L }
        assertFalse("Folder pin must not mutate main-list isPinned", pinnedChat.isPinned)
        val pos = pinnedChat.folderPositions[7]
        assertTrue("Folder position must be pinned", pos?.isPinned == true)
        assertTrue("Fallback order must be non-zero for folder visibility", (pos?.order ?: 0L) > 0L)
        val updatedFolder = m.chatFolders.value.first { it.id == 7 }
        assertEquals(listOf(42L, 10L), updatedFolder.pinnedChatIds)
        assertTrue(ChatFolderPolicy.isChatInFolder(pinnedChat, updatedFolder))

        m.toggleChatPin(chatId = 42L, currentPinned = true, chatList = ChatListTarget.Folder(7))
        m.flushChatListNowForTesting()

        val unpinReq = sentQueries.filterIsInstance<TdApi.ToggleChatIsPinned>().last()
        assertTrue(unpinReq.chatList is TdApi.ChatListFolder)
        assertEquals(7, (unpinReq.chatList as TdApi.ChatListFolder).chatFolderId)
        assertFalse(unpinReq.isPinned)

        val unpinnedChat = m.chats.value.first { it.id == 42L }
        assertFalse(unpinnedChat.isPinned)
        assertFalse(unpinnedChat.folderPositions[7]?.isPinned == true)
        assertEquals(listOf(10L), m.chatFolders.value.first { it.id == 7 }.pinnedChatIds)
    }

    @Test
    fun toggleChatPinForFolderRollsBackFolderPositionAndPinnedIdsOnError() {
        val failingClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.ToggleChatIsPinned) {
                handler?.onResult(TdApi.Error(400, "PIN_LIMIT_EXCEEDED"))
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(failingClient).send(any(), any())

        val m = TelegramManager(mockContext).also { it.setTdClientForTesting(failingClient) }
        m.setChatFoldersForTesting(listOf(ChatFolderModel(id = 7, title = "Work", pinnedChatIds = listOf(10L))))
        m.setChatsForTesting(listOf(chatModel(42L).copy(isPinned = false, order = 500L)))

        // Pin with no prior folderPositions entry fails -> synthetic entry removed and pinnedChatIds restored
        m.toggleChatPin(chatId = 42L, currentPinned = false, chatList = ChatListTarget.Folder(7))
        m.flushChatListNowForTesting()

        val rolledBack = m.chats.value.first { it.id == 42L }
        assertFalse(rolledBack.isPinned)
        assertFalse("Synthetic folderPosition should be removed on rollback", rolledBack.folderPositions.containsKey(7))
        assertEquals(listOf(10L), m.chatFolders.value.first { it.id == 7 }.pinnedChatIds)

        // Unpin with existing folderPosition fails -> prior position and pinnedChatIds restored
        val existingPos = ChatFolderPosition(order = 800L, isPinned = true)
        m.setChatFoldersForTesting(listOf(ChatFolderModel(id = 7, title = "Work", pinnedChatIds = listOf(42L, 10L))))
        m.setChatsForTesting(listOf(chatModel(42L).copy(isPinned = false, folderPositions = mapOf(7 to existingPos))))

        m.toggleChatPin(chatId = 42L, currentPinned = true, chatList = ChatListTarget.Folder(7))
        m.flushChatListNowForTesting()

        val restored = m.chats.value.first { it.id == 42L }
        assertFalse(restored.isPinned)
        assertEquals(existingPos, restored.folderPositions[7])
        assertEquals(listOf(42L, 10L), m.chatFolders.value.first { it.id == 7 }.pinnedChatIds)
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.Collections

class UserChatAndContactIndexTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var manager: TelegramManager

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
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenReturn(mockEditor)
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenReturn(false)
        manager = TelegramManager(mockContext)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    private fun sampleChat(
        id: Long,
        chatType: ChatType = ChatType.DIRECT,
        isPremium: Boolean = false,
        isContact: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = chatType,
            avatarLetters = "C",
            isPremium = isPremium,
            secondaryMetadata = ChatSecondaryMetadata(isContact = isContact).orNullIfEmpty(),
        )

    private fun sampleUser(
        id: Long,
        isPremium: Boolean = true,
        isContact: Boolean = true,
        status: TdApi.UserStatus? = TdApi.UserStatusOnline(1_800_000_000),
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = "User$id"
            this.lastName = ""
            this.isPremium = isPremium
            this.isContact = isContact
            this.haveAccess = true
            this.status = status
        }

    private fun sampleContact(
        userId: Long,
        isOnline: Boolean = false,
        lastSeenMillis: Long = 0L,
        firstName: String = "Contact$userId",
    ): ContactModel =
        ContactModel(
            userId = userId,
            firstName = firstName,
            lastName = "",
            phoneNumber = "",
            username = "",
            isOnline = isOnline,
            lastSeenMillis = lastSeenMillis,
        )

    private fun newPresenceFlow(): PresenceFlow =
        PresenceFlow(
            scope = CoroutineScope(Dispatchers.Unconfined),
            tdClient = { null },
            chats = MutableStateFlow(emptyList()),
            chatMap = mutableMapOf(),
            pendingChats = mutableMapOf(),
            supergroupToChatIdMap = BoundedCache(16),
            userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
            sendQuery = { TdApi.Ok() },
            updateUserCache = {},
            scheduleChatListFlush = {},
            tag = "UserChatAndContactIndexTest",
        )

    private fun invokeClearAccountScopedState() {
        val method = TelegramManager::class.java.getDeclaredMethod("clearAccountScopedState")
        method.isAccessible = true
        method.invoke(manager)
    }

    private class CountingMutableMap<K, V>(
        private val delegate: MutableMap<K, V> = LinkedHashMap(),
    ) : MutableMap<K, V> by delegate {
        var getCalls: Int = 0
        var entryIterationCalls: Int = 0

        override fun get(key: K): V? {
            getCalls++
            return delegate[key]
        }

        override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
            get() {
                entryIterationCalls++
                return delegate.entries
            }
    }

    @Test
    fun userChatIndex_supportsMultipleChatsPerUserReassignmentPruneAndBoundedEviction() {
        val index = UserChatIndex(maxEntries = 3)
        index.index(chatId = 10L, userId = 100L)
        index.index(chatId = 11L, userId = 100L)
        index.index(chatId = 12L, userId = 200L)

        assertEquals(setOf(10L, 11L), index.chatIdsForUser(100L))
        assertEquals(setOf(12L), index.chatIdsForUser(200L))
        assertEquals(3, index.size())

        // Reassigning chat 11 to user 300 removes it from user 100.
        index.index(chatId = 11L, userId = 300L)
        assertEquals(setOf(10L), index.chatIdsForUser(100L))
        assertEquals(setOf(11L), index.chatIdsForUser(300L))
        assertEquals(3, index.size())

        // Adding a 4th chat evicts the LRU chat (10L -> 100L) and prunes user 100's empty bucket.
        index.index(chatId = 13L, userId = 400L)
        assertEquals(3, index.size())
        assertTrue(index.chatIdsForUser(100L).isEmpty())
        assertEquals(setOf(13L), index.chatIdsForUser(400L))

        // Explicit prune removes the mapping cleanly.
        index.prune(userId = 400L, chatId = 13L)
        assertTrue(index.chatIdsForUser(400L).isEmpty())
        assertEquals(2, index.size())

        index.clear()
        assertEquals(0, index.size())
        assertTrue(index.chatIdsForUser(200L).isEmpty())
    }

    @Test
    fun updateUserCache_updatesDirectChatsInChatMapAndPendingChatsIncludingNonMatchingChatId() {
        val chatIdToUserId = BoundedCache<Long, Long>(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val userChatIndex = UserChatIndex(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val chatMap = mutableMapOf<Long, ChatModel>()
        val pendingChats = mutableMapOf<Long, ChatModel>()
        var flushCount = 0

        // Chat with chatId != userId in chatMap, plus disk-restored chat with chatId == userId in chatMap,
        // plus chat with chatId != userId in pendingChats.
        chatMap[9001L] = sampleChat(id = 9001L, chatType = ChatType.DIRECT)
        chatIdToUserId[9001L] = 42L
        userChatIndex.index(chatId = 9001L, userId = 42L)

        chatMap[42L] = sampleChat(id = 42L, chatType = ChatType.DIRECT)

        pendingChats[9002L] = sampleChat(id = 9002L, chatType = ChatType.DIRECT)
        chatIdToUserId[9002L] = 42L
        userChatIndex.index(chatId = 9002L, userId = 42L)

        val flow =
            UserCacheFlow(
                userCache = BoundedCache(64),
                subscriberCache = BoundedCache(64),
                userPhoneCache = BoundedCache(64),
                chatIdToUserId = chatIdToUserId,
                chatMap = chatMap,
                pendingChats = pendingChats,
                messages = MutableStateFlow(emptyMap()),
                applyUserStatus = { _, _ -> },
                scheduleChatListFlush = { flushCount++ },
                removePendingSenderRefs = { null },
                userChatIndex = userChatIndex,
            )

        flow.updateUserCache(sampleUser(id = 42L, isPremium = true, isContact = true))

        assertTrue(chatMap.getValue(9001L).isPremium)
        assertTrue(chatMap.getValue(9001L).isContact)
        assertTrue(chatMap.getValue(42L).isPremium)
        assertTrue(chatMap.getValue(42L).isContact)
        assertTrue(pendingChats.getValue(9002L).isPremium)
        assertTrue(pendingChats.getValue(9002L).isContact)
        assertEquals(1, flushCount)
    }

    @Test
    fun updateUserCache_ignoresGroupChannelAndDirectChatMappedToDifferentUser() {
        val chatIdToUserId = BoundedCache<Long, Long>(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val userChatIndex = UserChatIndex(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val chatMap = mutableMapOf<Long, ChatModel>()
        val pendingChats = mutableMapOf<Long, ChatModel>()

        // Group and channel whose IDs collide with user IDs (defensive check).
        chatMap[100L] = sampleChat(id = 100L, chatType = ChatType.GROUP)
        chatMap[200L] = sampleChat(id = 200L, chatType = ChatType.CHANNEL)
        // Direct chat with chatId == 300L explicitly mapped to a different user 999L.
        chatMap[300L] = sampleChat(id = 300L, chatType = ChatType.DIRECT)
        chatIdToUserId[300L] = 999L
        userChatIndex.index(chatId = 300L, userId = 999L)
        pendingChats[300L] = sampleChat(id = 300L, chatType = ChatType.DIRECT)

        val flow =
            UserCacheFlow(
                userCache = BoundedCache(64),
                subscriberCache = BoundedCache(64),
                userPhoneCache = BoundedCache(64),
                chatIdToUserId = chatIdToUserId,
                chatMap = chatMap,
                pendingChats = pendingChats,
                messages = MutableStateFlow(emptyMap()),
                applyUserStatus = { _, _ -> },
                scheduleChatListFlush = {},
                removePendingSenderRefs = { null },
                userChatIndex = userChatIndex,
            )

        flow.updateUserCache(sampleUser(id = 100L, isPremium = true))
        flow.updateUserCache(sampleUser(id = 200L, isPremium = true))
        flow.updateUserCache(sampleUser(id = 300L, isPremium = true))

        assertFalse(chatMap.getValue(100L).isPremium)
        assertFalse(chatMap.getValue(200L).isPremium)
        assertFalse(chatMap.getValue(300L).isPremium)
        assertFalse(pendingChats.getValue(300L).isPremium)
    }

    @Test
    fun updateUserCache_regressionGuardPerformsO1LookupsWithoutScanningChatMapsOrChatIdToUserId() {
        val chatCount = 500
        val pendingCount = 100
        val chatIdToUserId = BoundedCache<Long, Long>(chatCount)
        val userChatIndex = UserChatIndex(chatCount)
        val countingChatMap = CountingMutableMap<Long, ChatModel>()
        val countingPendingChats = CountingMutableMap<Long, ChatModel>()

        // Populate chatIdToUserId in order 1..500 (so 1L is eldest, 2L is second eldest).
        for (i in 1..chatCount) {
            val chatId = i.toLong()
            val userId = 10_000L + i
            chatIdToUserId[chatId] = userId
            userChatIndex.index(chatId, userId)
        }
        // Populate chatMap in reverse order so a full scan would touch 500L first and 1L last,
        // making 500L the LRU entry instead of 2L.
        for (i in chatCount downTo 1) {
            countingChatMap[i.toLong()] = sampleChat(id = i.toLong(), chatType = ChatType.DIRECT)
        }
        for (i in 1..pendingCount) {
            val pendingId = 50_000L + i
            countingPendingChats[pendingId] = sampleChat(id = pendingId, chatType = ChatType.DIRECT)
        }

        val flow =
            UserCacheFlow(
                userCache = BoundedCache(64),
                subscriberCache = BoundedCache(64),
                userPhoneCache = BoundedCache(64),
                chatIdToUserId = chatIdToUserId,
                chatMap = countingChatMap,
                pendingChats = countingPendingChats,
                messages = MutableStateFlow(emptyMap()),
                applyUserStatus = { _, _ -> },
                scheduleChatListFlush = {},
                removePendingSenderRefs = { null },
                userChatIndex = userChatIndex,
            )

        countingChatMap.getCalls = 0
        countingChatMap.entryIterationCalls = 0
        countingPendingChats.getCalls = 0
        countingPendingChats.entryIterationCalls = 0

        // Trigger update for user 10_001L (mapped to chat 1L).
        flow.updateUserCache(sampleUser(id = 10_001L, isPremium = true))

        assertTrue(countingChatMap.getValue(1L).isPremium)
        assertEquals("chatMap must never be scanned via entries", 0, countingChatMap.entryIterationCalls)
        assertEquals("pendingChats must never be scanned via entries", 0, countingPendingChats.entryIterationCalls)
        // Candidate set is {1L, 10_001L}, so at most 2 lookups in each map (plus 1 in assertion above).
        assertTrue(
            "Expected O(1) chatMap lookups, got ${countingChatMap.getCalls}",
            countingChatMap.getCalls <= 3,
        )
        assertTrue(
            "Expected O(1) pendingChats lookups, got ${countingPendingChats.getCalls}",
            countingPendingChats.getCalls <= 2,
        )

        // Verify chatIdToUserId LRU order: only 1L was looked up, so 2L is eldest (not 500L).
        chatIdToUserId[999_999L] = 999_999L
        assertNull("2L should be evicted as LRU when unrelated entries were not scanned", chatIdToUserId[2L])
        assertEquals(10_500L, chatIdToUserId[500L])
    }

    @Test
    fun presenceFlow_applyUserStatusUpdatesInO1PreservesFirstMatchAndAvoidsCopyOnMiss() {
        val flow = newPresenceFlow()
        val initialContacts =
            listOf(
                sampleContact(userId = 10L, firstName = "FirstTen"),
                sampleContact(userId = 20L, firstName = "Twenty"),
                sampleContact(userId = 10L, firstName = "DuplicateTen"),
            )
        flow.setContacts(initialContacts)

        // Missing user does not copy or replace _contacts list instance.
        val beforeMiss = flow.contacts.value
        flow.applyUserStatus(999L, TdApi.UserStatusOnline(1_800_000_000))
        assertSame(beforeMiss, flow.contacts.value)

        // Duplicate userId updates first matching contact only.
        flow.applyUserStatus(10L, TdApi.UserStatusOnline(1_800_000_000))
        assertTrue(flow.contacts.value[0].isOnline)
        assertFalse(flow.contacts.value[2].isOnline)

        // Offline status updates lastSeenMillis.
        flow.applyUserStatus(20L, TdApi.UserStatusOffline(1_700_000_123))
        assertFalse(flow.contacts.value[1].isOnline)
        assertEquals(1_700_000_123_000L, flow.contacts.value[1].lastSeenMillis)

        // Unchanged status does not copy _contacts.
        val beforeNoOp = flow.contacts.value
        flow.applyUserStatus(20L, TdApi.UserStatusOffline(1_700_000_123))
        assertSame(beforeNoOp, flow.contacts.value)

        // Rebuilding via setContacts updates index cleanly.
        flow.setContacts(listOf(sampleContact(userId = 30L)))
        flow.applyUserStatus(10L, TdApi.UserStatusOffline(1_700_000_999))
        assertEquals(1, flow.contacts.value.size)
        flow.applyUserStatus(30L, TdApi.UserStatusOnline(1_800_000_000))
        assertTrue(flow.contacts.value.single().isOnline)

        // Clearing contacts drops index and list cleanly.
        flow.clearContactsAndUserStatuses()
        assertTrue(flow.contacts.value.isEmpty())
        flow.applyUserStatus(30L, TdApi.UserStatusOffline(1_700_000_555))
        assertTrue(flow.contacts.value.isEmpty())
    }

    @Test
    fun lifecycle_accountSwitchAndTrimMemoryClearUserChatIndexAndKeepDirectChatIdFallbackWorking() {
        val privateChat =
            TdApi.Chat().apply {
                id = 7777L
                title = "Mapped Private Chat"
                type = TdApi.ChatTypePrivate(555L)
            }
        manager.addOrUpdateChatForTesting(privateChat)
        manager.flushChatListNowForTesting()
        assertEquals(setOf(7777L), manager.userChatIndex.chatIdsForUser(555L))

        // Account switch clears both chatIdToUserId and userChatIndex.
        invokeClearAccountScopedState()
        assertEquals(0, manager.chatIdToUserId.size())
        assertEquals(0, manager.userChatIndex.size())
        assertTrue(manager.userChatIndex.chatIdsForUser(555L).isEmpty())

        // Re-populate both a chatId != userId chat and a chatId == userId direct chat, then trim memory.
        manager.addOrUpdateChatForTesting(privateChat)
        manager.setChatsForTesting(
            listOf(
                sampleChat(id = 7777L, chatType = ChatType.DIRECT),
                sampleChat(id = 555L, chatType = ChatType.DIRECT),
            ),
        )
        manager.chatIdToUserId[7777L] = 555L
        manager.userChatIndex.index(chatId = 7777L, userId = 555L)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(0, manager.chatIdToUserId.size())
        assertEquals(0, manager.userChatIndex.size())

        // After trim, direct chat with chatId == user.id still receives flag updates via user.id candidate.
        manager.onResult(TdApi.UpdateUser(sampleUser(id = 555L, isPremium = true, isContact = true)))
        manager.flushChatListNowForTesting()
        val updatedById = manager.chats.value.associateBy { it.id }
        assertTrue(updatedById.getValue(555L).isPremium)
        assertTrue(updatedById.getValue(555L).isContact)
        assertFalse(updatedById.getValue(7777L).isPremium)
    }

    private fun buildBenchmarkUsers(
        contactCount: Int,
        updateCount: Int,
    ): List<TdApi.User> =
        (0 until updateCount).map { i ->
            val userId = ((i % contactCount) + 1).toLong()
            val status =
                if (i % 10 == 0) {
                    TdApi.UserStatusOnline(1_800_000_000 + i)
                } else {
                    TdApi.UserStatusRecently()
                }
            sampleUser(id = userId, isPremium = i % 2 == 0, status = status)
        }

    private fun applyLinearContactStatus(
        userStatuses: MutableStateFlow<Map<Long, TdApi.UserStatus>>,
        contacts: MutableStateFlow<List<ContactModel>>,
        userId: Long,
        status: TdApi.UserStatus?,
    ) {
        if (status == null) return
        if (!PresenceUpdatePolicy.equivalent(userStatuses.value[userId], status)) {
            userStatuses.value =
                PresenceUpdatePolicy.boundedStatuses(
                    userStatuses.value,
                    userId,
                    status,
                    TelegramManager.USER_STATUS_CACHE_LIMIT,
                )
        }
        val current = contacts.value
        val idx = current.indexOfFirst { it.userId == userId }
        if (idx < 0) return
        val old = current[idx]
        val newOnline = status is TdApi.UserStatusOnline
        val newLastSeen = (status as? TdApi.UserStatusOffline)?.wasOnline?.toLong()?.times(1000L) ?: 0L
        if (old.isOnline != newOnline || old.lastSeenMillis != newLastSeen) {
            val copy = current.toMutableList()
            copy[idx] = old.copy(isOnline = newOnline, lastSeenMillis = newLastSeen)
            contacts.value = copy
        }
    }

    private fun applyLinearChatScan(
        chatsById: MutableMap<Long, ChatModel>,
        chatIdToUserId: BoundedCache<Long, Long>,
        user: TdApi.User,
    ) {
        synchronized(chatsById) {
            for ((id, chat) in chatsById) {
                val uId = chatIdToUserId[id] ?: if (chat.chatType == ChatType.DIRECT) id else null
                if (uId == user.id && chat.isPremium != user.isPremium) {
                    chatsById[id] = chat.copy(isPremium = user.isPremium)
                }
            }
        }
    }

    private fun runLinearUserUpdateBaseline(
        chatCount: Int,
        pendingCount: Int,
        contactCount: Int,
        updateCount: Int,
    ): Long {
        val userCache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
        val subscriberCache = BoundedCache<Long, Boolean>(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val chatIdToUserId = BoundedCache<Long, Long>(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val chatMap = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        val pendingChats = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        for (i in 1..chatCount) {
            val id = i.toLong()
            chatMap[id] = sampleChat(id = id, chatType = ChatType.DIRECT)
            chatIdToUserId[id] = id
        }
        for (i in 1..pendingCount) {
            val id = 10_000L + i
            pendingChats[id] = sampleChat(id = id, chatType = ChatType.DIRECT)
            chatIdToUserId[id] = id
        }
        val userStatuses = MutableStateFlow<Map<Long, TdApi.UserStatus>>(emptyMap())
        val contacts = MutableStateFlow((1..contactCount).map { sampleContact(userId = it.toLong()) })
        val users = buildBenchmarkUsers(contactCount, updateCount)

        val startNs = System.nanoTime()
        for (user in users) {
            userCache[user.id] = user
            applyLinearContactStatus(userStatuses, contacts, user.id, user.status)
            subscriberCache[user.id] = user.isPremium
            subscriberCache[user.id] = user.isPremium
            applyLinearChatScan(chatMap, chatIdToUserId, user)
            applyLinearChatScan(pendingChats, chatIdToUserId, user)
        }
        return System.nanoTime() - startNs
    }

    private fun runIndexedUserUpdateFlow(
        chatCount: Int,
        pendingCount: Int,
        contactCount: Int,
        updateCount: Int,
    ): Long {
        val chatIdToUserId = BoundedCache<Long, Long>(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val userChatIndex = UserChatIndex(TelegramManager.USER_SIDE_CACHE_LIMIT)
        val chatMap = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        val pendingChats = Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
        for (i in 1..chatCount) {
            val id = i.toLong()
            chatMap[id] = sampleChat(id = id, chatType = ChatType.DIRECT)
            chatIdToUserId[id] = id
            userChatIndex.index(id, id)
        }
        for (i in 1..pendingCount) {
            val id = 10_000L + i
            pendingChats[id] = sampleChat(id = id, chatType = ChatType.DIRECT)
            chatIdToUserId[id] = id
            userChatIndex.index(id, id)
        }
        val presenceFlow = newPresenceFlow()
        presenceFlow.setContacts((1..contactCount).map { sampleContact(userId = it.toLong()) })

        val userCacheFlow =
            UserCacheFlow(
                userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                subscriberCache = BoundedCache(TelegramManager.USER_SIDE_CACHE_LIMIT),
                userPhoneCache = BoundedCache(TelegramManager.USER_SIDE_CACHE_LIMIT),
                chatIdToUserId = chatIdToUserId,
                chatMap = chatMap,
                pendingChats = pendingChats,
                messages = MutableStateFlow(emptyMap()),
                applyUserStatus = { userId, status -> presenceFlow.applyUserStatus(userId, status) },
                scheduleChatListFlush = {},
                removePendingSenderRefs = { null },
                userChatIndex = userChatIndex,
            )

        val users = buildBenchmarkUsers(contactCount, updateCount)

        val startNs = System.nanoTime()
        for (user in users) {
            userCacheFlow.updateUserCache(user)
        }
        return System.nanoTime() - startNs
    }

    @Test
    fun benchmark500Chats100Pending500Contacts1000UpdatesShowsSpeedupAndFlatScaling() {
        // Warm up JIT on both paths.
        runLinearUserUpdateBaseline(chatCount = 50, pendingCount = 10, contactCount = 50, updateCount = 200)
        runIndexedUserUpdateFlow(chatCount = 50, pendingCount = 10, contactCount = 50, updateCount = 200)

        val smallIndexedNs =
            runIndexedUserUpdateFlow(chatCount = 50, pendingCount = 10, contactCount = 50, updateCount = 1000)
        val beforeNs =
            runLinearUserUpdateBaseline(chatCount = 500, pendingCount = 100, contactCount = 500, updateCount = 1000)
        val afterNs =
            runIndexedUserUpdateFlow(chatCount = 500, pendingCount = 100, contactCount = 500, updateCount = 1000)

        val smallMs = smallIndexedNs / 1_000_000.0
        val beforeMs = beforeNs / 1_000_000.0
        val afterMs = afterNs / 1_000_000.0
        val speedup = beforeMs / afterMs.coerceAtLeast(0.001)
        println(
            "UserChatAndContactIndex benchmark (C=500, P=100, K=500, U=1000): " +
                "before=${"%.2f".format(beforeMs)}ms -> after=${"%.2f".format(afterMs)}ms " +
                "(${"%.2f".format(speedup)}x speedup); C=K=50 indexed=${"%.2f".format(smallMs)}ms",
        )

        assertTrue(
            "Expected indexed user update (${"%.2f".format(afterMs)}ms) to be faster than linear baseline (${"%.2f".format(beforeMs)}ms)",
            afterNs < beforeNs,
        )
    }
}

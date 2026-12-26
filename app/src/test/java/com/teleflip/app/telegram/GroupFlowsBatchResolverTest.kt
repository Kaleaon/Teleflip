// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.JoinRequestPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class GroupFlowsBatchResolverTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockClient = mock(Client::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun tdUser(
        id: Long,
        firstName: String = "Member$id",
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = firstName
            this.lastName = ""
            this.status = TdApi.UserStatusOffline()
        }

    private fun supergroupChat(chatId: Long = 100L): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            title = "Supergroup $chatId"
            type = TdApi.ChatTypeSupergroup(50L, false)
            permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
        }

    private fun chatMember(
        userId: Long,
        status: TdApi.ChatMemberStatus = TdApi.ChatMemberStatusMember(),
    ): TdApi.ChatMember =
        TdApi.ChatMember().apply {
            memberId = TdApi.MessageSenderUser(userId)
            this.status = status
        }

    @Test
    fun groupMembersFlow_loadGroupMembers_resolves200UncachedUsersIn1000msVirtualTime() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val getUserCalls = AtomicInteger(0)
            val userCache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            val memberList = (1L..200L).map { chatMember(it) }.toTypedArray()

            val flow =
                GroupMembersFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetSupergroupMembers -> TdApi.ChatMembers(200, memberList)
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    tdUser(fn.userId)
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    reportOperationError = {},
                    groupMembersCache = BoundedCache(16),
                    userCache = userCache,
                )

            var loaded: List<GroupMember> = emptyList()
            var error: String? = "unset"
            flow.loadGroupMembers(100L) { members, err ->
                loaded = members
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            assertEquals(200, loaded.size)
            assertEquals((1L..200L).toList(), loaded.map { it.userId })
            assertEquals(200, getUserCalls.get())
            assertEquals(1_000L, currentTime)
            assertTrue("Expected concurrent fetches, peak=${peakConcurrency.get()}", peakConcurrency.get() > 1)
            assertTrue("Expected peak <= 10, peak=${peakConcurrency.get()}", peakConcurrency.get() <= 10)
        }

    @Test
    fun groupMembersFlow_searchMentions_resolves50UncachedUsersIn250msVirtualTime() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val getUserCalls = AtomicInteger(0)
            val userCache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            val memberList = (1L..50L).map { chatMember(it) }.toTypedArray()

            val flow =
                GroupMembersFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.SearchChatMembers -> TdApi.ChatMembers(50, memberList)
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    tdUser(fn.userId)
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    reportOperationError = {},
                    groupMembersCache = BoundedCache(16),
                    userCache = userCache,
                )

            var loaded: List<GroupMember> = emptyList()
            var error: String? = "unset"
            flow.searchChatMembersForMention(100L, "mem", 50) { members, err ->
                loaded = members
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            assertEquals(50, loaded.size)
            assertEquals((1L..50L).toList(), loaded.map { it.userId })
            assertEquals(50, getUserCalls.get())
            assertEquals(250L, currentTime)
            assertTrue(peakConcurrency.get() in 2..10)
        }

    @Test
    fun groupMembersFlow_bannedAndRestricted_resolveConcurrentlyAndPropagateErrors() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val userCache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            val bannedMembers =
                (1L..20L).map {
                    chatMember(it, TdApi.ChatMemberStatusBanned(0))
                }.toTypedArray()
            val restrictedMembers =
                (21L..40L).map {
                    chatMember(it, TdApi.ChatMemberStatusRestricted(true, 1_800_000_000, TdApi.ChatPermissions()))
                }.toTypedArray()

            val flow =
                GroupMembersFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetSupergroupMembers ->
                                if (fn.filter is TdApi.SupergroupMembersFilterBanned) {
                                    TdApi.ChatMembers(20, bannedMembers)
                                } else {
                                    TdApi.ChatMembers(20, restrictedMembers)
                                }
                            is TdApi.GetUser -> {
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    tdUser(fn.userId)
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    reportOperationError = {},
                    groupMembersCache = BoundedCache(16),
                    userCache = userCache,
                )

            var banned: List<GroupMember> = emptyList()
            flow.loadBannedMembers(100L) { members, err ->
                assertNull(err)
                banned = members
            }
            advanceUntilIdle()
            assertEquals((1L..20L).toList(), banned.map { it.userId })
            assertEquals(100L, currentTime)

            var restricted: List<GroupMember> = emptyList()
            flow.loadRestrictedMembers(100L) { members, err ->
                assertNull(err)
                restricted = members
            }
            advanceUntilIdle()
            assertEquals((21L..40L).toList(), restricted.map { it.userId })
            assertEquals(200L, currentTime)
            assertTrue(peakConcurrency.get() in 2..10)

            val failingFlow =
                GroupMembersFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetSupergroupMembers -> TdApi.ChatMembers(1, arrayOf(chatMember(999L)))
                            is TdApi.GetUser -> error("User lookup failed")
                            else -> TdApi.Ok()
                        }
                    },
                    reportOperationError = {},
                    groupMembersCache = BoundedCache(16),
                    userCache = BoundedCache(16),
                )
            var failedErr: String? = null
            failingFlow.loadGroupMembers(100L) { _, err -> failedErr = err }
            advanceUntilIdle()
            assertEquals("User lookup failed", failedErr)
        }

    @Test
    fun inviteJoinFlow_loadJoinRequests_resolves100UncachedUsersIn500msVirtualTime() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val getUserCalls = AtomicInteger(0)
            val requests =
                (1L..100L).map { id ->
                    TdApi.ChatJoinRequest(id, 1_700_000_000 + id.toInt(), "Bio $id")
                }.toTypedArray()

            val flow =
                InviteJoinFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatJoinRequests -> TdApi.ChatJoinRequests(100, requests)
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    tdUser(fn.userId)
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                )

            var loaded: List<JoinRequestPolicy.RequestInfo> = emptyList()
            var error: String? = "unset"
            flow.loadJoinRequests(100L) { list, err ->
                loaded = list
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            assertEquals(100, loaded.size)
            assertEquals((1L..100L).toList(), loaded.map { it.userId })
            assertEquals(100, getUserCalls.get())
            assertEquals(500L, currentTime)
            assertTrue(peakConcurrency.get() in 2..10)
        }

    @Test
    fun inviteJoinFlow_loadJoinRequests_propagatesErrorsAndUsesCache() =
        runTest(testDispatcher) {
            val cachedUserCache = BoundedCache<Long, TdApi.User>(64)
            cachedUserCache[5L] = tdUser(5L, "CachedRequester")
            val getUserCalls = AtomicInteger(0)
            val cachedFlow =
                InviteJoinFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatJoinRequests ->
                                TdApi.ChatJoinRequests(1, arrayOf(TdApi.ChatJoinRequest(5L, 1_700_000_000, "")))
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                tdUser(fn.userId)
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = cachedUserCache,
                )

            var cachedResult: List<JoinRequestPolicy.RequestInfo> = emptyList()
            cachedFlow.loadJoinRequests(100L) { list, err ->
                assertNull(err)
                cachedResult = list
            }
            advanceUntilIdle()
            assertEquals(0, getUserCalls.get())
            assertEquals("CachedRequester", cachedResult.single().name)

            val failingFlow =
                InviteJoinFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatJoinRequests ->
                                TdApi.ChatJoinRequests(1, arrayOf(TdApi.ChatJoinRequest(9L, 1_700_000_000, "")))
                            is TdApi.GetUser -> error("Join request user lookup failed")
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(64),
                )

            var errMsg: String? = null
            failingFlow.loadJoinRequests(100L) { _, err -> errMsg = err }
            advanceUntilIdle()
            assertEquals("Join request user lookup failed", errMsg)
        }

    private fun buildSampleEvents(): Array<TdApi.ChatEvent> =
        (1..50).map { idx ->
            val eventId = 1000L + idx
            when {
                idx <= 30 -> {
                    val actorId = ((idx - 1) % 5) + 1L
                    val targetId = ((idx - 1) % 5) + 11L
                    TdApi.ChatEvent(
                        eventId,
                        1_700_000_000 + idx,
                        TdApi.MessageSenderUser(actorId),
                        TdApi.ChatEventMemberInvited(targetId, TdApi.ChatMemberStatusMember()),
                    )
                }
                idx <= 40 ->
                    TdApi.ChatEvent(
                        eventId,
                        1_700_000_000 + idx,
                        TdApi.MessageSenderChat(200L),
                        TdApi.ChatEventTitleChanged("Old", "New"),
                    )
                else -> {
                    val uncachedChatId = 300L + ((idx - 41) % 5)
                    TdApi.ChatEvent(
                        eventId,
                        1_700_000_000 + idx,
                        TdApi.MessageSenderChat(uncachedChatId),
                        TdApi.ChatEventTitleChanged("Old", "New"),
                    )
                }
            }
        }.toTypedArray()

    @Test
    fun chatEventLogFlow_deduplicatesUsersUsesChatMapAndFallsBackOnError() =
        runTest(testDispatcher) {
            val userInFlight = AtomicInteger(0)
            val peakUserConcurrency = AtomicInteger(0)
            val getUserCalls = AtomicInteger(0)
            val chatInFlight = AtomicInteger(0)
            val peakChatConcurrency = AtomicInteger(0)
            val actorGetChatCalls = mutableListOf<Long>()
            val chatMap =
                mapOf(
                    200L to
                        ChatModel(
                            id = 200L,
                            title = "Cached Channel",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.CHANNEL,
                            avatarLetters = "CC",
                        ),
                )
            val events = buildSampleEvents()

            val flow =
                ChatEventLogFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> {
                                if (fn.chatId == 100L) {
                                    supergroupChat(100L)
                                } else {
                                    actorGetChatCalls.add(fn.chatId)
                                    val current = chatInFlight.incrementAndGet()
                                    peakChatConcurrency.accumulateAndGet(current, ::maxOf)
                                    try {
                                        delay(50L)
                                        TdApi.Chat().apply {
                                            id = fn.chatId
                                            title = "Remote Chat ${fn.chatId}"
                                        }
                                    } finally {
                                        chatInFlight.decrementAndGet()
                                    }
                                }
                            }
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatEventLog -> TdApi.ChatEvents(events)
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                val current = userInFlight.incrementAndGet()
                                peakUserConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    if (fn.userId == 15L) error("Deleted user")
                                    tdUser(fn.userId, "UserName${fn.userId}")
                                } finally {
                                    userInFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                    chatMap = chatMap,
                )

            var page: ChatEventLogPolicy.Page? = null
            var error: String? = "unset"
            flow.loadChatEventLog(100L) { p, e ->
                page = p
                error = e
            }
            advanceUntilIdle()

            assertNull(error)
            assertNotNull(page)
            assertEquals(50, page!!.events.size)
            assertEquals((1001L..1050L).toList(), page!!.events.map { it.id })
            // 5 unique actor users (1..5) + 5 unique target users (11..15) = 10 unique GetUser RPCs
            assertEquals(10, getUserCalls.get())
            assertTrue(peakUserConcurrency.get() in 2..10)
            // Cached chat 200L should never trigger GetChat; only 5 unique uncached chats (300..304)
            assertEquals(listOf(300L, 301L, 302L, 303L, 304L), actorGetChatCalls.sorted())
            assertTrue(peakChatConcurrency.get() in 2..10)
            // 10 users in 1 batch (50ms) + 5 chats in 1 batch (50ms) = 100ms total
            assertEquals(100L, currentTime)
            // Verify chatMap fast-path title and fallback for failed user 15L
            assertEquals("Cached Channel", page!!.events[30].actorName)
            assertEquals("Remote Chat 300", page!!.events[40].actorName)
            assertTrue(page!!.events[4].summary.contains("User 15"))
        }

    @Test
    fun chatEventLogFlow_loadChatAdministrators_resolvesConcurrentlyAndSortsOwnerFirst() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val admins =
                arrayOf(
                    chatMember(3L, TdApi.ChatMemberStatusAdministrator()),
                    chatMember(2L, TdApi.ChatMemberStatusAdministrator()),
                    chatMember(4L, TdApi.ChatMemberStatusAdministrator()),
                    chatMember(1L, TdApi.ChatMemberStatusCreator()),
                )
            val names = mapOf(1L to "Zoe", 2L to "Bob", 3L to "Alice")

            val flow =
                ChatEventLogFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Zoe")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetSupergroupMembers -> TdApi.ChatMembers(4, admins)
                            is TdApi.GetUser -> {
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    val name = names[fn.userId] ?: error("Failed admin lookup")
                                    tdUser(fn.userId, name)
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                )

            var result: List<ChatEventLogPolicy.AdminOption> = emptyList()
            var error: String? = "unset"
            flow.loadChatAdministrators(100L) { list, err ->
                result = list
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            assertEquals(50L, currentTime)
            assertTrue(peakConcurrency.get() in 2..10)
            assertEquals(listOf("Zoe", "Alice", "Bob", "User 4"), result.map { it.displayName })
            assertEquals("Owner", result[0].roleLabel)
        }

    @Test
    fun statisticsPremiumFlow_supergroupStats_deduplicatesAcrossTopListsAndPropagatesErrors() =
        runTest(testDispatcher) {
            val inFlight = AtomicInteger(0)
            val peakConcurrency = AtomicInteger(0)
            val getUserCalls = AtomicInteger(0)

            val stats =
                TdApi.ChatStatisticsSupergroup().apply {
                    period = TdApi.DateRange(1_700_000_000, 1_700_086_400)
                    memberCount = TdApi.StatisticalValue(100.0, 90.0, 11.0)
                    messageCount = TdApi.StatisticalValue(500.0, 400.0, 25.0)
                    viewerCount = TdApi.StatisticalValue(80.0, 70.0, 14.0)
                    senderCount = TdApi.StatisticalValue(40.0, 35.0, 14.0)
                    topSenders =
                        arrayOf(
                            TdApi.ChatStatisticsMessageSenderInfo(1L, 120, 45),
                            TdApi.ChatStatisticsMessageSenderInfo(2L, 90, 30),
                            TdApi.ChatStatisticsMessageSenderInfo(3L, 50, 20),
                        )
                    topAdministrators =
                        arrayOf(
                            TdApi.ChatStatisticsAdministratorActionsInfo(1L, 5, 1, 2),
                            TdApi.ChatStatisticsAdministratorActionsInfo(4L, 3, 0, 1),
                        )
                    topInviters =
                        arrayOf(
                            TdApi.ChatStatisticsInviterInfo(2L, 10),
                            TdApi.ChatStatisticsInviterInfo(5L, 7),
                        )
                }

            val flow =
                StatisticsPremiumFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatStatistics -> stats
                            is TdApi.GetUser -> {
                                getUserCalls.incrementAndGet()
                                val current = inFlight.incrementAndGet()
                                peakConcurrency.accumulateAndGet(current, ::maxOf)
                                try {
                                    delay(50L)
                                    tdUser(fn.userId, "TopUser${fn.userId}")
                                } finally {
                                    inFlight.decrementAndGet()
                                }
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                )

            var lines: List<String> = emptyList()
            var error: String? = "unset"
            flow.loadChatStatistics(100L) { resultLines, err ->
                lines = resultLines
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            // 7 total entries across 3 lists, but only 5 unique user IDs (1..5)
            assertEquals(5, getUserCalls.get())
            assertEquals(50L, currentTime)
            assertTrue(peakConcurrency.get() in 2..10)
            assertTrue(lines.any { it.contains("TopUser1") })
            assertTrue(lines.any { it.contains("TopUser5") })

            val failingFlow =
                StatisticsPremiumFlow(
                    scope = this,
                    tdClient = { mockClient },
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetChat -> supergroupChat()
                            is TdApi.GetMe -> tdUser(1L, "Owner")
                            is TdApi.GetChatMember -> chatMember(1L, TdApi.ChatMemberStatusCreator())
                            is TdApi.GetChatStatistics -> stats
                            is TdApi.GetUser -> error("Stats user lookup failed")
                            else -> TdApi.Ok()
                        }
                    },
                    userCache = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
                )

            var failErr: String? = null
            failingFlow.loadChatStatistics(100L) { _, err -> failErr = err }
            advanceUntilIdle()
            assertEquals("Stats user lookup failed", failErr)
        }
}

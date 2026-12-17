package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SlowModeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatProfileFlowTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlow(
        scope: TestScope,
        chatMap: MutableMap<Long, ChatModel>,
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    ): ChatProfileFlow =
        ChatProfileFlow(
            scope = scope,
            sendQuery = sendQuery,
            chatMap = chatMap,
            supergroupToChatIdMap = BoundedCache(16),
            slowModeStates = MutableStateFlow(emptyMap<Long, SlowModeState>()),
            isNotificationSettingsMuted = { _, _ -> false },
            isChatMuted = { false },
            is24HourClock = { true },
            updateSlowModeStateFromSupergroupInfo = { _, _, _ -> },
            getGroupMembers = { emptyList() },
            tag = "ChatProfileFlowTest",
        )

    private fun testChatModel(
        id: Long,
        title: String,
        chatType: ChatType,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = "TG",
            chatType = chatType,
        )

    @Test
    fun loadChatProfile_privateContact_populatesUserIdSplitNamesAndIsContactTrue() =
        runTest(testDispatcher) {
            val chatId = 101L
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Alice Doe", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Alice Doe"
                                type = TdApi.ChatTypePrivate(501L)
                            }
                        is TdApi.GetUser ->
                            TdApi.User().apply {
                                id = 501L
                                firstName = "Alice"
                                lastName = "Doe"
                                phoneNumber = "+15551112222"
                                isContact = true
                            }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            assertNotNull(loaded)
            assertEquals(501L, loaded?.userId)
            assertEquals("Alice", loaded?.firstName)
            assertEquals("Doe", loaded?.lastName)
            assertTrue(loaded?.isContact == true)
            assertEquals("+15551112222", loaded?.phoneNumber)
        }

    @Test
    fun loadChatProfile_privateNonContact_populatesUserIdSplitNamesAndIsContactFalse() =
        runTest(testDispatcher) {
            val chatId = 102L
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Username Only", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Username Only"
                                type = TdApi.ChatTypePrivate(502L)
                            }
                        is TdApi.GetUser ->
                            TdApi.User().apply {
                                id = 502L
                                firstName = "Username"
                                lastName = "Only"
                                phoneNumber = ""
                                isContact = false
                            }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            assertNotNull(loaded)
            assertEquals(502L, loaded?.userId)
            assertEquals("Username", loaded?.firstName)
            assertEquals("Only", loaded?.lastName)
            assertFalse(loaded?.isContact == true)
            assertEquals("", loaded?.phoneNumber)
        }

    @Test
    fun loadChatProfile_groupAndChannel_leaveUserIdZeroAndIsContactFalse() =
        runTest(testDispatcher) {
            val groupChatId = -1001L
            val channelChatId = -1002L
            val chatMap =
                mutableMapOf(
                    groupChatId to testChatModel(id = groupChatId, title = "Family Group", chatType = ChatType.GROUP),
                    channelChatId to testChatModel(id = channelChatId, title = "News Channel", chatType = ChatType.CHANNEL),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            if (fn.chatId == groupChatId) {
                                TdApi.Chat().apply {
                                    id = groupChatId
                                    title = "Family Group"
                                    type = TdApi.ChatTypeBasicGroup(10L)
                                }
                            } else {
                                TdApi.Chat().apply {
                                    id = channelChatId
                                    title = "News Channel"
                                    type = TdApi.ChatTypeSupergroup(20L, true)
                                }
                            }
                        is TdApi.GetBasicGroupFullInfo -> TdApi.BasicGroupFullInfo()
                        is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                        else -> TdApi.Ok()
                    }
                }

            var groupProfile: ChatProfile? = null
            var channelProfile: ChatProfile? = null
            flow.loadChatProfile(groupChatId) { groupProfile = it }
            flow.loadChatProfile(channelChatId) { channelProfile = it }
            advanceUntilIdle()

            assertEquals(0L, groupProfile?.userId)
            assertEquals("", groupProfile?.firstName)
            assertEquals("", groupProfile?.lastName)
            assertFalse(groupProfile?.isContact == true)

            assertEquals(0L, channelProfile?.userId)
            assertEquals("", channelProfile?.firstName)
            assertEquals("", channelProfile?.lastName)
            assertFalse(channelProfile?.isContact == true)
        }
}

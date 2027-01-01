package com.teleflip.app.telegram

import com.teleflip.app.model.BlockedChatLabel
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

    private fun tdFile(
        id: Int,
        localPath: String? = null,
        completed: Boolean = localPath != null,
    ): TdApi.File =
        TdApi.File().apply {
            this.id = id
            this.local =
                TdApi.LocalFile().apply {
                    this.path = localPath ?: ""
                    this.isDownloadingCompleted = completed
                }
        }

    @Test
    fun loadChatProfile_privateUser_fetchesUserProfilePhotosAndPicksLargestSize() =
        runTest(testDispatcher) {
            val chatId = 201L
            val userId = 601L
            var requestedPhotos: TdApi.GetUserProfilePhotos? = null
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Alex Rivera", chatType = ChatType.DIRECT),
                )
            val photo1 =
                TdApi.ChatPhoto().apply {
                    id = 9001L
                    addedDate = 1700000100
                    sizes =
                        arrayOf(
                            TdApi.PhotoSize("a", tdFile(11, "/cache/small1.jpg"), 160, 160, intArrayOf()),
                            TdApi.PhotoSize("c", tdFile(12, "/cache/big1.jpg"), 640, 640, intArrayOf()),
                        )
                }
            val photo2 =
                TdApi.ChatPhoto().apply {
                    id = 9002L
                    addedDate = 1700000000
                    sizes =
                        arrayOf(
                            TdApi.PhotoSize("a", tdFile(21, null, completed = false), 160, 160, intArrayOf()),
                            TdApi.PhotoSize("c", tdFile(22, null, completed = false), 640, 640, intArrayOf()),
                        )
                }
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Alex Rivera"
                                type = TdApi.ChatTypePrivate(userId)
                            }
                        is TdApi.GetUser ->
                            TdApi.User().apply {
                                id = userId
                                firstName = "Alex"
                                lastName = "Rivera"
                            }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        is TdApi.GetUserProfilePhotos -> {
                            requestedPhotos = fn
                            TdApi.ChatPhotos(2, arrayOf(photo1, photo2))
                        }
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            assertNotNull(requestedPhotos)
            assertEquals(userId, requestedPhotos?.userId)
            assertEquals(0, requestedPhotos?.offset)
            assertEquals(100, requestedPhotos?.limit)

            val photos = loaded?.profilePhotos.orEmpty()
            assertEquals(2, photos.size)
            assertEquals(9001L, photos[0].photoId)
            assertEquals(12, photos[0].fileId)
            assertEquals("/cache/big1.jpg", photos[0].localPath)
            assertEquals(640, photos[0].width)
            assertEquals(640, photos[0].height)
            assertEquals(9002L, photos[1].photoId)
            assertEquals(22, photos[1].fileId)
            assertEquals(null, photos[1].localPath)
        }

    @Test
    fun loadChatProfile_emptyUserHistory_fallsBackToChatPhotoBig() =
        runTest(testDispatcher) {
            val chatId = 202L
            val userId = 602L
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Fallback User", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Fallback User"
                                type = TdApi.ChatTypePrivate(userId)
                                photo =
                                    TdApi.ChatPhotoInfo().apply {
                                        small = tdFile(31, "/cache/small.jpg")
                                        big = tdFile(32, "/cache/big.jpg")
                                    }
                            }
                        is TdApi.GetUser -> TdApi.User().apply { id = userId }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(0, emptyArray())
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            val photos = loaded?.profilePhotos.orEmpty()
            assertEquals(1, photos.size)
            assertEquals(32, photos[0].fileId)
            assertEquals("/cache/big.jpg", photos[0].localPath)
            assertEquals(640, photos[0].width)
            assertEquals(640, photos[0].height)
        }

    @Test
    fun loadChatProfile_groupWithBigPhoto_populatesSingleBigPhotoWithoutUserHistoryQuery() =
        runTest(testDispatcher) {
            val groupChatId = -2001L
            var calledUserPhotos = false
            val chatMap =
                mutableMapOf(
                    groupChatId to testChatModel(id = groupChatId, title = "Flip Users", chatType = ChatType.GROUP),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = groupChatId
                                title = "Flip Users"
                                type = TdApi.ChatTypeBasicGroup(42L)
                                photo =
                                    TdApi.ChatPhotoInfo().apply {
                                        small = tdFile(41, "/cache/group_small.jpg")
                                        big = tdFile(42, null, completed = false)
                                    }
                            }
                        is TdApi.GetBasicGroupFullInfo -> TdApi.BasicGroupFullInfo()
                        is TdApi.GetUserProfilePhotos -> {
                            calledUserPhotos = true
                            TdApi.ChatPhotos(0, emptyArray())
                        }
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(groupChatId) { loaded = it }
            advanceUntilIdle()

            assertFalse("Groups should not call GetUserProfilePhotos", calledUserPhotos)
            val photos = loaded?.profilePhotos.orEmpty()
            assertEquals(1, photos.size)
            assertEquals(42, photos[0].fileId)
            assertEquals(null, photos[0].localPath)
            assertEquals(640, photos[0].width)
        }

    @Test
    fun loadChatProfile_noPhoto_leavesProfilePhotosEmpty() =
        runTest(testDispatcher) {
            val chatId = 203L
            val userId = 603L
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Initials Only", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Initials Only"
                                type = TdApi.ChatTypePrivate(userId)
                                photo = null
                            }
                        is TdApi.GetUser -> TdApi.User().apply { id = userId }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(0, emptyArray())
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            assertNotNull(loaded)
            assertTrue(loaded?.profilePhotos.orEmpty().isEmpty())
        }

    @Test
    fun loadChatProfile_directUser_extractsGroupInCommonCount() =
        runTest(testDispatcher) {
            val chatId = 204L
            val userId = 604L
            val chatMap =
                mutableMapOf(
                    chatId to testChatModel(id = chatId, title = "Shared Friend", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = chatId
                                title = "Shared Friend"
                                type = TdApi.ChatTypePrivate(userId)
                            }
                        is TdApi.GetUser -> TdApi.User().apply { id = userId }
                        is TdApi.GetUserFullInfo ->
                            TdApi.UserFullInfo().apply {
                                groupInCommonCount = 3
                            }
                        is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(0, emptyArray())
                        else -> TdApi.Ok()
                    }
                }

            var loaded: ChatProfile? = null
            flow.loadChatProfile(chatId) { loaded = it }
            advanceUntilIdle()

            assertNotNull(loaded)
            assertEquals(3, loaded?.groupInCommonCount)
        }

    @Test
    fun loadGroupsInCommon_usesCachedChatsAndFallsBackToGetChat() =
        runTest(testDispatcher) {
            val userId = 701L
            val cachedGroupId = -10010L
            val uncachedGroupId = -10020L
            val missingGroupId = -10030L
            var capturedQuery: TdApi.GetGroupsInCommon? = null
            val getChatCalls = mutableListOf<Long>()

            val cachedGroup = testChatModel(id = cachedGroupId, title = "Flip Phone Devs", chatType = ChatType.GROUP)
            val chatMap = mutableMapOf(cachedGroupId to cachedGroup)

            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetGroupsInCommon -> {
                            capturedQuery = fn
                            TdApi.Chats(3, longArrayOf(cachedGroupId, uncachedGroupId, missingGroupId))
                        }
                        is TdApi.GetChat -> {
                            getChatCalls.add(fn.chatId)
                            if (fn.chatId == uncachedGroupId) {
                                TdApi.Chat().apply {
                                    id = uncachedGroupId
                                    title = "Weekend Hikers"
                                    type = TdApi.ChatTypeSupergroup(99L, false)
                                    unreadCount = 4
                                }
                            } else {
                                TdApi.Error(404, "Chat not found")
                            }
                        }
                        else -> TdApi.Ok()
                    }
                }

            var resultChats: List<ChatModel>? = null
            var resultError: String? = "sentinel"
            flow.loadGroupsInCommon(userId = userId, offsetChatId = 5L, limit = 50) { chats, err ->
                resultChats = chats
                resultError = err
            }
            advanceUntilIdle()

            assertNotNull(capturedQuery)
            assertEquals(userId, capturedQuery?.userId)
            assertEquals(5L, capturedQuery?.offsetChatId)
            assertEquals(50, capturedQuery?.limit)
            assertEquals(listOf(uncachedGroupId, missingGroupId), getChatCalls)
            assertEquals(null, resultError)
            assertEquals(2, resultChats?.size)
            assertEquals(cachedGroup, resultChats?.get(0))
            assertEquals(uncachedGroupId, resultChats?.get(1)?.id)
            assertEquals("Weekend Hikers", resultChats?.get(1)?.title)
            assertEquals(ChatType.GROUP, resultChats?.get(1)?.chatType)
            assertEquals("WH", resultChats?.get(1)?.avatarLetters)
            assertEquals(4, resultChats?.get(1)?.unreadCount)
        }

    @Test
    fun loadGroupsInCommon_tdError_returnsEmptyListAndErrorMessage() =
        runTest(testDispatcher) {
            val flow =
                createFlow(this, mutableMapOf()) { fn ->
                    when (fn) {
                        is TdApi.GetGroupsInCommon -> TdApi.Error(400, "USER_ID_INVALID")
                        else -> TdApi.Ok()
                    }
                }

            var resultChats: List<ChatModel>? = null
            var resultError: String? = null
            flow.loadGroupsInCommon(userId = 702L) { chats, err ->
                resultChats = chats
                resultError = err
            }
            advanceUntilIdle()

            assertTrue(resultChats.orEmpty().isEmpty())
            assertEquals("USER_ID_INVALID", resultError)
        }

    @Test
    fun loadChatProfile_populatesBlockListStateFromTdChat() =
        runTest(testDispatcher) {
            val blockedMainId = 801L
            val blockedStoriesId = 802L
            val unblockedId = 803L
            val chatMap =
                mutableMapOf(
                    blockedMainId to testChatModel(id = blockedMainId, title = "Blocked User", chatType = ChatType.DIRECT),
                    blockedStoriesId to testChatModel(id = blockedStoriesId, title = "Stories User", chatType = ChatType.DIRECT),
                    unblockedId to testChatModel(id = unblockedId, title = "Normal User", chatType = ChatType.DIRECT),
                )
            val flow =
                createFlow(this, chatMap) { fn ->
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = fn.chatId
                                title = chatMap[fn.chatId]?.title ?: "User"
                                type = TdApi.ChatTypePrivate(fn.chatId)
                                blockList =
                                    when (fn.chatId) {
                                        blockedMainId -> TdApi.BlockListMain()
                                        blockedStoriesId -> TdApi.BlockListStories()
                                        else -> null
                                    }
                            }
                        is TdApi.GetUser -> TdApi.User().apply { id = fn.userId }
                        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                        else -> TdApi.Ok()
                    }
                }

            var mainProfile: ChatProfile? = null
            var storiesProfile: ChatProfile? = null
            var normalProfile: ChatProfile? = null
            flow.loadChatProfile(blockedMainId) { mainProfile = it }
            flow.loadChatProfile(blockedStoriesId) { storiesProfile = it }
            flow.loadChatProfile(unblockedId) { normalProfile = it }
            advanceUntilIdle()

            assertEquals(BlockedChatLabel.MAIN, mainProfile?.blockListState)
            assertEquals(BlockedChatLabel.STORIES, storiesProfile?.blockListState)
            assertEquals(BlockedChatLabel.NONE, normalProfile?.blockListState)
        }
}

package com.teleflip.app.telegram

import com.teleflip.app.model.GroupSettingsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
class GroupSettingsFlowTest {
    @Test
    fun loadGroupSettingsPopulatesSupergroupOwnerState() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            when (req) {
                                is TdApi.GetChat ->
                                    TdApi.Chat().apply {
                                        id = req.chatId
                                        title = "Community Hub"
                                        type = TdApi.ChatTypeSupergroup(42L, false)
                                        hasProtectedContent = true
                                        availableReactions = TdApi.ChatAvailableReactionsAll(11)
                                    }
                                is TdApi.GetSupergroup ->
                                    TdApi.Supergroup().apply {
                                        id = 42L
                                        isChannel = false
                                        isForum = false
                                        usernames =
                                            TdApi.Usernames(
                                                arrayOf("communityhub"),
                                                emptyArray(),
                                                "communityhub",
                                                emptyArray(),
                                                "",
                                            )
                                    }
                                is TdApi.GetSupergroupFullInfo ->
                                    TdApi.SupergroupFullInfo().apply {
                                        isAllHistoryAvailable = true
                                    }
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember ->
                                    TdApi.ChatMember().apply {
                                        status = TdApi.ChatMemberStatusCreator()
                                    }
                                else -> TdApi.Ok()
                            }
                        },
                    )

                var loaded: GroupSettingsPolicy.Settings? = null
                var err: String? = null
                flow.loadGroupSettings(100L) { settings, error ->
                    loaded = settings
                    err = error
                }
                advanceUntilIdle()

                assertNull(err)
                val settings = loaded
                assertNotNull(settings)
                assertEquals("Community Hub", settings?.title)
                assertEquals("communityhub", settings?.username)
                assertTrue(settings?.flags?.hasProtectedContent == true)
                assertTrue(settings?.flags?.isAllHistoryAvailable == true)
                assertFalse(settings?.flags?.isForum == true)
                assertEquals(GroupSettingsPolicy.ReactionMode.ALL, settings?.reactions?.mode)
                assertTrue(settings?.capabilities?.canEditUsername == true)
                assertTrue(settings?.capabilities?.canToggleProtectedContent == true)
                assertTrue(settings?.capabilities?.canToggleHistory == true)
                assertTrue(settings?.capabilities?.canToggleTopics == true)
                assertTrue(settings?.capabilities?.canManageReactions == true)
                assertFalse(settings?.capabilities?.canToggleSignMessages == true)
                assertFalse(settings?.capabilities?.canManageDiscussionGroup == true)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun updateUsernameChecksAvailabilityAndSetsSupergroupUsername() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat -> supergroupChat(req.chatId, 42L, isChannel = false)
                                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 42L }
                                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                is TdApi.CheckChatUsername -> TdApi.CheckChatUsernameResultOk()
                                else -> TdApi.Ok()
                            }
                        },
                    )

                var ok = false
                var err: String? = null
                flow.updateGroupUsername(100L, "@new_group_name") { success, error ->
                    ok = success
                    err = error
                }
                advanceUntilIdle()

                assertTrue(ok)
                assertNull(err)
                val checkReq = requests.filterIsInstance<TdApi.CheckChatUsername>().single()
                assertEquals(100L, checkReq.chatId)
                assertEquals("new_group_name", checkReq.username)
                val setReq = requests.filterIsInstance<TdApi.SetSupergroupUsername>().single()
                assertEquals(42L, setReq.supergroupId)
                assertEquals("new_group_name", setReq.username)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun updateUsernamePropagatesOccupiedErrorWithoutCallingSet() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat -> supergroupChat(req.chatId, 42L, isChannel = false)
                                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 42L }
                                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                is TdApi.CheckChatUsername -> TdApi.CheckChatUsernameResultUsernameOccupied()
                                else -> TdApi.Ok()
                            }
                        },
                    )

                var ok = true
                var err: String? = null
                flow.updateGroupUsername(100L, "takenhandle") { success, error ->
                    ok = success
                    err = error
                }
                advanceUntilIdle()

                assertFalse(ok)
                assertTrue(err?.contains("already taken") == true)
                assertTrue(requests.filterIsInstance<TdApi.SetSupergroupUsername>().isEmpty())
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun clearUsernameSkipsAvailabilityCheckAndSendsEmptyString() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat -> supergroupChat(req.chatId, 42L, isChannel = false)
                                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 42L }
                                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                else -> TdApi.Ok()
                            }
                        },
                    )

                var ok = false
                flow.updateGroupUsername(100L, "   ") { success, _ -> ok = success }
                advanceUntilIdle()

                assertTrue(ok)
                assertTrue(requests.filterIsInstance<TdApi.CheckChatUsername>().isEmpty())
                val setReq = requests.filterIsInstance<TdApi.SetSupergroupUsername>().single()
                assertEquals(42L, setReq.supergroupId)
                assertEquals("", setReq.username)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun toggleProtectedContentHistoryTopicsAndReactionsSendExpectedRequests() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val protectedUpdates = mutableListOf<Pair<Long, Boolean>>()
                val forumUpdates = mutableListOf<Pair<Long, Boolean>>()
                val reactionUpdates = mutableListOf<Pair<Long, Int>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat -> supergroupChat(req.chatId, 42L, isChannel = false)
                                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 42L }
                                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                else -> TdApi.Ok()
                            }
                        },
                        onProtectedContentUpdated = { id, enabled -> protectedUpdates.add(id to enabled) },
                        onForumStateUpdated = { id, enabled -> forumUpdates.add(id to enabled) },
                        onAvailableReactionsUpdated = { id, code -> reactionUpdates.add(id to code) },
                    )

                var protectedOk = false
                flow.toggleProtectedContent(100L, true) { ok, _ -> protectedOk = ok }
                var historyOk = false
                flow.toggleHistoryVisibility(100L, true) { ok, _ -> historyOk = ok }
                var topicsOk = false
                flow.toggleTopicsMode(100L, true) { ok, _ -> topicsOk = ok }
                var limitedOk = false
                flow.setAvailableReactions(
                    100L,
                    GroupSettingsPolicy.ReactionMode.LIMITED,
                    listOf("👍", "🔥"),
                ) { ok, _ -> limitedOk = ok }
                var offOk = false
                flow.setAvailableReactions(100L, GroupSettingsPolicy.ReactionMode.OFF) { ok, _ -> offOk = ok }
                advanceUntilIdle()

                assertTrue(protectedOk)
                assertTrue(historyOk)
                assertTrue(topicsOk)
                assertTrue(limitedOk)
                assertTrue(offOk)

                val protReq = requests.filterIsInstance<TdApi.ToggleChatHasProtectedContent>().single()
                assertEquals(100L, protReq.chatId)
                assertTrue(protReq.hasProtectedContent)
                assertEquals(listOf(100L to true), protectedUpdates)

                val histReq = requests.filterIsInstance<TdApi.ToggleSupergroupIsAllHistoryAvailable>().single()
                assertEquals(42L, histReq.supergroupId)
                assertTrue(histReq.isAllHistoryAvailable)

                val forumReq = requests.filterIsInstance<TdApi.ToggleSupergroupIsForum>().single()
                assertEquals(42L, forumReq.supergroupId)
                assertTrue(forumReq.isForum)
                assertEquals(listOf(100L to true), forumUpdates)

                val reactReqs = requests.filterIsInstance<TdApi.SetChatAvailableReactions>()
                assertEquals(2, reactReqs.size)
                val limited = reactReqs[0].availableReactions as TdApi.ChatAvailableReactionsSome
                assertEquals(2, limited.reactions.size)
                assertEquals("👍", (limited.reactions[0] as TdApi.ReactionTypeEmoji).emoji)
                assertEquals("🔥", (limited.reactions[1] as TdApi.ReactionTypeEmoji).emoji)
                val off = reactReqs[1].availableReactions as TdApi.ChatAvailableReactionsSome
                assertEquals(0, off.reactions.size)
                assertEquals(listOf(100L to 1, 100L to 2), reactionUpdates)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun channelSignMessagesSendsExpectedRequest() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val signUpdates = mutableListOf<Pair<Long, Boolean>>()
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { mock(Client::class.java) },
                        sendQuery = { req -> handleChannelQuery(req, requests) },
                        onSignMessagesUpdated = { id, enabled -> signUpdates.add(id to enabled) },
                    )

                var signOk = false
                flow.toggleSignMessages(200L, true) { ok, _ -> signOk = ok }
                advanceUntilIdle()

                assertTrue(signOk)
                val signReq = requests.filterIsInstance<TdApi.ToggleSupergroupSignMessages>().single()
                assertEquals(77L, signReq.supergroupId)
                assertTrue(signReq.signMessages)
                assertEquals(listOf(200L to true), signUpdates)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun channelDiscussionGroupLoadsAndSetsExpectedRequests() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val linkedUpdates = mutableListOf<Pair<Long, Boolean>>()
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { mock(Client::class.java) },
                        sendQuery = { req -> handleChannelQuery(req, requests) },
                        onLinkedChatUpdated = { id, linked -> linkedUpdates.add(id to linked) },
                    )

                var candidates: List<GroupSettingsPolicy.DiscussionChatOption> = emptyList()
                flow.loadSuitableDiscussionChats(200L) { list, _ -> candidates = list }
                var linkOk = false
                flow.setDiscussionGroup(200L, 301L) { ok, _ -> linkOk = ok }
                var unlinkOk = false
                flow.setDiscussionGroup(200L, 0L) { ok, _ -> unlinkOk = ok }
                advanceUntilIdle()

                assertEquals(listOf(GroupSettingsPolicy.DiscussionChatOption(301L, "Comments Group")), candidates)
                assertTrue(linkOk)
                assertTrue(unlinkOk)

                val discussionReqs = requests.filterIsInstance<TdApi.SetChatDiscussionGroup>()
                assertEquals(2, discussionReqs.size)
                assertEquals(301L, discussionReqs[0].discussionChatId)
                assertEquals(0L, discussionReqs[1].discussionChatId)
                assertEquals(listOf(200L to true, 200L to false), linkedUpdates)
            } finally {
                Dispatchers.resetMain()
            }
        }

    private fun handleChannelQuery(
        req: TdApi.Function<*>,
        requests: CopyOnWriteArrayList<TdApi.Function<*>>,
    ): TdApi.Object {
        requests.add(req)
        return when (req) {
            is TdApi.GetChat -> channelChatById(req.chatId)
            is TdApi.GetSupergroup ->
                TdApi.Supergroup().apply {
                    id = 77L
                    isChannel = true
                }
            is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
            is TdApi.GetMe -> TdApi.User().apply { id = 1L }
            is TdApi.GetChatMember -> creatorMember()
            is TdApi.GetSuitableDiscussionChats -> TdApi.Chats(1, longArrayOf(301L))
            else -> TdApi.Ok()
        }
    }

    private fun channelChatById(chatId: Long): TdApi.Chat =
        when (chatId) {
            200L -> supergroupChat(200L, 77L, isChannel = true)
            301L ->
                TdApi.Chat().apply {
                    id = 301L
                    title = "Comments Group"
                }
            else ->
                TdApi.Chat().apply {
                    id = chatId
                    title = "Other"
                }
        }

    @Test
    fun writesReVerifyPermissionsAndChatTypeBeforeSending() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat ->
                                    TdApi.Chat().apply {
                                        id = req.chatId
                                        title = "Basic Group"
                                        type = TdApi.ChatTypeBasicGroup(10L)
                                    }
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember ->
                                    TdApi.ChatMember().apply {
                                        status =
                                            TdApi.ChatMemberStatusAdministrator().apply {
                                                rights = TdApi.ChatAdministratorRights().apply { canChangeInfo = false }
                                            }
                                    }
                                else -> TdApi.Ok()
                            }
                        },
                    )

                var usernameErr: String? = null
                flow.updateGroupUsername(50L, "validhandle") { _, err -> usernameErr = err }
                var protErr: String? = null
                flow.toggleProtectedContent(50L, true) { _, err -> protErr = err }
                var reactErr: String? = null
                flow.setAvailableReactions(50L, GroupSettingsPolicy.ReactionMode.ALL) { _, err -> reactErr = err }
                advanceUntilIdle()

                assertTrue(usernameErr?.contains("supergroups") == true)
                assertTrue(protErr?.contains("owner") == true)
                assertTrue(reactErr?.contains("Change info") == true)
                assertTrue(requests.filterIsInstance<TdApi.SetSupergroupUsername>().isEmpty())
                assertTrue(requests.filterIsInstance<TdApi.ToggleChatHasProtectedContent>().isEmpty())
                assertTrue(requests.filterIsInstance<TdApi.SetChatAvailableReactions>().isEmpty())
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun loadAndToggleAggressiveAntiSpamAndHideMembersDispatchRequestsAndCallbacks() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val antiSpamUpdates = mutableListOf<Pair<Long, Boolean>>()
                val hiddenMembersUpdates = mutableListOf<Pair<Long, Boolean>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat -> supergroupChat(req.chatId, 42L, isChannel = false)
                                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 42L }
                                is TdApi.GetSupergroupFullInfo ->
                                    TdApi.SupergroupFullInfo().apply {
                                        hasAggressiveAntiSpamEnabled = true
                                        hasHiddenMembers = false
                                        canToggleAggressiveAntiSpam = true
                                        canHideMembers = true
                                    }
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                else -> TdApi.Ok()
                            }
                        },
                        onAggressiveAntiSpamUpdated = { id, enabled -> antiSpamUpdates.add(id to enabled) },
                        onHiddenMembersUpdated = { id, enabled -> hiddenMembersUpdates.add(id to enabled) },
                    )

                var loaded: GroupSettingsPolicy.Settings? = null
                flow.loadGroupSettings(100L) { settings, _ -> loaded = settings }
                var antiSpamOk = false
                flow.toggleAggressiveAntiSpam(100L, false) { ok, _ -> antiSpamOk = ok }
                var hideOk = false
                flow.toggleHideMembers(100L, true) { ok, _ -> hideOk = ok }
                advanceUntilIdle()

                assertTrue(loaded?.flags?.hasAggressiveAntiSpamEnabled == true)
                assertFalse(loaded?.flags?.hasHiddenMembers == true)
                assertTrue(loaded?.capabilities?.canToggleAggressiveAntiSpam == true)
                assertTrue(loaded?.capabilities?.canHideMembers == true)

                assertTrue(antiSpamOk)
                assertTrue(hideOk)

                val antiSpamReq =
                    requests.filterIsInstance<TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled>().single()
                assertEquals(42L, antiSpamReq.supergroupId)
                assertFalse(antiSpamReq.hasAggressiveAntiSpamEnabled)
                assertEquals(listOf(100L to false), antiSpamUpdates)

                val hideReq = requests.filterIsInstance<TdApi.ToggleSupergroupHasHiddenMembers>().single()
                assertEquals(42L, hideReq.supergroupId)
                assertTrue(hideReq.hasHiddenMembers)
                assertEquals(listOf(100L to true), hiddenMembersUpdates)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun toggleAggressiveAntiSpamAndHideMembersRejectMissingCapabilitiesAndChannels() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val antiSpamUpdates = mutableListOf<Pair<Long, Boolean>>()
                val hiddenMembersUpdates = mutableListOf<Pair<Long, Boolean>>()
                val client = mock(Client::class.java)
                val flow =
                    GroupSettingsFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat ->
                                    if (req.chatId == 200L) {
                                        supergroupChat(200L, 77L, isChannel = true)
                                    } else {
                                        supergroupChat(req.chatId, 42L, isChannel = false)
                                    }
                                is TdApi.GetSupergroup ->
                                    TdApi.Supergroup().apply {
                                        id = req.supergroupId
                                        isChannel = req.supergroupId == 77L
                                    }
                                is TdApi.GetSupergroupFullInfo ->
                                    TdApi.SupergroupFullInfo().apply {
                                        canToggleAggressiveAntiSpam = req.supergroupId == 77L
                                        canHideMembers = req.supergroupId == 77L
                                    }
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember -> creatorMember()
                                else -> TdApi.Ok()
                            }
                        },
                        onAggressiveAntiSpamUpdated = { id, enabled -> antiSpamUpdates.add(id to enabled) },
                        onHiddenMembersUpdated = { id, enabled -> hiddenMembersUpdates.add(id to enabled) },
                    )

                var groupAntiSpamErr: String? = null
                flow.toggleAggressiveAntiSpam(100L, true) { _, err -> groupAntiSpamErr = err }
                var groupHideErr: String? = null
                flow.toggleHideMembers(100L, true) { _, err -> groupHideErr = err }
                var channelAntiSpamErr: String? = null
                flow.toggleAggressiveAntiSpam(200L, true) { _, err -> channelAntiSpamErr = err }
                var channelHideErr: String? = null
                flow.toggleHideMembers(200L, true) { _, err -> channelHideErr = err }
                advanceUntilIdle()

                assertTrue(groupAntiSpamErr?.contains("cannot be changed") == true)
                assertTrue(groupHideErr?.contains("cannot be changed") == true)
                assertTrue(channelAntiSpamErr?.contains("supergroups") == true)
                assertTrue(channelHideErr?.contains("supergroups") == true)
                assertTrue(requests.filterIsInstance<TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled>().isEmpty())
                assertTrue(requests.filterIsInstance<TdApi.ToggleSupergroupHasHiddenMembers>().isEmpty())
                assertTrue(antiSpamUpdates.isEmpty())
                assertTrue(hiddenMembersUpdates.isEmpty())
            } finally {
                Dispatchers.resetMain()
            }
        }

    private fun supergroupChat(
        chatId: Long,
        supergroupId: Long,
        isChannel: Boolean,
    ): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            title = if (isChannel) "News Channel" else "Community Hub"
            type = TdApi.ChatTypeSupergroup(supergroupId, isChannel)
        }

    private fun creatorMember(): TdApi.ChatMember =
        TdApi.ChatMember().apply {
            status = TdApi.ChatMemberStatusCreator()
        }
}

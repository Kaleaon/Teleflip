package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatEventLogPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class ChatEventLogFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockClient: Client
    private lateinit var userCache: BoundedCache<Long, TdApi.User>
    private val sentQueries = mutableListOf<TdApi.Function<*>>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockClient = mock(Client::class.java)
        userCache = BoundedCache(64)
        sentQueries.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun flow(handler: (TdApi.Function<*>) -> TdApi.Object): ChatEventLogFlow =
        ChatEventLogFlow(
            scope = CoroutineScope(testDispatcher),
            tdClient = { mockClient },
            sendQuery = { fn ->
                sentQueries.add(fn)
                handler(fn)
            },
            userCache = userCache,
        )

    private fun supergroupChat(
        chatId: Long = 100L,
        isChannel: Boolean = false,
    ): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeSupergroup(55L, isChannel)
        }

    private fun basicGroupChat(chatId: Long = 100L): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeBasicGroup(55L)
        }

    private fun user(
        id: Long,
        firstName: String,
        lastName: String = "",
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = firstName
            this.lastName = lastName
        }

    @Test
    fun loadChatEventLog_rejectsBasicGroupWithoutCallingGetChatEventLog() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> basicGroupChat()
                    else -> TdApi.Ok()
                }
            }

        var page: ChatEventLogPolicy.Page? = null
        var error: String? = null
        f.loadChatEventLog(100L) { p, e ->
            page = p
            error = e
        }

        assertNull(page)
        assertNotNull(error)
        assertTrue(error.orEmpty().contains("supergroups and channels"))
        assertFalse(sentQueries.any { it is TdApi.GetChatEventLog })
    }

    @Test
    fun loadChatEventLog_rejectsNonAdminMemberWithoutCallingGetChatEventLog() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Regular")
                    is TdApi.GetChatMember ->
                        TdApi.ChatMember().apply {
                            memberId = TdApi.MessageSenderUser(1L)
                            status = TdApi.ChatMemberStatusMember()
                        }
                    else -> TdApi.Ok()
                }
            }

        var page: ChatEventLogPolicy.Page? = null
        var error: String? = null
        f.loadChatEventLog(100L) { p, e ->
            page = p
            error = e
        }

        assertNull(page)
        assertNotNull(error)
        assertTrue(error.orEmpty().contains("Administrator"))
        assertFalse(sentQueries.any { it is TdApi.GetChatEventLog })
    }

    @Test
    fun loadChatEventLog_queriesTdlibWithFiltersAdminQueryAndResolvesCachedUsers() {
        userCache[10L] = user(10L, "Alex", "Mod")
        val deletedMsg =
            TdApi.Message().apply {
                content = TdApi.MessageText(TdApi.FormattedText("Free crypto scam", emptyArray()), null, null)
            }
        var capturedQuery: TdApi.GetChatEventLog? = null

        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat(isChannel = true)
                    is TdApi.GetMe -> user(1L, "Owner")
                    is TdApi.GetChatMember ->
                        TdApi.ChatMember().apply {
                            memberId = TdApi.MessageSenderUser(1L)
                            status = TdApi.ChatMemberStatusCreator()
                        }
                    is TdApi.GetChatEventLog -> {
                        capturedQuery = fn
                        TdApi.ChatEvents(
                            arrayOf(
                                TdApi.ChatEvent(
                                    9001L,
                                    1_700_000_000,
                                    TdApi.MessageSenderUser(10L),
                                    TdApi.ChatEventMessageDeleted(deletedMsg, false),
                                ),
                            ),
                        )
                    }
                    else -> TdApi.Ok()
                }
            }

        val request =
            ChatEventLogPolicy.Request(
                query = "crypto",
                fromEventId = 9500L,
                limit = 50,
                filters = ChatEventLogPolicy.FilterState.only(ChatEventLogPolicy.FilterKey.MESSAGE_DELETIONS),
                userIds = listOf(10L),
            )
        var page: ChatEventLogPolicy.Page? = null
        var error: String? = "unset"
        f.loadChatEventLog(100L, request) { p, e ->
            page = p
            error = e
        }

        assertNull(error)
        assertNotNull(capturedQuery)
        assertEquals(100L, capturedQuery?.chatId)
        assertEquals("crypto", capturedQuery?.query)
        assertEquals(9500L, capturedQuery?.fromEventId)
        assertEquals(50, capturedQuery?.limit)
        assertTrue(capturedQuery?.filters?.messageDeletions == true)
        assertFalse(capturedQuery?.filters?.messageEdits == true)
        assertEquals(listOf(10L), capturedQuery?.userIds?.toList())

        assertNotNull(page)
        assertEquals(1, page?.events?.size)
        assertEquals(9001L, page?.oldestEventId)
        assertTrue(page?.hasMore == true)
        assertEquals("Alex Mod", page?.events?.first()?.actorName)
        assertEquals("Free crypto scam", page?.events?.first()?.deletedMessageText)
        assertFalse(sentQueries.any { it is TdApi.GetUser })
    }

    @Test
    fun loadChatEventLog_setsHasMoreFalseWhenTdlibReturnsEmptyBatch() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Admin")
                    is TdApi.GetChatMember ->
                        TdApi.ChatMember().apply {
                            memberId = TdApi.MessageSenderUser(1L)
                            status = TdApi.ChatMemberStatusAdministrator()
                        }
                    is TdApi.GetChatEventLog -> TdApi.ChatEvents(emptyArray())
                    else -> TdApi.Ok()
                }
            }

        var page: ChatEventLogPolicy.Page? = null
        f.loadChatEventLog(100L, ChatEventLogPolicy.Request(fromEventId = 9001L)) { p, _ ->
            page = p
        }

        assertNotNull(page)
        assertTrue(page?.events?.isEmpty() == true)
        assertFalse(page?.hasMore == true)
    }

    @Test
    fun loadChatAdministrators_queriesAdminsFilterAndSortsOwnerFirst() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Owner")
                    is TdApi.GetChatMember ->
                        TdApi.ChatMember().apply {
                            memberId = TdApi.MessageSenderUser(1L)
                            status = TdApi.ChatMemberStatusCreator()
                        }
                    is TdApi.GetSupergroupMembers -> {
                        assertTrue(fn.filter is TdApi.SupergroupMembersFilterAdministrators)
                        TdApi.ChatMembers(
                            2,
                            arrayOf(
                                TdApi.ChatMember().apply {
                                    memberId = TdApi.MessageSenderUser(2L)
                                    status = TdApi.ChatMemberStatusAdministrator()
                                },
                                TdApi.ChatMember().apply {
                                    memberId = TdApi.MessageSenderUser(1L)
                                    status = TdApi.ChatMemberStatusCreator()
                                },
                            ),
                        )
                    }
                    is TdApi.GetUser ->
                        if (fn.userId == 1L) user(1L, "Zoe") else user(2L, "Alex")
                    else -> TdApi.Ok()
                }
            }

        var admins: List<ChatEventLogPolicy.AdminOption> = emptyList()
        var error: String? = "unset"
        f.loadChatAdministrators(100L) { list, err ->
            admins = list
            error = err
        }

        assertNull(error)
        assertEquals(2, admins.size)
        assertEquals("Zoe", admins[0].displayName)
        assertEquals("Owner", admins[0].roleLabel)
        assertEquals("Alex", admins[1].displayName)
        assertEquals("Admin", admins[1].roleLabel)
    }
}

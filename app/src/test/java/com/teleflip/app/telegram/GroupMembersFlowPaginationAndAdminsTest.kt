package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.GroupMembersPage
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
class GroupMembersFlowPaginationAndAdminsTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockClient: Client
    private lateinit var groupMembersCache: BoundedCache<Long, List<GroupMember>>
    private lateinit var userCache: BoundedCache<Long, TdApi.User>
    private val sentQueries = mutableListOf<TdApi.Function<*>>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockClient = mock(Client::class.java)
        groupMembersCache = BoundedCache(32)
        userCache = BoundedCache(128)
        sentQueries.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun flow(handler: (TdApi.Function<*>) -> TdApi.Object): GroupMembersFlow =
        GroupMembersFlow(
            scope = CoroutineScope(testDispatcher),
            tdClient = { mockClient },
            sendQuery = { fn ->
                sentQueries.add(fn)
                handler(fn)
            },
            reportOperationError = {},
            groupMembersCache = groupMembersCache,
            userCache = userCache,
        )

    private fun supergroupChat(chatId: Long = 100L): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeSupergroup(55L, false)
        }

    private fun basicGroupChat(chatId: Long = 200L): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeBasicGroup(77L)
        }

    private fun user(
        id: Long,
        firstName: String,
        username: String = "",
        online: Boolean = false,
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = firstName
            this.lastName = ""
            this.status = if (online) TdApi.UserStatusOnline(Int.MAX_VALUE) else TdApi.UserStatusOffline()
            if (username.isNotEmpty()) {
                this.usernames = TdApi.Usernames().apply { activeUsernames = arrayOf(username) }
            }
        }

    private fun chatMember(
        userId: Long,
        status: TdApi.ChatMemberStatus,
    ): TdApi.ChatMember =
        TdApi.ChatMember().apply {
            memberId = TdApi.MessageSenderUser(userId)
            this.status = status
        }

    @Test
    fun loadGroupMembersPage_supergroupReturnsOffsetTotalCountAndHasMore() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetSupergroupMembers -> {
                        assertTrue(fn.filter is TdApi.SupergroupMembersFilterRecent)
                        assertEquals(200, fn.offset)
                        assertEquals(50, fn.limit)
                        TdApi.ChatMembers(
                            342,
                            arrayOf(
                                chatMember(201L, TdApi.ChatMemberStatusMember()),
                                chatMember(202L, TdApi.ChatMemberStatusAdministrator()),
                            ),
                        )
                    }
                    is TdApi.GetUser -> user(fn.userId, "Member ${fn.userId}", online = fn.userId == 201L)
                    else -> TdApi.Ok()
                }
            }

        var page: GroupMembersPage? = null
        var err: String? = "unset"
        f.loadGroupMembersPage(chatId = 100L, offset = 200, limit = 50) { result, error ->
            page = result
            err = error
        }

        assertNull(err)
        assertNotNull(page)
        assertEquals(2, page!!.members.size)
        assertEquals(342, page!!.totalCount)
        assertTrue(page!!.hasMore)
        assertEquals(202, page!!.nextOffset)
        assertEquals("online", page!!.members[0].status)
        assertEquals("Admin", page!!.members[1].role)
    }

    @Test
    fun loadGroupMembersPage_basicGroupSlicesAndReportsHasMore() {
        val members =
            arrayOf(
                chatMember(1L, TdApi.ChatMemberStatusCreator()),
                chatMember(2L, TdApi.ChatMemberStatusAdministrator()),
                chatMember(3L, TdApi.ChatMemberStatusMember()),
            )
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> basicGroupChat()
                    is TdApi.GetBasicGroupFullInfo ->
                        TdApi.BasicGroupFullInfo().apply {
                            this.members = members
                        }
                    is TdApi.GetUser -> user(fn.userId, "User ${fn.userId}")
                    else -> TdApi.Ok()
                }
            }

        var firstPage: GroupMembersPage? = null
        f.loadGroupMembersPage(chatId = 200L, offset = 0, limit = 2) { result, err ->
            assertNull(err)
            firstPage = result
        }
        assertEquals(2, firstPage!!.members.size)
        assertEquals(3, firstPage!!.totalCount)
        assertTrue(firstPage!!.hasMore)
        assertEquals(2, firstPage!!.nextOffset)

        var secondPage: GroupMembersPage? = null
        f.loadGroupMembersPage(chatId = 200L, offset = 2, limit = 2) { result, err ->
            assertNull(err)
            secondPage = result
        }
        assertEquals(1, secondPage!!.members.size)
        assertEquals(3, secondPage!!.totalCount)
        assertFalse(secondPage!!.hasMore)
        assertEquals(3, secondPage!!.nextOffset)
    }

    @Test
    fun loadGroupAdministrators_supergroupUsesAdminFilterAndPlacesOwnerFirst() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetSupergroupMembers -> {
                        assertTrue(fn.filter is TdApi.SupergroupMembersFilterAdministrators)
                        TdApi.ChatMembers(
                            2,
                            arrayOf(
                                chatMember(10L, TdApi.ChatMemberStatusAdministrator()),
                                chatMember(20L, TdApi.ChatMemberStatusCreator()),
                            ),
                        )
                    }
                    is TdApi.GetUser -> user(fn.userId, if (fn.userId == 20L) "Owner Bob" else "Admin Maria")
                    else -> TdApi.Ok()
                }
            }

        var admins: List<GroupMember> = emptyList()
        var err: String? = "unset"
        f.loadGroupAdministrators(100L) { loaded, error ->
            admins = loaded
            err = error
        }

        assertNull(err)
        assertEquals(2, admins.size)
        assertEquals(20L, admins[0].userId)
        assertEquals("Owner", admins[0].role)
        assertTrue(admins[0].isCreator)
        assertEquals(10L, admins[1].userId)
        assertEquals("Admin", admins[1].role)
    }

    @Test
    fun loadGroupAdministrators_basicGroupFiltersRolesAndPlacesOwnerFirst() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> basicGroupChat()
                    is TdApi.GetBasicGroupFullInfo ->
                        TdApi.BasicGroupFullInfo().apply {
                            members =
                                arrayOf(
                                    chatMember(1L, TdApi.ChatMemberStatusMember()),
                                    chatMember(2L, TdApi.ChatMemberStatusAdministrator()),
                                    chatMember(3L, TdApi.ChatMemberStatusCreator()),
                                )
                        }
                    is TdApi.GetUser -> user(fn.userId, "User ${fn.userId}")
                    else -> TdApi.Ok()
                }
            }

        var admins: List<GroupMember> = emptyList()
        f.loadGroupAdministrators(200L) { loaded, err ->
            assertNull(err)
            admins = loaded
        }

        assertEquals(listOf(3L, 2L), admins.map { it.userId })
        assertTrue(admins[0].isCreator)
        assertTrue(admins[1].isAdmin)
    }

    @Test
    fun searchGroupMembers_fallsBackToCachedMembersOnTdlibError() {
        groupMembersCache[100L] =
            listOf(
                GroupMember(userId = 1L, name = "Maria Chen", username = "mchen", role = "Admin", isAdmin = true),
                GroupMember(userId = 2L, name = "Samira Patel", username = "spatel", role = "Member"),
            )
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.SearchChatMembers -> error("Network unavailable")
                    else -> TdApi.Ok()
                }
            }

        var results: List<GroupMember> = emptyList()
        var err: String? = null
        f.searchGroupMembers(100L, "maria") { members, error ->
            results = members
            err = error
        }

        assertEquals("Network unavailable", err)
        assertEquals(listOf(1L), results.map { it.userId })
    }
}

package com.teleflip.app.telegram

import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberRestrictionPolicy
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class GroupMembersFlowModerationTest {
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
        userCache = BoundedCache(64)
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

    private fun supergroupChat(
        chatId: Long = 100L,
        isChannel: Boolean = false,
    ): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeSupergroup(50L, isChannel)
            permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
        }

    private fun basicGroupChat(chatId: Long = 100L): TdApi.Chat =
        TdApi.Chat().apply {
            id = chatId
            type = TdApi.ChatTypeBasicGroup(50L)
        }

    private fun user(
        id: Long,
        firstName: String,
    ): TdApi.User =
        TdApi.User().apply {
            this.id = id
            this.firstName = firstName
            this.lastName = ""
            this.status = TdApi.UserStatusOffline()
        }

    @Test
    fun loadRestrictedMembersQueriesRestrictedFilterAndMapsExpiry() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetSupergroupMembers -> {
                        assertTrue(fn.filter is TdApi.SupergroupMembersFilterRestricted)
                        TdApi.ChatMembers(
                            1,
                            arrayOf(
                                TdApi.ChatMember().apply {
                                    memberId = TdApi.MessageSenderUser(42L)
                                    status =
                                        TdApi.ChatMemberStatusRestricted(
                                            true,
                                            1_800_000_000,
                                            TdApi.ChatPermissions(),
                                        )
                                },
                            ),
                        )
                    }
                    is TdApi.GetUser -> user(fn.userId, "Alex")
                    else -> TdApi.Ok()
                }
            }

        var loaded: List<GroupMember> = emptyList()
        var err: String? = "unset"
        f.loadRestrictedMembers(100L) { members, error ->
            loaded = members
            err = error
        }

        assertNull(err)
        assertEquals(1, loaded.size)
        assertTrue(loaded[0].isRestricted)
        assertEquals(1_800_000_000, loaded[0].restrictedUntilDate)
        assertEquals("Alex", loaded[0].name)
    }

    @Test
    fun loadRestrictedMembersRefusesBasicGroupAndChannel() {
        val basicFlow = flow { basicGroupChat() }
        var basicErr: String? = null
        basicFlow.loadRestrictedMembers(100L) { _, err -> basicErr = err }
        assertTrue(basicErr!!.contains("basic groups"))

        val channelFlow = flow { supergroupChat(isChannel = true) }
        var channelErr: String? = null
        channelFlow.loadRestrictedMembers(100L) { _, err -> channelErr = err }
        assertTrue(channelErr!!.contains("channels"))
    }

    @Test
    fun restrictAndUnrestrictMemberSendExpectedStatusesAndClearCache() {
        groupMembersCache[100L] = listOf(GroupMember(42L, "Alex"))
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Owner")
                    is TdApi.GetChatMember -> {
                        val uid = (fn.memberId as TdApi.MessageSenderUser).userId
                        TdApi.ChatMember().apply {
                            memberId = fn.memberId
                            status =
                                if (uid == 1L) {
                                    TdApi.ChatMemberStatusCreator(false, true)
                                } else {
                                    TdApi.ChatMemberStatusMember()
                                }
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        var ok = false
        var err: String? = "unset"
        f.restrictChatMember(100L, 42L, MemberRestrictionPolicy.allMutedPermissions(), 1_800_086_400) { r, e ->
            ok = r
            err = e
        }

        assertTrue(ok)
        assertNull(err)
        assertTrue(groupMembersCache[100L].isNullOrEmpty())
        val statusReq = sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().single()
        val restricted = statusReq.status as TdApi.ChatMemberStatusRestricted
        assertEquals(1_800_086_400, restricted.restrictedUntilDate)
        assertFalse(restricted.permissions.canSendBasicMessages)

        sentQueries.clear()
        groupMembersCache[100L] = listOf(GroupMember(42L, "Alex"))
        f.unrestrictChatMember(100L, 42L) { r, e ->
            ok = r
            err = e
        }
        assertTrue(ok)
        assertNull(err)
        assertTrue(groupMembersCache[100L].isNullOrEmpty())
        val unrestrictReq = sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().single()
        assertTrue(unrestrictReq.status is TdApi.ChatMemberStatusMember)
    }

    @Test
    fun timedBanPassesExpiryTimestampAndClearsCache() {
        groupMembersCache[100L] = listOf(GroupMember(42L, "Alex"))
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Owner")
                    is TdApi.GetChatMember -> {
                        val uid = (fn.memberId as TdApi.MessageSenderUser).userId
                        TdApi.ChatMember().apply {
                            memberId = fn.memberId
                            status =
                                if (uid == 1L) {
                                    TdApi.ChatMemberStatusCreator(false, true)
                                } else {
                                    TdApi.ChatMemberStatusMember()
                                }
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        var ok = false
        f.banChatMember(100L, 42L, 1_800_604_800) { r, _ -> ok = r }
        assertTrue(ok)
        assertTrue(groupMembersCache[100L].isNullOrEmpty())
        val banReq = sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().single()
        assertEquals(1_800_604_800, (banReq.status as TdApi.ChatMemberStatusBanned).bannedUntilDate)
    }

    @Test
    fun setChatMemberAdminRightsClampsToCallerAndUpdatesCustomTitle() {
        groupMembersCache[100L] = listOf(GroupMember(42L, "Alex"))
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Admin")
                    is TdApi.GetChatMember -> {
                        val uid = (fn.memberId as TdApi.MessageSenderUser).userId
                        TdApi.ChatMember().apply {
                            memberId = fn.memberId
                            tag = ""
                            status =
                                if (uid == 1L) {
                                    TdApi.ChatMemberStatusAdministrator(
                                        true,
                                        TdApi.ChatAdministratorRights().apply {
                                            canPromoteMembers = true
                                            canDeleteMessages = true
                                            canPinMessages = false
                                        },
                                    )
                                } else {
                                    TdApi.ChatMemberStatusMember()
                                }
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        val requested =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES, true)
                .withRight(AdminRightsPolicy.AdminRightKey.POST_MESSAGES, true)

        var ok = false
        var err: String? = "unset"
        f.setChatMemberAdminRights(100L, 42L, requested, "Spam Mod") { r, e ->
            ok = r
            err = e
        }

        assertTrue(ok)
        assertNull(err)
        assertTrue(groupMembersCache[100L].isNullOrEmpty())

        val statusReq = sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().single()
        val adminStatus = statusReq.status as TdApi.ChatMemberStatusAdministrator
        assertTrue(adminStatus.rights.canDeleteMessages)
        assertFalse(adminStatus.rights.canPinMessages)
        assertFalse(adminStatus.rights.canPostMessages)

        val tagReq = sentQueries.filterIsInstance<TdApi.SetChatMemberTag>().single()
        assertEquals(42L, tagReq.userId)
        assertEquals("Spam Mod", tagReq.tag)
    }

    @Test
    fun setChatMemberAdminRightsBlocksUneditableAdminWithoutSendingMutation() {
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Admin")
                    is TdApi.GetChatMember -> {
                        val uid = (fn.memberId as TdApi.MessageSenderUser).userId
                        TdApi.ChatMember().apply {
                            memberId = fn.memberId
                            status =
                                if (uid == 1L) {
                                    TdApi.ChatMemberStatusCreator(false, true)
                                } else {
                                    TdApi.ChatMemberStatusAdministrator(
                                        false,
                                        TdApi.ChatAdministratorRights().apply { canDeleteMessages = true },
                                    )
                                }
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        var ok = true
        var err: String? = null
        val requested =
            AdminRightsPolicy.AdminRights.empty()
                .withRight(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES, true)
        f.setChatMemberAdminRights(100L, 42L, requested, null) { r, e ->
            ok = r
            err = e
        }

        assertFalse(ok)
        assertTrue(err!!.contains("promoted by another admin"))
        assertTrue(sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().isEmpty())
    }

    @Test
    fun demoteChatMemberSendsMemberStatusAndClearsCache() {
        groupMembersCache[100L] = listOf(GroupMember(42L, "Alex", isAdmin = true))
        val f =
            flow { fn ->
                when (fn) {
                    is TdApi.GetChat -> supergroupChat()
                    is TdApi.GetMe -> user(1L, "Owner")
                    is TdApi.GetChatMember -> {
                        val uid = (fn.memberId as TdApi.MessageSenderUser).userId
                        TdApi.ChatMember().apply {
                            memberId = fn.memberId
                            status =
                                if (uid == 1L) {
                                    TdApi.ChatMemberStatusCreator(false, true)
                                } else {
                                    TdApi.ChatMemberStatusAdministrator(
                                        true,
                                        TdApi.ChatAdministratorRights().apply { canDeleteMessages = true },
                                    )
                                }
                        }
                    }
                    else -> TdApi.Ok()
                }
            }

        var ok = false
        f.demoteChatMember(100L, 42L) { r, _ -> ok = r }
        assertTrue(ok)
        assertTrue(groupMembersCache[100L].isNullOrEmpty())
        val req = sentQueries.filterIsInstance<TdApi.SetChatMemberStatus>().single()
        assertTrue(req.status is TdApi.ChatMemberStatusMember)
    }
}

package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.InviteLinkPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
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
class InviteJoinFlowTest {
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

    private fun createFlow(
        scope: TestScope,
        client: Client? = mockClient,
        handler: suspend (TdApi.Function<*>) -> TdApi.Object,
    ): InviteJoinFlow =
        InviteJoinFlow(
            scope = scope,
            tdClient = { client },
            sendQuery = handler,
            userCache = BoundedCache(32),
        )

    private fun creatorBaseHandler(
        sent: MutableList<TdApi.Function<*>>,
        onInviteCall: (TdApi.Function<*>) -> TdApi.ChatInviteLink,
    ): suspend (TdApi.Function<*>) -> TdApi.Object =
        { fn ->
            sent.add(fn)
            when (fn) {
                is TdApi.GetChat ->
                    TdApi.Chat().apply {
                        id = fn.chatId
                        type = TdApi.ChatTypeSupergroup(10L, false)
                        permissions = TdApi.ChatPermissions().apply { canInviteUsers = false }
                    }
                is TdApi.GetMe -> TdApi.User().apply { id = 7L }
                is TdApi.GetChatMember ->
                    TdApi.ChatMember().apply {
                        status = TdApi.ChatMemberStatusCreator()
                    }
                is TdApi.CreateChatInviteLink, is TdApi.EditChatInviteLink -> onInviteCall(fn)
                else -> error("Unexpected query")
            }
        }

    @Test
    fun createInviteLink_forwardsExpirationLimitAndApproval() =
        runTest(testDispatcher) {
            val sent = mutableListOf<TdApi.Function<*>>()
            val flow =
                createFlow(
                    scope = this,
                    handler =
                        creatorBaseHandler(sent) { fn ->
                            val req = fn as TdApi.CreateChatInviteLink
                            TdApi.ChatInviteLink().apply {
                                inviteLink = "https://t.me/+created"
                                name = req.name
                                expirationDate = req.expirationDate
                                memberLimit = req.memberLimit
                                createsJoinRequest = req.createsJoinRequest
                            }
                        },
                )

            var result: InviteLinkPolicy.InviteLinkInfo? = null
            var error: String? = "unset"
            flow.createInviteLink(
                chatId = -1001L,
                rawName = "  Weekend Hike  ",
                expirationDate = 1_800_000_000,
                memberLimit = 25,
                createsJoinRequest = false,
            ) { info, err ->
                result = info
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            assertNotNull(result)
            val req = sent.filterIsInstance<TdApi.CreateChatInviteLink>().single()
            assertEquals(-1001L, req.chatId)
            assertEquals("Weekend Hike", req.name)
            assertEquals(1_800_000_000, req.expirationDate)
            assertEquals(25, req.memberLimit)
            assertFalse(req.createsJoinRequest)
            assertEquals("https://t.me/+created", result!!.link)
            assertEquals(25, result!!.memberLimit)
        }

    @Test
    fun createInviteLink_enforcesMutualExclusionWhenApprovalEnabled() =
        runTest(testDispatcher) {
            val sent = mutableListOf<TdApi.Function<*>>()
            val flow =
                createFlow(
                    scope = this,
                    handler =
                        creatorBaseHandler(sent) { fn ->
                            val req = fn as TdApi.CreateChatInviteLink
                            TdApi.ChatInviteLink().apply {
                                inviteLink = "https://t.me/+approval"
                                name = req.name
                                expirationDate = req.expirationDate
                                memberLimit = req.memberLimit
                                createsJoinRequest = req.createsJoinRequest
                            }
                        },
                )

            var result: InviteLinkPolicy.InviteLinkInfo? = null
            flow.createInviteLink(
                chatId = -1001L,
                rawName = "VIP",
                expirationDate = 1_800_086_400,
                memberLimit = 50,
                createsJoinRequest = true,
            ) { info, _ ->
                result = info
            }
            advanceUntilIdle()

            val req = sent.filterIsInstance<TdApi.CreateChatInviteLink>().single()
            assertEquals(0, req.memberLimit)
            assertTrue(req.createsJoinRequest)
            assertEquals(0, result!!.memberLimit)
            assertTrue(result!!.createsJoinRequest)
        }

    @Test
    fun editInviteLink_sendsEditChatInviteLinkAndReturnsUpdatedInfo() =
        runTest(testDispatcher) {
            val sent = mutableListOf<TdApi.Function<*>>()
            val flow =
                createFlow(
                    scope = this,
                    handler =
                        creatorBaseHandler(sent) { fn ->
                            val req = fn as TdApi.EditChatInviteLink
                            TdApi.ChatInviteLink().apply {
                                inviteLink = req.inviteLink
                                name = req.name
                                expirationDate = req.expirationDate
                                memberLimit = req.memberLimit
                                createsJoinRequest = req.createsJoinRequest
                                memberCount = 4
                            }
                        },
                )

            var result: InviteLinkPolicy.InviteLinkInfo? = null
            var error: String? = "unset"
            flow.editInviteLink(
                chatId = -1001L,
                inviteLink = "https://t.me/+existing",
                rawName = "Updated Crew",
                expirationDate = 1_800_100_000,
                memberLimit = 10,
                createsJoinRequest = false,
            ) { info, err ->
                result = info
                error = err
            }
            advanceUntilIdle()

            assertNull(error)
            val req = sent.filterIsInstance<TdApi.EditChatInviteLink>().single()
            assertEquals(-1001L, req.chatId)
            assertEquals("https://t.me/+existing", req.inviteLink)
            assertEquals("Updated Crew", req.name)
            assertEquals(1_800_100_000, req.expirationDate)
            assertEquals(10, req.memberLimit)
            assertFalse(req.createsJoinRequest)
            assertEquals("Updated Crew", result!!.name)
            assertEquals(4, result!!.memberCount)
            assertEquals(10, result!!.memberLimit)
        }

    @Test
    fun editInviteLink_refusesUnauthorizedMemberAndInvalidInputs() =
        runTest(testDispatcher) {
            val sent = mutableListOf<TdApi.Function<*>>()
            val flow =
                createFlow(scope = this) { fn ->
                    sent.add(fn)
                    when (fn) {
                        is TdApi.GetChat ->
                            TdApi.Chat().apply {
                                id = fn.chatId
                                type = TdApi.ChatTypeSupergroup(10L, false)
                                permissions = TdApi.ChatPermissions().apply { canInviteUsers = false }
                            }
                        is TdApi.GetMe -> TdApi.User().apply { id = 7L }
                        is TdApi.GetChatMember ->
                            TdApi.ChatMember().apply {
                                status = TdApi.ChatMemberStatusMember()
                            }
                        else -> error("Should not reach EditChatInviteLink")
                    }
                }

            var invalidErr: String? = null
            flow.editInviteLink(
                chatId = -1001L,
                inviteLink = "https://t.me/+existing",
                rawName = "Valid",
                memberLimit = 100_000,
            ) { _, err ->
                invalidErr = err
            }
            assertNotNull(invalidErr)
            assertTrue(invalidErr!!.contains("99999"))

            var refusalErr: String? = null
            flow.editInviteLink(
                chatId = -1001L,
                inviteLink = "https://t.me/+existing",
                rawName = "Valid",
                memberLimit = 5,
            ) { _, err ->
                refusalErr = err
            }
            advanceUntilIdle()

            assertNotNull(refusalErr)
            assertTrue(refusalErr!!.contains("Invite users"))
            assertTrue(sent.filterIsInstance<TdApi.EditChatInviteLink>().isEmpty())
        }
}

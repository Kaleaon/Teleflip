package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PaidMessageFlowTest {
    @Test
    fun createSendOptionsSetsPaidMessageStarCountAndClampsNegatives() {
        val sendTextFlow = SendTextFlow(tdClient = { null }, textEntityParserForTesting = { null })
        val schedule = TdApi.MessageSchedulingStateSendWhenOnline()
        val paid =
            sendTextFlow.createSendOptions(
                disableNotification = true,
                schedulingState = schedule,
                effectId = 99L,
                paidMessageStarCount = 45L,
            )
        assertTrue(paid.disableNotification)
        assertEquals(schedule, paid.schedulingState)
        assertEquals(99L, paid.effectId)
        assertEquals(45L, paid.paidMessageStarCount)

        val clamped = sendTextFlow.createSendOptions(paidMessageStarCount = -10L)
        assertEquals(0L, clamped.paidMessageStarCount)
    }

    @Test
    fun sendAlbumPopulatesPaidMessageStarCountInTdApiOptions() {
        val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
        val features =
            TelegramFeatures(
                send = { req, callback ->
                    requests.add(req)
                    callback(TdApi.Messages(0, emptyArray()))
                },
            )

        val fileA = java.io.File.createTempFile("paid_album_a_", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val fileB = java.io.File.createTempFile("paid_album_b_", ".jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        var succeeded = false
        try {
            features.sendAlbum(
                chatId = 100L,
                paths = listOf(fileA.absolutePath, fileB.absolutePath),
                caption = "Trip",
                replyId = 0L,
                paidMessageStarCount = 20L,
            ) { result ->
                succeeded = result.isSuccess
            }
        } finally {
            fileA.delete()
            fileB.delete()
        }

        assertTrue(succeeded)
        val albumReq = requests.filterIsInstance<TdApi.SendMessageAlbum>().single()
        assertEquals(20L, albumReq.options.paidMessageStarCount)
        assertEquals(2, albumReq.inputMessageContents.size)
    }

    @Test
    fun messageSendFlowRoutesAllowPaymentRequiredAndInsufficientStarsErrors() {
        val paidErrors = mutableListOf<PaidMessageSendError>()
        val opErrors = mutableListOf<String>()
        var nextError = TdApi.Error(400, "ALLOW_PAYMENT_REQUIRED_50")

        val client = mock(Client::class.java)
        doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            handler?.onResult(nextError)
            null
        }.`when`(client).send(any(), any())

        val sendTextFlow = SendTextFlow(tdClient = { null }, textEntityParserForTesting = { null })
        val flow =
            MessageSendFlow(
                tdClient = { client },
                chatMap = mutableMapOf(),
                slowModeStates = MutableStateFlow(emptyMap()),
                forumTopicSendRefusal = { null },
                saveChatDraft = { _, _ -> },
                updateSlowModeCooldown = { _, _ -> },
                parseFormattedText = { TdApi.FormattedText(it, emptyArray()) },
                createSendOptions = { disableNotif, sched, effectId, stars ->
                    sendTextFlow.createSendOptions(disableNotif, sched, effectId, stars)
                },
                reportOperationError = { opErrors.add(it) },
                onPaidMessageSendError = { paidErrors.add(it) },
                tag = "PaidMessageFlowTest",
            )

        flow.sendMessage(chatId = 42L, text = "Hello", paidMessageStarCount = 10L)
        assertEquals(1, paidErrors.size)
        assertEquals(PaidMessageSendErrorKind.ALLOW_PAYMENT_REQUIRED, paidErrors[0].kind)
        assertEquals(50L, paidErrors[0].requiredStars)
        assertTrue(opErrors.isEmpty())

        nextError = TdApi.Error(400, "BALANCE_TOO_LOW")
        flow.sendMessage(chatId = 42L, text = "Hello again", paidMessageStarCount = 50L)
        assertEquals(2, paidErrors.size)
        assertEquals(PaidMessageSendErrorKind.INSUFFICIENT_STARS, paidErrors[1].kind)
        assertEquals(50L, paidErrors[1].requiredStars)
        assertTrue(opErrors.isEmpty())
    }

    @Test
    fun paidMessagePriceFlowRefreshesUserAndSupergroupPrices() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val chatMap =
                    mutableMapOf(
                        10L to
                            ChatModel(
                                id = 10L,
                                title = "Alice",
                                lastMessage = "",
                                time = "",
                                unreadCount = 0,
                                chatType = ChatType.DIRECT,
                                avatarLetters = "AL",
                            ),
                        20L to
                            ChatModel(
                                id = 20L,
                                title = "VIP Group",
                                lastMessage = "",
                                time = "",
                                unreadCount = 0,
                                chatType = ChatType.GROUP,
                                avatarLetters = "VG",
                            ),
                    )
                val supergroupMap = BoundedCache<Long, Long>(maxEntries = 32)
                supergroupMap[200L] = 20L

                val priceFlow =
                    PaidMessagePriceFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        sendQuery = { req ->
                            when (req) {
                                is TdApi.GetChat -> {
                                    TdApi.Chat().apply {
                                        id = req.chatId
                                        type =
                                            if (req.chatId == 10L) {
                                                TdApi.ChatTypePrivate(10L)
                                            } else {
                                                TdApi.ChatTypeSupergroup(200L, false)
                                            }
                                    }
                                }
                                is TdApi.GetUserFullInfo -> {
                                    TdApi.UserFullInfo().apply { outgoingPaidMessageStarCount = 30L }
                                }
                                is TdApi.GetSupergroupFullInfo -> {
                                    TdApi.SupergroupFullInfo().apply { outgoingPaidMessageStarCount = 15L }
                                }
                                else -> TdApi.Ok()
                            }
                        },
                        chatMap = chatMap,
                        supergroupToChatIdMap = supergroupMap,
                        mutateChat = { id, transform ->
                            val cur = chatMap[id] ?: return@PaidMessagePriceFlow false
                            chatMap[id] = transform(cur)
                            true
                        },
                        tag = "PaidMessageFlowTest",
                    )

                var userPrice = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(10L) { userPrice = it }
                advanceUntilIdle()
                assertEquals(30L, userPrice)
                assertEquals(30L, priceFlow.getOutgoingPaidMessageStarCount(10L))
                assertEquals(30L, chatMap[10L]?.paidMessageStarCount)

                var groupPrice = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(20L) { groupPrice = it }
                advanceUntilIdle()
                assertEquals(15L, groupPrice)
                assertEquals(15L, priceFlow.getOutgoingPaidMessageStarCount(20L))
                assertEquals(15L, chatMap[20L]?.paidMessageStarCount)

                priceFlow.clear()
                assertEquals(0, priceFlow.outgoingPaidMessageStarCounts.value.size)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun groupInfoEditFlowUpdatesPaidMessageStarCountViaTdLib() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val client = mock(Client::class.java)
                val updatedPrices = mutableListOf<Pair<Long, Long>>()

                val editFlow =
                    GroupInfoEditFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        tdClient = { client },
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetChat ->
                                    TdApi.Chat().apply {
                                        id = req.chatId
                                        title = "VIP Group"
                                        type = TdApi.ChatTypeSupergroup(99L, false)
                                    }
                                is TdApi.GetSupergroup ->
                                    TdApi.Supergroup().apply {
                                        id = 99L
                                        status = TdApi.ChatMemberStatusCreator()
                                        paidMessageStarCount = 0L
                                    }
                                is TdApi.GetSupergroupFullInfo ->
                                    TdApi.SupergroupFullInfo().apply {
                                        description = "VIP"
                                        canEnablePaidMessages = true
                                    }
                                is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                                is TdApi.GetChatMember ->
                                    TdApi.ChatMember().apply {
                                        status = TdApi.ChatMemberStatusCreator()
                                    }
                                else -> TdApi.Ok()
                            }
                        },
                        applyChatTitle = { _, _ -> },
                        onPaidMessageStarCountUpdated = { chatId, stars -> updatedPrices.add(chatId to stars) },
                    )

                var ok = false
                editFlow.updateGroupPaidMessageStarCount(chatId = 999L, starCount = 100L) { success, _ ->
                    ok = success
                }
                advanceUntilIdle()
                assertTrue(ok)
                val setReq = requests.filterIsInstance<TdApi.SetChatPaidMessageStarCount>().single()
                assertEquals(999L, setReq.chatId)
                assertEquals(100L, setReq.paidMessageStarCount)
                assertEquals(listOf(999L to 100L), updatedPrices)

                var invalidOk = true
                editFlow.updateGroupPaidMessageStarCount(chatId = 999L, starCount = 99_999L) { success, _ ->
                    invalidOk = success
                }
                advanceUntilIdle()
                assertFalse(invalidOk)
            } finally {
                Dispatchers.resetMain()
            }
        }
}

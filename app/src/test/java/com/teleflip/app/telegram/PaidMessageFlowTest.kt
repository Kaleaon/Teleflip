package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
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
    fun paidMessagePriceFlowRefreshesDirectPriceAndKeepsCachedGroupPrice() =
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
                                paidMessageStarCount = 15L,
                            ),
                    )
                val requests = mutableListOf<TdApi.Function<*>>()

                val priceFlow =
                    PaidMessagePriceFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        sendQuery = { req ->
                            requests.add(req)
                            when (req) {
                                is TdApi.GetUserFullInfo -> {
                                    TdApi.UserFullInfo().apply { outgoingPaidMessageStarCount = 30L }
                                }
                                else -> TdApi.Ok()
                            }
                        },
                        chatMap = chatMap,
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

                // Group prices arrive via full-info/price-changed
                // updates, never a GetChat round-trip on open:
                // refresh keeps the cached price and queries nothing.
                var groupPrice = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(20L) { groupPrice = it }
                advanceUntilIdle()
                assertEquals(15L, groupPrice)
                assertEquals(15L, priceFlow.getOutgoingPaidMessageStarCount(20L))
                assertEquals(15L, chatMap[20L]?.paidMessageStarCount)
                assertTrue(requests.none { it is TdApi.GetChat })
                assertEquals(1, requests.filterIsInstance<TdApi.GetUserFullInfo>().size)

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

    @Test
    fun updateOutgoingPaidMessageStarCountOmitsZeroForUnknownFreeChatWithoutCopyingMap() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val chatMap = mutableMapOf<Long, ChatModel>()
            val priceFlow =
                PaidMessagePriceFlow(
                    scope = CoroutineScope(SupervisorJob() + dispatcher),
                    sendQuery = { TdApi.Ok() },
                    chatMap = chatMap,
                    mutateChat = { _, _ -> false },
                    tag = "PaidMessageFlowTest",
                )

            val initialMap = priceFlow.outgoingPaidMessageStarCounts.value
            priceFlow.updateOutgoingPaidMessageStarCount(chatId = 101L, starCount = 0L)
            assertTrue(priceFlow.outgoingPaidMessageStarCounts.value.isEmpty())
            assertSame(initialMap, priceFlow.outgoingPaidMessageStarCounts.value)

            priceFlow.updateOutgoingPaidMessageStarCount(chatId = 101L, starCount = 25L)
            assertEquals(25L, priceFlow.outgoingPaidMessageStarCounts.value[101L])

            priceFlow.updateOutgoingPaidMessageStarCount(chatId = 101L, starCount = 0L)
            assertTrue(priceFlow.outgoingPaidMessageStarCounts.value.isEmpty())
            assertEquals(0L, priceFlow.getOutgoingPaidMessageStarCount(101L))
        }

    @Test
    fun refreshOutgoingPaidMessageStarCountThrottlesWithinTtlDeduplicatesInFlightAndSupportsForceRefresh() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                var now = 1_000L
                var serverPrice = 0L
                var gate: CompletableDeferred<Unit>? = null
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val chatMap =
                    mutableMapOf(
                        10L to
                            ChatModel(
                                id = 10L,
                                title = "Free Alice",
                                lastMessage = "",
                                time = "",
                                unreadCount = 0,
                                chatType = ChatType.DIRECT,
                                avatarLetters = "FA",
                            ),
                    )
                val priceFlow =
                    PaidMessagePriceFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        sendQuery = { req ->
                            requests.add(req)
                            gate?.await()
                            TdApi.UserFullInfo().apply { outgoingPaidMessageStarCount = serverPrice }
                        },
                        chatMap = chatMap,
                        mutateChat = { id, transform ->
                            val cur = chatMap[id] ?: return@PaidMessagePriceFlow false
                            chatMap[id] = transform(cur)
                            true
                        },
                        tag = "PaidMessageFlowTest",
                        nowMs = { now },
                        refreshTtlMs = 5_000L,
                    )

                // Concurrent opens deduplicate to a single in-flight RPC
                val firstGate = CompletableDeferred<Unit>()
                gate = firstGate
                val results = mutableListOf<Long>()
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false) { results.add(it) }
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false) { results.add(it) }
                runCurrent()
                assertEquals(1, requests.filterIsInstance<TdApi.GetUserFullInfo>().size)

                firstGate.complete(Unit)
                advanceUntilIdle()
                assertEquals(listOf(0L, 0L), results)
                assertTrue(priceFlow.outgoingPaidMessageStarCounts.value.isEmpty())

                // Second open within TTL skips GetUserFullInfo
                gate = null
                now += 2_000L
                var cachedResult = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false) { cachedResult = it }
                advanceUntilIdle()
                assertEquals(0L, cachedResult)
                assertEquals(1, requests.filterIsInstance<TdApi.GetUserFullInfo>().size)

                // forceRefresh bypasses TTL and fetches updated price
                serverPrice = 40L
                var forcedResult = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = true) { forcedResult = it }
                advanceUntilIdle()
                assertEquals(40L, forcedResult)
                assertEquals(2, requests.filterIsInstance<TdApi.GetUserFullInfo>().size)

                // After TTL expires, normal refresh queries again
                now += 6_000L
                serverPrice = 55L
                var expiredResult = -1L
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false) { expiredResult = it }
                advanceUntilIdle()
                assertEquals(55L, expiredResult)
                assertEquals(3, requests.filterIsInstance<TdApi.GetUserFullInfo>().size)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun onTrimMemoryCriticalClearsCachedPricesAndRefreshTimestamps() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            try {
                var now = 1_000L
                val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
                val chatMap =
                    mutableMapOf(
                        10L to
                            ChatModel(
                                id = 10L,
                                title = "Creator",
                                lastMessage = "",
                                time = "",
                                unreadCount = 0,
                                chatType = ChatType.DIRECT,
                                avatarLetters = "CR",
                            ),
                    )
                val priceFlow =
                    PaidMessagePriceFlow(
                        scope = CoroutineScope(SupervisorJob() + dispatcher),
                        sendQuery = { req ->
                            requests.add(req)
                            TdApi.UserFullInfo().apply { outgoingPaidMessageStarCount = 20L }
                        },
                        chatMap = chatMap,
                        mutateChat = { id, transform ->
                            val cur = chatMap[id] ?: return@PaidMessagePriceFlow false
                            chatMap[id] = transform(cur)
                            true
                        },
                        tag = "PaidMessageFlowTest",
                        nowMs = { now },
                        refreshTtlMs = 60_000L,
                    )

                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false)
                advanceUntilIdle()
                assertEquals(20L, priceFlow.outgoingPaidMessageStarCounts.value[10L])
                assertEquals(1, requests.size)

                // Tier 1 trim preserves lookup caches and refresh timestamps
                priceFlow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
                assertEquals(20L, priceFlow.outgoingPaidMessageStarCounts.value[10L])
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false)
                advanceUntilIdle()
                assertEquals(1, requests.size)

                // Tier 2 trim clears both cached prices and refresh timestamps
                priceFlow.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                assertTrue(priceFlow.outgoingPaidMessageStarCounts.value.isEmpty())
                priceFlow.refreshOutgoingPaidMessageStarCount(10L, forceRefresh = false)
                advanceUntilIdle()
                assertEquals(2, requests.size)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun telegramManagerOnTrimMemoryCriticalClearsPaidMessagePriceFlow() {
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        val manager = TelegramManager(context)

        manager.updateOutgoingPaidMessageStarCount(chatId = 55L, starCount = 30L)
        assertEquals(30L, manager.outgoingPaidMessageStarCounts.value[55L])

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(manager.outgoingPaidMessageStarCounts.value.isEmpty())
    }
}

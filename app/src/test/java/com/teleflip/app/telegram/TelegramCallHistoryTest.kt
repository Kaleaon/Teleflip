package com.teleflip.app.telegram

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallLogPage
import com.teleflip.app.calls.CallLogPagination
import com.teleflip.app.calls.CallOutcome
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.cancelMissedCallNotifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class TelegramCallHistoryTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var manager: TelegramManager
    private lateinit var client: Client
    private val sentFunctions = mutableListOf<TdApi.Function<*>>()
    private val sentHandlers = mutableListOf<Client.ResultHandler>()

    private class NoOpTransport : CallTransport {
        override fun protocol() = TdApi.CallProtocol(true, true, 92, 220, arrayOf("supported"))

        override fun start(
            callId: Int,
            isOutgoing: Boolean,
            ready: TdApi.CallStateReady,
            initiallyMuted: Boolean,
            onSignaling: (ByteArray) -> Unit,
            onState: (TransportState) -> Unit,
        ) = Unit

        override fun receiveSignaling(
            callId: Int,
            data: ByteArray,
        ) = Unit

        override fun setMuted(
            callId: Int,
            muted: Boolean,
        ) = Unit

        override fun stop(callId: Int) = Unit
    }

    @Before
    fun setUp() {
        setTestMainDispatcher(dispatcher)
        context = ApplicationProvider.getApplicationContext()
        NotificationHelper.resetChannelsCreatedForTests()
        sentFunctions.clear()
        sentHandlers.clear()
        client = mock(Client::class.java)
        `when`(
            client.send(
                org.mockito.Mockito.any(),
                org.mockito.Mockito.any(),
            ),
        ).thenAnswer { invocation ->
            sentFunctions.add(invocation.getArgument(0))
            sentHandlers.add(invocation.getArgument(1))
            Unit
        }
        val audio = mock(CallAudioSession::class.java)
        val tone = mock(CallTonePlayer::class.java)
        manager = TelegramManager(context, { NoOpTransport() }, { audio }, dispatcher, { tone })
        manager.setTdClientForTesting(client)
        manager.chatMap[1001L] =
            ChatModel(
                id = 1001L,
                title = "Alice",
                lastMessage = "",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AL",
            )
    }

    @After
    fun tearDown() {
        NotificationHelper.cancelMissedCallNotifications(context)
        manager.activeCall.value?.let {
            manager.handleCallUpdate(
                TdApi.Call().apply {
                    id = it.callId
                    userId = it.userId
                    isOutgoing = it.isOutgoing
                    state = TdApi.CallStateDiscarded(TdApi.CallDiscardReasonHungUp(), false, false, false)
                },
            )
        }
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    @Test
    fun searchCallMessagesPaginatesAndFiltersMissed() {
        var page1: CallLogPage? = null
        var err1: String? = null
        manager.searchCallMessages(offset = "", limit = 20, onlyMissed = false) { page, err ->
            page1 = page
            err1 = err
        }

        assertEquals(1, sentFunctions.size)
        val req1 = sentFunctions[0] as TdApi.SearchCallMessages
        assertEquals("", req1.offset)
        assertEquals(20, req1.limit)
        assertEquals(false, req1.onlyMissed)

        val msg1 =
            TdApi.Message().apply {
                id = 501L
                chatId = 1001L
                isOutgoing = false
                date = 1_700_000_000
                content = TdApi.MessageCall(1L, false, TdApi.CallDiscardReasonMissed(), 0)
            }
        val msg2 =
            TdApi.Message().apply {
                id = 502L
                chatId = 1001L
                isOutgoing = true
                date = 1_700_000_100
                content = TdApi.MessageCall(2L, true, TdApi.CallDiscardReasonHungUp(), 75)
            }
        sentHandlers[0].onResult(TdApi.FoundMessages(3, arrayOf(msg1, msg2), "cursor_2"))
        dispatcher.scheduler.runCurrent()

        assertNull(err1)
        assertNotNull(page1)
        assertEquals("cursor_2", page1!!.nextOffset)
        assertEquals(2, page1!!.entries.size)
        assertEquals("Alice", page1!!.entries[0].peerName)
        assertEquals(CallOutcome.MISSED, page1!!.entries[0].outcome)
        assertEquals(CallOutcome.COMPLETED, page1!!.entries[1].outcome)
        assertTrue(page1!!.entries[1].isVideo)

        var page2: CallLogPage? = null
        manager.searchCallMessages(offset = "cursor_2", limit = 20, onlyMissed = true) { page, _ ->
            page2 = page
        }
        val req2 = sentFunctions[1] as TdApi.SearchCallMessages
        assertEquals("cursor_2", req2.offset)
        assertEquals(true, req2.onlyMissed)

        val msg3 =
            TdApi.Message().apply {
                id = 503L
                chatId = 1001L
                isOutgoing = false
                date = 1_700_000_200
                content = TdApi.MessageCall(3L, false, TdApi.CallDiscardReasonMissed(), 0)
            }
        sentHandlers[1].onResult(TdApi.FoundMessages(3, arrayOf(msg2, msg3), ""))
        dispatcher.scheduler.runCurrent()

        val merged = CallLogPagination.mergePage(page1!!.entries, page2!!.entries)
        assertEquals(listOf(501L, 502L, 503L), merged.map { it.messageId })
    }

    @Test
    fun missedIncomingCallCancelsRingingAndPostsPersistentNotification() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        manager.handleCallUpdate(
            TdApi.Call().apply {
                id = 77
                userId = 1001L
                isOutgoing = false
                isVideo = false
                state = TdApi.CallStatePending(true, false)
            },
        )
        // Ringing notification posted (backgroundPushEnabled defaults true)
        assertNotNull(shadowNm.getNotification(900077))

        val missedDiscard =
            TdApi.Call().apply {
                id = 77
                userId = 1001L
                isOutgoing = false
                isVideo = false
                state = TdApi.CallStateDiscarded(TdApi.CallDiscardReasonMissed(), false, false, false)
            }
        manager.handleCallUpdate(missedDiscard)
        // Duplicate terminal update must not double-count
        manager.handleCallUpdate(missedDiscard)

        assertNull(shadowNm.getNotification(900077))
        val missedNotif = shadowNm.getNotification(950077)
        assertNotNull(missedNotif)
        assertEquals(1, manager.missedCallCount.value)
        val intent = shadowOf(missedNotif.contentIntent).savedIntent
        assertTrue(intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false))

        manager.clearMissedCallCount()
        assertEquals(0, manager.missedCallCount.value)
        assertNull(shadowNm.getNotification(950077))
    }

    @Test
    fun outgoingMissedCallDoesNotPostMissedNotification() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        manager.handleCallUpdate(
            TdApi.Call().apply {
                id = 88
                userId = 1001L
                isOutgoing = true
                state = TdApi.CallStateDiscarded(TdApi.CallDiscardReasonMissed(), false, false, false)
            },
        )
        assertEquals(0, manager.missedCallCount.value)
        assertNull(shadowNm.getNotification(950088))
    }

    @Test
    fun inlineMessageCallFormatsDirectionAndReason() {
        val chat =
            TdApi.Chat().apply {
                id = 2002L
                title = "Bob"
                type = TdApi.ChatTypePrivate(2002L)
                lastMessage =
                    TdApi.Message().apply {
                        id = 900L
                        chatId = 2002L
                        isOutgoing = false
                        date = 1_700_000_000
                        content = TdApi.MessageCall(9L, false, TdApi.CallDiscardReasonMissed(), 0)
                    }
            }
        manager.addOrUpdateChatForTesting(chat)
        repeat(30) {
            if (manager.chatMap[2002L] != null) return@repeat
            Thread.sleep(25)
        }
        assertEquals("📞 Missed Call", manager.chatMap[2002L]?.lastMessage)

        val outgoingChat =
            TdApi.Chat().apply {
                id = 2003L
                title = "Carol"
                type = TdApi.ChatTypePrivate(2003L)
                lastMessage =
                    TdApi.Message().apply {
                        id = 901L
                        chatId = 2003L
                        isOutgoing = true
                        date = 1_700_000_000
                        content = TdApi.MessageCall(10L, false, TdApi.CallDiscardReasonHungUp(), 90)
                    }
            }
        manager.addOrUpdateChatForTesting(outgoingChat)
        repeat(30) {
            if (manager.chatMap[2003L] != null) return@repeat
            Thread.sleep(25)
        }
        assertEquals("📞 Outgoing Call (1:30)", manager.chatMap[2003L]?.lastMessage)
    }

    @Test
    fun deleteCallMessageSendsDeleteMessagesAndHandlesOkErrorAndDisconnected() {
        var success: Boolean? = null
        var error: String? = null
        manager.deleteCallMessage(chatId = 1001L, messageId = 501L, revoke = true) { ok, err ->
            success = ok
            error = err
        }

        assertEquals(1, sentFunctions.size)
        val req = sentFunctions[0] as TdApi.DeleteMessages
        assertEquals(1001L, req.chatId)
        assertEquals(listOf(501L), req.messageIds.toList())
        assertTrue(req.revoke)

        sentHandlers[0].onResult(TdApi.Ok())
        dispatcher.scheduler.runCurrent()
        assertEquals(true, success)
        assertNull(error)

        manager.deleteCallMessage(chatId = 1001L, messageId = 502L, revoke = false) { ok, err ->
            success = ok
            error = err
        }
        val req2 = sentFunctions[1] as TdApi.DeleteMessages
        assertEquals(false, req2.revoke)
        sentHandlers[1].onResult(TdApi.Error(400, "Message not found"))
        dispatcher.scheduler.runCurrent()
        assertEquals(false, success)
        assertEquals("Message not found", error)

        manager.setTdClientForTesting(null)
        manager.deleteCallMessage(chatId = 1001L, messageId = 503L, revoke = false) { ok, err ->
            success = ok
            error = err
        }
        dispatcher.scheduler.runCurrent()
        assertEquals(false, success)
        assertEquals("Not connected to Telegram", error)
    }

    @Test
    fun deleteAllCallMessagesSendsDeleteAllCallMessagesAndHandlesOkErrorAndDisconnected() {
        var success: Boolean? = null
        var error: String? = null
        manager.deleteAllCallMessages(revoke = false) { ok, err ->
            success = ok
            error = err
        }

        assertEquals(1, sentFunctions.size)
        val req = sentFunctions[0] as TdApi.DeleteAllCallMessages
        assertEquals(false, req.revoke)

        sentHandlers[0].onResult(TdApi.Ok())
        dispatcher.scheduler.runCurrent()
        assertEquals(true, success)
        assertNull(error)

        manager.deleteAllCallMessages(revoke = true) { ok, err ->
            success = ok
            error = err
        }
        val req2 = sentFunctions[1] as TdApi.DeleteAllCallMessages
        assertTrue(req2.revoke)
        sentHandlers[1].onResult(TdApi.Error(500, "Failed to clear"))
        dispatcher.scheduler.runCurrent()
        assertEquals(false, success)
        assertEquals("Failed to clear", error)

        manager.setTdClientForTesting(null)
        manager.deleteAllCallMessages(revoke = false) { ok, err ->
            success = ok
            error = err
        }
        dispatcher.scheduler.runCurrent()
        assertEquals(false, success)
        assertEquals("Not connected to Telegram", error)
    }
}

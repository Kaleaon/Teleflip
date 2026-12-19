package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

class TelegramFeaturesTest {
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        Mockito.`when`(context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)).thenReturn(prefs)
        telegramManager = TelegramManager(context, audioFactory = { mock(com.teleflip.app.calls.CallAudioSession::class.java) })
    }

    @Test
    fun testUserPhoneCacheAndCallingHelpers() {
        val user =
            TdApi.User().apply {
                id = 555L
                phoneNumber = "+15551234567"
                isPremium = true
            }

        telegramManager.updateUserCache(user)

        assertEquals("+15551234567", telegramManager.getUserPhoneNumber(555L))
        assertEquals(555L, telegramManager.getDirectChatUserId(555L))
    }

    @Test
    fun testInitiateTelegramCallWithoutActiveClient() {
        var callResultSuccess: Boolean? = null
        var errorMessage: String? = null
        telegramManager.initiateTelegramCall(2L) { success, msg ->
            callResultSuccess = success
            errorMessage = msg
        }
        assertEquals(false, callResultSuccess)
        assertEquals("TDLib client is not available", errorMessage)
    }

    @Test
    fun testForwardMessageWithoutActiveClient() {
        var forwardSuccess: Boolean? = null
        telegramManager.forwardMessage(fromChatId = 2L, toChatId = 3L, messageId = 201L) { success ->
            forwardSuccess = success
        }
        assertEquals(false, forwardSuccess)
    }

    @Test
    fun testForwardMessageWithFlagsAndActiveClient() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)

        // Test default parameters
        telegramManager.forwardMessage(fromChatId = 2L, toChatId = 3L, messageId = 201L)

        val captor1 = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor1.capture(), Mockito.any())

        val forwardReq1 = captor1.allValues.filterIsInstance<TdApi.ForwardMessages>().first()
        assertEquals(3L, forwardReq1.chatId)
        assertEquals(2L, forwardReq1.fromChatId)
        assertEquals(1, forwardReq1.messageIds.size)
        assertEquals(201L, forwardReq1.messageIds[0])
        assertFalse("sendCopy should be false by default", forwardReq1.sendCopy)
        assertFalse("removeCaption should be false by default", forwardReq1.removeCaption)

        // Test custom parameters: sendCopy = true, removeCaption = true
        val mockClient2 = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient2)

        telegramManager.forwardMessage(
            fromChatId = 2L,
            toChatId = 4L,
            messageId = 301L,
            sendCopy = true,
            removeCaption = true,
        )

        val captor2 = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient2, atLeastOnce()).send(captor2.capture(), Mockito.any())

        val forwardReq2 = captor2.allValues.filterIsInstance<TdApi.ForwardMessages>().first()
        assertEquals(4L, forwardReq2.chatId)
        assertEquals(2L, forwardReq2.fromChatId)
        assertEquals(301L, forwardReq2.messageIds[0])
        assertTrue("sendCopy should be true when passed", forwardReq2.sendCopy)
        assertTrue("removeCaption should be true when passed", forwardReq2.removeCaption)
    }

    @Test
    fun testBatchForwardPassesPrivacyFlagsAndEnforcesBatchLimit() {
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val features =
            TelegramFeatures { req, cb ->
                sentRequests.add(req)
                cb(TdApi.Messages(0, emptyArray()))
            }

        var emptyResult: Result<TdApi.Messages>? = null
        features.forward(fromChatId = 2L, destinationId = 5L, ids = longArrayOf()) { emptyResult = it }
        assertTrue("Empty batch must fail", emptyResult?.isFailure == true)

        var tooManyResult: Result<TdApi.Messages>? = null
        features.forward(fromChatId = 2L, destinationId = 5L, ids = LongArray(101) { it.toLong() + 1L }) { tooManyResult = it }
        assertTrue("Batch > 100 must fail", tooManyResult?.isFailure == true)

        features.forward(
            fromChatId = 2L,
            destinationId = 5L,
            ids = longArrayOf(30L, 10L, 20L, 10L),
            sendCopy = true,
            removeCaption = true,
        ) {}

        val req = sentRequests.filterIsInstance<TdApi.ForwardMessages>().single()
        assertEquals(5L, req.chatId)
        assertEquals(2L, req.fromChatId)
        assertEquals(listOf(10L, 20L, 30L), req.messageIds.toList())
        assertTrue("sendCopy should be true", req.sendCopy)
        assertTrue("removeCaption should be true", req.removeCaption)
    }

    @Test
    fun testTelegramToSComplianceMethods() {
        // Calling ToS methods without active native client should be safe and no-op without crashing
        telegramManager.openChat(1L)
        telegramManager.closeChat(1L)
        telegramManager.markMessagesAsRead(1L, longArrayOf(101L))
        telegramManager.sendTypingAction(1L)
        telegramManager.cancelTypingAction(1L)
        telegramManager.loadSponsoredMessages(1L)
        telegramManager.downloadFilePriority(123)
    }

    @Test
    fun testCallingLifecycleAndAudioState() {
        val initialCall =
            ActiveCall(
                callId = 12345,
                userId = 2L,
                userName = "Alice Smith",
                isOutgoing = true,
                state = com.teleflip.app.model.CallState.READY,
                durationSec = 0,
            )
        telegramManager.setActiveCallForTesting(initialCall)

        val active = telegramManager.activeCall.value
        assertNotNull("Active call should be present", active)
        assertEquals(2L, active?.userId)

        telegramManager.updateCallAudioState(isMuted = true, isSpeakerOn = true)
        val mutedActive = telegramManager.activeCall.value
        assertTrue("Microphone should be muted", mutedActive?.isMuted == true)
        assertTrue("Speaker should be on", mutedActive?.isSpeakerOn == true)

        telegramManager.updateCallDuration(35)
        assertEquals(35, telegramManager.activeCall.value?.durationSec)

        var discardSuccess = false
        telegramManager.discardCall(active?.callId ?: 0, durationSec = 35) { success, _ ->
            discardSuccess = success
        }
        assertEquals(false, discardSuccess)
        assertEquals(com.teleflip.app.model.CallState.DISCARDED, telegramManager.activeCall.value?.state)
    }

    @Test
    fun testHandleCallUpdateStateMapping() {
        val user =
            TdApi.User().apply {
                id = 777L
                firstName = "Alice"
                lastName = "Tester"
            }
        telegramManager.updateUserCache(user)

        val callPending =
            TdApi.Call().apply {
                id = 101
                userId = 777L
                isOutgoing = false
                state = TdApi.CallStatePending()
            }
        telegramManager.handleCallUpdate(callPending)

        var current = telegramManager.activeCall.value
        assertNotNull("Active call should be set", current)
        assertEquals(com.teleflip.app.model.CallState.PENDING, current?.state)
        assertEquals("Alice Tester", current?.userName)
        assertEquals(false, current?.isOutgoing)

        val callReady =
            TdApi.Call().apply {
                id = 101
                userId = 777L
                isOutgoing = false
                state = TdApi.CallStateExchangingKeys()
            }
        telegramManager.handleCallUpdate(callReady)
        current = telegramManager.activeCall.value
        assertEquals(com.teleflip.app.model.CallState.EXCHANGING_KEYS, current?.state)

        val callDiscarded =
            TdApi.Call().apply {
                id = 101
                userId = 777L
                isOutgoing = false
                state = TdApi.CallStateDiscarded()
            }
        telegramManager.handleCallUpdate(callDiscarded)
        current = telegramManager.activeCall.value
        assertEquals(com.teleflip.app.model.CallState.DISCARDED, current?.state)
    }

    @Test
    fun testLoadChatProfileFallback() {
        val chat = ChatModel(1L, "Telegram News", "News", "12:00", 0, ChatType.CHANNEL, "TN", isPremium = true)
        telegramManager.setChatsForTesting(listOf(chat))

        var profileLoaded: com.teleflip.app.model.ChatProfile? = null
        telegramManager.loadChatProfile(1L) { profile ->
            profileLoaded = profile
        }

        Thread.sleep(300)
        assertNotNull("Profile should be loaded via fallback", profileLoaded)
        assertEquals(1L, profileLoaded?.chatId)
        assertEquals("Telegram News", profileLoaded?.title)
        assertEquals("Details unavailable", profileLoaded?.statusText)
    }

    @Test
    fun testToggleChatMuteWithoutActiveClient() {
        var toggledResult: Boolean? = null
        telegramManager.toggleChatMute(1L, currentMuted = false) { newMuted ->
            toggledResult = newMuted
        }
        assertEquals(false, toggledResult)

        telegramManager.toggleChatMute(1L, currentMuted = true) { newMuted ->
            toggledResult = newMuted
        }
        assertEquals(true, toggledResult)
    }

    @Test
    fun testUpdateChatActionDirectAndGroupFormattingAndCancel() {
        val directChat = ChatModel(10L, "Alice", "Hi", "12:00", 0, ChatType.DIRECT, "A")
        val groupChat = ChatModel(20L, "Team", "Hey", "12:00", 0, ChatType.GROUP, "T")
        telegramManager.setChatsForTesting(listOf(directChat, groupChat))
        telegramManager.updateUserCache(
            TdApi.User().apply {
                id = 100L
                firstName = "Alice"
            },
        )
        telegramManager.updateUserCache(
            TdApi.User().apply {
                id = 200L
                firstName = "Bob"
            },
        )

        telegramManager.onResult(
            TdApi.UpdateChatAction(10L, null, TdApi.MessageSenderUser(100L), TdApi.ChatActionTyping()),
        )
        assertEquals("typing…", telegramManager.chatActions.value[10L])
        telegramManager.flushChatListNowForTesting()
        assertEquals("typing…", telegramManager.chats.value.first { it.id == 10L }.activeChatAction)

        telegramManager.onResult(
            TdApi.UpdateChatAction(20L, null, TdApi.MessageSenderUser(100L), TdApi.ChatActionRecordingVoiceNote()),
        )
        assertEquals("Alice is recording voice…", telegramManager.chatActions.value[20L])

        telegramManager.onResult(
            TdApi.UpdateChatAction(20L, null, TdApi.MessageSenderUser(200L), TdApi.ChatActionRecordingVoiceNote()),
        )
        assertEquals("Alice, Bob are recording voice…", telegramManager.chatActions.value[20L])

        telegramManager.onResult(
            TdApi.UpdateChatAction(10L, null, TdApi.MessageSenderUser(100L), TdApi.ChatActionCancel()),
        )
        assertEquals(null, telegramManager.chatActions.value[10L])
        telegramManager.flushChatListNowForTesting()
        assertEquals("", telegramManager.chats.value.first { it.id == 10L }.activeChatAction)
    }

    @Test
    fun testUpdateChatActionExpiryAndIncomingMessageClear() {
        val directChat = ChatModel(30L, "Peer", "Hi", "12:00", 0, ChatType.DIRECT, "P")
        telegramManager.setChatsForTesting(listOf(directChat))
        telegramManager.chatActionExpiryMs = 120L

        telegramManager.onResult(
            TdApi.UpdateChatAction(30L, null, TdApi.MessageSenderUser(300L), TdApi.ChatActionTyping()),
        )
        assertEquals("typing…", telegramManager.chatActions.value[30L])

        Thread.sleep(250)
        assertEquals(null, telegramManager.chatActions.value[30L])
        telegramManager.flushChatListNowForTesting()
        assertEquals("", telegramManager.chats.value.first { it.id == 30L }.activeChatAction)

        // Incoming message from same sender clears active action immediately
        telegramManager.chatActionExpiryMs = 6_000L
        telegramManager.onResult(
            TdApi.UpdateChatAction(30L, null, TdApi.MessageSenderUser(300L), TdApi.ChatActionUploadingPhoto(0)),
        )
        assertEquals("sending photo…", telegramManager.chatActions.value[30L])

        val incomingMsg =
            TdApi.Message().apply {
                id = 9001L
                chatId = 30L
                isOutgoing = false
                senderId = TdApi.MessageSenderUser(300L)
                date = 1_700_000_000
                content = TdApi.MessageText(TdApi.FormattedText("Done", emptyArray()), null, null)
            }
        telegramManager.onResult(TdApi.UpdateNewMessage(incomingMsg))
        assertEquals(null, telegramManager.chatActions.value[30L])
        telegramManager.flushChatListNowForTesting()
        assertEquals("", telegramManager.chats.value.first { it.id == 30L }.activeChatAction)
    }

    @Test
    fun testUpdateChatActionForumTopicFiltering() {
        val forumChat = ChatModel(40L, "Forum", "Hi", "12:00", 0, ChatType.GROUP, "F", isForum = true)
        telegramManager.setChatsForTesting(listOf(forumChat))
        telegramManager.updateUserCache(
            TdApi.User().apply {
                id = 400L
                firstName = "Dana"
            },
        )

        telegramManager.onResult(
            TdApi.UpdateChatAction(
                40L,
                TdApi.MessageTopicForum(77),
                TdApi.MessageSenderUser(400L),
                TdApi.ChatActionTyping(),
            ),
        )
        assertEquals("Dana is typing…", telegramManager.getActiveChatAction(40L, messageThreadId = 77L))
        assertEquals("", telegramManager.getActiveChatAction(40L, messageThreadId = 88L))
    }

    @Test
    fun testSendChatActionThrottlingCloseChatAndMediaUploads() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        var fakeNow = 10_000L
        telegramManager.chatActionClockMs = { fakeNow }
        telegramManager.chatActionThrottleMs = 5_000L

        // First typing sends; second within 5s is throttled; third after 5s sends
        telegramManager.sendTypingAction(50L)
        fakeNow += 2_000L
        telegramManager.sendTypingAction(50L)
        fakeNow += 3_000L
        telegramManager.sendTypingAction(50L)

        // closeChat cancels typing immediately (never throttled) and closes chat
        telegramManager.closeChat(50L)

        // Media upload methods emit matching upload actions
        telegramManager.sendPhoto(51L, "/tmp/a.jpg")
        telegramManager.sendDocument(52L, "/tmp/b.pdf")
        telegramManager.sendVideo(53L, "/tmp/c.mp4", durationSeconds = 5)
        telegramManager.sendVoiceNote(54L, "/tmp/d.ogg", durationSeconds = 3)
        telegramManager.sendVideoNote(55L, "/tmp/e.mp4", durationSeconds = 4, length = 240)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), Mockito.any())
        val actions = captor.allValues.filterIsInstance<TdApi.SendChatAction>()

        val chat50Actions = actions.filter { it.chatId == 50L }
        assertEquals(3, chat50Actions.size)
        assertTrue(chat50Actions[0].action is TdApi.ChatActionTyping)
        assertTrue(chat50Actions[1].action is TdApi.ChatActionTyping)
        assertTrue(chat50Actions[2].action is TdApi.ChatActionCancel)

        assertTrue(actions.any { it.chatId == 51L && it.action is TdApi.ChatActionUploadingPhoto })
        assertTrue(actions.any { it.chatId == 52L && it.action is TdApi.ChatActionUploadingDocument })
        assertTrue(actions.any { it.chatId == 53L && it.action is TdApi.ChatActionUploadingVideo })
        assertTrue(actions.any { it.chatId == 54L && it.action is TdApi.ChatActionUploadingVoiceNote })
        assertTrue(actions.any { it.chatId == 55L && it.action is TdApi.ChatActionUploadingVideoNote })
    }
}

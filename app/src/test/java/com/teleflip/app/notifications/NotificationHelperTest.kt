package com.teleflip.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.IncomingMessageFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
class NotificationHelperTest {
    @Before
    fun setUp() {
        NotificationHelper.resetChannelsCreatedForTests()
        NotificationHelper.resetCustomChannelsAndWakeLockForTests()
        NotificationHelper.clearMessageBufferForTests()
        val context = ApplicationProvider.getApplicationContext<Context>()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        NotificationHelper.resetCustomChannelsAndWakeLockForTests()
        NotificationHelper.clearMessageBufferForTests()
        val context = ApplicationProvider.getApplicationContext<Context>()
        PasscodeManager.disablePasscode(context)
    }

    @Test
    fun testEnsureChannelsRegistersChannelsOnceAndIsIdempotent() {
        val context = mock(Context::class.java)
        val notificationManager = mock(NotificationManager::class.java)
        `when`(context.getSystemService(Context.NOTIFICATION_SERVICE)).thenReturn(notificationManager)

        NotificationHelper.ensureChannels(context)
        NotificationHelper.ensureChannels(context)
        NotificationHelper.ensureChannels(context)

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<NotificationChannel>>
        verify(notificationManager, times(1)).createNotificationChannels(captor.capture())

        val channels = captor.value
        assertEquals(4, channels.size)
        val channelIds = channels.map { it.id }.toSet()
        assertTrue(channelIds.contains(NotificationHelper.CHANNEL_MESSAGES))
        assertTrue(channelIds.contains(NotificationHelper.CHANNEL_MESSAGES_SILENT))
        assertTrue(channelIds.contains(NotificationHelper.CHANNEL_CALLS))
        assertTrue(channelIds.contains(NotificationHelper.CHANNEL_BACKGROUND_SYNC))
    }

    @Test
    fun testEnsureChannelsWithNullNotificationManagerDoesNotSetGuard() {
        val context = mock(Context::class.java)
        `when`(context.getSystemService(Context.NOTIFICATION_SERVICE)).thenReturn(null)

        NotificationHelper.ensureChannels(context)

        val notificationManager = mock(NotificationManager::class.java)
        `when`(context.getSystemService(Context.NOTIFICATION_SERVICE)).thenReturn(notificationManager)

        NotificationHelper.ensureChannels(context)
        verify(notificationManager, times(1)).createNotificationChannels(anyList())
    }

    @Test
    fun testEnsureChannelsIsThreadSafe() {
        val context = mock(Context::class.java)
        val notificationManager = mock(NotificationManager::class.java)
        `when`(context.getSystemService(Context.NOTIFICATION_SERVICE)).thenReturn(notificationManager)

        val threadCount = 10
        val service = Executors.newFixedThreadPool(threadCount)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)

        repeat(threadCount) {
            service.submit {
                try {
                    startLatch.await()
                    NotificationHelper.ensureChannels(context)
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        doneLatch.await()
        service.shutdown()

        verify(notificationManager, times(1)).createNotificationChannels(anyList())
    }

    @Test
    fun testRobolectricEnsureChannelsIntegration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.ensureChannels(context)

        val channelMessages = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_MESSAGES)
        val channelMessagesSilent = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_MESSAGES_SILENT)
        val channelCalls = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_CALLS)
        val channelSync = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_BACKGROUND_SYNC)

        assertNotNull(channelMessages)
        assertNotNull(channelMessagesSilent)
        assertNotNull(channelCalls)
        assertNotNull(channelSync)

        assertEquals("Telegram Messages", channelMessages.name)
        assertEquals("Telegram Messages (Silent)", channelMessagesSilent.name)
        assertEquals("Telegram Voice Calls", channelCalls.name)
        assertEquals("Background Flip-Closed Push Sync", channelSync.name)
    }

    @Test
    fun testShowAndCancelMissedCallNotifications() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(notificationManager)

        NotificationHelper.showMissedCallNotification(context, callId = 42, callerName = "Alice", isVideo = false)
        NotificationHelper.showMissedCallNotification(context, callId = 43, callerName = "Bob", isVideo = true)

        val posted = shadowNm.allNotifications
        assertEquals(2, posted.size)
        val first = shadowNm.getNotification(950042)
        assertNotNull(first)
        assertEquals("📞 Missed Telegram Call", first.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Missed call from Alice", first.extras.getString(Notification.EXTRA_TEXT))
        val firstIntent = shadowOf(first.contentIntent).savedIntent
        assertTrue(firstIntent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALLS_MISSED, false))

        val second = shadowNm.getNotification(950043)
        assertNotNull(second)
        assertEquals("📹 Missed Video Call (audio only)", second.extras.getString(Notification.EXTRA_TITLE))

        NotificationHelper.cancelMissedCallNotifications(context)
        assertEquals(0, shadowNm.allNotifications.size)
    }

    @Test
    fun testThreeMessagesForOneChatStackInOrderWithMessagingStyle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatId = 1001L

        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Team Chat",
                senderKey = "user:1",
                senderName = "Alice",
                messageText = "First message",
                timestampMs = 1_000L,
            ),
        )
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Team Chat",
                senderKey = "user:2",
                senderName = "Bob",
                messageText = "Second message",
                timestampMs = 2_000L,
            ),
        )
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Team Chat",
                senderKey = "user:1",
                senderName = "Alice",
                messageText = "Third message",
                timestampMs = 3_000L,
            ),
        )

        val shadowNm = shadowOf(nm)
        assertEquals(1, shadowNm.allNotifications.size)
        val posted = shadowNm.getNotification(chatId.hashCode())
        assertNotNull(posted)

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted!!)
        assertNotNull(style)
        assertEquals("Team Chat", style!!.conversationTitle.toString())
        assertTrue(style.isGroupConversation)
        assertEquals(3, style.messages.size)
        assertEquals(
            listOf("First message", "Second message", "Third message"),
            style.messages.map { it.text.toString() },
        )
        assertEquals(
            listOf("Alice", "Bob", "Alice"),
            style.messages.map { it.person?.name?.toString() },
        )
        assertEquals(
            listOf("user:1", "user:2", "user:1"),
            style.messages.map { it.person?.key },
        )
        assertEquals(listOf(1_000L, 2_000L, 3_000L), style.messages.map { it.timestamp })
    }

    @Test
    fun testTwoChatsShareGroupKeyAndPostDedicatedGroupSummary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatA = 2001L
        val chatB = 2002L

        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Hello A")
        assertNull(shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))

        NotificationHelper.showIncomingMessageNotification(context, chatB, "Bob", "Bob", "Hello B")

        val shadowNm = shadowOf(nm)
        val notifA = shadowNm.getNotification(chatA.hashCode())
        val notifB = shadowNm.getNotification(chatB.hashCode())
        val summary = shadowNm.getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID)

        assertNotNull(notifA)
        assertNotNull(notifB)
        assertNotNull(summary)
        assertTrue(NotificationHelper.SUMMARY_NOTIFICATION_ID != 4201)
        assertEquals(NotificationHelper.GROUP_KEY_MESSAGES, notifA!!.group)
        assertEquals(NotificationHelper.GROUP_KEY_MESSAGES, notifB!!.group)
        assertEquals(NotificationHelper.GROUP_KEY_MESSAGES, summary!!.group)
        assertTrue((summary.flags and Notification.FLAG_GROUP_SUMMARY) != 0)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S])
    fun testMessageNotificationIncludesMutableReplyAndImmutableMarkReadActionsOnApi31Plus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatId = 3001L

        NotificationHelper.showIncomingMessageNotification(context, chatId, "Alice", "Alice", "Hi there")

        val posted = shadowOf(nm).getNotification(chatId.hashCode())
        assertNotNull(posted)
        assertNotNull(posted!!.deleteIntent)

        val actions = posted.actions
        assertNotNull(actions)
        assertEquals(3, actions.size)

        val replyAction = actions[0]
        assertEquals("Reply", replyAction.title.toString())
        assertNotNull(replyAction.remoteInputs)
        assertEquals(1, replyAction.remoteInputs.size)
        assertEquals(NotificationHelper.KEY_TEXT_REPLY, replyAction.remoteInputs[0].resultKey)
        assertNotNull(replyAction.remoteInputs[0].choices)
        assertEquals(
            NotificationHelper.QUICK_REPLY_CHOICES,
            replyAction.remoteInputs[0].choices.map { it.toString() },
        )
        val replyShadowPi = shadowOf(replyAction.actionIntent)
        assertTrue((replyShadowPi.flags and PendingIntent.FLAG_MUTABLE) != 0)
        assertEquals(NotificationActionReceiver.ACTION_REPLY, replyShadowPi.savedIntent.action)
        assertEquals(chatId, replyShadowPi.savedIntent.getLongExtra(NotificationActionReceiver.EXTRA_CHAT_ID, 0L))

        val markReadAction = actions[1]
        assertEquals("Mark as read", markReadAction.title.toString())
        val markReadShadowPi = shadowOf(markReadAction.actionIntent)
        assertTrue((markReadShadowPi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(NotificationActionReceiver.ACTION_MARK_READ, markReadShadowPi.savedIntent.action)
        assertEquals(chatId, markReadShadowPi.savedIntent.getLongExtra(NotificationActionReceiver.EXTRA_CHAT_ID, 0L))

        val muteAction = actions[2]
        assertEquals("Mute 1h", muteAction.title.toString())
        val muteShadowPi = shadowOf(muteAction.actionIntent)
        assertTrue((muteShadowPi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(NotificationActionReceiver.ACTION_MUTE_CHAT, muteShadowPi.savedIntent.action)
        assertEquals(chatId, muteShadowPi.savedIntent.getLongExtra(NotificationActionReceiver.EXTRA_CHAT_ID, 0L))
        assertEquals(
            NotificationHelper.QUICK_MUTE_DURATION_SECONDS,
            muteShadowPi.savedIntent.getIntExtra(NotificationActionReceiver.EXTRA_MUTE_DURATION_SECONDS, 0),
        )
    }

    @Test
    fun testMessageNotificationOmitsQuickActionsWhenPasscodeLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        val chatId = 3002L
        NotificationHelper.showIncomingMessageNotification(context, chatId, "Alice", "Alice", "Locked message")

        val posted = shadowOf(nm).getNotification(chatId.hashCode())
        assertNotNull(posted)
        assertTrue(posted!!.actions == null || posted.actions.isEmpty())
        assertNotNull(posted.deleteIntent)
    }

    @Test
    fun testCancelMessageNotificationClearsBufferAndCancelsSummary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatA = 4001L
        val chatB = 4002L

        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Old 1")
        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Old 2")
        NotificationHelper.showIncomingMessageNotification(context, chatB, "Bob", "Bob", "Hey")
        assertNotNull(shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))

        NotificationHelper.cancelMessageNotification(context, chatA)

        assertNull(shadowOf(nm).getNotification(chatA.hashCode()))
        assertNull(shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))
        assertTrue(NotificationHelper.messageBuffer.getMessages(chatA).isEmpty())

        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Fresh message")
        val reposted = shadowOf(nm).getNotification(chatA.hashCode())
        assertNotNull(reposted)
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(reposted!!)
        assertEquals(listOf("Fresh message"), style!!.messages.map { it.text.toString() })
    }

    @Test
    fun testMessageNotificationPreservesSoundChannelSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.showIncomingMessageNotification(context, 4101L, "Default", "Default", "Hi")
        NotificationHelper.showIncomingMessageNotification(
            context = context,
            chatId = 4102L,
            chatTitle = "Silent",
            senderName = "Silent",
            messageText = "Shh",
            isSoundMuted = true,
        )
        NotificationHelper.showIncomingMessageNotification(
            context = context,
            chatId = 4103L,
            chatTitle = "Custom",
            senderName = "Custom",
            messageText = "Ding",
            customSoundUri = "content://settings/system/notification_sound",
        )

        val shadowNm = shadowOf(nm)
        assertEquals(NotificationHelper.CHANNEL_MESSAGES, shadowNm.getNotification(4101L.hashCode())!!.channelId)
        assertEquals(NotificationHelper.CHANNEL_MESSAGES_SILENT, shadowNm.getNotification(4102L.hashCode())!!.channelId)
        val expectedCustomChannelId =
            versionedChatChannelId(
                chatId = 4103L,
                isSoundMuted = false,
                soundUri = "content://settings/system/notification_sound",
                vibrateEnabled = true,
                showBadge = true,
            )
        assertEquals(expectedCustomChannelId, shadowNm.getNotification(4103L.hashCode())!!.channelId)
    }

    @Test
    fun testIncomingCallNotificationIncludesAnswerAndDeclineActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val callId = 42

        NotificationHelper.showIncomingCallNotification(context, callId, "Alice", isVideo = false)

        val posted = shadowOf(nm).getNotification(900000 + callId)
        assertNotNull(posted)
        assertNotNull(posted!!.contentIntent)
        val actions = posted.actions
        assertNotNull(actions)
        assertEquals(2, actions.size)

        assertEquals("Answer", actions[0].title.toString())
        val answerIntent = shadowOf(actions[0].actionIntent).savedIntent
        assertEquals(NotificationActionReceiver.ACTION_ACCEPT_CALL, answerIntent.action)
        assertEquals(callId, answerIntent.getIntExtra(NotificationActionReceiver.EXTRA_CALL_ID, 0))

        assertEquals("Decline", actions[1].title.toString())
        val declineIntent = shadowOf(actions[1].actionIntent).savedIntent
        assertEquals(NotificationActionReceiver.ACTION_DECLINE_CALL, declineIntent.action)
        assertEquals(callId, declineIntent.getIntExtra(NotificationActionReceiver.EXTRA_CALL_ID, 0))
        assertFalse((shadowOf(actions[0].actionIntent).flags and PendingIntent.FLAG_MUTABLE) != 0)
    }

    @Test
    fun testShowPreviewFalseRedactsSingleAndBufferedMessages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatId = 5001L

        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Alice",
                senderKey = "user:1",
                senderName = "Alice",
                messageText = "Earlier secret",
                timestampMs = 1_000L,
                showPreview = true,
            ),
        )
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Alice",
                senderKey = "user:1",
                senderName = "Alice",
                messageText = "Latest secret",
                timestampMs = 2_000L,
                showPreview = false,
            ),
        )

        val posted = shadowOf(nm).getNotification(chatId.hashCode())
        assertNotNull(posted)
        assertEquals(NotificationHelper.REDACTED_MESSAGE_TEXT, posted!!.extras.getString(Notification.EXTRA_TEXT))
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted)
        assertNotNull(style)
        assertEquals(
            listOf(NotificationHelper.REDACTED_MESSAGE_TEXT, NotificationHelper.REDACTED_MESSAGE_TEXT),
            style!!.messages.map { it.text.toString() },
        )
    }

    @Test
    fun testPasscodeLockedRedactsContentSetsVisibilityPrivateAndOmitsActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        val chatId = 5002L
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Bob",
                senderKey = "user:2",
                senderName = "Bob",
                messageText = "Top secret PIN 9999",
                timestampMs = 1_000L,
                showPreview = true,
            ),
        )

        val posted = shadowOf(nm).getNotification(chatId.hashCode())
        assertNotNull(posted)
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, posted!!.visibility)
        assertEquals(NotificationHelper.REDACTED_MESSAGE_TEXT, posted.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(posted.actions == null || posted.actions.isEmpty())
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted)
        assertNotNull(style)
        assertEquals(listOf(NotificationHelper.REDACTED_MESSAGE_TEXT), style!!.messages.map { it.text.toString() })
    }

    @Test
    fun testGroupSummaryRedactsProtectedChatsAndAllChatsWhenLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = 6001L,
                chatTitle = "Private Chat",
                senderKey = "user:1",
                senderName = "Alice",
                messageText = "Hidden body",
                timestampMs = 1_000L,
                showPreview = false,
            ),
        )
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = 6002L,
                chatTitle = "Public Group",
                senderKey = "user:2",
                senderName = "Bob",
                messageText = "Visible body",
                timestampMs = 2_000L,
                showPreview = true,
            ),
        )

        val unlockedSummary = shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID)
        assertNotNull(unlockedSummary)
        val unlockedLines = unlockedSummary!!.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertTrue(unlockedLines.contains("Private Chat: ${NotificationHelper.REDACTED_MESSAGE_TEXT}"))
        assertTrue(unlockedLines.contains("Public Group: Visible body"))

        // Now lock passcode and post another message; all summary lines must redact
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = 6002L,
                chatTitle = "Public Group",
                senderKey = "user:2",
                senderName = "Bob",
                messageText = "Another visible body",
                timestampMs = 3_000L,
                showPreview = true,
            ),
        )

        val lockedSummary = shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID)
        assertNotNull(lockedSummary)
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, lockedSummary!!.visibility)
        val lockedLines = lockedSummary.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(
            listOf(
                "Private Chat: ${NotificationHelper.REDACTED_MESSAGE_TEXT}",
                "Public Group: ${NotificationHelper.REDACTED_MESSAGE_TEXT}",
            ),
            lockedLines,
        )
    }

    @Test
    fun testIncomingMessageFlowPassesShowPreviewFalseToNotificationHelper() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatId = 7001L
        val chatMap =
            mutableMapOf(
                chatId to ChatModel(chatId, "Secret Friend", "", "", 0, ChatType.DIRECT, "SF"),
            )
        val flow =
            IncomingMessageFlow(
                context = context,
                replacedMessageIds = BoundedCache(16),
                messages = MutableStateFlow(emptyMap()),
                chatMap = chatMap,
                chatNotificationSettingsCache = BoundedCache(16),
                openChatId = { 0L },
                backgroundPushEnabled = { true },
                tdClient = { null },
                clearChatActionForSender = { _, _ -> },
                toMessageModel = { msg ->
                    MessageModel(
                        id = msg.id,
                        chatId = msg.chatId,
                        senderName = "Secret Friend",
                        text = "Sensitive text",
                        time = "12:00",
                        isOutbound = false,
                    )
                },
                appendMessage = { _, _ -> },
                isChatMuted = { false },
                isChatSoundMuted = { false },
                getChatSoundUri = { null },
                isNotificationSettingsMuted = { _, _ -> false },
                persistChatMuted = { _, _ -> },
                shouldShowChatPreview = { false },
                isNotificationSettingsShowPreview = { _, _ -> false },
            )

        val tdMsg =
            TdApi.Message().apply {
                id = 99L
                this.chatId = chatId
                isOutgoing = false
                date = 1_700_000_000
                senderId = TdApi.MessageSenderUser(123L)
            }
        flow.handleIncomingMessage(tdMsg)

        val posted = shadowOf(nm).getNotification(chatId.hashCode())
        assertNotNull(posted)
        assertEquals(NotificationHelper.REDACTED_MESSAGE_TEXT, posted!!.extras.getString(Notification.EXTRA_TEXT))
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted)
        assertNotNull(style)
        assertEquals(listOf(NotificationHelper.REDACTED_MESSAGE_TEXT), style!!.messages.map { it.text.toString() })
    }

    @Test
    fun testGroupSummaryIncludesMarkAllReadActionWhenUnlockedAndOmitsWhenLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.showIncomingMessageNotification(context, 8001L, "Alice", "Alice", "Hello")
        NotificationHelper.showIncomingMessageNotification(context, 8002L, "Bob", "Bob", "Hi")

        val unlockedSummary = shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID)!!
        assertEquals(1, unlockedSummary.actions.size)
        assertEquals("Mark all read", unlockedSummary.actions[0].title.toString())
        val markAllPi = shadowOf(unlockedSummary.actions[0].actionIntent)
        assertTrue((markAllPi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(NotificationActionReceiver.ACTION_MARK_ALL_READ, markAllPi.savedIntent.action)

        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        NotificationHelper.showIncomingMessageNotification(context, 8002L, "Bob", "Bob", "Locked update")
        val lockedSummary = shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID)!!
        assertTrue(lockedSummary.actions == null || lockedSummary.actions.isEmpty())
    }

    @Test
    fun testCancelAllMessageNotificationsCancelsBufferedChatsAndSummary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatA = 8101L
        val chatB = 8102L

        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Msg A")
        NotificationHelper.showIncomingMessageNotification(context, chatB, "Bob", "Bob", "Msg B")
        NotificationHelper.cancelAllMessageNotifications(context)

        assertNull(shadowOf(nm).getNotification(chatA.hashCode()))
        assertNull(shadowOf(nm).getNotification(chatB.hashCode()))
        assertNull(shadowOf(nm).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))
        assertTrue(NotificationHelper.messageBuffer.activeChatIds().isEmpty())
    }

    @Test
    fun testMissedCallNotificationActionsAndSingleCancel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        NotificationHelper.showMissedCallNotification(context, callId = 51, callerName = "Alex", callerUserId = 901L)
        NotificationHelper.showMissedCallNotification(context, callId = 52, callerName = "Unknown", callerUserId = 0L)

        val posted = shadowOf(nm).getNotification(950051)!!
        assertEquals(2, posted.actions.size)
        assertEquals("Call back", posted.actions[0].title.toString())
        val callBackPi = shadowOf(posted.actions[0].actionIntent)
        assertTrue((callBackPi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(NotificationActionReceiver.ACTION_CALL_BACK, callBackPi.savedIntent.action)
        assertEquals(51, callBackPi.savedIntent.getIntExtra(NotificationActionReceiver.EXTRA_CALL_ID, 0))
        assertEquals(901L, callBackPi.savedIntent.getLongExtra(NotificationActionReceiver.EXTRA_USER_ID, 0L))

        assertEquals("Message", posted.actions[1].title.toString())
        val messagePi = shadowOf(posted.actions[1].actionIntent)
        assertTrue((messagePi.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(MainActivity::class.java.name, messagePi.savedIntent.component?.className)
        assertEquals(901L, messagePi.savedIntent.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L))

        val noUserNotif = shadowOf(nm).getNotification(950052)!!
        assertTrue(noUserNotif.actions == null || noUserNotif.actions.isEmpty())

        NotificationHelper.cancelMissedCallNotification(context, callId = 51)
        assertNull(shadowOf(nm).getNotification(950051))
        assertNotNull(shadowOf(nm).getNotification(950052))

        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        NotificationHelper.showMissedCallNotification(context, callId = 53, callerName = "Alex", callerUserId = 902L)
        val lockedNotif = shadowOf(nm).getNotification(950053)!!
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, lockedNotif.visibility)
        assertTrue(lockedNotif.actions == null || lockedNotif.actions.isEmpty())
    }

    @Test
    fun testCustomSoundChannelIsCreatedOncePerChatAndSoundUri() {
        verifyCustomSoundChannelCaching()
    }

    @Test
    fun testSharedWakeLockReusesSingleInstanceAndPreservesLongerCallHold() {
        verifySharedWakeLockReuseAndCallHoldPreservation()
    }
}

private fun verifyCustomSoundChannelCaching() {
    val mockNm = mock(NotificationManager::class.java)
    val wrappedContext = contextWithService(Context.NOTIFICATION_SERVICE, mockNm)
    val soundA = "content://settings/system/notification_sound_a"
    val soundB = "content://settings/system/notification_sound_b"

    repeat(3) { i ->
        NotificationHelper.showIncomingMessageNotification(
            wrappedContext,
            9101L,
            "Alice",
            "Alice",
            "Msg $i",
            customSoundUri = soundA,
        )
    }
    verify(mockNm, times(1)).createNotificationChannel(any(NotificationChannel::class.java))

    repeat(2) { i ->
        NotificationHelper.showIncomingMessageNotification(
            wrappedContext,
            9101L,
            "Alice",
            "Alice",
            "Updated $i",
            customSoundUri = soundB,
        )
    }
    verify(mockNm, times(2)).createNotificationChannel(any(NotificationChannel::class.java))
}

private fun verifySharedWakeLockReuseAndCallHoldPreservation() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    NotificationHelper.showIncomingCallNotification(context, callId = 71, callerName = "Alice")
    val firstWakeLock = ShadowPowerManager.getLatestWakeLock()
    assertNotNull(firstWakeLock)
    val shadowWl = shadowOf(firstWakeLock)
    assertFalse(shadowWl.isReferenceCounted)
    assertEquals(1, shadowWl.timesHeld)
    assertTrue(firstWakeLock.isHeld)

    // Burst of messages and missed call within the 10000 ms window must reuse the WakeLock and not shorten hold
    ShadowSystemClock.advanceBy(Duration.ofMillis(1000L))
    NotificationHelper.showIncomingMessageNotification(context, 9201L, "Bob", "Bob", "Hey 1")
    NotificationHelper.showIncomingMessageNotification(context, 9201L, "Bob", "Bob", "Hey 2")
    NotificationHelper.showMissedCallNotification(context, callId = 72, callerName = "Charlie")
    assertSame(firstWakeLock, ShadowPowerManager.getLatestWakeLock())
    assertEquals(1, shadowWl.timesHeld)

    // Advance past 1000 + 3000 ms; the 10000 ms call hold is still active and was not shortened
    ShadowSystemClock.advanceBy(Duration.ofMillis(4000L))
    assertTrue(firstWakeLock.isHeld)

    // Advance near the end of the 10000 ms window (8500 ms total) so a 3000 ms message extends the deadline
    ShadowSystemClock.advanceBy(Duration.ofMillis(3500L))
    NotificationHelper.showIncomingMessageNotification(context, 9201L, "Bob", "Bob", "Hey 3")
    assertSame(firstWakeLock, ShadowPowerManager.getLatestWakeLock())
    assertEquals(2, shadowWl.timesHeld)
}

private fun contextWithService(
    serviceName: String,
    service: Any,
): Context {
    val baseContext = ApplicationProvider.getApplicationContext<Context>()
    return object : ContextWrapper(baseContext) {
        override fun getApplicationContext(): Context = this

        override fun getSystemService(name: String): Any? = if (name == serviceName) service else super.getSystemService(name)
    }
}

package com.teleflip.app.notifications

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.security.PasscodeManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class NotificationActionReceiverTest {
    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager
    private lateinit var fakeDispatcher: FakeNotificationActionDispatcher
    private lateinit var receiver: NotificationActionReceiver

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        NotificationHelper.resetChannelsCreatedForTests()
        NotificationHelper.clearMessageBufferForTests()
        PasscodeManager.disablePasscode(context)

        fakeDispatcher = FakeNotificationActionDispatcher()
        NotificationActionReceiver.backgroundExecutor = Executor { runnable -> runnable.run() }
        NotificationActionReceiver.dispatcherProvider = { fakeDispatcher }
        receiver = NotificationActionReceiver()
    }

    @After
    fun tearDown() {
        NotificationActionReceiver.resetForTests()
        NotificationHelper.clearMessageBufferForTests()
        PasscodeManager.disablePasscode(context)
    }

    @Test
    fun testReplyActionSendsMessageAndUpdatesShadeWithoutLaunchingMainActivity() {
        val chatId = 5001L
        NotificationHelper.showIncomingMessageNotification(
            context = context,
            notification =
                IncomingMessageNotification(
                    chatId = chatId,
                    chatTitle = "Alice",
                    senderKey = "user:10",
                    senderName = "Alice",
                    messageText = "Are you free?",
                    timestampMs = 1_000L,
                ),
        )

        val replyIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_REPLY
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
                putExtra(NotificationActionReceiver.EXTRA_CHAT_TITLE, "Alice")
            }
        val remoteInput = RemoteInput.Builder(NotificationHelper.KEY_TEXT_REPLY).build()
        val inputBundle = Bundle().apply { putCharSequence(NotificationHelper.KEY_TEXT_REPLY, "Yes, on my way!") }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, inputBundle)

        receiver.onReceive(context, replyIntent)

        assertEquals(listOf(chatId to "Yes, on my way!"), fakeDispatcher.sentMessages)
        assertNull(shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity)

        val posted = shadowOf(notificationManager).getNotification(chatId.hashCode())
        assertNotNull(posted)
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(posted!!)
        assertNotNull(style)
        assertEquals(listOf("Are you free?", "Yes, on my way!"), style!!.messages.map { it.text.toString() })
    }

    @Test
    fun testMarkAsReadActionMarksChatReadClearsBufferAndCancelsNotification() {
        val chatId = 5002L
        NotificationHelper.showIncomingMessageNotification(
            context = context,
            notification =
                IncomingMessageNotification(
                    chatId = chatId,
                    chatTitle = "Bob",
                    senderKey = "user:20",
                    senderName = "Bob",
                    messageText = "Ping",
                    timestampMs = 2_000L,
                ),
        )
        assertNotNull(shadowOf(notificationManager).getNotification(chatId.hashCode()))

        val markReadIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MARK_READ
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            }

        receiver.onReceive(context, markReadIntent)

        assertEquals(listOf(chatId), fakeDispatcher.markedReadChats)
        assertTrue(NotificationHelper.messageBuffer.getMessages(chatId).isEmpty())
        assertNull(shadowOf(notificationManager).getNotification(chatId.hashCode()))
    }

    @Test
    fun testDismissMessageActionClearsBufferAndCancelsSummaryWhenFewerThanTwoChatsRemain() {
        NotificationHelper.showIncomingMessageNotification(context, 6001L, "Alice", "Alice", "Hello")
        NotificationHelper.showIncomingMessageNotification(context, 6002L, "Bob", "Bob", "Hi")
        assertNotNull(shadowOf(notificationManager).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))

        val dismissIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_DISMISS_MESSAGE
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, 6001L)
            }

        receiver.onReceive(context, dismissIntent)

        assertTrue(NotificationHelper.messageBuffer.getMessages(6001L).isEmpty())
        assertEquals(1, NotificationHelper.messageBuffer.activeChatCount())
        assertNull(shadowOf(notificationManager).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))
    }

    @Test
    fun testReplyAndMarkReadAreBlockedWhenPasscodeLocked() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        val chatId = 7001L
        val replyIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_REPLY
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
                putExtra(NotificationActionReceiver.EXTRA_CHAT_TITLE, "Alice")
            }
        val remoteInput = RemoteInput.Builder(NotificationHelper.KEY_TEXT_REPLY).build()
        val inputBundle = Bundle().apply { putCharSequence(NotificationHelper.KEY_TEXT_REPLY, "Secret reply") }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), replyIntent, inputBundle)

        receiver.onReceive(context, replyIntent)

        val markReadIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MARK_READ
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
            }
        receiver.onReceive(context, markReadIntent)

        assertTrue(fakeDispatcher.sentMessages.isEmpty())
        assertTrue(fakeDispatcher.markedReadChats.isEmpty())
    }

    @Test
    fun testAcceptCallActionAcceptsCallCancelsNotificationAndOpensMainActivity() {
        val callId = 77
        NotificationHelper.showIncomingCallNotification(context, callId, "Alice")
        assertNotNull(shadowOf(notificationManager).getNotification(900000 + callId))

        val acceptIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_ACCEPT_CALL
                putExtra(NotificationActionReceiver.EXTRA_CALL_ID, callId)
            }

        receiver.onReceive(context, acceptIntent)

        assertEquals(listOf(callId), fakeDispatcher.acceptedCalls)
        assertNull(shadowOf(notificationManager).getNotification(900000 + callId))
        val started = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
        assertNotNull(started)
        assertEquals(MainActivity::class.java.name, started.component?.className)
    }

    @Test
    fun testDeclineCallActionDiscardsCallAndCancelsNotification() {
        val callId = 88
        NotificationHelper.showIncomingCallNotification(context, callId, "Bob")
        assertNotNull(shadowOf(notificationManager).getNotification(900000 + callId))

        val declineIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_DECLINE_CALL
                putExtra(NotificationActionReceiver.EXTRA_CALL_ID, callId)
            }

        receiver.onReceive(context, declineIntent)

        assertEquals(listOf(callId), fakeDispatcher.discardedCalls)
        assertNull(shadowOf(notificationManager).getNotification(900000 + callId))
    }

    @Test
    fun testReceiverIsRegisteredNonExportedInManifest() {
        val component = ComponentName(context, NotificationActionReceiver::class.java)
        val info = context.packageManager.getReceiverInfo(component, 0)
        assertNotNull(info)
        assertFalse(info.exported)
    }

    @Test
    fun testMuteChatActionMutesChatForOneHourAndCancelsNotification() {
        val chatId = 5003L
        NotificationHelper.showIncomingMessageNotification(context, chatId, "Noisy Group", "Maya", "Ping")
        assertNotNull(shadowOf(notificationManager).getNotification(chatId.hashCode()))

        val muteIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MUTE_CHAT
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, chatId)
                putExtra(
                    NotificationActionReceiver.EXTRA_MUTE_DURATION_SECONDS,
                    NotificationHelper.QUICK_MUTE_DURATION_SECONDS,
                )
            }

        receiver.onReceive(context, muteIntent)

        assertEquals(listOf(chatId to 3600), fakeDispatcher.mutedChats)
        assertTrue(NotificationHelper.messageBuffer.getMessages(chatId).isEmpty())
        assertNull(shadowOf(notificationManager).getNotification(chatId.hashCode()))
    }

    @Test
    fun testMarkAllReadActionMarksAllBufferedChatsReadAndCancelsAllNotifications() {
        val chatA = 6101L
        val chatB = 6102L
        NotificationHelper.showIncomingMessageNotification(context, chatA, "Alice", "Alice", "Hello")
        NotificationHelper.showIncomingMessageNotification(context, chatB, "Bob", "Bob", "Hi")
        assertNotNull(shadowOf(notificationManager).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))

        val markAllIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MARK_ALL_READ
            }

        receiver.onReceive(context, markAllIntent)

        assertEquals(setOf(chatA, chatB), fakeDispatcher.markedReadChats.toSet())
        assertTrue(NotificationHelper.messageBuffer.activeChatIds().isEmpty())
        assertNull(shadowOf(notificationManager).getNotification(chatA.hashCode()))
        assertNull(shadowOf(notificationManager).getNotification(chatB.hashCode()))
        assertNull(shadowOf(notificationManager).getNotification(NotificationHelper.SUMMARY_NOTIFICATION_ID))
    }

    @Test
    fun testCallBackActionInitiatesCallCancelsMissedCallNotificationAndOpensMainActivity() {
        val callId = 91
        val callerUserId = 808L
        NotificationHelper.showMissedCallNotification(
            context = context,
            callId = callId,
            callerName = "Alex",
            isVideo = false,
            callerUserId = callerUserId,
        )
        assertNotNull(shadowOf(notificationManager).getNotification(950091))

        val callBackIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_CALL_BACK
                putExtra(NotificationActionReceiver.EXTRA_CALL_ID, callId)
                putExtra(NotificationActionReceiver.EXTRA_USER_ID, callerUserId)
            }

        receiver.onReceive(context, callBackIntent)

        assertEquals(listOf(callerUserId), fakeDispatcher.initiatedCalls)
        assertNull(shadowOf(notificationManager).getNotification(950091))
        val started = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
        assertNotNull(started)
        assertEquals(MainActivity::class.java.name, started.component?.className)
    }

    @Test
    fun testMuteMarkAllReadAndCallBackAreBlockedWhenPasscodeLocked() {
        NotificationHelper.showIncomingMessageNotification(context, 7101L, "Alice", "Alice", "Hey")
        NotificationHelper.showIncomingMessageNotification(context, 7102L, "Bob", "Bob", "Yo")
        NotificationHelper.showMissedCallNotification(context, callId = 92, callerName = "Alex", callerUserId = 809L)

        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        val muteIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MUTE_CHAT
                putExtra(NotificationActionReceiver.EXTRA_CHAT_ID, 7101L)
                putExtra(NotificationActionReceiver.EXTRA_MUTE_DURATION_SECONDS, 3600)
            }
        receiver.onReceive(context, muteIntent)

        val markAllIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MARK_ALL_READ
            }
        receiver.onReceive(context, markAllIntent)

        val callBackIntent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_CALL_BACK
                putExtra(NotificationActionReceiver.EXTRA_CALL_ID, 92)
                putExtra(NotificationActionReceiver.EXTRA_USER_ID, 809L)
            }
        receiver.onReceive(context, callBackIntent)

        assertTrue(fakeDispatcher.mutedChats.isEmpty())
        assertTrue(fakeDispatcher.markedReadChats.isEmpty())
        assertTrue(fakeDispatcher.initiatedCalls.isEmpty())
        assertNull(shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity)
        assertNotNull(shadowOf(notificationManager).getNotification(7101L.hashCode()))
        assertNotNull(shadowOf(notificationManager).getNotification(950092))
    }

    private class FakeNotificationActionDispatcher : NotificationActionDispatcher {
        val sentMessages = mutableListOf<Pair<Long, String>>()
        val markedReadChats = mutableListOf<Long>()
        val mutedChats = mutableListOf<Pair<Long, Int>>()
        val acceptedCalls = mutableListOf<Int>()
        val discardedCalls = mutableListOf<Int>()
        val initiatedCalls = mutableListOf<Long>()

        override fun sendMessage(
            chatId: Long,
            text: String,
        ) {
            sentMessages.add(chatId to text)
        }

        override fun markChatAsRead(chatId: Long) {
            markedReadChats.add(chatId)
        }

        override fun muteChat(
            chatId: Long,
            muteForSeconds: Int,
        ) {
            mutedChats.add(chatId to muteForSeconds)
        }

        override fun acceptCall(callId: Int) {
            acceptedCalls.add(callId)
        }

        override fun discardCall(callId: Int) {
            discardedCalls.add(callId)
        }

        override fun initiateTelegramCall(userId: Long) {
            initiatedCalls.add(userId)
        }
    }
}

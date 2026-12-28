package com.teleflip.app.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.BadgeCounterPrefs
import com.teleflip.app.telegram.InAppNotificationPrefs
import com.teleflip.app.telegram.IncomingMessageFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NotificationPolicyAndInAppTest {
    @Before
    fun setUp() {
        NotificationHelper.resetChannelsCreatedForTests()
        NotificationHelper.resetCustomChannelsAndWakeLockForTests()
        NotificationHelper.clearMessageBufferForTests()
    }

    @After
    fun tearDown() {
        NotificationHelper.resetCustomChannelsAndWakeLockForTests()
        NotificationHelper.clearMessageBufferForTests()
    }

    @Test
    fun testBadgePolicy_respectsShowBadgeIncludeMutedAndCountMode() {
        val chats =
            listOf(
                ChatModel(1L, "Alice", "", "", unreadCount = 3, chatType = ChatType.DIRECT, avatarLetters = "A", isMuted = false),
                ChatModel(2L, "Group", "", "", unreadCount = 5, chatType = ChatType.GROUP, avatarLetters = "G", isMuted = true),
                ChatModel(3L, "Bob", "", "", unreadCount = 2, chatType = ChatType.DIRECT, avatarLetters = "B", isMuted = false),
            )

        assertEquals(0, NotificationBadgePolicy.computeBadgeCount(chats, showBadge = false, includeMutedChats = true, countUnreadMessages = true))
        assertEquals(10, NotificationBadgePolicy.computeBadgeCount(chats, showBadge = true, includeMutedChats = true, countUnreadMessages = true))
        assertEquals(5, NotificationBadgePolicy.computeBadgeCount(chats, showBadge = true, includeMutedChats = false, countUnreadMessages = true))
        assertEquals(3, NotificationBadgePolicy.computeBadgeCount(chats, showBadge = true, includeMutedChats = true, countUnreadMessages = false))
        assertEquals(2, NotificationBadgePolicy.computeBadgeCount(chats, showBadge = true, includeMutedChats = false, countUnreadMessages = false))
    }

    @Test
    fun testIncomingMessageFlow_inAppControlsSilenceForegroundWithoutAffectingBackground() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatMap =
            mutableMapOf(
                501L to ChatModel(501L, "Alice", "", "", unreadCount = 4, chatType = ChatType.DIRECT, avatarLetters = "A", isMuted = false),
                502L to ChatModel(502L, "Muted", "", "", unreadCount = 9, chatType = ChatType.GROUP, avatarLetters = "M", isMuted = true),
            )
        var inForeground = true
        val inAppPrefs = InAppNotificationPrefs(soundsEnabled = false, vibrateEnabled = false, previewEnabled = false)
        val badgePrefs = BadgeCounterPrefs(showBadge = true, includeMutedChats = false, countUnreadMessages = true)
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
                        senderName = "Alice",
                        text = "Secret message",
                        time = "10:00",
                        isOutbound = false,
                    )
                },
                appendMessage = { _, _ -> },
                isChatMuted = { false },
                isChatSoundMuted = { false },
                getChatSoundUri = { "content://media/external/audio/media/501" },
                isNotificationSettingsMuted = { _, _ -> false },
                persistChatMuted = { _, _ -> },
                shouldShowChatPreview = { true },
                isAppInForeground = { inForeground },
                resolveEffectiveSoundMuted = { _, _ -> false },
                resolveEffectiveSoundUri = { _, _ -> "content://media/external/audio/media/501" },
                resolveEffectiveVibrateEnabled = { _, _ -> true },
                getBadgeCounterPrefs = { badgePrefs },
                getInAppNotificationPrefs = { inAppPrefs },
                computeUnreadBadgeCount = {
                    NotificationBadgePolicy.computeBadgeCount(
                        chatMap.values,
                        badgePrefs.showBadge,
                        badgePrefs.includeMutedChats,
                        badgePrefs.countUnreadMessages,
                    )
                },
            )

        // 1. Foreground: In-App sounds=false, vibrate=false, preview=false must silence & redact
        val fgMsg =
            TdApi.Message().apply {
                id = 1L
                chatId = 501L
                isOutgoing = false
                date = 1_700_000_000
                senderId = TdApi.MessageSenderUser(10L)
            }
        flow.handleIncomingMessage(fgMsg)
        val fgNotif = shadowOf(nm).getNotification(501L.hashCode())
        assertNotNull(fgNotif)
        val fgChannel = nm.getNotificationChannel(fgNotif!!.channelId)
        assertNotNull(fgChannel)
        assertEquals(null, fgChannel.sound)
        assertFalse(fgChannel.shouldVibrate())
        assertEquals(NotificationHelper.REDACTED_MESSAGE_TEXT, fgNotif.extras.getString(NotificationCompat.EXTRA_TEXT))
        assertEquals(4, fgNotif.number)

        // 2. Background (flip phone closed): In-App toggles must NOT silence background alert
        inForeground = false
        val bgMsg =
            TdApi.Message().apply {
                id = 2L
                chatId = 501L
                isOutgoing = false
                date = 1_700_000_005
                senderId = TdApi.MessageSenderUser(10L)
            }
        flow.handleIncomingMessage(bgMsg)
        val bgNotif = shadowOf(nm).getNotification(501L.hashCode())
        assertNotNull(bgNotif)
        val bgChannel = nm.getNotificationChannel(bgNotif!!.channelId)
        assertNotNull(bgChannel)
        assertEquals("content://media/external/audio/media/501", bgChannel.sound.toString())
        assertTrue(bgChannel.shouldVibrate())
        assertEquals("Secret message", bgNotif.extras.getString(NotificationCompat.EXTRA_TEXT))
    }

    @Test
    fun testVersionedChannelRotatesAndDeletesSupersededChannelOnToneAndFlagChange() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chatId = 4150L
        val toneA = "content://media/external/audio/media/10"
        val toneB = "content://media/external/audio/media/20"

        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Family",
                senderKey = "u:1",
                senderName = "Mom",
                messageText = "Msg 1",
                customSoundUri = toneA,
                vibrateEnabled = true,
                showBadge = true,
            ),
        )
        val channelIdA = shadowOf(nm).getNotification(chatId.hashCode())!!.channelId
        assertNotNull(nm.getNotificationChannel(channelIdA))
        assertEquals(toneA, nm.getNotificationChannel(channelIdA).sound.toString())
        assertTrue(nm.getNotificationChannel(channelIdA).shouldVibrate())
        assertTrue(nm.getNotificationChannel(channelIdA).canShowBadge())

        // Switch from Tone A to Tone B with vibration OFF and badge OFF
        NotificationHelper.showIncomingMessageNotification(
            context,
            IncomingMessageNotification(
                chatId = chatId,
                chatTitle = "Family",
                senderKey = "u:1",
                senderName = "Mom",
                messageText = "Msg 2",
                customSoundUri = toneB,
                vibrateEnabled = false,
                showBadge = false,
                badgeCount = 0,
            ),
        )
        val channelIdB = shadowOf(nm).getNotification(chatId.hashCode())!!.channelId
        assertTrue("Expected new versioned channel ID on tone change", channelIdA != channelIdB)
        assertEquals(null, nm.getNotificationChannel(channelIdA))
        val channelB = nm.getNotificationChannel(channelIdB)
        assertNotNull(channelB)
        assertEquals(toneB, channelB.sound.toString())
        assertFalse(channelB.shouldVibrate())
        assertFalse(channelB.canShowBadge())

        // Reset All Notifications cleanup deletes custom versioned channels while preserving standard channels
        NotificationHelper.deleteAllCustomChannels(context)
        assertEquals(null, nm.getNotificationChannel(channelIdB))
        assertNotNull(nm.getNotificationChannel(NotificationHelper.CHANNEL_MESSAGES))
    }
}

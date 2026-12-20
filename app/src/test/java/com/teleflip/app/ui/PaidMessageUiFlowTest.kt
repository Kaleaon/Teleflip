package com.teleflip.app.ui

import android.app.Application
import android.content.ComponentCallbacks2
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class PaidMessageUiFlowTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
    private var sendMessageResponse: TdApi.Object = TdApi.Message()
    private var refreshedUserStarPrice: Long = 50L
    private val botChatId = 5314653481L

    private val paidChat =
        ChatModel(
            id = 5001L,
            title = "Creator Alice",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            avatarLetters = "CA",
            chatType = ChatType.DIRECT,
            paidMessageStarCount = 50L,
        )

    private val freeChat =
        ChatModel(
            id = 5002L,
            title = "Free Bob",
            lastMessage = "Hi",
            time = "10:01",
            unreadCount = 0,
            avatarLetters = "FB",
            chatType = ChatType.DIRECT,
            paidMessageStarCount = 0L,
        )

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        ShadowToast.reset()
        ShadowDialog.reset()
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        telegramManager = activity.telegramManager
        telegramManager.setAuthStateForTesting(AuthState.Ready)

        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            requests.add(req)
            handler?.onResult(respondTo(req))
            null
        }.`when`(mockClient).send(any(), any())
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        TelegramManager.resetInstanceForTesting()
    }

    private fun respondTo(req: TdApi.Function<*>): TdApi.Object =
        when (req) {
            is TdApi.SendMessage -> sendMessageResponse
            is TdApi.GetUserFullInfo -> {
                val info = TdApi.UserFullInfo()
                info.outgoingPaidMessageStarCount = if (req.userId == freeChat.id) 0L else refreshedUserStarPrice
                info
            }
            is TdApi.SearchPublicChat -> {
                TdApi.Chat().apply {
                    id = botChatId
                    title = "Premium Bot"
                    type = TdApi.ChatTypePrivate(botChatId)
                }
            }
            is TdApi.GetChat -> {
                TdApi.Chat().apply {
                    id = req.chatId
                    title = if (req.chatId == botChatId) "Premium Bot" else "Chat"
                    type = TdApi.ChatTypePrivate(req.chatId)
                }
            }
            is TdApi.GetChatHistory -> TdApi.Messages(0, emptyArray())
            else -> TdApi.Ok()
        }

    private fun awaitCondition(
        timeoutMs: Long = 2_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (condition()) return
            Thread.sleep(10)
        }
        ShadowLooper.idleMainLooper()
    }

    private fun openChat(chat: ChatModel) {
        if (chat.paidMessageStarCount > 0L) {
            telegramManager.updateOutgoingPaidMessageStarCount(chat.id, chat.paidMessageStarCount)
        }
        val priorUserInfoCount = requests.count { it is TdApi.GetUserFullInfo }
        activity.openConversation(chat)
        awaitCondition { requests.count { it is TdApi.GetUserFullInfo } > priorUserInfoCount }
    }

    @Test
    fun paidChatShowsBannerAndPricedSendButtonWithoutStealingFocus() {
        openChat(paidChat)

        val banner = activity.findViewById<View>(R.id.layout_paid_message_banner)
        val bannerText = activity.findViewById<TextView>(R.id.tv_paid_message_banner_text)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)
        val compose = activity.findViewById<EditText>(R.id.et_message_input)

        assertEquals(View.VISIBLE, banner.visibility)
        assertFalse(banner.isFocusable)
        assertEquals("⭐ Paid chat: 50 Stars per message", bannerText.text.toString())
        assertEquals("Send ⭐ 50", sendButton.text.toString())
        assertTrue(compose.hasFocus())
    }

    @Test
    fun freeChatHidesBannerAndSendsWithoutConfirmationDialog() {
        openChat(freeChat)

        val banner = activity.findViewById<View>(R.id.layout_paid_message_banner)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)
        val compose = activity.findViewById<EditText>(R.id.et_message_input)

        assertEquals(View.GONE, banner.visibility)
        assertEquals("Send", sendButton.text.toString())

        compose.setText("Hello free chat")
        sendButton.performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(ShadowDialog.getShownDialogs().isEmpty())
        val sent = requests.filterIsInstance<TdApi.SendMessage>().last()
        assertEquals(0L, sent.options.paidMessageStarCount)
    }

    @Test
    fun paidSendCancelPreservesDraftAndConfirmDispatchesWithStarCount() {
        openChat(paidChat)
        val compose = activity.findViewById<EditText>(R.id.et_message_input)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)

        compose.setText("Important note")
        sendButton.performClick()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(confirmDialog)
        val title = confirmDialog!!.findViewById<TextView>(R.id.tv_prompt_title).text.toString()
        val msg = confirmDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertEquals("Confirm Paid Message", title)
        assertTrue(msg.contains("Creator Alice"))
        assertTrue(msg.contains("50 Telegram Stars"))

        // Cancel preserves draft and does not call TDLib SendMessage
        confirmDialog.findViewById<Button>(R.id.btn_prompt_negative).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("Important note", compose.text.toString())
        assertTrue(requests.filterIsInstance<TdApi.SendMessage>().isEmpty())

        // Retry and confirm dispatches with paidMessageStarCount = 50
        sendButton.performClick()
        ShadowLooper.idleMainLooper()
        val confirmDialog2 = ShadowDialog.getLatestDialog() as PromptDialog
        confirmDialog2.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val sent = requests.filterIsInstance<TdApi.SendMessage>().single()
        assertEquals(50L, sent.options.paidMessageStarCount)
    }

    @Test
    fun editMessageInPaidChatBypassesPaidConfirmation() {
        openChat(paidChat)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)
        val existingMsg =
            MessageModel(
                id = 9001L,
                chatId = paidChat.id,
                senderName = "Me",
                text = "Old text",
                time = "10:00",
                isOutbound = true,
                status = MessageStatus.SENT,
            )

        activity.startEditingMessage(existingMsg)
        ShadowLooper.idleMainLooper()

        assertEquals("Send", sendButton.text.toString())

        val compose = activity.findViewById<EditText>(R.id.et_message_input)
        compose.setText("Updated text")
        sendButton.performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(ShadowDialog.getShownDialogs().isEmpty())
        assertTrue(requests.any { it is TdApi.EditMessageText })
    }

    @Test
    fun allowPaymentRequiredRefreshesPriceAndReconfirmsWithoutAutoSending() {
        refreshedUserStarPrice = 50L
        sendMessageResponse = TdApi.Error(400, "ALLOW_PAYMENT_REQUIRED_75")
        openChat(paidChat)
        // Recipient raises their Star price to 75 while chat is open
        refreshedUserStarPrice = 75L

        val compose = activity.findViewById<EditText>(R.id.et_message_input)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)

        compose.setText("Price changed test")
        sendButton.performClick()
        ShadowLooper.idleMainLooper()

        // Confirm initial 50-Star send
        val initialDialog = ShadowDialog.getLatestDialog() as PromptDialog
        initialDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        awaitCondition {
            val latest = ShadowDialog.getLatestDialog()
            latest is PromptDialog && latest !== initialDialog
        }

        // Should have sent once with 50, NOT auto-retried with 75
        assertEquals(1, requests.filterIsInstance<TdApi.SendMessage>().size)
        assertEquals(50L, requests.filterIsInstance<TdApi.SendMessage>().single().options.paidMessageStarCount)
        assertEquals("Price changed test", compose.text.toString())
        assertEquals("Send ⭐ 75", sendButton.text.toString())

        // Re-confirm dialog should now be shown with 75 Stars
        val updatedDialog = ShadowDialog.getLatestDialog() as PromptDialog
        val updatedTitle = updatedDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString()
        val updatedMsg = updatedDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertEquals("Updated Star Price", updatedTitle)
        assertTrue(updatedMsg.contains("75 Telegram Stars"))

        // Confirming updated price sends with 75 Stars
        sendMessageResponse = TdApi.Message()
        updatedDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val sendCalls = requests.filterIsInstance<TdApi.SendMessage>()
        assertEquals(2, sendCalls.size)
        assertEquals(75L, sendCalls[1].options.paidMessageStarCount)
    }

    @Test
    fun insufficientStarsRestoresDraftAndTriggersTopUpRecovery() {
        sendMessageResponse = TdApi.Error(400, "BALANCE_TOO_LOW")
        openChat(paidChat)

        val compose = activity.findViewById<EditText>(R.id.et_message_input)
        val sendButton = activity.findViewById<Button>(R.id.btn_send)

        compose.setText("Need more stars")
        sendButton.performClick()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        // Draft restored and Top-Up recovery dialog shown
        assertEquals("Need more stars", compose.text.toString())
        val recoveryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        val title = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString()
        val msg = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertEquals("Insufficient Stars Balance", title)
        assertTrue(msg.contains("Creator Alice"))
        assertTrue(msg.contains("50"))

        // Clicking Top Up opens @PremiumBot
        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(requests.any { it is TdApi.SearchPublicChat && it.username.equals("PremiumBot", ignoreCase = true) })
    }

    @Test
    fun coordinatorBoundsPendingSendsAndClearsOnTrimMemoryAndDestroy() {
        val field = MainActivity::class.java.getDeclaredField("paidMessageSendCoordinatorLazy").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val coordinatorLazy = field.get(activity) as Lazy<PaidMessageSendCoordinator>
        val coordinator = coordinatorLazy.value

        val totalChats = PaidMessageSendCoordinator.MAX_PENDING_SENDS + 4
        for (i in 1..totalChats) {
            val chat = freeChat.copy(id = 8000L + i, title = "Chat $i")
            coordinator.confirmAndSend(chat = chat, messageCount = 1) {}
        }

        assertEquals(PaidMessageSendCoordinator.MAX_PENDING_SENDS, coordinator.pendingSendCountForTesting())
        assertFalse("Oldest pending send must be evicted", coordinator.hasPendingSendForTesting(8001L))
        assertTrue("Newest pending send must be retained", coordinator.hasPendingSendForTesting(8000L + totalChats))

        activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(0, coordinator.pendingSendCountForTesting())

        val destroyController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val destroyActivity = destroyController.get()

        @Suppress("UNCHECKED_CAST")
        val destroyCoordinator = (field.get(destroyActivity) as Lazy<PaidMessageSendCoordinator>).value
        destroyCoordinator.confirmAndSend(chat = freeChat, messageCount = 1) {}
        assertEquals(1, destroyCoordinator.pendingSendCountForTesting())

        destroyController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        assertEquals(0, destroyCoordinator.pendingSendCountForTesting())
    }
}

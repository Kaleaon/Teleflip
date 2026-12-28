package com.teleflip.app

import android.widget.Button
import android.widget.TextView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.PromptDialog
import com.teleflip.app.ui.StatusMessageDispatcher
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MainActivityStarsRecoveryTest {
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client
    private val requests = mutableListOf<TdApi.Function<*>>()
    private var paymentResponse: TdApi.Object = TdApi.Error(400, "BALANCE_TOO_LOW")
    private val sourceChat =
        ChatModel(
            id = 1001L,
            title = "Creator Channel",
            lastMessage = "Locked photo",
            time = "10:00",
            unreadCount = 0,
            avatarLetters = "CC",
            chatType = ChatType.CHANNEL,
        )
    private val lockedMediaMessage =
        MessageModel(
            id = 2002L,
            chatId = 1001L,
            senderName = "Creator Channel",
            text = "",
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = MediaType.PAID_MEDIA,
            isPaidMediaLocked = true,
            starCount = 50L,
        )

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)

        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetPaymentForm ->
                    handler.onResult(TdApi.PaymentForm(999L, TdApi.PaymentFormTypeStars(50L), 0, null))
                is TdApi.SendPaymentForm ->
                    handler.onResult(paymentResponse)
                is TdApi.SearchPublicChat -> {
                    val botChat =
                        TdApi.Chat().apply {
                            id = 5314653481L
                            title = "Premium Bot"
                            type = TdApi.ChatTypePrivate(5314653481L)
                        }
                    handler.onResult(botChat)
                }
                is TdApi.GetMessage ->
                    handler.onResult(TdApi.Error(404, "Not cached yet"))
                else ->
                    handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        activity.activeChat = sourceChat
    }

    private fun invokeShowPaidMediaUnlockConfirmation(msg: MessageModel) {
        val method =
            MainActivity::class.java.getDeclaredMethod("showPaidMediaUnlockConfirmation", MessageModel::class.java)
        method.isAccessible = true
        method.invoke(activity, msg)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun insufficientStarsShowsRecoveryAlertDialogWithRequiredStarsAndDpadFocus() {
        invokeShowPaidMediaUnlockConfirmation(lockedMediaMessage)

        val confirmDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertTrue(confirmDialog.isShowing)
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()

        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)

        val messageView = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message)
        assertNotNull(messageView)
        val messageText = messageView!!.text.toString()
        assertTrue("Dialog must display required Stars count", messageText.contains("50 Stars"))
        assertTrue("Dialog must explain insufficient balance", messageText.contains("balance is too low", ignoreCase = true))

        val topUpBtn = recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive)
        val cancelBtn = recoveryDialog.findViewById<Button>(R.id.btn_prompt_negative)
        assertEquals("Top Up Stars", topUpBtn.text.toString())
        assertEquals("Cancel", cancelBtn.text.toString())
        assertTrue("Top Up button must be focusable for D-pad", topUpBtn.isFocusable)
        assertTrue("Cancel button must be focusable for D-pad", cancelBtn.isFocusable)
        assertEquals(cancelBtn.id, topUpBtn.nextFocusLeftId)
        assertEquals(topUpBtn.id, cancelBtn.nextFocusRightId)
        assertEquals("Top Up Stars", recoveryDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Cancel", recoveryDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
        assertFalse(
            "Should not show BALANCE_TOO_LOW status when showing recovery dialog",
            StatusMessageDispatcher.latestDispatchedMessageForTesting().orEmpty().contains("BALANCE_TOO_LOW"),
        )
    }

    @Test
    fun cancelOnInsufficientStarsDialogDismissesWithoutErrorToastAndKeepsMediaLocked() {
        invokeShowPaidMediaUnlockConfirmation(lockedMediaMessage)
        val confirmDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()

        recoveryDialog.findViewById<Button>(R.id.btn_prompt_negative).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse(recoveryDialog.isShowing)
        assertNull("Canceling should not show error status", StatusMessageDispatcher.latestDispatchedMessageForTesting())
        assertTrue("Media remains locked", lockedMediaMessage.isPaidMediaLocked)
        assertTrue("Should not open PremiumBot when canceled", requests.none { it is TdApi.SearchPublicChat })
    }

    @Test
    fun topUpStarsOpensPremiumBotAndReturningPromptsRetryWithPreservedQuote() {
        invokeShowPaidMediaUnlockConfirmation(lockedMediaMessage)
        val confirmDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val botSearch = requests.filterIsInstance<TdApi.SearchPublicChat>().single()
        assertEquals(TelegramManager.PREMIUM_BOT_USERNAME, botSearch.username)
        assertEquals(5314653481L, activity.activeChat?.id)

        // User tops up Stars and presses Back to return to the paid media chat.
        paymentResponse = TdApi.PaymentResult(true, "")
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertEquals(sourceChat.id, activity.activeChat?.id)
        val retryDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertTrue("Returning from @PremiumBot should show retry dialog", retryDialog.isShowing)
        assertEquals("Pay 50 Stars", retryDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())

        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val paymentRequests = requests.filterIsInstance<TdApi.SendPaymentForm>()
        assertEquals("Retry should send second SendPaymentForm with preserved quote", 2, paymentRequests.size)
        assertEquals(999L, paymentRequests.last().paymentFormId)
        assertTrue(requests.any { it is TdApi.GetMessage })
    }

    @Test
    fun nonBalancePaymentFailureShowsToastInsteadOfRecoveryDialog() {
        paymentResponse = TdApi.Error(500, "INTERNAL_SERVER_ERROR")

        invokeShowPaidMediaUnlockConfirmation(lockedMediaMessage)
        val confirmDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()

        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val latestDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertFalse("Non-balance errors should not open a recovery dialog", latestDialog.isShowing)
        assertEquals("Something went wrong. Please try again.", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }
}

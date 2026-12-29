package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.StarSubscriptionPolicy
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class StarsTopUpRecoveryFlowsTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private val requests = mutableListOf<TdApi.Function<*>>()
    private var nowMs = 10_000L
    private var paymentResponse: TdApi.Object = TdApi.Error(400, "BALANCE_TOO_LOW")
    private var joinedOnServer = false

    private val botChatId = 5314653481L
    private val sourceChat =
        ChatModel(
            id = 1001L,
            title = "ShopBot",
            lastMessage = "Invoice",
            time = "10:00",
            unreadCount = 0,
            avatarLetters = "SB",
            chatType = ChatType.BOT,
        )
    private val invoiceMessage =
        MessageModel(
            id = 2002L,
            chatId = 1001L,
            senderName = "ShopBot",
            text = "Theme Pack",
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = MediaType.INVOICE,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    invoiceTitle = "Theme Pack",
                    invoiceCurrency = "XTR",
                    invoiceTotalAmount = 75L,
                ),
        )

    private val botSubscriptionInvoiceMessage =
        MessageModel(
            id = 2003L,
            chatId = 1001L,
            senderName = "ShopBot",
            text = "VIP Bot Plan",
            time = "10:01",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = MediaType.INVOICE,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    invoiceTitle = "VIP Bot Plan",
                    invoiceCurrency = "XTR",
                    invoiceTotalAmount = 100L,
                ),
        )

    @Before
    fun setUp() {
        ShadowToast.reset()
        ShadowDialog.reset()
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        telegramManager = activity.telegramManager
        telegramManager.setAuthStateForTesting(AuthState.Ready)
        telegramManager.elapsedRealtimeMs = { nowMs }
        telegramManager.subscriptionQuoteClock = { nowMs }

        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            requests.add(request)
            handler?.onResult(respondTo(request))
            null
        }.`when`(mockClient).send(any(), any())
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun respondTo(request: TdApi.Function<*>): TdApi.Object =
        when (request) {
            is TdApi.GetPaymentForm -> paymentFormFor(request)
            is TdApi.SendPaymentForm -> handleSendPaymentForm()
            is TdApi.SearchPublicChat ->
                TdApi.Chat().apply {
                    id = botChatId
                    title = "Premium Bot"
                    type = TdApi.ChatTypePrivate(botChatId)
                }
            is TdApi.CheckChatInviteLink -> inviteLinkInfo()
            is TdApi.GetChat ->
                TdApi.Chat().apply {
                    id = request.chatId
                    title = "VIP Signals"
                    type = TdApi.ChatTypeSupergroup(request.chatId, true)
                }
            else -> respondToAccountQuery(request)
        }

    private fun handleSendPaymentForm(): TdApi.Object {
        if ((paymentResponse as? TdApi.PaymentResult)?.success == true) {
            joinedOnServer = true
        }
        return paymentResponse
    }

    private fun inviteLinkInfo(): TdApi.ChatInviteLinkInfo =
        TdApi.ChatInviteLinkInfo().apply {
            chatId = if (joinedOnServer) 9001L else 0L
            title = "VIP Signals"
            memberCount = 500
            description = "Exclusive updates"
            subscriptionInfo =
                TdApi.ChatInviteLinkSubscriptionInfo(
                    TdApi.StarSubscriptionPricing(2_592_000, 120L),
                    false,
                    888L,
                )
        }

    private fun respondToAccountQuery(request: TdApi.Function<*>): TdApi.Object =
        when (request) {
            is TdApi.GetMe ->
                TdApi.User().apply {
                    id = 42L
                    firstName = "Test"
                    isPremium = false
                }
            is TdApi.GetPremiumState ->
                TdApi.PremiumState(
                    TdApi.FormattedText("Free account", emptyArray()),
                    emptyArray(),
                    emptyArray(),
                    emptyArray(),
                )
            is TdApi.GetStarTransactions -> TdApi.StarTransactions(TdApi.StarAmount(25, 0), emptyArray(), "")
            is TdApi.GetReceivedGifts -> TdApi.ReceivedGifts(0, emptyArray(), false, "")
            is TdApi.GetMessage -> TdApi.Error(404, "Not cached")
            else -> TdApi.Ok()
        }

    private fun paymentFormFor(request: TdApi.GetPaymentForm): TdApi.PaymentForm =
        when (val input = request.inputInvoice) {
            is TdApi.InputInvoiceTelegram ->
                TdApi.PaymentForm(
                    888L,
                    TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(2_592_000, 120L)),
                    0L,
                    null,
                )
            is TdApi.InputInvoiceMessage ->
                if (input.messageId == botSubscriptionInvoiceMessage.id) {
                    TdApi.PaymentForm(
                        778L,
                        TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(2_592_000, 100L)),
                        1001L,
                        TdApi.ProductInfo("VIP Bot Plan", TdApi.FormattedText("Monthly alerts", emptyArray()), null),
                    )
                } else {
                    TdApi.PaymentForm(
                        777L,
                        TdApi.PaymentFormTypeStars(75L),
                        1001L,
                        TdApi.ProductInfo("Theme Pack", TdApi.FormattedText("Retro theme", emptyArray()), null),
                    )
                }
            else ->
                TdApi.PaymentForm(
                    777L,
                    TdApi.PaymentFormTypeStars(75L),
                    1001L,
                    TdApi.ProductInfo("Theme Pack", TdApi.FormattedText("Retro theme", emptyArray()), null),
                )
        }

    private fun featureMenus(): TelegramFeatureMenus {
        val field = MainActivity::class.java.getDeclaredField("featureMenus\$delegate")
        field.isAccessible = true
        val delegate = field.get(activity) as Lazy<*>
        return delegate.value as TelegramFeatureMenus
    }

    private fun reportStatsDialogs(): ReportStatsDialogs {
        val field = MainActivity::class.java.getDeclaredField("reportStatsDialogs\$delegate")
        field.isAccessible = true
        val delegate = field.get(activity) as Lazy<*>
        return delegate.value as ReportStatsDialogs
    }

    @Test
    fun botInvoiceInsufficientStarsRecoversViaPremiumBotAndRetriesPreservedQuote() {
        activity.activeChat = sourceChat
        featureMenus().payments.openInvoice(invoiceMessage)
        ShadowLooper.idleMainLooper()

        val confirmMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirmMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)
        val body = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message)?.text?.toString().orEmpty()
        assertTrue(body.contains("75 Stars"))

        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(botChatId, activity.activeChat?.id)

        paymentResponse = TdApi.PaymentResult(true, "")
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertEquals(sourceChat.id, activity.activeChat?.id)
        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(retryDialog.isShowing)
        assertEquals("Pay 75 Stars", retryDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())

        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val payments = requests.filterIsInstance<TdApi.SendPaymentForm>()
        assertEquals(2, payments.size)
        assertEquals(777L, payments.last().paymentFormId)
    }

    @Test
    fun botInvoiceQuoteExpiredDuringRecoveryRetryRequotesAutomatically() {
        activity.activeChat = sourceChat
        featureMenus().payments.openInvoice(invoiceMessage)
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as PromptDialog)
            .findViewById<Button>(R.id.btn_prompt_positive)
            .performClick()
        ShadowLooper.idleMainLooper()

        nowMs += InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(2, requests.filterIsInstance<TdApi.GetPaymentForm>().size)
        val refreshedConfirm = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(refreshedConfirm)
        assertTrue(refreshedConfirm!!.isShowing)
    }

    @Test
    fun starSubscriptionInsufficientStarsFromChatListRecoversAndOpensChannel() {
        activity.activeChat = null
        featureMenus().openTelegramLink("https://t.me/+paidvip")
        ShadowLooper.idleMainLooper()

        val confirmMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirmMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)
        val body = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message)?.text?.toString().orEmpty()
        assertTrue(body.contains("120 Stars"))

        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(botChatId, activity.activeChat?.id)

        paymentResponse = TdApi.PaymentResult(true, "")
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(retryDialog.isShowing)
        assertTrue(retryDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString().contains("120 Stars"))

        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(2, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
        assertEquals(9001L, activity.activeChat?.id)
    }

    @Test
    fun starSubscriptionQuoteExpiredDuringRecoveryRetryRequotesAutomatically() {
        activity.activeChat = null
        featureMenus().openTelegramLink("https://t.me/+paidvip")
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as PromptDialog)
            .findViewById<Button>(R.id.btn_prompt_positive)
            .performClick()
        ShadowLooper.idleMainLooper()

        nowMs += StarSubscriptionPolicy.QUOTE_EXPIRY_MS + 1L
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(2, requests.filterIsInstance<TdApi.GetPaymentForm>().size)
        val refreshedConfirm = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(refreshedConfirm)
        assertTrue(refreshedConfirm!!.isShowing)
    }

    @Test
    fun premiumStarsMenuShowsTopUpOptionThatOpensPremiumBot() {
        reportStatsDialogs().showPremiumStarsMenu()
        var menuDialog: OptionsMenuDialog? = null
        val deadline = System.currentTimeMillis() + 3_000L
        while (menuDialog == null && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            menuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            if (menuDialog == null) {
                Thread.sleep(20L)
            }
        }
        assertNotNull(menuDialog)
        assertTrue(menuDialog!!.isShowing)

        // Option 1 is "⭐ Top up Stars with @PremiumBot"
        menuDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val botSearch = requests.filterIsInstance<TdApi.SearchPublicChat>().single()
        assertEquals(TelegramManager.PREMIUM_BOT_USERNAME, botSearch.username)
        assertEquals(botChatId, activity.activeChat?.id)
    }

    @Test
    fun botStarSubscriptionInsufficientStarsRecoversViaPremiumBotAndRetriesPreservedQuote() {
        activity.activeChat = sourceChat
        featureMenus().payments.openInvoice(botSubscriptionInvoiceMessage)
        ShadowLooper.idleMainLooper()

        val confirmMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirmMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(recoveryDialog.isShowing)
        val body = recoveryDialog.findViewById<TextView>(R.id.tv_prompt_message)?.text?.toString().orEmpty()
        assertTrue(body.contains("subscribe to VIP Bot Plan"))
        assertTrue(body.contains("100 Stars"))

        recoveryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(botChatId, activity.activeChat?.id)

        paymentResponse = TdApi.PaymentResult(true, "")
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertEquals(sourceChat.id, activity.activeChat?.id)
        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(retryDialog.isShowing)
        val retryMessage = retryDialog.findViewById<TextView>(R.id.tv_prompt_message)?.text?.toString().orEmpty()
        assertTrue(retryMessage.contains("100 Stars / month"))
        assertTrue(retryMessage.contains("subscribe to VIP Bot Plan"))
        assertEquals("Pay 100 Stars / month", retryDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())

        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val payments = requests.filterIsInstance<TdApi.SendPaymentForm>()
        assertEquals(2, payments.size)
        assertEquals(778L, payments.last().paymentFormId)
    }

    @Test
    fun botStarSubscriptionQuoteExpiredDuringRecoveryRetryRequotesAutomatically() {
        activity.activeChat = sourceChat
        featureMenus().payments.openInvoice(botSubscriptionInvoiceMessage)
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        (ShadowDialog.getLatestDialog() as PromptDialog)
            .findViewById<Button>(R.id.btn_prompt_positive)
            .performClick()
        ShadowLooper.idleMainLooper()

        nowMs += InvoicePaymentPolicy.QUOTE_TTL_MS + 1L
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(2, requests.filterIsInstance<TdApi.GetPaymentForm>().size)
        val refreshedConfirm = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(refreshedConfirm)
        assertTrue(refreshedConfirm!!.isShowing)
        val refreshedTitle = refreshedConfirm.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(refreshedTitle.contains("100 Stars / month"))
    }
}

package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class InvoiceUiAndMenusTest {
    private fun themedContext() = ApplicationProvider.getApplicationContext<Application>().apply { setTheme(R.style.Theme_TeleFlip) }

    @Test
    fun messageAdapterRendersInvoiceCardWithPhotoTestPaidAndReceiptBadges() {
        val ctx = themedContext()
        val adapter = MessageAdapter()
        val parent = FrameLayout(ctx)
        val tempPhoto = File.createTempFile("inv_thumb", ".jpg", ctx.cacheDir).apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val unpaidStars =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "ShopBot",
                text =
                    InvoicePaymentPolicy.formatInvoiceText(
                        InvoicePaymentPolicy.InvoiceDisplay(
                            title = "Sticker Pack",
                            description = "Animated pack",
                            currency = "XTR",
                            totalAmount = 50L,
                            isTest = true,
                            isPaid = false,
                        ),
                    ),
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.INVOICE,
                mediaFilePath = tempPhoto.absolutePath,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        invoiceTitle = "Sticker Pack",
                        invoiceDescription = "Animated pack",
                        invoiceCurrency = "XTR",
                        invoiceTotalAmount = 50L,
                        invoiceIsTest = true,
                    ),
            )
        val paidInvoice =
            unpaidStars.copy(id = 2L, mediaFilePath = null).withSecondaryMetadata {
                it.copy(invoiceReceiptMessageId = 99L)
            }
        val receipt =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "ShopBot",
                text =
                    InvoicePaymentPolicy.formatReceiptText(
                        InvoicePaymentPolicy.ReceiptDisplay("Sticker Pack", "XTR", 50L, isRecurring = true),
                    ),
                time = "12:01",
                isOutbound = false,
                mediaType = MediaType.PAYMENT_RECEIPT,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        invoiceTitle = "Sticker Pack",
                        invoiceCurrency = "XTR",
                        invoiceTotalAmount = 50L,
                        paymentReceiptIsRecurring = true,
                    ),
            )

        adapter.submitList(listOf(unpaidStars, paidInvoice, receipt))
        val holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(0))

        adapter.onBindViewHolder(holder, 0)
        val tvMedia = holder.itemView.findViewById<TextView>(R.id.tv_media_indicator)
        val tvText = holder.itemView.findViewById<TextView>(R.id.tv_message_text)
        val tvStarBadge = holder.itemView.findViewById<TextView>(R.id.tv_star_badge)
        val ivPhoto = holder.itemView.findViewById<ImageView>(R.id.iv_message_photo)
        assertEquals(View.VISIBLE, tvMedia.visibility)
        assertTrue(tvMedia.text.toString().contains("TEST"))
        assertTrue(tvMedia.text.toString().contains("50 Stars"))
        assertTrue(tvText.text.toString().contains("Sticker Pack"))
        assertTrue(tvText.text.toString().contains("Animated pack"))
        assertEquals(View.VISIBLE, tvStarBadge.visibility)
        assertEquals("⭐ 50 Stars", tvStarBadge.text.toString())
        assertTrue(ivPhoto.contentDescription.toString().contains("Sticker Pack"))

        adapter.onBindViewHolder(holder, 1)
        assertTrue(tvMedia.text.toString().contains("Paid Invoice"))
        assertEquals(View.GONE, tvStarBadge.visibility)
        assertEquals(View.GONE, ivPhoto.visibility)

        adapter.onBindViewHolder(holder, 2)
        assertEquals(View.VISIBLE, tvMedia.visibility)
        assertTrue(tvMedia.text.toString().contains("Payment Receipt"))
        assertTrue(tvMedia.text.toString().contains("Recurring payment"))
        assertTrue(tvText.text.toString().contains("Sticker Pack"))
        assertTrue(tvText.text.toString().contains("50 Stars"))
    }

    @Test
    fun buyInlineButtonOpensStarsConfirmationAndSubmitsOnceViaKeypad() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val requests = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetMessage -> {
                    val buyButton =
                        TdApi.InlineKeyboardButton().apply {
                            text = "Pay ⭐ 50"
                            type = TdApi.InlineKeyboardButtonTypeBuy()
                        }
                    val msg =
                        TdApi.Message().apply {
                            id = 20L
                            chatId = 10L
                            replyMarkup =
                                TdApi.ReplyMarkupInlineKeyboard().apply {
                                    rows = arrayOf(arrayOf(buyButton))
                                }
                        }
                    handler.onResult(msg)
                }
                is TdApi.GetPaymentForm ->
                    handler.onResult(
                        TdApi.PaymentForm(
                            700L,
                            TdApi.PaymentFormTypeStars(50L),
                            42L,
                            TdApi.ProductInfo("Theme Pack", TdApi.FormattedText("Retro themes", emptyArray()), null),
                        ),
                    )
                is TdApi.SendPaymentForm -> handler.onResult(TdApi.PaymentResult(true, ""))
            }
            null
        }.`when`(client).send(any(), any())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        val invoiceMsg =
            MessageModel(
                id = 20L,
                chatId = 10L,
                senderName = "ThemeBot",
                text = "Theme Pack",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.INVOICE,
                hasBotButtons = true,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        invoiceTitle = "Theme Pack",
                        invoiceCurrency = "XTR",
                        invoiceTotalAmount = 50L,
                    ),
            )

        menus.buttons(invoiceMsg)
        ShadowLooper.idleMainLooper()

        val buttonsDialog = ShadowDialog.getLatestDialog() as? BotControlsDialog
        assertNotNull(buttonsDialog)
        // Press 1 to activate the inline Pay button (must not reject with unsupported error).
        buttonsDialog!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        assertFalse(notifications.any { it.second && it.first.contains("not yet supported", ignoreCase = true) })
        val confirmDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(confirmDialog)
        val titleText = confirmDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(titleText.contains("Theme Pack"))
        assertTrue(titleText.contains("50 Stars"))

        // Press 2 to confirm Stars payment via keypad.
        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        assertEquals(1, requests.filterIsInstance<TdApi.SendPaymentForm>().size)
        assertTrue(notifications.any { !it.second && it.first.contains("Paid") })
    }

    @Test
    fun fiatInvoiceDisplaysItemizedSummaryAndReceiptOpensReadableSummary() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (request) {
                is TdApi.GetPaymentForm -> {
                    val fiat =
                        TdApi.Invoice().apply {
                            currency = "USD"
                            priceParts = arrayOf(TdApi.LabeledPricePart("Poster", 999L))
                        }
                    handler.onResult(
                        TdApi.PaymentForm(
                            800L,
                            TdApi.PaymentFormTypeRegular(fiat, 0L, null, emptyArray(), null, emptyArray(), false, false),
                            42L,
                            TdApi.ProductInfo("Poster", TdApi.FormattedText("A2 print", emptyArray()), null),
                        ),
                    )
                }
                is TdApi.GetPaymentReceipt ->
                    handler.onResult(
                        TdApi.PaymentReceipt(
                            TdApi.ProductInfo("Poster", TdApi.FormattedText("A2 print", emptyArray()), null),
                            1_700_000_000,
                            42L,
                            TdApi.PaymentReceiptTypeStars(50L, "tx_999"),
                        ),
                    )
                is TdApi.GetUser ->
                    handler.onResult(
                        TdApi.User().apply {
                            id = 42L
                            firstName = "PrintBot"
                            lastName = ""
                        },
                    )
            }
            null
        }.`when`(client).send(any(), any())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        val fiatMsg =
            MessageModel(
                id = 30L,
                chatId = 10L,
                senderName = "PrintBot",
                text = "Poster",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.INVOICE,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        invoiceTitle = "Poster",
                        invoiceCurrency = "USD",
                        invoiceTotalAmount = 999L,
                    ),
            )
        menus.payments.openInvoice(fiatMsg)
        ShadowLooper.idleMainLooper()
        val fiatDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(fiatDialog)
        val fiatTitle = fiatDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(fiatTitle.contains("Poster: USD 9.99"))
        assertTrue(fiatTitle.contains("official Telegram"))
        fiatDialog.dismiss()

        val paidMsg = fiatMsg.copy(id = 31L).withSecondaryMetadata { it.copy(invoiceReceiptMessageId = 32L) }
        menus.payments.openInvoice(paidMsg)
        ShadowLooper.idleMainLooper()
        val receiptDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(receiptDialog)
        val receiptTitle = receiptDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(receiptTitle.contains("PrintBot"))
        assertTrue(receiptTitle.contains("Poster"))
        assertTrue(receiptTitle.contains("50 Stars"))
        shadowOf(activity.mainLooper).idle()
        receiptDialog.dismiss()
    }

    @Test
    fun botStarSubscriptionInvoiceShowsRecurringConfirmationAndSubmitsViaKeypad() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val requests = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(request)
            when (request) {
                is TdApi.GetPaymentForm ->
                    handler.onResult(
                        TdApi.PaymentForm(
                            901L,
                            TdApi.PaymentFormTypeStarSubscription(TdApi.StarSubscriptionPricing(30 * 86_400, 100L)),
                            42L,
                            TdApi.ProductInfo("VIP Bot", TdApi.FormattedText("Monthly alerts", emptyArray()), null),
                        ),
                    )
                is TdApi.SendPaymentForm -> handler.onResult(TdApi.PaymentResult(true, ""))
            }
            null
        }.`when`(client).send(any(), any())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )

        val subInvoiceMsg =
            MessageModel(
                id = 40L,
                chatId = 10L,
                senderName = "VipBot",
                text = "VIP Bot",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.INVOICE,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        invoiceTitle = "VIP Bot",
                        invoiceCurrency = "XTR",
                        invoiceTotalAmount = 100L,
                    ),
            )

        menus.payments.openInvoice(subInvoiceMsg)
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(confirmDialog)
        val titleText = confirmDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(titleText.contains("Subscribe to VIP Bot?"))
        assertTrue(titleText.contains("100 Stars / month"))
        assertTrue(titleText.contains("Renews automatically"))

        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()

        val sent = requests.filterIsInstance<TdApi.SendPaymentForm>()
        assertEquals(1, sent.size)
        assertEquals(901L, sent.single().paymentFormId)
        assertTrue(notifications.any { !it.second && it.first.contains("Subscribed to VIP Bot") && it.first.contains("100 Stars / month") })
    }
}

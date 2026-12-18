// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.telegram.MiniAppBridgeBackend
import com.teleflip.app.telegram.MiniAppBridgeService
import com.teleflip.app.telegram.MiniAppInvoiceBridge
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.ui.BrowserImageMcpLaunchers
import com.teleflip.app.ui.MiniAppInvoiceActivity
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class MiniAppBridgeIpcTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        MiniAppBridgeService.resetBackendFactoryForTest()
        MiniAppInvoiceBridge.clearForTest()
    }

    @Test
    fun testProtocolMessageFramingAndValidationRoundTrip() {
        val sendMsg = MiniAppBridgeProtocol.buildSendDataMessage(botUserId = 42L, buttonText = "Submit", data = """{"ok":true}""")
        assertEquals(MiniAppBridgeProtocol.MSG_SEND_WEB_APP_DATA, sendMsg.what)
        val parsedSend = MiniAppBridgeProtocol.parseSendDataPayload(sendMsg.data)
        assertNotNull(parsedSend)
        assertEquals(42L, parsedSend!!.botUserId)
        assertEquals("Submit", parsedSend.buttonText)
        assertEquals("""{"ok":true}""", parsedSend.data)

        // Rejects oversized or zero botUserId
        assertNull(MiniAppBridgeProtocol.parseSendDataPayload(MiniAppBridgeProtocol.buildSendDataMessage(0L, "Go", "hi").data))
        val oversized = "x".repeat(MiniAppBridge.MAX_WEB_APP_DATA_BYTES + 1)
        assertNull(MiniAppBridgeProtocol.parseSendDataPayload(MiniAppBridgeProtocol.buildSendDataMessage(42L, "Go", oversized).data))

        val closeMsg = MiniAppBridgeProtocol.buildCloseWebAppMessage(999L)
        assertEquals(999L, MiniAppBridgeProtocol.parseCloseWebAppPayload(closeMsg.data)?.launchId)
        assertNull(MiniAppBridgeProtocol.parseCloseWebAppPayload(MiniAppBridgeProtocol.buildCloseWebAppMessage(0L).data))

        val tgMsg = MiniAppBridgeProtocol.buildOpenTgLinkMessage("https://t.me/teleflip")
        assertEquals("https://t.me/teleflip", MiniAppBridgeProtocol.parseOpenTgLinkPayload(tgMsg.data)?.url)
        assertNull(MiniAppBridgeProtocol.parseOpenTgLinkPayload(MiniAppBridgeProtocol.buildOpenTgLinkMessage("https://evil.example/a").data))

        val invMsg = MiniAppBridgeProtocol.buildOpenInvoiceMessage("inv_42")
        assertEquals("inv_42", MiniAppBridgeProtocol.parseOpenInvoicePayload(invMsg.data)?.slug)
        assertNull(MiniAppBridgeProtocol.parseOpenInvoicePayload(MiniAppBridgeProtocol.buildOpenInvoiceMessage("bad/slug").data))

        val closedMsg = MiniAppBridgeProtocol.buildInvoiceClosedMessage("inv_42", MiniAppBridge.INVOICE_STATUS_PAID)
        val parsedClosed = parseMiniAppInvoiceClosedPayload(closedMsg.data)
        assertEquals("inv_42", parsedClosed?.slug)
        assertEquals("paid", parsedClosed?.status)
        assertNull(parseMiniAppInvoiceClosedPayload(MiniAppBridgeProtocol.buildInvoiceClosedMessage("inv_42", "unknown").data))
    }

    @Test
    fun testMiniAppBridgeServiceHandlesAllIpcMessagesAndReplies() {
        val sentData = mutableListOf<Triple<Long, String, String>>()
        val closedLaunches = mutableListOf<Long>()
        val openedLinks = mutableListOf<String>()
        val openedInvoices = mutableListOf<String>()

        MiniAppBridgeService.backendFactory = {
            object : MiniAppBridgeBackend {
                override fun sendWebAppData(
                    botUserId: Long,
                    buttonText: String,
                    data: String,
                    onResult: (Boolean, String?) -> Unit,
                ) {
                    sentData.add(Triple(botUserId, buttonText, data))
                    onResult(true, null)
                }

                override fun closeWebApp(
                    launchId: Long,
                    onResult: (Boolean, String?) -> Unit,
                ) {
                    closedLaunches.add(launchId)
                    onResult(true, null)
                }

                override fun openTelegramLink(url: String): Boolean {
                    openedLinks.add(url)
                    return true
                }

                override fun openInvoice(
                    slug: String,
                    onClosed: (status: String) -> Unit,
                ) {
                    openedInvoices.add(slug)
                    onClosed(MiniAppBridge.INVOICE_STATUS_PAID)
                }
            }
        }

        val serviceController = Robolectric.buildService(MiniAppBridgeService::class.java).create()
        val binder = serviceController.get().onBind(null)
        val serviceMessenger = Messenger(binder)

        val replies = mutableListOf<Message>()
        val replyMessenger =
            Messenger(
                object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        replies.add(Message.obtain(msg))
                    }
                },
            )

        // 1. SendWebAppData
        val dataMsg =
            MiniAppBridgeProtocol.buildSendDataMessage(77L, "Order", """{"item":"coffee"}""").apply {
                replyTo = replyMessenger
            }
        serviceMessenger.send(dataMsg)

        // 2. CloseWebApp
        val closeMsg =
            MiniAppBridgeProtocol.buildCloseWebAppMessage(555L).apply {
                replyTo = replyMessenger
            }
        serviceMessenger.send(closeMsg)

        // 3. OpenTgLink
        val tgMsg =
            MiniAppBridgeProtocol.buildOpenTgLinkMessage("https://t.me/teleflip_chat").apply {
                replyTo = replyMessenger
            }
        serviceMessenger.send(tgMsg)

        // 4. OpenInvoice
        val invoiceMsg =
            MiniAppBridgeProtocol.buildOpenInvoiceMessage("stars_pack_1").apply {
                replyTo = replyMessenger
            }
        serviceMessenger.send(invoiceMsg)

        ShadowLooper.idleMainLooper()

        assertEquals(listOf(Triple(77L, "Order", """{"item":"coffee"}""")), sentData)
        assertEquals(listOf(555L), closedLaunches)
        assertEquals(listOf("https://t.me/teleflip_chat"), openedLinks)
        assertEquals(listOf("stars_pack_1"), openedInvoices)

        val dataReply = replies.firstOrNull { it.what == MiniAppBridgeProtocol.MSG_DATA_RESULT }
        assertNotNull(dataReply)
        assertTrue(parseMiniAppActionResultPayload(dataReply!!.data).ok)

        val closeReply = replies.firstOrNull { it.what == MiniAppBridgeProtocol.MSG_CLOSE_RESULT }
        assertNotNull(closeReply)
        assertTrue(parseMiniAppActionResultPayload(closeReply!!.data).ok)

        val tgReply = replies.firstOrNull { it.what == MiniAppBridgeProtocol.MSG_TG_LINK_RESULT }
        assertNotNull(tgReply)
        assertTrue(parseMiniAppActionResultPayload(tgReply!!.data).ok)

        val invoiceReply = replies.firstOrNull { it.what == MiniAppBridgeProtocol.MSG_INVOICE_CLOSED }
        assertNotNull(invoiceReply)
        val parsedInvoice = parseMiniAppInvoiceClosedPayload(invoiceReply!!.data)
        assertEquals("stars_pack_1", parsedInvoice?.slug)
        assertEquals(MiniAppBridge.INVOICE_STATUS_PAID, parsedInvoice?.status)

        serviceController.destroy()
    }

    @Test
    fun testLaunchMetadataPreservedFromTelegramFeaturesToBrowserIntent() {
        val features =
            TelegramFeatures(
                send = { fn, cb ->
                    when (fn) {
                        is TdApi.OpenWebApp ->
                            cb(TdApi.WebAppInfo(888L, TdApi.WebAppUrl("https://shop.example/#tgWebAppData=signed", false)))
                        is TdApi.GetWebAppUrl ->
                            cb(TdApi.WebAppUrl("https://kbd.example/#tgWebAppData=signed", false))
                        else -> cb(TdApi.Error(400, "Unexpected"))
                    }
                },
            )

        var inlineSession: MiniAppPolicy.LaunchSession? = null
        features.openWebApp(
            chatId = 100L,
            botUserId = 200L,
            url = "https://shop.example/",
            source = MiniAppPolicy.Source.INLINE,
            buttonText = "Open Shop",
        ) { inlineSession = it.getOrNull() }

        assertNotNull(inlineSession)
        assertEquals(100L, inlineSession!!.chatId)
        assertEquals(200L, inlineSession!!.botUserId)
        assertEquals(888L, inlineSession!!.launchId)
        assertEquals("Open Shop", inlineSession!!.buttonText)
        assertEquals(MiniAppPolicy.LaunchSource.INLINE, inlineSession!!.source)

        val intent = BrowserImageMcpLaunchers.buildMiniAppIntent(context, inlineSession!!)
        val restored = readMiniAppLaunchSession(intent)
        assertEquals(inlineSession, restored)
        assertTrue(intent.getBooleanExtra(BrowserActivity.EXTRA_MINI_APP, false))

        var keyboardSession: MiniAppPolicy.LaunchSession? = null
        features.openWebApp(
            chatId = 101L,
            botUserId = 201L,
            url = "https://kbd.example/",
            source = MiniAppPolicy.Source.KEYBOARD,
            buttonText = "Fill Form",
        ) { keyboardSession = it.getOrNull() }

        assertNotNull(keyboardSession)
        assertEquals(0L, keyboardSession!!.launchId)
        assertEquals("Fill Form", keyboardSession!!.buttonText)
        assertEquals(MiniAppPolicy.LaunchSource.KEYBOARD, keyboardSession!!.source)
        assertFalse(keyboardSession!!.url.isBlank())
    }

    @Test
    fun testMiniAppBridgeClientNormalizesActivityContextToApplicationContext() {
        val activityController = Robolectric.buildActivity(Activity::class.java).create()
        val activity = activityController.get()
        val client = MiniAppBridgeClient(activity)

        assertSame(activity.applicationContext, client.appContext)
        assertFalse(client.appContext is Activity)

        client.unbind()
        activityController.destroy()
    }

    @Test
    fun testMiniAppBridgeClientBoundsPendingQueueAndFailsOverflowCallers() {
        val client = MiniAppBridgeClient(context)

        var firstDataCallbackCalled = false
        client.sendWebAppData(42L, "Go", "first") { _, _ -> firstDataCallbackCalled = true }
        repeat(MiniAppBridgeClient.MAX_PENDING_MESSAGES - 1) { index ->
            client.openTelegramLink("https://t.me/item_$index")
        }
        assertEquals(MiniAppBridgeClient.MAX_PENDING_MESSAGES, client.pendingMessageCount)

        // Additional link messages are dropped without growing pendingMessages
        client.openTelegramLink("https://t.me/overflow")
        assertEquals(MiniAppBridgeClient.MAX_PENDING_MESSAGES, client.pendingMessageCount)

        // Overflow sendWebAppData fails immediately without clobbering existing queued callback
        var overflowDataResult: Pair<Boolean, String?>? = null
        client.sendWebAppData(42L, "Go", "overflow") { ok, err -> overflowDataResult = ok to err }
        assertEquals(false to MiniAppBridgeClient.QUEUE_FULL_ERROR, overflowDataResult)
        assertFalse(firstDataCallbackCalled)
        assertEquals(MiniAppBridgeClient.MAX_PENDING_MESSAGES, client.pendingMessageCount)

        // Overflow openInvoice fails immediately without growing invoiceCallbacks or pendingMessages
        var overflowInvoiceResult: Pair<String, String>? = null
        client.openInvoice("stars_overflow") { slug, status -> overflowInvoiceResult = slug to status }
        assertEquals("stars_overflow" to MiniAppBridge.INVOICE_STATUS_FAILED, overflowInvoiceResult)
        assertEquals(0, client.activeInvoiceCount)
        assertEquals(MiniAppBridgeClient.MAX_PENDING_MESSAGES, client.pendingMessageCount)

        client.unbind()
        assertEquals(0, client.pendingMessageCount)
    }

    @Test
    fun testMiniAppBridgeClientEnforcesSingleInFlightInvoice() {
        val client = MiniAppBridgeClient(context)
        val firstResults = mutableListOf<Pair<String, String>>()
        val secondResults = mutableListOf<Pair<String, String>>()
        val thirdResults = mutableListOf<Pair<String, String>>()

        client.openInvoice("inv_first") { slug, status -> firstResults.add(slug to status) }
        assertEquals(1, client.activeInvoiceCount)
        assertEquals(1, client.pendingMessageCount)
        assertTrue(firstResults.isEmpty())

        // Concurrent invoice is rejected immediately with failed without growing maps/queues
        client.openInvoice("inv_second") { slug, status -> secondResults.add(slug to status) }
        assertEquals(listOf("inv_second" to MiniAppBridge.INVOICE_STATUS_FAILED), secondResults)
        assertEquals(1, client.activeInvoiceCount)
        assertEquals(1, client.pendingMessageCount)

        // Completing the first invoice frees the slot for a subsequent request
        client.replyMessenger.send(
            MiniAppBridgeProtocol.buildInvoiceClosedMessage("inv_first", MiniAppBridge.INVOICE_STATUS_PAID),
        )
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("inv_first" to MiniAppBridge.INVOICE_STATUS_PAID), firstResults)
        assertEquals(0, client.activeInvoiceCount)

        client.openInvoice("inv_third") { slug, status -> thirdResults.add(slug to status) }
        assertEquals(1, client.activeInvoiceCount)
        assertTrue(thirdResults.isEmpty())

        client.unbind()
        assertEquals(0, client.activeInvoiceCount)
    }

    @Test
    fun testMiniAppBridgeClientUnbindClearsReplyHandlerAndIgnoresLateReplies() {
        val client = MiniAppBridgeClient(context)
        var dataCalled = false
        var invoiceCalled = false

        client.sendWebAppData(42L, "Send", "payload") { _, _ -> dataCalled = true }
        client.openInvoice("inv_pending") { _, _ -> invoiceCalled = true }

        // Enqueue replies on the main looper without idling yet
        client.replyMessenger.send(
            MiniAppBridgeProtocol.buildActionResultMessage(MiniAppBridgeProtocol.MSG_DATA_RESULT, ok = true),
        )
        client.replyMessenger.send(
            MiniAppBridgeProtocol.buildInvoiceClosedMessage("inv_pending", MiniAppBridge.INVOICE_STATUS_PAID),
        )
        assertTrue(client.replyHandler.hasMessages(MiniAppBridgeProtocol.MSG_DATA_RESULT))
        assertTrue(client.replyHandler.hasMessages(MiniAppBridgeProtocol.MSG_INVOICE_CLOSED))

        // unbind() removes queued handler messages and clears callbacks
        client.unbind()
        assertFalse(client.replyHandler.hasMessages(MiniAppBridgeProtocol.MSG_DATA_RESULT))
        assertFalse(client.replyHandler.hasMessages(MiniAppBridgeProtocol.MSG_INVOICE_CLOSED))
        ShadowLooper.idleMainLooper()
        assertFalse(dataCalled)
        assertFalse(invoiceCalled)

        // Late replies arriving after unbind() are ignored safely
        client.replyMessenger.send(
            MiniAppBridgeProtocol.buildActionResultMessage(MiniAppBridgeProtocol.MSG_DATA_RESULT, ok = true),
        )
        client.replyMessenger.send(
            MiniAppBridgeProtocol.buildInvoiceClosedMessage("inv_pending", MiniAppBridge.INVOICE_STATUS_PAID),
        )
        ShadowLooper.idleMainLooper()
        assertFalse(dataCalled)
        assertFalse(invoiceCalled)
    }

    @Test
    fun testMiniAppInvoiceBridgeAndDefaultBackendEnforceSingleInFlightAndSingleTop() {
        MiniAppInvoiceBridge.clearForTest()
        val firstStatuses = mutableListOf<String>()
        val secondStatuses = mutableListOf<String>()

        val req1 = MiniAppInvoiceBridge.register { firstStatuses.add(it) }
        assertNotNull(req1)
        assertEquals(1, MiniAppInvoiceBridge.pendingCountForTest())

        // Concurrent register is rejected
        val req2 = MiniAppInvoiceBridge.register { secondStatuses.add(it) }
        assertNull(req2)
        assertEquals(1, MiniAppInvoiceBridge.pendingCountForTest())

        MiniAppInvoiceBridge.complete(req1, MiniAppBridge.INVOICE_STATUS_PAID)
        assertEquals(listOf(MiniAppBridge.INVOICE_STATUS_PAID), firstStatuses)
        assertEquals(0, MiniAppInvoiceBridge.pendingCountForTest())

        // DefaultBackend launches MiniAppInvoiceActivity with NEW_TASK | SINGLE_TOP and rejects concurrent requests
        MiniAppBridgeService.resetBackendFactoryForTest()
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).clearNextStartedActivities()

        val serviceController = Robolectric.buildService(MiniAppBridgeService::class.java).create()
        val serviceMessenger = Messenger(serviceController.get().onBind(null))
        val replies = mutableListOf<MiniAppBridgeProtocol.InvoiceClosedPayload>()
        val replyMessenger =
            Messenger(
                object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (msg.what == MiniAppBridgeProtocol.MSG_INVOICE_CLOSED) {
                            parseMiniAppInvoiceClosedPayload(msg.data)?.let(replies::add)
                        }
                    }
                },
            )

        serviceMessenger.send(
            MiniAppBridgeProtocol.buildOpenInvoiceMessage("inv_one").apply { replyTo = replyMessenger },
        )
        ShadowLooper.idleMainLooper()

        assertEquals(1, MiniAppInvoiceBridge.pendingCountForTest())
        val firstIntent = shadowOf(app).nextStartedActivity
        assertNotNull(firstIntent)
        assertEquals(MiniAppInvoiceActivity::class.java.name, firstIntent.component?.className)
        assertTrue((firstIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((firstIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)

        // Second concurrent invoice request fails immediately without launching another Activity
        serviceMessenger.send(
            MiniAppBridgeProtocol.buildOpenInvoiceMessage("inv_two").apply { replyTo = replyMessenger },
        )
        ShadowLooper.idleMainLooper()

        assertEquals(1, MiniAppInvoiceBridge.pendingCountForTest())
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(
            listOf(MiniAppBridgeProtocol.InvoiceClosedPayload("inv_two", MiniAppBridge.INVOICE_STATUS_FAILED)),
            replies,
        )

        serviceController.destroy()
    }
}

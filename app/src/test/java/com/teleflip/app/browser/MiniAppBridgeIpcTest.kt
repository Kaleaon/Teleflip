// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.telegram.MiniAppBridgeBackend
import com.teleflip.app.telegram.MiniAppBridgeService
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.ui.BrowserImageMcpLaunchers
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class MiniAppBridgeIpcTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        MiniAppBridgeService.resetBackendFactoryForTest()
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
}

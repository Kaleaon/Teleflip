// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.teleflip.app.MainActivity
import com.teleflip.app.browser.MiniAppBridge
import com.teleflip.app.browser.MiniAppBridgeProtocol
import com.teleflip.app.ui.MiniAppInvoiceActivity
import org.drinkless.tdlib.TdApi

/** Backend operations executed by [MiniAppBridgeService] in the main process. */
interface MiniAppBridgeBackend {
    fun sendWebAppData(
        botUserId: Long,
        buttonText: String,
        data: String,
        onResult: (Boolean, String?) -> Unit,
    )

    fun closeWebApp(
        launchId: Long,
        onResult: (Boolean, String?) -> Unit,
    )

    fun openTelegramLink(url: String): Boolean

    fun openInvoice(
        slug: String,
        onClosed: (status: String) -> Unit,
    )
}

/**
 * Private (`android:exported="false"`) bound [Messenger] service in the main
 * process that receives privileged Mini App actions from `BrowserActivity`
 * running in `:browser`.
 */
class MiniAppBridgeService : Service() {
    private val messenger by lazy {
        Messenger(IncomingHandler(backendFactory(applicationContext)))
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private class IncomingHandler(
        private val backend: MiniAppBridgeBackend,
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MiniAppBridgeProtocol.MSG_SEND_WEB_APP_DATA -> handleSendWebAppData(msg)
                MiniAppBridgeProtocol.MSG_CLOSE_WEB_APP -> handleCloseWebApp(msg)
                MiniAppBridgeProtocol.MSG_OPEN_TG_LINK -> handleOpenTgLink(msg)
                MiniAppBridgeProtocol.MSG_OPEN_INVOICE -> handleOpenInvoice(msg)
                else -> super.handleMessage(msg)
            }
        }

        private fun handleSendWebAppData(msg: Message) {
            val replyTo = msg.replyTo
            val payload = MiniAppBridgeProtocol.parseSendDataPayload(msg.data)
            if (payload == null) {
                sendReply(
                    replyTo,
                    MiniAppBridgeProtocol.buildActionResultMessage(
                        MiniAppBridgeProtocol.MSG_DATA_RESULT,
                        ok = false,
                        error = "Invalid Web App data payload",
                    ),
                )
                return
            }
            backend.sendWebAppData(payload.botUserId, payload.buttonText, payload.data) { ok, error ->
                sendReply(
                    replyTo,
                    MiniAppBridgeProtocol.buildActionResultMessage(
                        MiniAppBridgeProtocol.MSG_DATA_RESULT,
                        ok = ok,
                        error = error,
                    ),
                )
            }
        }

        private fun handleCloseWebApp(msg: Message) {
            val replyTo = msg.replyTo
            val payload = MiniAppBridgeProtocol.parseCloseWebAppPayload(msg.data) ?: return
            backend.closeWebApp(payload.launchId) { ok, error ->
                sendReply(
                    replyTo,
                    MiniAppBridgeProtocol.buildActionResultMessage(
                        MiniAppBridgeProtocol.MSG_CLOSE_RESULT,
                        ok = ok,
                        error = error,
                    ),
                )
            }
        }

        private fun handleOpenTgLink(msg: Message) {
            val replyTo = msg.replyTo
            val payload = MiniAppBridgeProtocol.parseOpenTgLinkPayload(msg.data)
            val ok = payload != null && backend.openTelegramLink(payload.url)
            sendReply(
                replyTo,
                MiniAppBridgeProtocol.buildActionResultMessage(
                    MiniAppBridgeProtocol.MSG_TG_LINK_RESULT,
                    ok = ok,
                    error = if (ok) null else "Invalid Telegram link",
                ),
            )
        }

        private fun handleOpenInvoice(msg: Message) {
            val replyTo = msg.replyTo
            val payload = MiniAppBridgeProtocol.parseOpenInvoicePayload(msg.data)
            if (payload == null) {
                val rawSlug = msg.data?.getString(MiniAppBridgeProtocol.KEY_SLUG).orEmpty()
                if (rawSlug.isNotEmpty()) {
                    sendReply(
                        replyTo,
                        MiniAppBridgeProtocol.buildInvoiceClosedMessage(
                            rawSlug,
                            MiniAppBridge.INVOICE_STATUS_FAILED,
                        ),
                    )
                }
                return
            }
            backend.openInvoice(payload.slug) { status ->
                sendReply(
                    replyTo,
                    MiniAppBridgeProtocol.buildInvoiceClosedMessage(payload.slug, status),
                )
            }
        }

        private fun sendReply(
            replyTo: Messenger?,
            message: Message,
        ) {
            if (replyTo == null) return
            try {
                replyTo.send(message)
            } catch (e: RemoteException) {
                Log.w(TAG, "Failed to deliver IPC reply what=${message.what}", e)
            }
        }
    }

    private class DefaultBackend(
        private val appContext: Context,
    ) : MiniAppBridgeBackend {
        override fun sendWebAppData(
            botUserId: Long,
            buttonText: String,
            data: String,
            onResult: (Boolean, String?) -> Unit,
        ) {
            val manager = TelegramManager.getInstance(appContext)
            manager.features.query<TdApi.Ok>(TdApi.SendWebAppData(botUserId, buttonText, data)) { result ->
                result.fold(
                    onSuccess = { onResult(true, null) },
                    onFailure = { onResult(false, it.message ?: "Could not send Web App data") },
                )
            }
        }

        override fun closeWebApp(
            launchId: Long,
            onResult: (Boolean, String?) -> Unit,
        ) {
            val manager = TelegramManager.getInstanceOrNull()
            if (manager == null) {
                onResult(false, "Telegram service is not active")
                return
            }
            manager.features.query<TdApi.Ok>(TdApi.CloseWebApp(launchId)) { result ->
                result.fold(
                    onSuccess = { onResult(true, null) },
                    onFailure = { onResult(false, it.message ?: "Could not close Web App") },
                )
            }
        }

        override fun openTelegramLink(url: String): Boolean =
            try {
                val intent =
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        setClass(appContext, MainActivity::class.java)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                appContext.startActivity(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to route Telegram link from Mini App", e)
                false
            }

        override fun openInvoice(
            slug: String,
            onClosed: (status: String) -> Unit,
        ) {
            val requestId = MiniAppInvoiceBridge.register(onClosed)
            if (requestId == null) {
                onClosed(MiniAppBridge.INVOICE_STATUS_FAILED)
                return
            }
            try {
                appContext.startActivity(MiniAppInvoiceActivity.buildIntent(appContext, slug, requestId))
            } catch (e: Exception) {
                Log.w(TAG, "Failed to launch MiniAppInvoiceActivity", e)
                MiniAppInvoiceBridge.complete(requestId, MiniAppBridge.INVOICE_STATUS_FAILED)
            }
        }
    }

    companion object {
        private const val TAG = "MiniAppBridgeService"

        internal var backendFactory: (Context) -> MiniAppBridgeBackend = { ctx -> DefaultBackend(ctx) }

        internal fun resetBackendFactoryForTest() {
            backendFactory = { ctx -> DefaultBackend(ctx) }
        }
    }
}

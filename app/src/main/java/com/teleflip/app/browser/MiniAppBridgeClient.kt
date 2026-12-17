// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.teleflip.app.telegram.MiniAppBridgeService

/**
 * Bound [Messenger] IPC client running inside the `:browser` process.
 * Queues outgoing requests while binding, delivers async replies on the main
 * looper, and unbinds cleanly before [BrowserProcessTerminator] tears down
 * the process.
 */
class MiniAppBridgeClient(
    private val context: Context,
) : MiniAppBridgeIpc {
    private var serviceMessenger: Messenger? = null
    private var isBound: Boolean = false
    private val pendingMessages = ArrayDeque<Message>()

    private var onDataResult: ((Boolean, String?) -> Unit)? = null
    private val invoiceCallbacks = HashMap<String, (String, String) -> Unit>()

    private val replyHandler =
        object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    MiniAppBridgeProtocol.MSG_DATA_RESULT -> {
                        val payload = parseMiniAppActionResultPayload(msg.data)
                        val callback = onDataResult
                        onDataResult = null
                        callback?.invoke(payload.ok, payload.error)
                    }
                    MiniAppBridgeProtocol.MSG_INVOICE_CLOSED -> {
                        val payload = parseMiniAppInvoiceClosedPayload(msg.data) ?: return
                        invoiceCallbacks.remove(payload.slug)?.invoke(payload.slug, payload.status)
                    }
                }
            }
        }

    private val replyMessenger = Messenger(replyHandler)

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) {
                serviceMessenger = service?.let { Messenger(it) }
                flushPending()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                serviceMessenger = null
            }
        }

    override fun bind() {
        if (isBound) return
        val intent = Intent(context, MiniAppBridgeService::class.java)
        isBound =
            try {
                context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                Log.w(TAG, "Failed to bind MiniAppBridgeService", e)
                false
            }
    }

    override fun unbind() {
        pendingMessages.clear()
        onDataResult = null
        invoiceCallbacks.clear()
        serviceMessenger = null
        if (!isBound) return
        isBound = false
        try {
            context.unbindService(connection)
        } catch (_: IllegalArgumentException) {
            // Service was already unbound by the system.
        }
    }

    override fun sendWebAppData(
        botUserId: Long,
        buttonText: String,
        data: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        onDataResult = onResult
        val msg = MiniAppBridgeProtocol.buildSendDataMessage(botUserId, buttonText, data)
        msg.replyTo = replyMessenger
        sendOrQueue(msg)
    }

    override fun closeWebApp(launchId: Long) {
        if (launchId == 0L) return
        val msg = MiniAppBridgeProtocol.buildCloseWebAppMessage(launchId)
        sendOrQueue(msg)
    }

    override fun openTelegramLink(url: String) {
        val msg = MiniAppBridgeProtocol.buildOpenTgLinkMessage(url)
        sendOrQueue(msg)
    }

    override fun openInvoice(
        slug: String,
        onClosed: (slug: String, status: String) -> Unit,
    ) {
        invoiceCallbacks[slug] = onClosed
        val msg = MiniAppBridgeProtocol.buildOpenInvoiceMessage(slug)
        msg.replyTo = replyMessenger
        sendOrQueue(msg)
    }

    private fun sendOrQueue(message: Message) {
        val target = serviceMessenger
        if (target == null) {
            pendingMessages.addLast(message)
            if (!isBound) bind()
            return
        }
        if (!trySend(target, message)) {
            handleSendFailure(message)
        }
    }

    private fun flushPending() {
        val target = serviceMessenger ?: return
        while (pendingMessages.isNotEmpty()) {
            val next = pendingMessages.removeFirst()
            if (!trySend(target, next)) {
                handleSendFailure(next)
            }
        }
    }

    private fun trySend(
        target: Messenger,
        message: Message,
    ): Boolean =
        try {
            target.send(message)
            true
        } catch (e: RemoteException) {
            Log.w(TAG, "IPC send failed for what=${message.what}", e)
            false
        }

    private fun handleSendFailure(message: Message) {
        when (message.what) {
            MiniAppBridgeProtocol.MSG_DATA_RESULT, MiniAppBridgeProtocol.MSG_SEND_WEB_APP_DATA -> {
                val cb = onDataResult
                onDataResult = null
                cb?.invoke(false, "Unable to reach Telegram service")
            }
            MiniAppBridgeProtocol.MSG_OPEN_INVOICE -> {
                val slug = MiniAppBridgeProtocol.parseOpenInvoicePayload(message.data)?.slug ?: return
                invoiceCallbacks.remove(slug)?.invoke(slug, MiniAppBridge.INVOICE_STATUS_FAILED)
            }
        }
    }

    private companion object {
        const val TAG = "MiniAppBridgeClient"
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.os.Bundle
import android.os.Message

/**
 * IPC message contract between [MiniAppBridgeClient] in `:browser` and
 * `MiniAppBridgeService` in the main process.
 */
object MiniAppBridgeProtocol {
    const val MSG_SEND_WEB_APP_DATA = 1
    const val MSG_CLOSE_WEB_APP = 2
    const val MSG_OPEN_TG_LINK = 3
    const val MSG_OPEN_INVOICE = 4

    const val MSG_DATA_RESULT = 101
    const val MSG_CLOSE_RESULT = 102
    const val MSG_TG_LINK_RESULT = 103
    const val MSG_INVOICE_CLOSED = 104

    const val KEY_BOT_USER_ID = "bot_user_id"
    const val KEY_BUTTON_TEXT = "button_text"
    const val KEY_DATA = "data"
    const val KEY_LAUNCH_ID = "launch_id"
    const val KEY_URL = "url"
    const val KEY_SLUG = "slug"
    const val KEY_OK = "ok"
    const val KEY_ERROR = "error"
    const val KEY_INVOICE_STATUS = "invoice_status"

    data class SendDataPayload(
        val botUserId: Long,
        val buttonText: String,
        val data: String,
    )

    data class CloseWebAppPayload(
        val launchId: Long,
    )

    data class OpenTgLinkPayload(
        val url: String,
    )

    data class OpenInvoicePayload(
        val slug: String,
    )

    data class ActionResultPayload(
        val ok: Boolean,
        val error: String?,
    )

    data class InvoiceClosedPayload(
        val slug: String,
        val status: String,
    )

    fun buildSendDataMessage(
        botUserId: Long,
        buttonText: String,
        data: String,
    ): Message =
        Message.obtain(null, MSG_SEND_WEB_APP_DATA).apply {
            this.data =
                Bundle().apply {
                    putLong(KEY_BOT_USER_ID, botUserId)
                    putString(KEY_BUTTON_TEXT, buttonText)
                    putString(KEY_DATA, data)
                }
        }

    fun parseSendDataPayload(bundle: Bundle?): SendDataPayload? {
        bundle ?: return null
        val botUserId = bundle.getLong(KEY_BOT_USER_ID, 0L)
        val buttonText = bundle.getString(KEY_BUTTON_TEXT).orEmpty()
        val data = bundle.getString(KEY_DATA).orEmpty()
        if (botUserId == 0L || !MiniAppBridge.isValidWebAppData(data)) return null
        return SendDataPayload(botUserId = botUserId, buttonText = buttonText, data = data)
    }

    fun buildCloseWebAppMessage(launchId: Long): Message =
        Message.obtain(null, MSG_CLOSE_WEB_APP).apply {
            data = Bundle().apply { putLong(KEY_LAUNCH_ID, launchId) }
        }

    fun parseCloseWebAppPayload(bundle: Bundle?): CloseWebAppPayload? {
        val launchId = bundle?.getLong(KEY_LAUNCH_ID, 0L) ?: 0L
        return if (launchId != 0L) CloseWebAppPayload(launchId) else null
    }

    fun buildOpenTgLinkMessage(url: String): Message =
        Message.obtain(null, MSG_OPEN_TG_LINK).apply {
            data = Bundle().apply { putString(KEY_URL, url) }
        }

    fun parseOpenTgLinkPayload(bundle: Bundle?): OpenTgLinkPayload? {
        val url = bundle?.getString(KEY_URL)?.trim().orEmpty()
        if (!url.startsWith("https://t.me/") || url.any { it.isWhitespace() }) return null
        return OpenTgLinkPayload(url)
    }

    fun buildOpenInvoiceMessage(slug: String): Message =
        Message.obtain(null, MSG_OPEN_INVOICE).apply {
            data = Bundle().apply { putString(KEY_SLUG, slug) }
        }

    fun parseOpenInvoicePayload(bundle: Bundle?): OpenInvoicePayload? {
        val slug = parseMiniAppInvoiceSlug(bundle?.getString(KEY_SLUG)) ?: return null
        return OpenInvoicePayload(slug)
    }

    fun buildActionResultMessage(
        what: Int,
        ok: Boolean,
        error: String? = null,
    ): Message =
        Message.obtain(null, what).apply {
            data =
                Bundle().apply {
                    putBoolean(KEY_OK, ok)
                    if (!error.isNullOrBlank()) putString(KEY_ERROR, error)
                }
        }

    fun buildInvoiceClosedMessage(
        slug: String,
        status: String,
    ): Message =
        Message.obtain(null, MSG_INVOICE_CLOSED).apply {
            data =
                Bundle().apply {
                    putString(KEY_SLUG, slug)
                    putString(KEY_INVOICE_STATUS, status)
                }
        }
}

private val ALLOWED_INVOICE_STATUSES =
    setOf(
        MiniAppBridge.INVOICE_STATUS_PAID,
        MiniAppBridge.INVOICE_STATUS_CANCELLED,
        MiniAppBridge.INVOICE_STATUS_FAILED,
    )

fun parseMiniAppActionResultPayload(bundle: Bundle?): MiniAppBridgeProtocol.ActionResultPayload =
    MiniAppBridgeProtocol.ActionResultPayload(
        ok = bundle?.getBoolean(MiniAppBridgeProtocol.KEY_OK, false) == true,
        error = bundle?.getString(MiniAppBridgeProtocol.KEY_ERROR),
    )

fun parseMiniAppInvoiceClosedPayload(bundle: Bundle?): MiniAppBridgeProtocol.InvoiceClosedPayload? {
    val slug = parseMiniAppInvoiceSlug(bundle?.getString(MiniAppBridgeProtocol.KEY_SLUG)) ?: return null
    val status = bundle?.getString(MiniAppBridgeProtocol.KEY_INVOICE_STATUS)?.trim().orEmpty()
    if (status !in ALLOWED_INVOICE_STATUSES) return null
    return MiniAppBridgeProtocol.InvoiceClosedPayload(slug = slug, status = status)
}

/**
 * Abstraction over `:browser` -> main-process IPC used by [MiniAppBridgeController].
 * Keeps controller tests decoupled from real Android service binding.
 */
interface MiniAppBridgeIpc {
    fun bind()

    fun unbind()

    fun sendWebAppData(
        botUserId: Long,
        buttonText: String,
        data: String,
        onResult: (Boolean, String?) -> Unit,
    )

    fun closeWebApp(launchId: Long)

    fun openTelegramLink(url: String)

    fun openInvoice(
        slug: String,
        onClosed: (slug: String, status: String) -> Unit,
    )
}

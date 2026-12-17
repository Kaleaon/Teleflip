// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory main-process registry pairing Mini App invoice checkout requests
 * launched from [MiniAppBridgeService] with their result callbacks.
 */
object MiniAppInvoiceBridge {
    private val pending = ConcurrentHashMap<String, (String) -> Unit>()

    fun register(callback: (status: String) -> Unit): String {
        val requestId = UUID.randomUUID().toString()
        pending[requestId] = callback
        return requestId
    }

    fun complete(
        requestId: String?,
        status: String,
    ) {
        if (requestId.isNullOrBlank()) return
        pending.remove(requestId)?.invoke(status)
    }

    internal fun clearForTest() {
        pending.clear()
    }
}

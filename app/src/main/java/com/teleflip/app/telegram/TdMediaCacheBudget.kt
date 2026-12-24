// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.storage.StorageManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/** Bound TDLib-owned cached media, not public downloads, session databases or exports. */
internal object TdMediaCacheBudget {
    private const val NORMAL_BYTES = 512L * 1024 * 1024
    private const val FALLBACK_BYTES = 128L * 1024 * 1024
    private const val INTERVAL_MS = 5 * 60 * 1000L
    private var lastTrimMs = Long.MIN_VALUE

    @Synchronized
    fun trim(
        context: Context,
        client: Client,
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastTrimMs != Long.MIN_VALUE && now - lastTrimMs < INTERVAL_MS) return
        lastTrimMs = now
        // Recent files remain immune so saving an incoming download can finish first.
        val request =
            TdApi.OptimizeStorage().apply {
                size = if (StorageManager.isTdMediaStorageBlocked(context)) FALLBACK_BYTES else NORMAL_BYTES
                ttl = -1
                count = -1
                immunityDelay = 120
                returnDeletedFileStatistics = false
            }
        client.send(request) { result ->
            if (result is TdApi.Error) android.util.Log.w("TdMediaCacheBudget", "Cache optimization failed")
        }
    }
}

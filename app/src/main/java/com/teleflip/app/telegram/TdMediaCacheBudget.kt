// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.storage.StorageManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/** Bound TDLib-owned cached media, not public downloads, session databases or exports. */
internal object TdMediaCacheBudget {
    private const val FALLBACK_BYTES = 128L * 1024 * 1024
    private const val IMMUNITY_DELAY_SECONDS = 120
    private const val INTERVAL_MS = 5 * 60 * 1000L
    private var lastTrimMs = Long.MIN_VALUE

    @Synchronized
    internal fun resetForTesting() {
        lastTrimMs = Long.MIN_VALUE
    }

    @Synchronized
    fun trim(
        context: Context,
        client: Client,
    ) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastTrimMs != Long.MIN_VALUE && now - lastTrimMs < INTERVAL_MS) return
        lastTrimMs = now
        val userMaxBytes = StorageManager.getMediaCacheMaxBytes(context)
        val effectiveMaxBytes =
            if (StorageManager.isTdMediaStorageBlocked(context)) {
                if (userMaxBytes > 0L) minOf(userMaxBytes, FALLBACK_BYTES) else FALLBACK_BYTES
            } else {
                userMaxBytes
            }
        val ttlDays = StorageManager.getKeepMediaDuration(context).days
        // Recent files remain immune so saving an incoming download can finish first.
        val request =
            ChatOpsFlow.buildPolicyOptimizeStorageRequest(
                maxBytes = effectiveMaxBytes,
                ttlDays = ttlDays,
                immunityDelaySeconds = IMMUNITY_DELAY_SECONDS,
                returnDeletedFileStatistics = false,
            ) ?: return
        client.send(request) { result ->
            if (result is TdApi.Error) android.util.Log.w("TdMediaCacheBudget", "Cache optimization failed")
        }
    }
}

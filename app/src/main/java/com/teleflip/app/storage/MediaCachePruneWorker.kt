// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Daily background media cache pruner.
 *
 * Enqueued from [com.teleflip.app.TeleFlipApp.onCreate] with
 * [ExistingPeriodicWorkPolicy.KEEP] and battery-not-low constraints.
 * When TDLib is ready, enforces both the user's [StorageManager.getMediaCacheMaxBytes]
 * cap and [StorageManager.getKeepMediaDuration] retention without touching
 * offline text snapshots in [ChatCacheStore].
 */
class MediaCachePruneWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                runCatching { StagedUploadCachePruner.pruneCache(applicationContext) }
                val manager = managerProvider()
                val maxBytes = StorageManager.getMediaCacheMaxBytes(applicationContext)
                val ttlDays = StorageManager.getKeepMediaDuration(applicationContext).days
                val shouldPrune =
                    manager != null &&
                        manager.authState.value == AuthState.Ready &&
                        (!MediaCacheSizeOptions.isUnlimited(maxBytes) || ttlDays > 0)
                if (shouldPrune && manager != null) {
                    val freedBytes = runPolicyPrune(manager, maxBytes, ttlDays)
                    AdbReporter.recordBreadcrumb("storage", "daily media prune complete (freed=${freedBytes ?: -1L})")
                }
                Result.success()
            } catch (e: Exception) {
                Log.w(TAG, "Daily media cache prune failed: ${e.message}")
                Result.failure()
            }
        }

    private suspend fun runPolicyPrune(
        manager: TelegramManager,
        maxBytes: Long,
        ttlDays: Int,
    ): Long? =
        withTimeoutOrNull(PRUNE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                manager.pruneMediaCacheByPolicy(
                    maxBytes = maxBytes,
                    ttlDays = ttlDays,
                    immunityDelaySeconds = -1,
                ) { _, freed ->
                    if (cont.isActive) {
                        cont.resume(freed)
                    }
                }
            }
        }

    companion object {
        const val UNIQUE_WORK_NAME = "com.teleflip.app.media_cache_prune_work"
        const val PRUNE_INTERVAL_HOURS = 24L
        private const val PRUNE_TIMEOUT_MS = 30_000L
        private const val TAG = "MediaCachePruneWorker"

        internal var managerProvider: () -> TelegramManager? = { TelegramManager.getInstanceOrNull() }

        /**
         * Enqueues the daily media cache prune job. Safe to call on every launch:
         * an existing schedule is kept, never duplicated. Guards against
         * [IllegalStateException] when WorkManager is uninitialized in unit tests.
         */
        fun enqueueDaily(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<MediaCachePruneWorker>(PRUNE_INTERVAL_HOURS, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    ).build()
            try {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request,
                )
                AdbReporter.recordBreadcrumb("storage", "daily media cache prune enqueued")
            } catch (e: IllegalStateException) {
                AdbReporter.reportWarning(
                    TAG,
                    "WorkManager not initialized; daily media cache prune not scheduled: ${e.message}",
                )
            }
        }
    }
}

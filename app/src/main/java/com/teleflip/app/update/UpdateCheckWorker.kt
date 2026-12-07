// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

/*
 * Daily self-update check (1.0.7, Phase 1.0.7 spec §2 step 3 / §4).
 *
 * A WorkManager [CoroutineWorker] that runs the update check once a
 * day (enqueued from [com.teleflip.app.TeleFlipApp.onCreate], kept
 * with ExistingPeriodicWorkPolicy.KEEP so relaunching the app never
 * stacks a second daily check). It only ever *checks*: when a newer
 * version exists it records the pending update in [UpdateStore] and
 * stops there — MainActivity shows the [UpdateDialog] on the next
 * launch, and nothing is downloaded or installed without Joe tapping
 * Download, then Install. When the installed version is current it
 * clears any stale pending record (Joe may have installed the update
 * another way). A network failure retries on WorkManager backoff
 * ([UpdateCheckPolicy]); an unreadable update list does not — the
 * next daily run checks again.
 *
 * No notification is posted here: the dialog on next launch is the
 * prompt surface (spec §2 step 3 — the automatic check stays silent
 * when up to date, and prompts only when an update exists).
 */

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.teleflip.app.BuildConfig
import com.teleflip.app.report.AdbReporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                val manager =
                    UpdateManager(
                        currentVersionCode = BuildConfig.VERSION_CODE,
                        signerChecker = PackageManagerSignerChecker(applicationContext),
                        installer = SystemUpdateInstaller(applicationContext),
                    )
                val state = manager.checkForUpdates()
                when (state) {
                    is UpdateState.UpdateAvailable -> {
                        UpdateStore.savePendingUpdate(applicationContext, state.info)
                        Log.i(TAG, "Update available: ${state.info.versionName}")
                    }
                    UpdateState.UpToDate -> {
                        UpdateStore.clearPendingUpdate(applicationContext)
                    }
                    else -> Unit
                }
                // Crash-report port (P-04, spec §5.3): the check
                // result is a trail point — a crash report then
                // shows whether an update check just ran.
                AdbReporter.recordBreadcrumb("update", "check result: ${state.javaClass.simpleName}")
                when (UpdateCheckPolicy.outcomeFor(state)) {
                    UpdateCheckOutcome.SUCCESS -> Result.success()
                    UpdateCheckOutcome.RETRY -> Result.retry()
                }
            } catch (e: IOException) {
                Result.retry()
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed: ${e.message}")
                Result.failure()
            }
        }

    companion object {
        /** Unique name for the daily check; KEEP means one schedule only. */
        const val UNIQUE_WORK_NAME = "com.teleflip.app.update_check_work"

        /** Automatic check cadence (spec §2 step 3: once a day). */
        const val CHECK_INTERVAL_HOURS = 24L

        private const val TAG = "UpdateCheckWorker"

        /**
         * Enqueues the daily update check. Safe to call on every
         * launch: an existing schedule is kept, never duplicated.
         * The check waits for connectivity (a flip phone is often
         * offline) and never runs while the radio is down.
         *
         * If WorkManager is not initialized (Robolectric never runs
         * the androidx.startup WorkManagerInitializer, so
         * getInstance() throws while a test harness boots the real
         * Application), the check is left unscheduled for this
         * launch and the failure is logged — app boot must not die
         * over a background check. On a real device the initializer
         * always runs before Application.onCreate, so this path
         * never fires there.
         */
        fun enqueueDaily(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<UpdateCheckWorker>(CHECK_INTERVAL_HOURS, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    ).build()
            try {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request,
                )
                // Crash-report port (P-04, spec §5.3): the daily
                // check enqueue is a trail point.
                AdbReporter.recordBreadcrumb("update", "daily check enqueued")
            } catch (e: IllegalStateException) {
                AdbReporter.reportWarning(
                    TAG,
                    "WorkManager not initialized; daily update check not scheduled: ${e.message}",
                )
            }
        }
    }
}

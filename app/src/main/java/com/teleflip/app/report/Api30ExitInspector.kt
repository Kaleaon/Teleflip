// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.annotation.RequiresApi

/**
 * Crash-report port (P-02, spec §5.4) — the API 30+ half of the
 * previous-run inspection, isolated in its own class (1.1.4).
 *
 * TeleFlip 1.1.3 crashed at startup on an API 27 phone while every
 * JVM/Robolectric test stayed green. In 1.1.3 the platform exit
 * reads lived inside [AdbReporter] and R8 inlined them straight
 * into TeleFlipApp.onCreate; this class is now the ONLY place
 * that names an API 30 type. It is loaded only after the caller
 * has checked SDK_INT >= R, so no pre-30 device ever loads or
 * verifies it, and neither the reporter nor the Application dex
 * carries API 30 references. The pure decision logic (which
 * records become reports) stays in [ProcessExitInspector].
 */
@RequiresApi(30)
internal object Api30ExitInspector {
    /**
     * This process's recorded exits, mapped onto the pure
     * inspector's shape. An unavailable ActivityManager or a null
     * platform answer reads as "no records". May throw whatever
     * the platform call throws — the caller guards.
     */
    fun fetchHistoricalRecords(context: Context): List<ProcessExitInspector.HistoricalExitRecord> {
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return emptyList()
        val infos =
            activityManager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXIT_RECORDS)
                ?: return emptyList()
        return infos.map { it.toHistoricalRecord() }
    }

    /** Maps one platform exit record onto the pure inspector's shape. */
    private fun ApplicationExitInfo.toHistoricalRecord(): ProcessExitInspector.HistoricalExitRecord {
        val reason =
            when (reason) {
                ApplicationExitInfo.REASON_CRASH -> ProcessExitInspector.ExitReason.CRASH
                ApplicationExitInfo.REASON_CRASH_NATIVE -> ProcessExitInspector.ExitReason.CRASH_NATIVE
                ApplicationExitInfo.REASON_ANR -> ProcessExitInspector.ExitReason.ANR
                ApplicationExitInfo.REASON_LOW_MEMORY -> ProcessExitInspector.ExitReason.LOW_MEMORY
                else -> ProcessExitInspector.ExitReason.OTHER
            }
        return ProcessExitInspector.HistoricalExitRecord(
            timestampMs = timestamp,
            reason = reason,
            status = status,
            processName = processName ?: "",
            description = description,
        )
    }

    /** How many OS exit records one inspection reads at most. */
    private const val MAX_EXIT_RECORDS = 5
}

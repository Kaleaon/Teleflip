// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P0 reproduction (Dec 7, 2026): TeleFlip 1.1.3 crashes on Joe's
 * API 27 phone at startup; 1.1.2 did not. The only shipped delta is
 * the crash-report port. This drives the exact TeleFlipApp.onCreate
 * reporter sequence — init, breadcrumb, previous-run inspection —
 * under the API 27 framework. No earlier test called
 * [AdbReporter.inspectPreviousRun] with a real Context at any SDK
 * (AdbReporterMarkerTest drives its pieces directly), and none ran
 * the sequence at API 27.
 *
 * Note: [ApplicationProvider.getApplicationContext] itself boots
 * TeleFlipApp under Robolectric, so a failure inside onCreate
 * surfaces here before the explicit calls run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class AdbReporterApi27StartupTest {
    @Test
    fun startupSequenceDoesNotThrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AdbReporter.init(context)
        AdbReporter.recordBreadcrumb("lifecycle", "app start")
        // First inspection on a fresh install: no marker yet, so
        // this only writes one.
        AdbReporter.inspectPreviousRun(context)
        // Second inspection: the marker from the first run is found,
        // so the SystemExit report path (enqueue + flush trigger)
        // runs as well.
        AdbReporter.inspectPreviousRun(context)
        AdbReporter.awaitWorkerForTest()
        assertTrue(
            "the second inspection files the marker report",
            AdbReporter.pendingReports().isNotEmpty(),
        )
    }
}

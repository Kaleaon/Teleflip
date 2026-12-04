// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JUnit tests for [UpdateCheckPolicy].
 *
 * The worker itself needs WorkManager (Robolectric, same standing
 * limit as the dialog) — the outcome mapping is the testable half.
 */
class UpdateCheckPolicyTest {
    private val newer =
        UpdateInfo(
            versionCode = 8,
            versionName = "1.0.7",
            apkUrl = "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
            sha256 = "a".repeat(64),
            sizeBytes = 41_950_168L,
        )

    @Test
    fun updateAvailableSucceeds() {
        assertEquals(
            UpdateCheckOutcome.SUCCESS,
            UpdateCheckPolicy.outcomeFor(UpdateState.UpdateAvailable(newer)),
        )
    }

    @Test
    fun upToDateSucceeds() {
        assertEquals(
            UpdateCheckOutcome.SUCCESS,
            UpdateCheckPolicy.outcomeFor(UpdateState.UpToDate),
        )
    }

    @Test
    fun noConnectionRetries() {
        assertEquals(
            UpdateCheckOutcome.RETRY,
            UpdateCheckPolicy.outcomeFor(UpdateState.Error(UpdateManager.NO_CONNECTION_ERROR)),
        )
    }

    @Test
    fun unreadableListSucceeds() {
        assertEquals(
            UpdateCheckOutcome.SUCCESS,
            UpdateCheckPolicy.outcomeFor(
                UpdateState.Error("Could not check for updates — the update list was unreadable"),
            ),
        )
    }

    @Test
    fun otherStatesSucceed() {
        assertEquals(UpdateCheckOutcome.SUCCESS, UpdateCheckPolicy.outcomeFor(UpdateState.Idle))
        assertEquals(UpdateCheckOutcome.SUCCESS, UpdateCheckPolicy.outcomeFor(UpdateState.Checking))
        assertEquals(UpdateCheckOutcome.SUCCESS, UpdateCheckPolicy.outcomeFor(UpdateState.Verifying))
        assertEquals(UpdateCheckOutcome.SUCCESS, UpdateCheckPolicy.outcomeFor(UpdateState.Installing))
    }
}

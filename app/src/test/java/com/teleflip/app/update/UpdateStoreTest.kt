// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Plain-JUnit tests for [UpdateStore.fromFields].
 *
 * The SharedPreferences read/write half needs a Context
 * (Robolectric, same standing limit as the dialog) — the
 * validation is the testable half: a stored record must never
 * hand the dialog an untrusted URL or a bad checksum.
 */
class UpdateStoreTest {
    private val apkUrl =
        "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk"
    private val sha256 = "a".repeat(64)

    private fun valid(
        versionCode: Int = 8,
        versionName: String? = "1.0.7",
        apkUrl: String? = this.apkUrl,
        sha256: String? = this.sha256,
        sizeBytes: Long? = 41_950_168L,
    ): UpdateInfo? = UpdateStore.fromFields(versionCode, versionName, apkUrl, sha256, sizeBytes)

    @Test
    fun validFieldsBuildRecord() {
        assertEquals(
            UpdateInfo(8, "1.0.7", apkUrl, sha256, 41_950_168L),
            valid(),
        )
    }

    @Test
    fun nullSizeIsAllowed() {
        assertEquals(
            UpdateInfo(8, "1.0.7", apkUrl, sha256, null),
            valid(sizeBytes = null),
        )
    }

    @Test
    fun nonPositiveVersionCodeIsNull() {
        assertNull(valid(versionCode = 0))
        assertNull(valid(versionCode = -1))
    }

    @Test
    fun blankVersionNameIsNull() {
        assertNull(valid(versionName = null))
        assertNull(valid(versionName = ""))
        assertNull(valid(versionName = "   "))
    }

    @Test
    fun untrustedApkUrlIsNull() {
        assertNull(valid(apkUrl = null))
        assertNull(valid(apkUrl = ""))
        assertNull(valid(apkUrl = "https://example.com/TeleFlip-1.0.7.apk"))
        assertNull(valid(apkUrl = "http://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk"))
    }

    @Test
    fun badSha256IsNull() {
        assertNull(valid(sha256 = null))
        assertNull(valid(sha256 = ""))
        assertNull(valid(sha256 = "abc"))
        assertNull(valid(sha256 = "z".repeat(64)))
    }

    @Test
    fun negativeSizeIsNull() {
        assertNull(valid(sizeBytes = -1L))
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    private val sha256 = "a".repeat(64)
    private val validJson =
        """
        {"versionCode": 8, "versionName": "1.0.7",
         "apkUrl": "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
         "sha256": "$sha256", "sizeBytes": 41950168}
        """.trimIndent()

    @Test
    fun parseValidDocument() {
        val info = UpdateCheck.parseUpdateJson(validJson)
        assertEquals(8, info.versionCode)
        assertEquals("1.0.7", info.versionName)
        assertEquals(
            "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
            info.apkUrl,
        )
        assertEquals(sha256, info.sha256)
        assertEquals(41950168L, info.sizeBytes)
    }

    @Test
    fun parseWithoutOptionalSize() {
        val json = validJson.replace(", \"sizeBytes\": 41950168", "")
        val info = UpdateCheck.parseUpdateJson(json)
        assertNull(info.sizeBytes)
    }

    @Test
    fun parseIgnoresUnknownFields() {
        val json = validJson.replaceFirst("{", "{\"notes\": \"hello\", ")
        val info = UpdateCheck.parseUpdateJson(json)
        assertEquals(8, info.versionCode)
    }

    @Test
    fun parseObjectsHostIsAllowed() {
        val json =
            validJson.replace(
                "github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
                "objects.githubusercontent.com/abc123/TeleFlip-1.0.7.apk",
            )
        val info = UpdateCheck.parseUpdateJson(json)
        assertTrue(info.apkUrl.contains("objects.githubusercontent.com"))
    }

    @Test
    fun parseReleaseAssetsHostIsAllowed() {
        val json =
            validJson.replace(
                "github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
                "release-assets.githubusercontent.com/abc123/TeleFlip-1.0.7.apk",
            )
        val info = UpdateCheck.parseUpdateJson(json)
        assertTrue(info.apkUrl.contains("release-assets.githubusercontent.com"))
    }

    @Test
    fun updateAvailableWhenNewer() {
        val info = UpdateCheck.parseUpdateJson(validJson)
        assertTrue(UpdateCheck.isUpdateAvailable(info, 7))
    }

    @Test
    fun updateNotAvailableWhenEqual() {
        val info = UpdateCheck.parseUpdateJson(validJson)
        assertFalse(UpdateCheck.isUpdateAvailable(info, 8))
    }

    @Test
    fun updateNotAvailableWhenOlder() {
        val info = UpdateCheck.parseUpdateJson(validJson)
        assertFalse(UpdateCheck.isUpdateAvailable(info, 9))
    }

    @Test(expected = UpdateCheckException::class)
    fun malformedJsonThrows() {
        UpdateCheck.parseUpdateJson("{not json")
    }

    @Test(expected = UpdateCheckException::class)
    fun topLevelArrayThrows() {
        UpdateCheck.parseUpdateJson("[1, 2, 3]")
    }

    @Test(expected = UpdateCheckException::class)
    fun trailingDataThrows() {
        UpdateCheck.parseUpdateJson("$validJson extra")
    }

    @Test(expected = UpdateCheckException::class)
    fun missingVersionCodeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionCode\": 8, ", ""))
    }

    @Test(expected = UpdateCheckException::class)
    fun missingVersionNameThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionName\": \"1.0.7\",", ""))
    }

    @Test(expected = UpdateCheckException::class)
    fun missingApkUrlThrows() {
        val json =
            validJson.replace(
                "\"apkUrl\": \"https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk\",",
                "",
            )
        UpdateCheck.parseUpdateJson(json)
    }

    @Test(expected = UpdateCheckException::class)
    fun missingSha256Throws() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"sha256\": \"$sha256\", ", ""))
    }

    @Test(expected = UpdateCheckException::class)
    fun zeroVersionCodeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionCode\": 8", "\"versionCode\": 0"))
    }

    @Test(expected = UpdateCheckException::class)
    fun negativeVersionCodeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionCode\": 8", "\"versionCode\": -1"))
    }

    @Test(expected = UpdateCheckException::class)
    fun fractionalVersionCodeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionCode\": 8", "\"versionCode\": 8.5"))
    }

    @Test(expected = UpdateCheckException::class)
    fun stringVersionCodeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"versionCode\": 8", "\"versionCode\": \"8\""))
    }

    @Test(expected = UpdateCheckException::class)
    fun blankVersionNameThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("\"1.0.7\"", "\"  \""))
    }

    @Test(expected = UpdateCheckException::class)
    fun httpApkUrlThrows() {
        val json = validJson.replace("https://github.com", "http://github.com")
        UpdateCheck.parseUpdateJson(json)
    }

    @Test(expected = UpdateCheckException::class)
    fun offHostApkUrlThrows() {
        val json = validJson.replace("github.com", "evil.example.com")
        UpdateCheck.parseUpdateJson(json)
    }

    @Test(expected = UpdateCheckException::class)
    fun shortSha256Throws() {
        UpdateCheck.parseUpdateJson(validJson.replace(sha256, "abcd"))
    }

    @Test(expected = UpdateCheckException::class)
    fun nonHexSha256Throws() {
        UpdateCheck.parseUpdateJson(validJson.replace(sha256, "g".repeat(64)))
    }

    @Test(expected = UpdateCheckException::class)
    fun negativeSizeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("41950168", "-1"))
    }

    @Test(expected = UpdateCheckException::class)
    fun stringSizeThrows() {
        UpdateCheck.parseUpdateJson(validJson.replace("41950168", "\"41950168\""))
    }

    @Test
    fun allowedHostsOnly() {
        assertTrue(UpdateCheck.isAllowedApkUrl("https://github.com/a/b.apk"))
        assertTrue(UpdateCheck.isAllowedApkUrl("https://objects.githubusercontent.com/a/b.apk"))
        assertTrue(UpdateCheck.isAllowedApkUrl("https://release-assets.githubusercontent.com/a/b.apk"))
        assertFalse(UpdateCheck.isAllowedApkUrl("http://github.com/a/b.apk"))
        assertFalse(UpdateCheck.isAllowedApkUrl("https://evil.example.com/a.apk"))
        assertFalse(UpdateCheck.isAllowedApkUrl("https://github.com.evil.example.com/a.apk"))
        assertFalse(UpdateCheck.isAllowedApkUrl("https://release-assets.githubusercontent.com.evil.example.com/a.apk"))
        assertFalse(UpdateCheck.isAllowedApkUrl("ftp://github.com/a/b.apk"))
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/*
 * SHA-256 verification for a downloaded update APK (1.0.7, Phase 1.0.7
 * spec §2 step 5 / §4).
 *
 * Pure Kotlin + java.io/java.security only: no Android imports, so this
 * file is plain-JUnit testable off-Gradle. The signer-match half of the
 * spec's gate needs PackageManager and lands with the Android
 * UpdateManager in a later step; the hash half stands alone here and
 * already enforces the "no hash match, no install" rule.
 */

/** SHA-256 helpers for the self-update download gate. */
object UpdateVerifier {
    private const val SHA256_HEX_LENGTH = 64
    private const val BUFFER_SIZE = 8192

    /** True when `value` is exactly 64 hexadecimal characters. */
    fun isValidSha256Hex(value: String): Boolean =
        value.length == SHA256_HEX_LENGTH &&
            value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /** Lowercase hex SHA-256 of a file's bytes, streamed, never fully in memory. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            var read = input.read(buffer)
            while (read != -1) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Lowercase hex SHA-256 of an in-memory byte array. */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * True only when the file's SHA-256 equals `expectedHex`
     * (case-insensitive). A malformed expected value never verifies —
     * the caller must delete the file and refuse the install.
     */
    fun verifySha256(
        file: File,
        expectedHex: String,
    ): Boolean {
        if (!isValidSha256Hex(expectedHex)) return false
        return sha256Hex(file).equals(expectedHex, ignoreCase = true)
    }
}

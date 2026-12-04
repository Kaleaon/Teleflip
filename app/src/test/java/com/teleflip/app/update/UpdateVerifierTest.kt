// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateVerifierTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sha256OfKnownBytes() {
        // SHA-256("abc"), the standard test vector.
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateVerifier.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun sha256OfEmptyBytes() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            UpdateVerifier.sha256Hex(ByteArray(0)),
        )
    }

    @Test
    fun verifyFileMatches() {
        val file = tempFolder.newFile("update.apk")
        file.writeText("hello")
        assertTrue(
            UpdateVerifier.verifySha256(
                file,
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            ),
        )
    }

    @Test
    fun verifyFileMismatch() {
        val file = tempFolder.newFile("update.apk")
        file.writeText("hello")
        assertFalse(
            UpdateVerifier.verifySha256(
                file,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ),
        )
    }

    @Test
    fun verifyRejectsMalformedExpected() {
        val file = tempFolder.newFile("update.apk")
        file.writeText("hello")
        assertFalse(UpdateVerifier.verifySha256(file, "not-a-hash"))
        assertFalse(UpdateVerifier.verifySha256(file, ""))
    }

    @Test
    fun verifyAcceptsUppercaseExpected() {
        val file = tempFolder.newFile("update.apk")
        file.writeText("hello")
        assertTrue(
            UpdateVerifier.verifySha256(
                file,
                "2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824",
            ),
        )
    }

    @Test
    fun sha256HexOfFileMatchesBytes() {
        val file = tempFolder.newFile("update.apk")
        file.writeBytes("abc".toByteArray(Charsets.UTF_8))
        assertEquals(
            UpdateVerifier.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
            UpdateVerifier.sha256Hex(file),
        )
    }

    @Test
    fun validSha256HexShape() {
        assertTrue(UpdateVerifier.isValidSha256Hex("a".repeat(64)))
        assertTrue(UpdateVerifier.isValidSha256Hex("A".repeat(64)))
        assertTrue(UpdateVerifier.isValidSha256Hex("0123456789abcdef".repeat(4)))
        assertFalse(UpdateVerifier.isValidSha256Hex("a".repeat(63)))
        assertFalse(UpdateVerifier.isValidSha256Hex("a".repeat(65)))
        assertFalse(UpdateVerifier.isValidSha256Hex("g".repeat(64)))
        assertFalse(UpdateVerifier.isValidSha256Hex(""))
    }

    @Test
    fun emptyFileHashes() {
        val file = tempFolder.newFile("empty.apk")
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            UpdateVerifier.sha256Hex(file),
        )
    }
}

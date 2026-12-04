// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class PasscodeHashTest {
    @Test
    fun testHashAndVerifyRoundTrip() {
        val stored = PasscodeHash.hash("1234")
        assertTrue(PasscodeHash.isCurrentFormat(stored))
        assertFalse(PasscodeHash.isLegacyFormat(stored))
        assertTrue(PasscodeHash.verify("1234", stored))
        assertFalse(PasscodeHash.verify("0000", stored))
        assertFalse(PasscodeHash.verify("1235", stored))
    }

    @Test
    fun testSamePinProducesDifferentHashes() {
        val first = PasscodeHash.hash("1234")
        val second = PasscodeHash.hash("1234")
        assertNotEquals(first, second)
        assertTrue(PasscodeHash.verify("1234", first))
        assertTrue(PasscodeHash.verify("1234", second))
    }

    @Test
    fun testVerifyRejectsMalformedStored() {
        val valid = PasscodeHash.hash("1234")
        assertFalse(PasscodeHash.verify("1234", null))
        assertFalse(PasscodeHash.verify("1234", ""))
        assertFalse(PasscodeHash.verify("1234", "garbage"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$100000\$only-two-parts"))
        assertFalse(PasscodeHash.verify("1234", "scrypt\$100000\$AAAAAAAAAAAAAAAAAAAAAA\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$not-a-number\$AAAAAAAAAAAAAAAAAAAAAA\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$0\$AAAAAAAAAAAAAAAAAAAAAA\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$-5\$AAAAAAAAAAAAAAAAAAAAAA\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$99999999\$AAAAAAAAAAAAAAAAAAAAAA\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$100000\$!!!not-base64!!!\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$100000\$\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertFalse(PasscodeHash.verify("1234", "pbkdf2-sha256\$100000\$AAAAAAAAAAAAAAAAAAAAAA\$"))
        // Tampered hash part must not verify. The tamper flips the
        // FIRST base64 char of the hash: the stored hash has no
        // padding (withoutPadding encoder), so its LAST char carries
        // 2 padding bits and flipping it is a no-op when the final
        // bits are zero (~1/16 of hashes) — the same flake class
        // fixed in CredentialEnvelopeTest.
        val parts = valid.split("$")
        val hashPart = parts[3]
        val flippedFirst = (if (hashPart[0] == 'A') 'B' else 'A') + hashPart.substring(1)
        val tampered = parts[0] + "$" + parts[1] + "$" + parts[2] + "$" + flippedFirst
        assertFalse(PasscodeHash.verify("1234", tampered))
    }

    @Test
    fun testLegacyFormatDetection() {
        val legacyHex = legacySha256Hex("1234")
        assertEquals(64, legacyHex.length)
        assertTrue(PasscodeHash.isLegacyFormat(legacyHex))
        assertFalse(PasscodeHash.isCurrentFormat(legacyHex))
        assertTrue(PasscodeHash.verifyLegacy("1234", legacyHex))
        assertFalse(PasscodeHash.verifyLegacy("0000", legacyHex))
        assertTrue(PasscodeHash.verify("1234", legacyHex))
        assertFalse(PasscodeHash.verify("0000", legacyHex))
        assertFalse(PasscodeHash.isLegacyFormat(null))
        assertFalse(PasscodeHash.isCurrentFormat(null))
        assertFalse(PasscodeHash.isLegacyFormat("z".repeat(64)))
        assertFalse(PasscodeHash.isLegacyFormat("a".repeat(63)))
    }

    @Test
    fun testUpgradeIfLegacy() {
        val legacyHex = legacySha256Hex("2580")
        val upgraded = PasscodeHash.upgradeIfLegacy("2580", legacyHex)
        assertNotNull(upgraded)
        assertTrue(PasscodeHash.isCurrentFormat(upgraded))
        assertTrue(PasscodeHash.verify("2580", upgraded!!))
        assertFalse(PasscodeHash.verify("0000", upgraded))

        assertNull(PasscodeHash.upgradeIfLegacy("0000", legacyHex))
        assertNull(PasscodeHash.upgradeIfLegacy("2580", PasscodeHash.hash("2580")))
        assertNull(PasscodeHash.upgradeIfLegacy("2580", null))
        assertNull(PasscodeHash.upgradeIfLegacy("2580", "garbage"))
    }

    @Test
    fun testDeterministicWithFixedSalt() {
        val salt = ByteArray(PasscodeHash.SALT_BYTES) { (it * 7).toByte() }
        val first = PasscodeHash.hash("4321", salt, 1000)
        val second = PasscodeHash.hash("4321", salt, 1000)
        assertEquals(first, second)
        assertTrue(PasscodeHash.verify("4321", first))
        val otherSalt = ByteArray(PasscodeHash.SALT_BYTES) { (it * 11 + 1).toByte() }
        assertNotEquals(first, PasscodeHash.hash("4321", otherSalt, 1000))
    }

    @Test
    fun testEmptyPinHashesAndVerifiesWithoutCrashing() {
        val stored = PasscodeHash.hash("")
        assertTrue(PasscodeHash.verify("", stored))
        assertFalse(PasscodeHash.verify("1234", stored))
    }

    private fun legacySha256Hex(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(pin.toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }
}

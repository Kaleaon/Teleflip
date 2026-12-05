// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class CredentialEnvelopeTest {
    private val wrappingKey = SecretKeySpec(ByteArray(16) { 0x2A.toByte() }, "AES")
    private val otherWrappingKey = SecretKeySpec(ByteArray(16) { 0x51.toByte() }, "AES")

    @Test
    fun testEnvelopeRoundTrip() {
        val plaintext = CredentialEnvelope.encode("api-hash-value-0123456789abcdef")
        val stored = CredentialEnvelope.wrap(plaintext, wrappingKey)
        assertNotNull(stored)
        assertTrue(stored!!.startsWith("v1."))
        assertArrayEquals(plaintext, CredentialEnvelope.unwrap(stored, wrappingKey))
        assertEquals("api-hash-value-0123456789abcdef", CredentialEnvelope.decode(CredentialEnvelope.unwrap(stored, wrappingKey)))
    }

    @Test
    fun testEnvelopeWrappingIsRandomized() {
        val plaintext = CredentialEnvelope.encode("12345")
        val first = CredentialEnvelope.wrap(plaintext, wrappingKey)
        val second = CredentialEnvelope.wrap(plaintext, wrappingKey)
        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first, second)
        assertArrayEquals(plaintext, CredentialEnvelope.unwrap(first, wrappingKey))
        assertArrayEquals(plaintext, CredentialEnvelope.unwrap(second, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsEmptyPlaintext() {
        assertNull(CredentialEnvelope.wrap(ByteArray(0), wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsTamperedCiphertext() {
        // 32-char value -> 32 + 16 tag = 48 ciphertext bytes, a multiple
        // of 3, so the last base64 char is fully significant (with a
        // 6-char value the last char would be padding bits only and a
        // flip there would decode to the same bytes).
        val stored = CredentialEnvelope.wrap(CredentialEnvelope.encode("api-hash-value-0123456789abcdefg"), wrappingKey)!!
        val tampered = tamperLastChar(stored, 2)
        assertNull(CredentialEnvelope.unwrap(tampered, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsTamperedIv() {
        val stored = CredentialEnvelope.wrap(CredentialEnvelope.encode("secret"), wrappingKey)!!
        val tampered = tamperLastChar(stored, 1)
        assertNull(CredentialEnvelope.unwrap(tampered, wrappingKey))
    }

    @Test
    fun testEnvelopeRejectsWrongWrappingKey() {
        val stored = CredentialEnvelope.wrap(CredentialEnvelope.encode("secret"), wrappingKey)!!
        assertNull(CredentialEnvelope.unwrap(stored, otherWrappingKey))
    }

    @Test
    fun testEnvelopeRejectsMalformedBlobs() {
        val stored = CredentialEnvelope.wrap(CredentialEnvelope.encode("secret"), wrappingKey)!!
        assertNull(CredentialEnvelope.unwrap(null, wrappingKey))
        assertNull(CredentialEnvelope.unwrap("", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("garbage", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("v1.only-two-parts", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("v1.a.b.c", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("v2.${stored.substringAfter(".")}", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("v1.!!!not-base64!!!.${stored.substringAfterLast(".")}", wrappingKey))
        assertNull(CredentialEnvelope.unwrap("v1.${stored.substringAfter(".").substringBefore(".")}.", wrappingKey))
    }

    @Test
    fun testStringEncodeDecodeRoundTrip() {
        val value = "pbkdf2-sha256\$100000\$c2FsdA==\$aGFzaA=="
        assertEquals(value, CredentialEnvelope.decode(CredentialEnvelope.encode(value)))
        assertNull(CredentialEnvelope.decode(null))
    }

    @Test
    fun testResolveUsesEncryptedValue() {
        val resolution = CredentialEnvelope.resolve("hash-value", hadEncryptedBlob = true, plaintext = "old-plain", wrappingAvailable = true)
        assertTrue(resolution is CredentialEnvelope.Resolution.UseEncrypted)
        assertEquals("hash-value", (resolution as CredentialEnvelope.Resolution.UseEncrypted).value)
    }

    @Test
    fun testResolveMigratesPlaintextWhenWrappingAvailable() {
        val resolution = CredentialEnvelope.resolve(null, hadEncryptedBlob = false, plaintext = "plain-hash", wrappingAvailable = true)
        assertTrue(resolution is CredentialEnvelope.Resolution.MigratePlaintext)
        assertEquals("plain-hash", (resolution as CredentialEnvelope.Resolution.MigratePlaintext).value)
    }

    @Test
    fun testResolveUsesPlaintextWhenWrappingUnavailable() {
        val resolution = CredentialEnvelope.resolve(null, hadEncryptedBlob = false, plaintext = "plain-hash", wrappingAvailable = false)
        assertTrue(resolution is CredentialEnvelope.Resolution.UsePlaintext)
        assertEquals("plain-hash", (resolution as CredentialEnvelope.Resolution.UsePlaintext).value)
        val withBlob = CredentialEnvelope.resolve(null, hadEncryptedBlob = true, plaintext = "plain-hash", wrappingAvailable = false)
        assertTrue(withBlob is CredentialEnvelope.Resolution.UsePlaintext)
    }

    @Test
    fun testResolveKeyLostWhenBlobUndecryptable() {
        val resolution = CredentialEnvelope.resolve(null, hadEncryptedBlob = true, plaintext = null, wrappingAvailable = true)
        assertEquals(CredentialEnvelope.Resolution.KeyLost, resolution)
    }

    @Test
    fun testResolveAbsentWhenNothingStored() {
        assertEquals(
            CredentialEnvelope.Resolution.Absent,
            CredentialEnvelope.resolve(null, hadEncryptedBlob = false, plaintext = null, wrappingAvailable = true),
        )
        assertEquals(
            CredentialEnvelope.Resolution.Absent,
            CredentialEnvelope.resolve(null, hadEncryptedBlob = true, plaintext = null, wrappingAvailable = false),
        )
    }

    /** Flip the last base64 char of part [partIndex] (0-based) to a different valid char. */
    private fun tamperLastChar(
        stored: String,
        partIndex: Int,
    ): String {
        val parts = stored.split(".").toMutableList()
        val part = parts[partIndex]
        val replacement = if (part.last() == 'A') 'B' else 'A'
        parts[partIndex] = part.dropLast(1) + replacement
        return parts.joinToString(".")
    }
}

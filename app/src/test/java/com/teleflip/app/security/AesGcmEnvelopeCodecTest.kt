// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

class AesGcmEnvelopeCodecTest {
    private val wrappingKey = SecretKeySpec(ByteArray(16) { 0x2A.toByte() }, "AES")
    private val otherWrappingKey = SecretKeySpec(ByteArray(16) { 0x51.toByte() }, "AES")

    @Test
    fun testRoundTripAndFormat() {
        val plaintext = "secret-envelope-payload-01234567".toByteArray(Charsets.UTF_8)
        val stored = AesGcmEnvelopeCodec.wrap(plaintext, wrappingKey)
        assertNotNull(stored)
        val parts = stored!!.split(".")
        assertTrue(parts.size == 3 && parts[0] == "v1")
        assertTrue(!parts[1].contains("=") && !parts[2].contains("="))
        assertArrayEquals(plaintext, AesGcmEnvelopeCodec.unwrap(stored, wrappingKey))
    }

    @Test
    fun testEmptyPayloadRoundTripInCodecRejectedByCredentialEnvelope() {
        val stored = AesGcmEnvelopeCodec.wrap(ByteArray(0), wrappingKey)
        assertNotNull(stored)
        assertArrayEquals(ByteArray(0), AesGcmEnvelopeCodec.unwrap(stored, wrappingKey))
        assertNull(CredentialEnvelope.unwrap(stored, wrappingKey))
        assertNull(TdlibDatabaseKey.decryptFromStorage(stored, wrappingKey))
    }

    @Test
    fun testWrapUsesRandomIv() {
        val plaintext = "same-input".toByteArray(Charsets.UTF_8)
        val first = AesGcmEnvelopeCodec.wrap(plaintext, wrappingKey)
        val second = AesGcmEnvelopeCodec.wrap(plaintext, wrappingKey)
        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first, second)
        assertArrayEquals(plaintext, AesGcmEnvelopeCodec.unwrap(first, wrappingKey))
        assertArrayEquals(plaintext, AesGcmEnvelopeCodec.unwrap(second, wrappingKey))
    }

    @Test
    fun testUnwrapRejectsWrongKeyAndMalformedInputs() {
        val stored = AesGcmEnvelopeCodec.wrap("payload".toByteArray(Charsets.UTF_8), wrappingKey)!!
        assertNull(AesGcmEnvelopeCodec.unwrap(stored, otherWrappingKey))
        assertNull(AesGcmEnvelopeCodec.unwrap(null, wrappingKey))
        assertNull(AesGcmEnvelopeCodec.unwrap("", wrappingKey))
        assertNull(AesGcmEnvelopeCodec.unwrap("v1.only-two-parts", wrappingKey))
        assertNull(AesGcmEnvelopeCodec.unwrap("v2.${stored.substringAfter(".")}", wrappingKey))
        val shortIv = Base64.getEncoder().withoutPadding().encodeToString(ByteArray(8))
        assertNull(AesGcmEnvelopeCodec.unwrap("v1.$shortIv.${stored.substringAfterLast(".")}", wrappingKey))
        assertNull(AesGcmEnvelopeCodec.unwrap("v1.${stored.substringAfter(".").substringBefore(".")}.", wrappingKey))
    }
}

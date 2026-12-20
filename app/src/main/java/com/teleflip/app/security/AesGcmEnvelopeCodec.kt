// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Shared pure-JVM AES-GCM envelope codec for `v1.<iv>.<ciphertext>` storage blobs.
 *
 * Used by [CredentialEnvelope] and [TdlibDatabaseKey] so both security stores
 * share a single authenticated-encryption format implementation without any
 * Android framework dependencies (keeping both callers compatible with the
 * off-Gradle pure-JVM test suite). `javax.crypto` and `java.util.Base64` need
 * API 26+; the app's minSdk is 26.
 */
internal object AesGcmEnvelopeCodec {
    /** GCM authentication tag size in bits. */
    private const val GCM_TAG_BITS = 128

    /** GCM nonce size in bytes (96-bit, fresh random per wrap). */
    private const val GCM_IV_BYTES = 12

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val STORAGE_VERSION = "v1"

    /**
     * Wrap [plaintext] with AES-GCM under [wrappingKey], returned as
     * `v1.<base64 iv>.<base64 ciphertext+tag>` using unpadded Base64 and
     * a fresh random 12-byte IV. Returns null if encryption fails — never throws.
     */
    fun wrap(
        plaintext: ByteArray,
        wrappingKey: SecretKey,
    ): String? =
        try {
            val iv = ByteArray(GCM_IV_BYTES)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plaintext)
            val encoder = Base64.getEncoder().withoutPadding()
            "$STORAGE_VERSION.${encoder.encodeToString(iv)}.${encoder.encodeToString(ciphertext)}"
        } catch (_: Exception) {
            null
        }

    /**
     * Unwrap a `v1.<iv>.<ciphertext>` blob produced by [wrap]. Returns the
     * decrypted bytes, or null for a null/malformed/tampered blob or a wrong
     * wrapping key — never throws.
     */
    fun unwrap(
        stored: String?,
        wrappingKey: SecretKey,
    ): ByteArray? {
        if (stored == null) return null
        return try {
            val parts = stored.split(".")
            if (parts.size != 3 || parts[0] != STORAGE_VERSION) return null
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(parts[1])
            val ciphertext = decoder.decode(parts[2])
            if (iv.size != GCM_IV_BYTES || ciphertext.isEmpty()) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }
}

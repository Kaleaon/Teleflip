// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Generic AES-GCM envelope + migration decision for small credential
 * strings (standards gap SEC-04).
 *
 * `api_id` / `api_hash` and the (already salted, SEC-06) passcode hash
 * lived in plain `SharedPreferences "teleflip_prefs"`: a single file
 * extraction yielded the long-lived API hash and the passcode hash.
 *
 * The gap list offers EncryptedSharedPreferences (AndroidX Security)
 * or the Keystore. This lands the Keystore route, reusing the SEC-03
 * pattern (a Keystore-held AES-GCM wrapping key; only the
 * `v1.<iv>.<ciphertext>` blob in plain prefs): EncryptedSharedPreferences
 * would need androidx.security:security-crypto plus its Tink transitive
 * dependency added to the manual-pipeline dep list, for the same
 * AES-256-GCM at-rest protection this envelope already provides with
 * zero new dependencies. The wrapping key never leaves the Keystore;
 * the blob in prefs is useless without it.
 *
 * Migration is lazy and lossless: a plaintext value is encrypted on
 * first read after the update and the plaintext key is deleted only
 * after the encrypted blob persisted and re-decrypted successfully.
 * If the Keystore is transiently unavailable, the plaintext value is
 * used for that launch and migration is retried next launch — nothing
 * is ever deleted before its replacement is proven readable.
 *
 * Key loss is the one destructive case: if a stored blob exists but
 * cannot be decrypted (Keystore key invalidated, e.g. by a lock-screen
 * change on some devices), the credential is treated as unset — the
 * API credentials fall back to the compiled-in BuildVars values and
 * the passcode lock reads as disabled, so the user re-enters the
 * credentials / re-sets the PIN. That is the documented trade-off of
 * encrypting at rest, and it matches SEC-03's reset philosophy.
 *
 * This file is pure JVM (no Android classes) so it is covered by the
 * off-Gradle pure suite. `javax.crypto` and `java.util.Base64` need
 * API 26+; the app's minSdk is 26.
 */
object CredentialEnvelope {
    /** GCM authentication tag size in bits. */
    private const val GCM_TAG_BITS = 128

    /** GCM nonce size in bytes (96-bit, fresh random per wrap). */
    private const val GCM_IV_BYTES = 12

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val STORAGE_VERSION = "v1"

    /** What to do with a credential on this read, decided from the on-disk state. */
    sealed interface Resolution {
        /** An encrypted blob decrypted cleanly: use this value. */
        data class UseEncrypted(
            val value: String,
        ) : Resolution

        /** No blob yet, plaintext exists, wrapping is available: encrypt it now. */
        data class MigratePlaintext(
            val value: String,
        ) : Resolution

        /** Wrapping unavailable right now: use the plaintext value, migrate later. */
        data class UsePlaintext(
            val value: String,
        ) : Resolution

        /** A stored blob exists but cannot be decrypted: treat the credential as unset. */
        object KeyLost : Resolution

        /** No blob and no plaintext: the credential was never set. */
        object Absent : Resolution
    }

    /**
     * Wrap [plaintext] for storage: AES-GCM under [wrappingKey],
     * returned as `v1.<base64 iv>.<base64 ciphertext+tag>`. Null when
     * the input is empty or the cipher fails — never throws.
     */
    fun wrap(
        plaintext: ByteArray,
        wrappingKey: SecretKey,
    ): String? {
        if (plaintext.isEmpty()) return null
        return try {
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
    }

    /**
     * Unwrap a blob produced by [wrap]. Returns the plaintext bytes, or
     * null for a null/malformed/tampered blob, a wrong wrapping key, or
     * an empty decrypted value — never throws.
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
            val plaintext = cipher.doFinal(ciphertext)
            if (plaintext.isEmpty()) null else plaintext
        } catch (_: Exception) {
            null
        }
    }

    /** Encode a credential string as UTF-8 bytes for [wrap]. */
    fun encode(value: String): ByteArray = value.toByteArray(Charsets.UTF_8)

    /** Decode bytes produced by [unwrap] back to a credential string. */
    fun decode(bytes: ByteArray?): String? = bytes?.toString(Charsets.UTF_8)

    /**
     * Decide what to do with a credential on this read.
     *
     * @param encrypted the decrypted stored value, or null when there
     *   is no stored blob or it could not be decrypted.
     * @param hadEncryptedBlob whether a stored blob exists at all.
     * @param plaintext the plaintext value still in prefs, if any.
     * @param wrappingAvailable whether the Keystore wrapping key could
     *   be obtained (false = transient Keystore failure).
     */
    fun resolve(
        encrypted: String?,
        hadEncryptedBlob: Boolean,
        plaintext: String?,
        wrappingAvailable: Boolean,
    ): Resolution {
        if (encrypted != null) return Resolution.UseEncrypted(encrypted)
        if (!wrappingAvailable) {
            return if (plaintext != null) Resolution.UsePlaintext(plaintext) else Resolution.Absent
        }
        if (hadEncryptedBlob) return Resolution.KeyLost
        return if (plaintext != null) Resolution.MigratePlaintext(plaintext) else Resolution.Absent
    }
}

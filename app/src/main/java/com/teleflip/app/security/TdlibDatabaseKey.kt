// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * TDLib database encryption key handling (standards gap SEC-03).
 *
 * TDLib's local database (auth state, chats, messages) was stored in
 * `filesDir/tdlib_<apiId>` with no `databaseEncryptionKey`, so anyone
 * with file access to the phone (or a backup, before SEC-05) could read
 * the logged-in session in plaintext. This object is the pure core:
 * key generation, the AES-GCM envelope that wraps the key for storage,
 * and the decision of which key (if any) to hand to TDLib.
 *
 * Storage: the 32-byte database key itself is never stored in plaintext.
 * It is wrapped with AES-GCM under a key held in the Android Keystore
 * (see [DatabaseKeyStore]) and only the `v1.<iv>.<ciphertext>` blob is
 * kept in plain prefs. Losing the Keystore key therefore loses the
 * database key — the [Resolution.KeyLostReset] path covers that by
 * wiping the now-unopenable database and starting fresh (re-login;
 * messages re-sync from Telegram's servers).
 *
 * Migration: TDLib cannot re-key an existing database in place — opening
 * an unencrypted database with a key fails. So an existing database
 * without a stored key keeps running unencrypted ([Resolution.LegacyNoKey])
 * and is flagged in prefs for a later re-encrypt action; only fresh
 * databases are encrypted from day one. No forced re-login on upgrade.
 *
 * This file is pure JVM (no Android classes) so it is covered by the
 * off-Gradle pure suite. `javax.crypto` and `java.util.Base64` need
 * API 26+; the app's minSdk is 26.
 */
object TdlibDatabaseKey {
    /** Database key size in bytes (256-bit). */
    const val KEY_BYTES: Int = 32

    /** GCM authentication tag size in bits. */
    private const val GCM_TAG_BITS = 128

    /** GCM nonce size in bytes (96-bit, fresh random per wrap). */
    private const val GCM_IV_BYTES = 12

    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val STORAGE_VERSION = "v1"

    /** What to pass to TDLib for this launch, decided from the on-disk state. */
    sealed interface Resolution {
        /** Pass this key as `databaseEncryptionKey`. */
        data class UseKey(
            val key: ByteArray,
        ) : Resolution

        /** Existing database, no stored key: keep it unencrypted. */
        object LegacyNoKey : Resolution

        /** No database yet: generate a key, persist it, use it. */
        object GenerateNew : Resolution

        /**
         * A stored key blob exists but cannot be decrypted: the encrypted
         * database it protects can never be opened again. Wipe the
         * database, generate a fresh key, persist it, use it.
         */
        object KeyLostReset : Resolution

        /**
         * The Keystore wrapping key is unavailable right now: pass no key,
         * wipe nothing, change nothing. A later launch retries.
         */
        object DeferUnencrypted : Resolution
    }

    /** A fresh random database key. */
    fun generate(): ByteArray {
        val key = ByteArray(KEY_BYTES)
        SecureRandom().nextBytes(key)
        return key
    }

    /**
     * Wrap [key] for storage: AES-GCM under [wrappingKey], returned as
     * `v1.<base64 iv>.<base64 ciphertext+tag>`. Null when [key] is not
     * [KEY_BYTES] long or the cipher fails — never throws.
     */
    fun encryptForStorage(
        key: ByteArray,
        wrappingKey: SecretKey,
    ): String? {
        if (key.size != KEY_BYTES) return null
        return try {
            val iv = ByteArray(GCM_IV_BYTES)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(key)
            val encoder = Base64.getEncoder().withoutPadding()
            "$STORAGE_VERSION.${encoder.encodeToString(iv)}.${encoder.encodeToString(ciphertext)}"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Unwrap a blob produced by [encryptForStorage]. Returns the 32-byte
     * key, or null for a null/malformed/tampered blob, a wrong wrapping
     * key, or a decrypted value of the wrong length — never throws.
     */
    fun decryptFromStorage(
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
            val key = cipher.doFinal(ciphertext)
            if (key.size != KEY_BYTES) null else key
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decide what to pass to TDLib.
     *
     * @param dbExisted whether the `tdlib_<apiId>` directory already exists
     *   (i.e. a previous run may have created a database in it).
     * @param storedKey the decrypted stored key, or null when there is no
     *   stored blob or it could not be decrypted.
     * @param hadStoredBlob whether a stored key blob exists at all.
     * @param wrappingAvailable whether the Keystore wrapping key could be
     *   obtained (false = transient Keystore failure).
     */
    fun resolve(
        dbExisted: Boolean,
        storedKey: ByteArray?,
        hadStoredBlob: Boolean,
        wrappingAvailable: Boolean,
    ): Resolution {
        if (storedKey != null) return Resolution.UseKey(storedKey)
        if (!wrappingAvailable) return Resolution.DeferUnencrypted
        if (hadStoredBlob) return Resolution.KeyLostReset
        return if (dbExisted) Resolution.LegacyNoKey else Resolution.GenerateNew
    }
}

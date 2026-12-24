// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKey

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
 * quarantining (renaming, never deleting) the now-unopenable
 * database and starting fresh (re-login; messages re-sync from
 * Telegram's servers). The quarantined copy stays on disk so a
 * session-backup key restore or manual recovery can still reach
 * the old session; deleting it is the user's call, not a launch
 * side effect (Joe, Dec 24 2026: stay signed in across restarts).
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
         * database it protects cannot be opened with any key we hold.
         * Quarantine it by rename (never delete), generate a fresh
         * key, persist it, use it. If the rename fails, change
         * nothing and retry next launch.
         */
        object KeyLostReset : Resolution

        /**
         * The Keystore wrapping key is unavailable right now and no
         * stored key blob exists, so the database (if any) is
         * unencrypted: pass no key, wipe nothing, change nothing.
         * A later launch retries.
         */
        object DeferUnencrypted : Resolution

        /**
         * A stored key blob exists — the database is encrypted —
         * but its key cannot be obtained this launch (Keystore
         * wrapping unavailable). Passing an empty key would make
         * TDLib fail to open the saved session and look logged
         * out, and creating a fresh database would shadow it.
         * Do not start TDLib at all this launch; change nothing,
         * surface the locked session, retry next launch.
         */
        object SessionLocked : Resolution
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
        return AesGcmEnvelopeCodec.wrap(key, wrappingKey)
    }

    /**
     * Unwrap a blob produced by [encryptForStorage]. Returns the 32-byte
     * key, or null for a null/malformed/tampered blob, a wrong wrapping
     * key, or a decrypted value of the wrong length — never throws.
     */
    fun decryptFromStorage(
        stored: String?,
        wrappingKey: SecretKey,
    ): ByteArray? = AesGcmEnvelopeCodec.unwrap(stored, wrappingKey)?.takeIf { it.size == KEY_BYTES }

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
        if (!wrappingAvailable) {
            // A stored blob means an encrypted database: an empty
            // key cannot open it, so lock this launch instead of
            // looking logged out. No blob means unencrypted, where
            // an empty key is correct.
            return if (hadStoredBlob) Resolution.SessionLocked else Resolution.DeferUnencrypted
        }
        if (hadStoredBlob) return Resolution.KeyLostReset
        return if (dbExisted) Resolution.LegacyNoKey else Resolution.GenerateNew
    }

    /**
     * Move [dbDir] aside to a sibling named
     * `<name>.keylost-<timestampMillis>` (suffix `-2`, `-3`, ...
     * while that name is taken) so a fresh database can start at
     * the original path without destroying the old session.
     * Returns the quarantine directory, or null when [dbDir] does
     * not exist or the rename fails — the caller must treat a
     * still-existing [dbDir] after this call as "do not proceed".
     * Never deletes anything.
     */
    fun quarantineDatabaseDir(
        dbDir: File,
        timestampMillis: Long,
    ): File? {
        if (!dbDir.exists()) return null
        val parent = dbDir.parentFile ?: return null
        var target = File(parent, "${dbDir.name}.keylost-$timestampMillis")
        var suffix = 2
        while (target.exists()) {
            target = File(parent, "${dbDir.name}.keylost-$timestampMillis-$suffix")
            suffix++
        }
        return if (dbDir.renameTo(target)) target else null
    }
}

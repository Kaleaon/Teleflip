// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.teleflip.app.report.AdbReporter
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Android Keystore-backed storage for TeleFlip's small credentials
 * (SEC-04): the Telegram `api_id` / `api_hash` and the passcode hash.
 *
 * Each value is wrapped with AES-GCM under a key held in the Android
 * Keystore (alias `teleflip_credentials_wrapping_key`, generated on
 * first use, no user authentication required so credentials are
 * readable at app launch). Only the wrapped blob is kept in plain
 * prefs — the ciphertext there is useless without the Keystore key,
 * which never leaves the Keystore. No new dependency: Keystore is
 * framework API 18+, AES-GCM Keystore keys need API 23+, minSdk is 26.
 * This mirrors [DatabaseKeyStore] (SEC-03) with a separate alias and
 * prefs keys, so a lost TDLib key and a lost credentials key fail
 * independently.
 *
 * Migration is lazy: [getApiId], [getApiHash] and [getPasscodeHash]
 * encrypt a plaintext value still in `teleflip_prefs` on first read
 * and delete the plaintext key only after the encrypted blob persisted
 * and re-decrypted successfully (see [CredentialEnvelope]). If the
 * Keystore is transiently unavailable, reads fall back to the
 * plaintext value and writes keep the value in plaintext rather than
 * losing it; the next launch retries the migration. A stored blob that
 * can no longer be decrypted means the credential is treated as unset
 * (API credentials fall back to the compiled-in BuildVars values, the
 * passcode lock reads as disabled) — see [CredentialEnvelope] for the
 * trade-off. Setters never leave a stale encrypted blob beside a fresh
 * plaintext value: a failed encryption removes the blob first.
 */
object CredentialStore {
    /** Plaintext keys, kept for migration reads only. */
    private const val PLAIN_API_ID = "api_id"
    private const val PLAIN_API_HASH = "api_hash"
    private const val PLAIN_PASSCODE_HASH = "pref_passcode_hash"

    /** Encrypted-blob keys (only the `v1.<iv>.<ciphertext>` blob lives here). */
    private const val ENC_API_ID = "pref_cred_api_id_enc_v1"
    private const val ENC_API_HASH = "pref_cred_api_hash_enc_v1"
    private const val ENC_PASSCODE_HASH = "pref_cred_passcode_hash_enc_v1"

    /** The stored Telegram API id, or null when unset or unrecoverable. */
    fun getApiId(context: Context): Int? {
        val value =
            CredentialStorage.getStringCredential(context, ENC_API_ID, PLAIN_API_ID) { prefs ->
                if (prefs.contains(PLAIN_API_ID)) {
                    try {
                        prefs.getInt(PLAIN_API_ID, 0).toString()
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            } ?: return null
        return value.toIntOrNull()
    }

    /** Store the Telegram API id, encrypted when the Keystore allows it. */
    fun setApiId(
        context: Context,
        value: Int,
    ) {
        CredentialStorage.setIntCredential(context, ENC_API_ID, PLAIN_API_ID, value)
    }

    /** The stored Telegram API hash, or null when unset or unrecoverable. */
    fun getApiHash(context: Context): String? =
        CredentialStorage.getStringCredential(context, ENC_API_HASH, PLAIN_API_HASH) { prefs ->
            prefs.getString(PLAIN_API_HASH, null)
        }

    /** Store the Telegram API hash, encrypted when the Keystore allows it. */
    fun setApiHash(
        context: Context,
        value: String,
    ) {
        CredentialStorage.setStringCredential(context, ENC_API_HASH, PLAIN_API_HASH, value)
    }

    /** The stored (salted, SEC-06) passcode hash, or null when unset or unrecoverable. */
    fun getPasscodeHash(context: Context): String? =
        CredentialStorage.getStringCredential(context, ENC_PASSCODE_HASH, PLAIN_PASSCODE_HASH) { prefs ->
            prefs.getString(PLAIN_PASSCODE_HASH, null)
        }

    /** Store the passcode hash, encrypted when the Keystore allows it. */
    fun setPasscodeHash(
        context: Context,
        value: String,
    ) {
        CredentialStorage.setStringCredential(context, ENC_PASSCODE_HASH, PLAIN_PASSCODE_HASH, value)
    }

    /** Remove the passcode hash from both the encrypted and plaintext stores. */
    fun clearPasscodeHash(context: Context) {
        val prefs = CredentialStorage.getPrefs(context)
        prefs
            .edit()
            .remove(ENC_PASSCODE_HASH)
            .remove(PLAIN_PASSCODE_HASH)
            .apply()
        CredentialStorage.markAbsent(ENC_PASSCODE_HASH)
    }

    internal var wrappingKeyProviderForTesting: (() -> SecretKey?)? = null
    internal val unwrapCountForTesting = AtomicInteger(0)
    internal val wrappingKeyLookupCountForTesting = AtomicInteger(0)

    /** Reset in-memory caches and counters so unit tests start with clean state. */
    internal fun clearCacheForTesting() {
        CredentialStorage.clearCache()
        unwrapCountForTesting.set(0)
        wrappingKeyLookupCountForTesting.set(0)
    }

    /**
     * Generic Keystore-backed string/int credential storage: prefs
     * access, the wrapping-key lifecycle, and the encrypted-blob
     * round-trip. Split out of [CredentialStore] so the public object
     * holds only the per-credential accessors.
     */
    private object CredentialStorage {
        private const val PREFS_NAME = "teleflip_prefs"

        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "teleflip_credentials_wrapping_key"
        private const val TAG = "CredentialStore"

        private sealed interface CachedCredential {
            data class Present(
                val value: String,
            ) : CachedCredential

            object Absent : CachedCredential
        }

        @Volatile
        private var cachedWrappingKey: SecretKey? = null
        private val credentialCache = ConcurrentHashMap<String, CachedCredential>()

        fun clearCache() {
            cachedWrappingKey = null
            credentialCache.clear()
        }

        fun markAbsent(encryptedKey: String) {
            credentialCache[encryptedKey] = CachedCredential.Absent
        }

        fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun getStringCredential(
            context: Context,
            encryptedKey: String,
            plaintextKey: String,
            readPlaintext: (SharedPreferences) -> String?,
        ): String? {
            credentialCache[encryptedKey]?.let { cached ->
                return (cached as? CachedCredential.Present)?.value
            }
            val prefs = getPrefs(context)
            val wrappingKey = getOrCreateWrappingKey()
            val storedBlob = prefs.getString(encryptedKey, null)
            val decrypted =
                if (storedBlob != null && wrappingKey != null) {
                    unwrapCountForTesting.incrementAndGet()
                    CredentialEnvelope.unwrap(storedBlob, wrappingKey)?.let { CredentialEnvelope.decode(it) }
                } else {
                    null
                }
            val plaintext =
                try {
                    readPlaintext(prefs)
                } catch (_: Exception) {
                    null
                }
            return when (
                val resolution =
                    CredentialEnvelope.resolve(decrypted, storedBlob != null, plaintext, wrappingKey != null)
            ) {
                is CredentialEnvelope.Resolution.UseEncrypted -> {
                    credentialCache[encryptedKey] = CachedCredential.Present(resolution.value)
                    resolution.value
                }
                is CredentialEnvelope.Resolution.MigratePlaintext -> {
                    if (wrappingKey != null && storeEncrypted(prefs, encryptedKey, resolution.value, wrappingKey)) {
                        prefs.edit().remove(plaintextKey).apply()
                    } else {
                        Log.w(TAG, "Could not persist encrypted credential; plaintext kept for retry")
                    }
                    credentialCache[encryptedKey] = CachedCredential.Present(resolution.value)
                    resolution.value
                }
                is CredentialEnvelope.Resolution.UsePlaintext -> {
                    credentialCache[encryptedKey] = CachedCredential.Present(resolution.value)
                    resolution.value
                }
                CredentialEnvelope.Resolution.KeyLost -> {
                    cachedWrappingKey = null
                    credentialCache.remove(encryptedKey)
                    Log.w(TAG, "Stored credential blob ($encryptedKey) is unrecoverable; treating credential as unset")
                    AdbReporter.reportWarning(TAG, "Stored credential ($encryptedKey) unrecoverable; treated as unset")
                    null
                }
                CredentialEnvelope.Resolution.Absent -> {
                    credentialCache[encryptedKey] = CachedCredential.Absent
                    null
                }
            }
        }

        fun setStringCredential(
            context: Context,
            encryptedKey: String,
            plaintextKey: String,
            value: String,
        ) {
            val prefs = getPrefs(context)
            val wrappingKey = getOrCreateWrappingKey()
            if (wrappingKey != null && storeEncrypted(prefs, encryptedKey, value, wrappingKey)) {
                prefs.edit().remove(plaintextKey).apply()
            } else {
                // Keystore unavailable: keep the value in plaintext rather
                // than losing it, and drop any stale blob so the plaintext
                // is the single source of truth for the next read.
                Log.w(TAG, "Could not encrypt credential; storing plaintext for this write")
                prefs
                    .edit()
                    .remove(encryptedKey)
                    .putString(plaintextKey, value)
                    .apply()
            }
            credentialCache[encryptedKey] = CachedCredential.Present(value)
        }

        fun setIntCredential(
            context: Context,
            encryptedKey: String,
            plaintextKey: String,
            value: Int,
        ) {
            val prefs = getPrefs(context)
            val wrappingKey = getOrCreateWrappingKey()
            val encoded = value.toString()
            if (wrappingKey != null && storeEncrypted(prefs, encryptedKey, encoded, wrappingKey)) {
                prefs.edit().remove(plaintextKey).apply()
            } else {
                Log.w(TAG, "Could not encrypt credential; storing plaintext for this write")
                prefs
                    .edit()
                    .remove(encryptedKey)
                    .putInt(plaintextKey, value)
                    .apply()
            }
            credentialCache[encryptedKey] = CachedCredential.Present(encoded)
        }

        /**
         * Wrap [value] and persist the blob, then verify the persisted blob
         * decrypts back to [value]. False when wrapping or the round-trip
         * check fails — the caller must not delete the plaintext then.
         */
        private fun storeEncrypted(
            prefs: SharedPreferences,
            encryptedKey: String,
            value: String,
            wrappingKey: SecretKey,
        ): Boolean {
            val blob = CredentialEnvelope.wrap(CredentialEnvelope.encode(value), wrappingKey)
            val verified =
                if (blob != null) {
                    try {
                        prefs.edit().putString(encryptedKey, blob).apply()
                        val check = prefs.getString(encryptedKey, null)
                        CredentialEnvelope.unwrap(check, wrappingKey)?.let { CredentialEnvelope.decode(it) } == value
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    false
                }
            if (!verified) {
                cachedWrappingKey = null
            }
            return verified
        }

        private fun getOrCreateWrappingKey(): SecretKey? {
            cachedWrappingKey?.let { return it }
            wrappingKeyLookupCountForTesting.incrementAndGet()
            val key =
                wrappingKeyProviderForTesting?.invoke()
                    ?: loadOrGenerateKeystoreKey()
            if (key != null) {
                cachedWrappingKey = key
            }
            return key
        }

        private fun loadOrGenerateKeystoreKey(): SecretKey? {
            return try {
                val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER)
                keyStore.load(null)
                (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
                val spec =
                    KeyGenParameterSpec
                        .Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                generator.init(spec)
                generator.generateKey()
            } catch (_: Exception) {
                null
            }
        }
    }
}

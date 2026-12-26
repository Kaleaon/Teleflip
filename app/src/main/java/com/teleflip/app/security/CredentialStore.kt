// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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

    internal const val KEY_LOST_RETRY_COOLDOWN_MS = 60_000L

    private val warmScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                CoroutineFailureHandler.handler("CredentialStore"),
        )
    private val passcodeWarmInFlight = AtomicBoolean(false)

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    internal var timeProviderForTesting: () -> Long = System::currentTimeMillis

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

    /**
     * Fast, non-blocking check for whether a passcode hash is present.
     * Uses the in-memory cache when warm; when cold, checks whether a stored
     * key exists in SharedPreferences and triggers async pre-warming on
     * [dispatcher] without running Keystore IPC or AES-GCM decryption on the
     * caller thread.
     */
    fun hasPasscodeHashNonBlocking(
        context: Context,
        dispatcher: CoroutineDispatcher = ioDispatcher,
    ): Boolean =
        when (CredentialStorage.peekCredentialPresence(context, ENC_PASSCODE_HASH, PLAIN_PASSCODE_HASH)) {
            CredentialStorage.Presence.PRESENT -> true
            CredentialStorage.Presence.ABSENT -> false
            CredentialStorage.Presence.KEY_LOST_FRESH -> false
            CredentialStorage.Presence.KEY_LOST_EXPIRED -> {
                warmPasscodeHashAsync(context, dispatcher)
                false
            }
            CredentialStorage.Presence.COLD_PRESENT -> {
                warmPasscodeHashAsync(context, dispatcher)
                true
            }
        }

    /**
     * Pre-warm the encrypted passcode hash off the main thread so startup
     * lock checks and subsequent unlock verification avoid blocking UI work.
     */
    fun warmPasscodeHashAsync(
        context: Context,
        dispatcher: CoroutineDispatcher = ioDispatcher,
    ) {
        if (CredentialStorage.isFresh(ENC_PASSCODE_HASH) || !passcodeWarmInFlight.compareAndSet(false, true)) {
            return
        }
        val appContext = context.applicationContext ?: context
        val generation = CredentialStorage.cacheGeneration.get()
        warmScope.launch(dispatcher) {
            try {
                if (CredentialStorage.cacheGeneration.get() == generation) {
                    getPasscodeHash(appContext)
                }
            } finally {
                passcodeWarmInFlight.set(false)
            }
        }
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
        passcodeWarmInFlight.set(false)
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

        private const val KEY_ALIAS = "teleflip_credentials_wrapping_key"
        private const val TAG = "CredentialStore"

        enum class Presence {
            PRESENT,
            ABSENT,
            KEY_LOST_FRESH,
            KEY_LOST_EXPIRED,
            COLD_PRESENT,
        }

        private sealed interface CachedCredential {
            data class Present(
                val value: String,
            ) : CachedCredential

            object Absent : CachedCredential

            data class KeyLost(
                val failedAtMs: Long,
            ) : CachedCredential
        }

        @Volatile
        private var cachedWrappingKey: SecretKey? = null
        private val credentialCache = ConcurrentHashMap<String, CachedCredential>()
        val cacheGeneration = AtomicInteger(0)

        fun clearCache() {
            cacheGeneration.incrementAndGet()
            cachedWrappingKey = null
            credentialCache.clear()
        }

        fun markAbsent(encryptedKey: String) {
            cacheGeneration.incrementAndGet()
            credentialCache[encryptedKey] = CachedCredential.Absent
        }

        fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun isFresh(encryptedKey: String): Boolean =
            when (val cached = credentialCache[encryptedKey]) {
                is CachedCredential.Present, CachedCredential.Absent -> true
                is CachedCredential.KeyLost -> {
                    val elapsed = timeProviderForTesting() - cached.failedAtMs
                    elapsed in 0 until KEY_LOST_RETRY_COOLDOWN_MS
                }
                null -> false
            }

        fun peekCredentialPresence(
            context: Context,
            encryptedKey: String,
            plaintextKey: String,
        ): Presence {
            val cached = credentialCache[encryptedKey]
            return when (cached) {
                is CachedCredential.Present -> Presence.PRESENT
                CachedCredential.Absent -> Presence.ABSENT
                is CachedCredential.KeyLost -> {
                    val elapsed = timeProviderForTesting() - cached.failedAtMs
                    if (elapsed in 0 until KEY_LOST_RETRY_COOLDOWN_MS) {
                        Presence.KEY_LOST_FRESH
                    } else {
                        Presence.KEY_LOST_EXPIRED
                    }
                }
                null -> {
                    val prefs = getPrefs(context)
                    if (prefs.contains(encryptedKey) || prefs.contains(plaintextKey)) {
                        Presence.COLD_PRESENT
                    } else {
                        Presence.ABSENT
                    }
                }
            }
        }

        fun getStringCredential(
            context: Context,
            encryptedKey: String,
            plaintextKey: String,
            readPlaintext: (SharedPreferences) -> String?,
        ): String? {
            if (isFresh(encryptedKey)) {
                return (credentialCache[encryptedKey] as? CachedCredential.Present)?.value
            }
            val startGeneration = cacheGeneration.get()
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
            val plaintext = runCatching { readPlaintext(prefs) }.getOrNull()
            val resolution = CredentialEnvelope.resolve(decrypted, storedBlob != null, plaintext, wrappingKey != null)
            val (result, cacheEntry) =
                when (resolution) {
                    is CredentialEnvelope.Resolution.UseEncrypted ->
                        resolution.value to CachedCredential.Present(resolution.value)
                    is CredentialEnvelope.Resolution.MigratePlaintext -> {
                        if (wrappingKey != null && storeEncrypted(prefs, encryptedKey, resolution.value, wrappingKey)) {
                            prefs.edit().remove(plaintextKey).apply()
                        } else {
                            Log.w(TAG, "Could not persist encrypted credential; plaintext kept for retry")
                        }
                        resolution.value to CachedCredential.Present(resolution.value)
                    }
                    is CredentialEnvelope.Resolution.UsePlaintext ->
                        resolution.value to CachedCredential.Present(resolution.value)
                    CredentialEnvelope.Resolution.KeyLost -> {
                        cachedWrappingKey = null
                        Log.w(TAG, "Stored credential blob ($encryptedKey) is unrecoverable; treating credential as unset")
                        AdbReporter.reportWarning(TAG, "Stored credential ($encryptedKey) unrecoverable; treated as unset")
                        null to CachedCredential.KeyLost(timeProviderForTesting())
                    }
                    CredentialEnvelope.Resolution.Absent -> null to CachedCredential.Absent
                }
            if (cacheGeneration.get() == startGeneration) {
                credentialCache[encryptedKey] = cacheEntry
            }
            return result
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
            cacheGeneration.incrementAndGet()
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
            cacheGeneration.incrementAndGet()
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
                    ?: AndroidKeystoreWrappingKey.loadOrGenerate(KEY_ALIAS)
            if (key != null) {
                cachedWrappingKey = key
            }
            return key
        }
    }
}

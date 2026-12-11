// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.report.AdbReporter
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Android Keystore-backed storage for the TDLib database key (SEC-03).
 *
 * The 32-byte database key is wrapped with AES-GCM under a key held in
 * the Android Keystore (alias `teleflip_tdlib_wrapping_key`, generated
 * on first use, no user authentication required so TDLib can start at
 * app launch). Only the wrapped blob is kept in plain prefs — the
 * ciphertext there is useless without the Keystore key, which never
 * leaves the Keystore. No new dependency: Keystore is framework API 18+,
 * AES-GCM Keystore keys need API 23+, minSdk is 26.
 *
 * Key loss is handled, not ignored: if the stored blob cannot be
 * decrypted (Keystore key invalidated or blob corrupt), the encrypted
 * database it protects can never be opened again, so
 * [resolveDatabaseKey] wipes the database directory and generates a
 * fresh key — the user re-logs in and messages re-sync. If the Keystore
 * itself is transiently unavailable, nothing is wiped and the database
 * is left unencrypted for that launch; the next launch retries.
 */
object DatabaseKeyStore {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val PREF_ENCRYPTED_DB_KEY = "pref_tdlib_db_key_enc_v1"
    private const val PREF_DB_LEGACY_UNENCRYPTED = "pref_tdlib_db_legacy_unencrypted"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "teleflip_tdlib_wrapping_key"
    private const val TAG = "DatabaseKeyStore"

    private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * True when the current TDLib database was created without encryption
     * (legacy install, SEC-03 migration). A later run can offer a
     * re-encrypt action (wipe + re-login) when this is true.
     */
    fun isLegacyUnencrypted(
        context: Context,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): Boolean = getPrefs(context).getBoolean(AccountSlotPolicy.legacyUnencryptedPrefName(slot), false)

    /**
     * Resolve the key bytes to pass as TDLib's `databaseEncryptionKey`
     * for this launch (empty array = no encryption, legacy database).
     * [dbDir] is the `tdlib_<apiId>` directory after the legacy rename
     * and before `mkdirs()`; this call may delete it (key-lost reset)
     * or leave it untouched.
     */
    fun resolveDatabaseKey(
        context: Context,
        dbDir: File,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): ByteArray {
        // Multi-account (B12): each slot wraps its own database
        // key under the shared Keystore wrapping key; slot 1 keeps
        // the original SEC-03 pref names.
        val keyPref = AccountSlotPolicy.dbKeyPrefName(slot)
        val legacyPref = AccountSlotPolicy.legacyUnencryptedPrefName(slot)
        val dbExisted = dbDir.exists()
        val wrappingKey = getOrCreateWrappingKey()
        val storedBlob = getPrefs(context).getString(keyPref, null)
        val storedKey =
            if (storedBlob != null && wrappingKey != null) {
                TdlibDatabaseKey.decryptFromStorage(storedBlob, wrappingKey)
            } else {
                null
            }
        return when (
            val resolution =
                TdlibDatabaseKey.resolve(dbExisted, storedKey, storedBlob != null, wrappingKey != null)
        ) {
            is TdlibDatabaseKey.Resolution.UseKey -> resolution.key
            TdlibDatabaseKey.Resolution.LegacyNoKey -> {
                getPrefs(context).edit().putBoolean(legacyPref, true).apply()
                ByteArray(0)
            }
            TdlibDatabaseKey.Resolution.GenerateNew -> {
                val fresh = TdlibDatabaseKey.generate()
                if (wrappingKey != null && storeKey(context, fresh, wrappingKey, keyPref)) {
                    getPrefs(context).edit().remove(legacyPref).apply()
                    fresh
                } else {
                    // Could not persist the key: fall back to an unencrypted
                    // database rather than encrypting with a key we cannot
                    // recover next launch (that would brick the session).
                    Log.w(TAG, "Could not persist new TDLib database key; leaving database unencrypted")
                    ByteArray(0)
                }
            }
            TdlibDatabaseKey.Resolution.KeyLostReset -> {
                // The stored blob is undecryptable, so the encrypted
                // database it protects can never be opened again.
                Log.w(TAG, "Stored TDLib database key is unrecoverable; resetting database (re-login required)")
                AdbReporter.reportWarning(TAG, "TDLib database key lost; database reset, re-login required")
                val fresh = TdlibDatabaseKey.generate()
                if (wrappingKey != null && storeKey(context, fresh, wrappingKey, keyPref)) {
                    dbDir.deleteRecursively()
                    getPrefs(context).edit().remove(legacyPref).apply()
                    fresh
                } else {
                    // Key unrecoverable AND replacement unpersistable: do
                    // not wipe — leave the database for a later launch to
                    // retry rather than destroying it with no way forward.
                    Log.w(TAG, "Could not persist replacement TDLib database key; database left untouched")
                    ByteArray(0)
                }
            }
            TdlibDatabaseKey.Resolution.DeferUnencrypted -> {
                Log.w(TAG, "Android Keystore unavailable; leaving TDLib database unencrypted for this launch")
                ByteArray(0)
            }
        }
    }

    /**
     * The raw database key for an SD-card session backup (parity A1;
     * per account slot since B12 slice 3b),
     * or null when there is no exportable key: legacy unencrypted
     * database (no stored blob), an undecryptable blob, or the
     * Keystore being unavailable. Never generates a key — a backup
     * must carry the key the current database actually uses.
     *
     * The returned bytes are the session's master secret: the caller
     * writes them only into the user-confirmed backup folder (see
     * [DatabaseKeyBackup]) and never logs them.
     */
    fun exportRawKeyForBackup(
        context: Context,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): ByteArray? {
        val storedBlob = getPrefs(context).getString(AccountSlotPolicy.dbKeyPrefName(slot), null) ?: return null
        val wrappingKey = getOrCreateWrappingKey() ?: return null
        return TdlibDatabaseKey.decryptFromStorage(storedBlob, wrappingKey)
    }

    /**
     * Adopt a raw database key restored from an SD-card session
     * backup (parity A1): wrap it under this install's Keystore key
     * and store it as the current database key, clearing the legacy
     * flag. Returns false — changing nothing — when [key] is not
     * [TdlibDatabaseKey.KEY_BYTES] long, the Keystore is unavailable,
     * or the wrapped blob cannot be persisted.
     *
     * Caller duties: restore the backed-up database directory to
     * match this key and do both before TDLib starts; importing a
     * key that does not match the database on disk makes that
     * database unopenable ([resolveDatabaseKey] then resets it and
     * the user re-logs in — recoverable, but the restore is lost).
     */
    fun importRawKeyFromBackup(
        context: Context,
        key: ByteArray,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): Boolean {
        if (key.size != TdlibDatabaseKey.KEY_BYTES) return false
        val wrappingKey = getOrCreateWrappingKey() ?: return false
        val blob = TdlibDatabaseKey.encryptForStorage(key, wrappingKey) ?: return false
        // Write the prefs FILE directly, never through
        // SharedPreferences (A1 step 4b): the restore just swapped
        // the prefs files on disk, so the in-memory cache holds
        // pre-restore values and an editor apply() would write that
        // stale map back over the restored settings — asynchronously,
        // so the process restart that follows a restore could kill
        // it before it lands. The caller restarts the process right
        // after this returns true.
        val prefsFile = File(context.dataDir, "shared_prefs/$PREFS_NAME.xml")
        return try {
            val current = if (prefsFile.isFile) prefsFile.readText() else "<map/>"
            val edited =
                PrefsXmlEditor.remove(
                    PrefsXmlEditor.setString(current, AccountSlotPolicy.dbKeyPrefName(slot), blob),
                    AccountSlotPolicy.legacyUnencryptedPrefName(slot),
                )
            prefsFile.parentFile?.mkdirs()
            val tmp = File(prefsFile.parentFile, prefsFile.name + ".tmp")
            tmp.writeText(edited)
            if (!tmp.renameTo(prefsFile)) {
                tmp.delete()
                return false
            }
            Log.i(TAG, "TDLib database key imported from session backup")
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun storeKey(
        context: Context,
        key: ByteArray,
        wrappingKey: SecretKey,
        keyPref: String = PREF_ENCRYPTED_DB_KEY,
    ): Boolean {
        val blob = TdlibDatabaseKey.encryptForStorage(key, wrappingKey) ?: return false
        return try {
            getPrefs(context).edit().putString(keyPref, blob).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun getOrCreateWrappingKey(): SecretKey? {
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

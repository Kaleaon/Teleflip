// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.report.AdbReporter
import java.io.File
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
 * database it protects cannot be opened with any key we hold, so
 * [resolveDatabaseKey] quarantines the database directory by rename
 * (never deletes it — Joe, Dec 24 2026: stay signed in across
 * restarts/updates) and generates a fresh key — the user re-logs in
 * and messages re-sync, while the old session stays on disk for a
 * session-backup restore. If the Keystore itself is transiently
 * unavailable, nothing is moved and the database is left unencrypted
 * for that launch; the next launch retries.
 */
object DatabaseKeyStore {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val PREF_ENCRYPTED_DB_KEY = "pref_tdlib_db_key_enc_v1"
    private const val PREF_DB_LEGACY_UNENCRYPTED = "pref_tdlib_db_legacy_unencrypted"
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
     * Null means the saved session is encrypted but its key cannot
     * be obtained this launch: the caller must not start TDLib at
     * all (an empty key cannot open the database and would look
     * logged out; a fresh database would shadow the saved one).
     * [dbDir] is the `tdlib_<apiId>` directory after the legacy rename
     * and before `mkdirs()`; this call may quarantine it by rename
     * (key-lost reset) or leave it untouched. It never deletes it.
     */
    fun resolveDatabaseKey(
        context: Context,
        dbDir: File,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): ByteArray? {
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
            TdlibDatabaseKey.Resolution.KeyLostReset ->
                keyLostReset(context, dbDir, wrappingKey, keyPref, legacyPref)
            TdlibDatabaseKey.Resolution.DeferUnencrypted -> {
                Log.w(TAG, "Android Keystore unavailable; leaving TDLib database unencrypted for this launch")
                ByteArray(0)
            }
            TdlibDatabaseKey.Resolution.SessionLocked -> {
                Log.w(TAG, "Android Keystore unavailable and database is encrypted; session locked this launch")
                AdbReporter.reportWarning(TAG, "TDLib session locked: Keystore unavailable, database untouched")
                null
            }
        }
    }

    private fun keyLostReset(
        context: Context,
        dbDir: File,
        wrappingKey: SecretKey?,
        keyPref: String,
        legacyPref: String,
    ): ByteArray? {
        // The stored blob is undecryptable, so the encrypted
        // database it protects cannot be opened with any key
        // we hold. Quarantine it by rename BEFORE replacing
        // the stored blob: if the rename fails, blob and
        // database stay exactly as they were and the next
        // launch retries. Never delete the old session —
        // a session-backup key restore can still reach it.
        val quarantined =
            TdlibDatabaseKey.quarantineDatabaseDir(dbDir, System.currentTimeMillis())
        return if (dbDir.exists()) {
            // Still the encrypted database at its path: an
            // empty key cannot open it, so lock this
            // launch rather than looking logged out.
            Log.w(TAG, "Could not quarantine TDLib database; leaving it and the stored key untouched")
            AdbReporter.reportWarning(TAG, "TDLib database key lost; quarantine failed, database left untouched")
            null
        } else {
            Log.w(TAG, "Stored TDLib database key is unrecoverable; database quarantined (re-login required)")
            AdbReporter.reportWarning(TAG, "TDLib database key lost; database quarantined, re-login required")
            if (quarantined != null) {
                Log.w(TAG, "Quarantined database kept at ${quarantined.name}")
            }
            val fresh = TdlibDatabaseKey.generate()
            if (wrappingKey != null && storeKey(context, fresh, wrappingKey, keyPref)) {
                getPrefs(context).edit().remove(legacyPref).apply()
                fresh
            } else {
                // Replacement key unpersistable: the old
                // database is safely quarantined and the old
                // blob still stored, so the next launch
                // retries the reset from a clean path. Lock
                // this launch: starting unencrypted now
                // would create a fresh database the next
                // launch's reset would quarantine — possibly
                // with a new login inside it.
                Log.w(TAG, "Could not persist replacement TDLib database key; retry next launch")
                null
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

    private fun getOrCreateWrappingKey(): SecretKey? = AndroidKeystoreWrappingKey.loadOrGenerate(KEY_ALIAS)
}

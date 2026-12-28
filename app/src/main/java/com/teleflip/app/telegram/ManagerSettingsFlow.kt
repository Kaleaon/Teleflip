package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.TranslationLanguagePolicy
import com.teleflip.app.security.CredentialStore

/**
 * Settings-backed manager properties (API credentials,
 * keypad timeout, background-push toggle), extracted
 * verbatim from TelegramManager (CODE-01 slice 139).
 * TelegramManager keeps delegating property stubs; the
 * application context and shared prefs arrive as seams.
 */
class ManagerSettingsFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
) {
    // Telegram API credentials (SEC-04): stored encrypted under a
    // Keystore-held wrapping key via CredentialStore; a plaintext
    // value from an older install is migrated on first read. A null
    // read (unset, or Keystore key lost) falls back to the compiled-in
    // BuildVars values, exactly as the old plaintext read did.
    var apiId: Int
        get() {
            val v = CredentialStore.getApiId(context)
            if (v != null && v !in setOf(0, 21724, 4)) return v
            return org.telegram.messenger.BuildVars.APP_ID
        }
        set(value) = CredentialStore.setApiId(context, value)

    var apiHash: String
        get() {
            val h = CredentialStore.getApiHash(context)
            if (!h.isNullOrBlank() && h != "3e0cb5da6ec029b3a0b168a6b23d57f7" && h != "014b35b6184100b085b0d0572f9b5103") return h
            return org.telegram.messenger.BuildVars.APP_HASH
        }
        set(value) = CredentialStore.setApiHash(context, value)

    var keypadTimeoutMs: Long
        get() {
            return try {
                val v = prefs.getLong("keypad_timeout_ms", 500L)
                if (v == 300L || v == 500L || v == 900L) v else 500L
            } catch (e: Exception) {
                try {
                    val v = prefs.getInt("keypad_timeout_ms", 500).toLong()
                    if (v == 300L || v == 500L || v == 900L) v else 500L
                } catch (e2: Exception) {
                    500L
                }
            }
        }
        set(value) {
            val validValue = if (value == 300L || value == 500L || value == 900L) value else 500L
            prefs.edit().putLong("keypad_timeout_ms", validValue).apply()
        }

    var undoTimeoutSeconds: Int
        get() =
            try {
                val v = prefs.getInt(KEY_UNDO_TIMEOUT_SECONDS, DEFAULT_UNDO_TIMEOUT_SECONDS)
                if (v in VALID_UNDO_TIMEOUT_SECONDS) v else DEFAULT_UNDO_TIMEOUT_SECONDS
            } catch (_: Exception) {
                DEFAULT_UNDO_TIMEOUT_SECONDS
            }
        set(value) {
            val validValue =
                if (value in VALID_UNDO_TIMEOUT_SECONDS) value else DEFAULT_UNDO_TIMEOUT_SECONDS
            prefs.edit()?.putInt(KEY_UNDO_TIMEOUT_SECONDS, validValue)?.apply()
        }

    var backgroundPushEnabled: Boolean
        get() =
            try {
                prefs.getBoolean("bg_push_enabled", true)
            } catch (_: Exception) {
                true
            }
        set(value) {
            prefs.edit()?.putBoolean("bg_push_enabled", value)?.apply()
        }

    var singleKeyShortcutsEnabled: Boolean
        get() = KeypadShortcutPolicy.isEnabled(prefs)
        set(value) = KeypadShortcutPolicy.setEnabled(prefs, value)

    @Volatile
    private var cachedTranslationTargetLanguage: String? = null

    var translationTargetLanguage: String
        get() {
            cachedTranslationTargetLanguage?.let { return it }
            val resolved =
                try {
                    val stored = prefs.getString(KEY_TRANSLATION_TARGET_LANGUAGE, null)
                    TranslationLanguagePolicy.normalizeCode(stored)
                } catch (_: Exception) {
                    TranslationLanguagePolicy.defaultSystemLanguage()
                }
            cachedTranslationTargetLanguage = resolved
            return resolved
        }
        set(value) {
            val normalized = TranslationLanguagePolicy.normalizeCode(value)
            cachedTranslationTargetLanguage = normalized
            prefs.edit()?.putString(KEY_TRANSLATION_TARGET_LANGUAGE, normalized)?.apply()
        }

    fun resetTranslationTargetLanguageCache() {
        cachedTranslationTargetLanguage = null
    }

    companion object {
        const val KEY_TRANSLATION_TARGET_LANGUAGE = "translation_target_language"
        const val KEY_UNDO_TIMEOUT_SECONDS = "undo_timeout_seconds"
        const val UNDO_TIMEOUT_MANUAL_SECONDS = 0
        const val DEFAULT_UNDO_TIMEOUT_SECONDS = 5
        val VALID_UNDO_TIMEOUT_SECONDS = setOf(UNDO_TIMEOUT_MANUAL_SECONDS, DEFAULT_UNDO_TIMEOUT_SECONDS, 15, 30, 60)
    }
}

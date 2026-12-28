package com.teleflip.app.security

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PasscodeManager {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val PREF_PASSCODE_ENABLED = "pref_passcode_enabled"
    private const val PREF_AUTO_LOCK_TIMEOUT = "pref_passcode_timeout_sec"

    private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    const val TIMEOUT_IMMEDIATE = 0
    const val TIMEOUT_1_MIN = 60
    const val TIMEOUT_5_MIN = 300
    private const val MILLIS_PER_SEC = 1000L

    @Volatile
    private var isUnlockedSession = false

    @Volatile
    private var lastBackgroundTimestamp = 0L

    internal var defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    fun isEnabled(context: Context): Boolean {
        val prefs = getPrefs(context)
        // SEC-04: the hash lives encrypted in CredentialStore; a null
        // read means unset (or Keystore key lost — the lock reads as
        // disabled and the user re-sets the PIN).
        return prefs.getBoolean(PREF_PASSCODE_ENABLED, false) &&
            CredentialStore.hasPasscodeHashNonBlocking(context, ioDispatcher)
    }

    fun isLocked(context: Context): Boolean {
        if (isUnlockedSession) return false
        return isEnabled(context)
    }

    fun canAuthenticate(context: Context): Boolean {
        return try {
            val biometricManager = BiometricManager.from(context)
            biometricManager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    fun setPasscode(
        context: Context,
        pin: String,
    ) {
        val hash = PasscodeHash.hash(pin)
        val prefs = getPrefs(context)
        // SEC-04: the hash is stored encrypted; only the enabled flag
        // stays in plain prefs.
        CredentialStore.setPasscodeHash(context, hash)
        prefs
            .edit()
            .putBoolean(PREF_PASSCODE_ENABLED, true)
            .apply()
        isUnlockedSession = true
        lastBackgroundTimestamp = 0L
    }

    fun disablePasscode(context: Context) {
        val prefs = getPrefs(context)
        CredentialStore.clearPasscodeHash(context)
        prefs
            .edit()
            .putBoolean(PREF_PASSCODE_ENABLED, false)
            .apply()
        isUnlockedSession = true
        lastBackgroundTimestamp = 0L
    }

    fun verifyPasscode(
        context: Context,
        pin: String,
    ): Boolean {
        val savedHash = CredentialStore.getPasscodeHash(context) ?: return false
        // SEC-06 migration: a correct PIN against a legacy unsalted hash
        // upgrades the stored hash to the salted PBKDF2 format in place.
        // A migration failure must not break the unlock: the PIN was verified.
        PasscodeHash.upgradeIfLegacy(pin, savedHash)?.let { upgraded ->
            try {
                CredentialStore.setPasscodeHash(context, upgraded)
            } catch (ignoredMigrationFailure: Exception) {
            }
            return true
        }
        return PasscodeHash.verify(pin, savedHash)
    }

    fun unlock(
        context: Context,
        pin: String,
    ): Boolean {
        if (verifyPasscode(context, pin)) {
            isUnlockedSession = true
            lastBackgroundTimestamp = 0L
            return true
        }
        return false
    }

    suspend fun setPasscodeAsync(
        context: Context,
        pin: String,
    ) {
        val hash = withContext(defaultDispatcher) { PasscodeHash.hash(pin) }
        withContext(ioDispatcher) {
            CredentialStore.setPasscodeHash(context, hash)
            getPrefs(context)
                .edit()
                .putBoolean(PREF_PASSCODE_ENABLED, true)
                .apply()
        }
        isUnlockedSession = true
        lastBackgroundTimestamp = 0L
    }

    suspend fun verifyPasscodeAsync(
        context: Context,
        pin: String,
    ): Boolean {
        val savedHash = withContext(ioDispatcher) { CredentialStore.getPasscodeHash(context) } ?: return false
        val (verified, upgraded) =
            withContext(defaultDispatcher) {
                val migrated = PasscodeHash.upgradeIfLegacy(pin, savedHash)
                if (migrated != null) {
                    true to migrated
                } else {
                    PasscodeHash.verify(pin, savedHash) to null
                }
            }
        if (upgraded != null) {
            withContext(ioDispatcher) {
                try {
                    CredentialStore.setPasscodeHash(context, upgraded)
                } catch (ignoredMigrationFailure: Exception) {
                }
            }
        }
        return verified
    }

    suspend fun unlockAsync(
        context: Context,
        pin: String,
    ): Boolean {
        if (verifyPasscodeAsync(context, pin)) {
            isUnlockedSession = true
            lastBackgroundTimestamp = 0L
            return true
        }
        return false
    }

    fun unlockBiometric(): Boolean {
        isUnlockedSession = true
        lastBackgroundTimestamp = 0L
        return true
    }

    fun promptBiometricUnlock(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onError: (String) -> Unit = {},
    ) {
        if (!canAuthenticate(activity)) {
            onError("Biometric authentication unavailable")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = createAuthenticationCallback(onSuccess, onError)

        val biometricPrompt = BiometricPrompt(activity, executor, callback)
        val promptInfo =
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Teleflip")
                .setSubtitle("Log in using your biometric credential")
                .setNegativeButtonText("Use PIN")
                .build()

        biometricPrompt.authenticate(promptInfo)
    }

    internal fun createAuthenticationCallback(
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ): BiometricPrompt.AuthenticationCallback {
        return object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                unlockBiometric()
                onSuccess()
            }

            override fun onAuthenticationError(
                errorCode: Int,
                errString: CharSequence,
            ) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_CANCELED
                ) {
                    onError(errString.toString())
                }
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onError("Biometric authentication failed")
            }
        }
    }

    fun lock() {
        isUnlockedSession = false
        lastBackgroundTimestamp = 0L
    }

    fun getAutoLockTimeoutSeconds(context: Context): Int {
        val prefs = getPrefs(context)
        return prefs.getInt(PREF_AUTO_LOCK_TIMEOUT, TIMEOUT_IMMEDIATE)
    }

    fun setAutoLockTimeoutSeconds(
        context: Context,
        seconds: Int,
    ) {
        val prefs = getPrefs(context)
        prefs.edit().putInt(PREF_AUTO_LOCK_TIMEOUT, seconds).apply()
    }

    fun getAutoLockLabel(context: Context): String {
        return when (getAutoLockTimeoutSeconds(context)) {
            TIMEOUT_1_MIN -> "1 Minute"
            TIMEOUT_5_MIN -> "5 Minutes"
            else -> "Immediately"
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundTimestamp = System.currentTimeMillis()
    }

    fun onAppForegrounded(context: Context) {
        if (!isEnabled(context)) {
            lastBackgroundTimestamp = 0L
            return
        }
        val timeoutSec = getAutoLockTimeoutSeconds(context)
        val elapsedSec = (System.currentTimeMillis() - lastBackgroundTimestamp) / MILLIS_PER_SEC
        if (lastBackgroundTimestamp > 0L && elapsedSec >= timeoutSec) {
            isUnlockedSession = false
        }
        lastBackgroundTimestamp = 0L
    }
}

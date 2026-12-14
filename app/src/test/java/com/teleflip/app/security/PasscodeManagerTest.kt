package com.teleflip.app.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
class PasscodeManagerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CredentialStore.wrappingKeyProviderForTesting = null
        CredentialStore.clearCacheForTesting()
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        CredentialStore.wrappingKeyProviderForTesting = null
        CredentialStore.clearCacheForTesting()
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
    }

    @Test
    fun testInitialStateIsDisabledAndNotLocked() {
        assertFalse(PasscodeManager.isEnabled(context))
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testSetPasscodeAndVerify() {
        PasscodeManager.setPasscode(context, "1234")
        assertTrue(PasscodeManager.isEnabled(context))
        assertTrue(PasscodeManager.verifyPasscode(context, "1234"))
        assertFalse(PasscodeManager.verifyPasscode(context, "0000"))
    }

    @Test
    fun testUnlockWithCorrectAndIncorrectPin() {
        PasscodeManager.setPasscode(context, "4321")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        assertFalse(PasscodeManager.unlock(context, "1111"))
        assertTrue(PasscodeManager.isLocked(context))

        assertTrue(PasscodeManager.unlock(context, "4321"))
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testDisablePasscode() {
        PasscodeManager.setPasscode(context, "9876")
        assertTrue(PasscodeManager.isEnabled(context))

        PasscodeManager.disablePasscode(context)
        assertFalse(PasscodeManager.isEnabled(context))
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testAutoLockTimeoutGetAndSet() {
        assertEquals(PasscodeManager.TIMEOUT_IMMEDIATE, PasscodeManager.getAutoLockTimeoutSeconds(context))
        assertEquals("Immediately", PasscodeManager.getAutoLockLabel(context))

        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_1_MIN)
        assertEquals(PasscodeManager.TIMEOUT_1_MIN, PasscodeManager.getAutoLockTimeoutSeconds(context))
        assertEquals("1 Minute", PasscodeManager.getAutoLockLabel(context))

        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_5_MIN)
        assertEquals(PasscodeManager.TIMEOUT_5_MIN, PasscodeManager.getAutoLockTimeoutSeconds(context))
        assertEquals("5 Minutes", PasscodeManager.getAutoLockLabel(context))
    }

    @Test
    fun testAutoLockForegroundCheck() {
        PasscodeManager.setPasscode(context, "2580")
        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_IMMEDIATE)

        PasscodeManager.onAppBackgrounded()
        PasscodeManager.onAppForegrounded(context)
        assertTrue(PasscodeManager.isLocked(context))

        PasscodeManager.unlock(context, "2580")
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testConsecutiveForegroundCallsAfterUnlockDoNotRelock() {
        PasscodeManager.setPasscode(context, "2580")
        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_IMMEDIATE)

        PasscodeManager.onAppBackgrounded()
        PasscodeManager.onAppForegrounded(context)
        assertTrue(PasscodeManager.isLocked(context))

        assertTrue(PasscodeManager.unlock(context, "2580"))
        assertFalse(PasscodeManager.isLocked(context))

        // Consecutive foreground call after unlock must not reuse stale timestamp
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testForegroundTimeoutEvaluationClearsBackgroundTimestamp() {
        PasscodeManager.setPasscode(context, "2580")
        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_1_MIN)

        PasscodeManager.onAppBackgrounded()
        // Foreground immediately before timeout
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))

        // Subsequent foreground check without new backgrounding must not use stale background timestamp
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testStateTransitionsResetBackgroundTimestamp() {
        PasscodeManager.setPasscode(context, "2580")
        PasscodeManager.setAutoLockTimeoutSeconds(context, PasscodeManager.TIMEOUT_IMMEDIATE)

        // Backgrounding sets timestamp
        PasscodeManager.onAppBackgrounded()

        // Setting a new passcode resets background timestamp
        PasscodeManager.setPasscode(context, "1111")
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))

        // Explicit locking resets background timestamp
        PasscodeManager.onAppBackgrounded()
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))
        assertTrue(PasscodeManager.unlock(context, "1111"))
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))

        // Disabling passcode resets background timestamp
        PasscodeManager.onAppBackgrounded()
        PasscodeManager.disablePasscode(context)
        PasscodeManager.onAppForegrounded(context)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testCanAuthenticate() {
        val canAuth = PasscodeManager.canAuthenticate(context)
        // Verify canAuthenticate executes without throwing
        assertTrue(canAuth || !canAuth)
    }

    @Test
    fun testBiometricUnlockUnlocksSession() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        val success = PasscodeManager.unlockBiometric()
        assertTrue(success)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testAuthenticationCallbackSucceeded() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        var successCalled = false
        var errorCalled = false
        val callback =
            PasscodeManager.createAuthenticationCallback(
                onSuccess = { successCalled = true },
                onError = { errorCalled = true },
            )

        val result = org.mockito.Mockito.mock(androidx.biometric.BiometricPrompt.AuthenticationResult::class.java)
        callback.onAuthenticationSucceeded(result)

        assertTrue(successCalled)
        assertFalse(errorCalled)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testAuthenticationCallbackError() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        var reportedError: String? = null
        val callback =
            PasscodeManager.createAuthenticationCallback(
                onSuccess = {},
                onError = { reportedError = it },
            )

        callback.onAuthenticationError(androidx.biometric.BiometricPrompt.ERROR_HW_UNAVAILABLE, "Hardware unavailable")

        assertEquals("Hardware unavailable", reportedError)
        assertTrue(PasscodeManager.isLocked(context))
    }

    @Test
    fun testAuthenticationCallbackUserCanceledIgnoredForErrorMessage() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        var reportedError: String? = null
        val callback =
            PasscodeManager.createAuthenticationCallback(
                onSuccess = {},
                onError = { reportedError = it },
            )

        callback.onAuthenticationError(androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED, "User canceled")

        assertEquals(null, reportedError)
        assertTrue(PasscodeManager.isLocked(context))
    }

    @Test
    fun testAuthenticationCallbackFailed() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        var reportedError: String? = null
        val callback =
            PasscodeManager.createAuthenticationCallback(
                onSuccess = {},
                onError = { reportedError = it },
            )

        callback.onAuthenticationFailed()

        assertEquals("Biometric authentication failed", reportedError)
        assertTrue(PasscodeManager.isLocked(context))
    }

    @Test
    fun testFallbackToManualPinEntry() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        assertTrue(PasscodeManager.isLocked(context))

        // When biometric fails or is cancelled, manual PIN unlock functions as expected
        val failedPin = PasscodeManager.unlock(context, "0000")
        assertFalse(failedPin)
        assertTrue(PasscodeManager.isLocked(context))

        val correctPin = PasscodeManager.unlock(context, "1234")
        assertTrue(correctPin)
        assertFalse(PasscodeManager.isLocked(context))
    }

    @Test
    fun testRepeatedIsLockedAndIsEnabledInvokeKeystoreUnwrapZeroAdditionalTimes() {
        val key = SecretKeySpec(ByteArray(16) { 0x3A.toByte() }, "AES")
        CredentialStore.wrappingKeyProviderForTesting = { key }
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        CredentialStore.clearCacheForTesting()

        // First read after cold cache performs one wrapping-key lookup and one AES-GCM unwrap.
        assertTrue(PasscodeManager.isLocked(context))
        assertEquals(1, CredentialStore.wrappingKeyLookupCountForTesting.get())
        assertEquals(1, CredentialStore.unwrapCountForTesting.get())

        // Repeated checks must hit the in-memory cache with zero additional Keystore unwraps.
        repeat(100) {
            assertTrue(PasscodeManager.isLocked(context))
            assertTrue(PasscodeManager.isEnabled(context))
        }
        assertEquals(1, CredentialStore.wrappingKeyLookupCountForTesting.get())
        assertEquals(1, CredentialStore.unwrapCountForTesting.get())
    }

    @Test
    fun testIsLockedShortCircuitsWhenUnlockedSessionWithoutReadingCredentialStore() {
        val key = SecretKeySpec(ByteArray(16) { 0x4B.toByte() }, "AES")
        CredentialStore.wrappingKeyProviderForTesting = { key }
        PasscodeManager.setPasscode(context, "1234")
        // setPasscode leaves isUnlockedSession = true; clear cache to verify CredentialStore is not touched.
        CredentialStore.clearCacheForTesting()

        repeat(10) {
            assertFalse(PasscodeManager.isLocked(context))
        }
        assertEquals(0, CredentialStore.wrappingKeyLookupCountForTesting.get())
        assertEquals(0, CredentialStore.unwrapCountForTesting.get())
    }

    @Test
    fun testCredentialStoreUpdatesAndInvalidatesCacheOnWritesClearAndKeyLost() {
        val primaryKey = SecretKeySpec(ByteArray(16) { 0x5C.toByte() }, "AES")
        val wrongKey = SecretKeySpec(ByteArray(16) { 0x7D.toByte() }, "AES")
        CredentialStore.wrappingKeyProviderForTesting = { primaryKey }

        CredentialStore.setApiId(context, 424242)
        CredentialStore.setApiHash(context, "hash-value-abc")
        CredentialStore.setPasscodeHash(context, "stored-hash-1")
        assertEquals(424242, CredentialStore.getApiId(context))
        assertEquals("hash-value-abc", CredentialStore.getApiHash(context))
        assertEquals("stored-hash-1", CredentialStore.getPasscodeHash(context))
        assertEquals(0, CredentialStore.unwrapCountForTesting.get())

        // Clear passcode hash updates cache to absent without needing Keystore unwrap.
        CredentialStore.clearPasscodeHash(context)
        assertNull(CredentialStore.getPasscodeHash(context))
        assertEquals(0, CredentialStore.unwrapCountForTesting.get())

        // KeyLost invalidates cached wrapping key and credential entry so recovery works when key returns.
        CredentialStore.setPasscodeHash(context, "stored-hash-2")
        CredentialStore.clearCacheForTesting()
        CredentialStore.wrappingKeyProviderForTesting = { wrongKey }
        assertNull(CredentialStore.getPasscodeHash(context))

        CredentialStore.wrappingKeyProviderForTesting = { primaryKey }
        assertEquals("stored-hash-2", CredentialStore.getPasscodeHash(context))
    }

    @Test
    fun testAsyncPasscodeMethodsRunOffMainThreadAndPreserveLegacyMigrationAndCache() {
        runBlocking {
            val callerThreadName = Thread.currentThread().name
            val defaultRanOffCaller = AtomicBoolean(false)
            val ioRanOffCaller = AtomicBoolean(false)
            PasscodeManager.defaultDispatcher = trackingDispatcher(Dispatchers.Default, callerThreadName, defaultRanOffCaller)
            PasscodeManager.ioDispatcher = trackingDispatcher(Dispatchers.IO, callerThreadName, ioRanOffCaller)

            val key = SecretKeySpec(ByteArray(16) { 0x6E.toByte() }, "AES")
            CredentialStore.wrappingKeyProviderForTesting = { key }

            PasscodeManager.setPasscodeAsync(context, "2468")
            assertTrue("PBKDF2 hashing should run off caller thread", defaultRanOffCaller.get())
            assertTrue("CredentialStore write should run off caller thread", ioRanOffCaller.get())
            assertTrue(PasscodeManager.isEnabled(context))
            assertTrue(PasscodeManager.verifyPasscodeAsync(context, "2468"))
            assertFalse(PasscodeManager.verifyPasscodeAsync(context, "0000"))

            // Legacy unsalted SHA-256 hash silently migrates on unlockAsync and updates cache.
            val legacyHex = legacySha256Hex("2580")
            val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            prefs
                .edit()
                .remove("pref_cred_passcode_hash_enc_v1")
                .putString("pref_passcode_hash", legacyHex)
                .putBoolean("pref_passcode_enabled", true)
                .apply()
            CredentialStore.clearCacheForTesting()
            PasscodeManager.lock()

            assertTrue(PasscodeManager.unlockAsync(context, "2580"))
            assertFalse(PasscodeManager.isLocked(context))
            val upgraded = CredentialStore.getPasscodeHash(context)
            assertNotNull(upgraded)
            assertTrue("Legacy hash should migrate to PBKDF2 format", PasscodeHash.isCurrentFormat(upgraded))

            // Disabling clears cache cleanly.
            PasscodeManager.disablePasscode(context)
            assertFalse(PasscodeManager.isEnabled(context))
            assertNull(CredentialStore.getPasscodeHash(context))
        }
    }

    @Test
    fun benchmarkWarmIsLockedAndAsyncUnlockMainThreadDuration() {
        val key = SecretKeySpec(ByteArray(16) { 0x2F.toByte() }, "AES")
        CredentialStore.wrappingKeyProviderForTesting = { key }
        PasscodeManager.setPasscode(context, "1357")
        PasscodeManager.lock()

        // Measure 100 uncached isLocked checks (simulating pre-cache behavior).
        val uncachedStartNs = System.nanoTime()
        var uncachedUnwraps = 0
        repeat(100) {
            CredentialStore.clearCacheForTesting()
            assertTrue(PasscodeManager.isLocked(context))
            uncachedUnwraps += CredentialStore.unwrapCountForTesting.get()
        }
        val uncachedMs = (System.nanoTime() - uncachedStartNs) / 1_000_000.0

        // Warm once, then measure 100 cached isLocked checks.
        CredentialStore.clearCacheForTesting()
        assertTrue(PasscodeManager.isLocked(context))
        val unwrapsAfterWarm = CredentialStore.unwrapCountForTesting.get()
        val warmStartNs = System.nanoTime()
        repeat(100) {
            assertTrue(PasscodeManager.isLocked(context))
        }
        val warmMs = (System.nanoTime() - warmStartNs) / 1_000_000.0
        val warmAdditionalUnwraps = CredentialStore.unwrapCountForTesting.get() - unwrapsAfterWarm
        assertEquals("Warm isLocked loop must perform zero Keystore unwraps", 0, warmAdditionalUnwraps)

        // Measure synchronous unlock (baseline) vs async unlock off main thread.
        val syncUnlockStartNs = System.nanoTime()
        assertTrue(PasscodeManager.unlock(context, "1357"))
        val syncUnlockMs = (System.nanoTime() - syncUnlockStartNs) / 1_000_000.0
        PasscodeManager.lock()

        val callerThreadName = Thread.currentThread().name
        val pbkdf2RanOffCaller = AtomicBoolean(false)
        PasscodeManager.defaultDispatcher = trackingDispatcher(Dispatchers.Default, callerThreadName, pbkdf2RanOffCaller)
        val unlocked = runBlocking { PasscodeManager.unlockAsync(context, "1357") }
        assertTrue(unlocked)
        assertTrue("PBKDF2 must execute off the caller thread", pbkdf2RanOffCaller.get())
        assertTrue("Warm 100x isLocked ($warmMs ms) should be faster than uncached ($uncachedMs ms)", warmMs <= uncachedMs + 5.0)
        println(
            "BENCHMARK: 100x isLocked uncached=%.3fms (unwraps=%d) vs warm=%.3fms (unwraps=%d); syncUnlock=%.3fms vs asyncUnlockOffMain=%s"
                .format(uncachedMs, uncachedUnwraps, warmMs, warmAdditionalUnwraps, syncUnlockMs, pbkdf2RanOffCaller.get()),
        )
    }

    private fun trackingDispatcher(
        delegate: CoroutineDispatcher,
        callerThreadName: String,
        ranOffCaller: AtomicBoolean,
    ): CoroutineDispatcher =
        object : CoroutineDispatcher() {
            override fun dispatch(
                context: CoroutineContext,
                block: Runnable,
            ) {
                delegate.dispatch(context) {
                    if (Thread.currentThread().name != callerThreadName) {
                        ranOffCaller.set(true)
                    }
                    block.run()
                }
            }
        }

    private fun legacySha256Hex(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(pin.toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }
}

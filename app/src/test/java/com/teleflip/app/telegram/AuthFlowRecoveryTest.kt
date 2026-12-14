package com.teleflip.app.telegram

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.Client
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class AuthFlowRecoveryTest {
    private fun createAuthFlow(
        scope: kotlinx.coroutines.CoroutineScope,
        initialState: AuthState,
        client: Client? = mock(Client::class.java),
        connectionState: String = "Ready",
        onFailover: () -> Unit = {},
    ): Pair<AuthFlow, MutableStateFlow<AuthState>> {
        val authState = MutableStateFlow(initialState)
        val connFlow = MutableStateFlow(connectionState)
        val flow =
            AuthFlow(
                scope = scope,
                context = mock(Context::class.java),
                tdClient = { client },
                authState = authState,
                connectionState = connFlow,
                resultHandler = Client.ResultHandler { },
                runAutoProxyFailover = onFailover,
                tag = "AuthFlowRecoveryTest",
            )
        return flow to authState
    }

    @Test
    fun showPasswordLoginRestoresCachedWaitPasswordWithNullError() =
        runTest {
            val initialWaitPassword =
                AuthState.WaitPassword(
                    hint = "My pet",
                    hasRecoveryEmailAddress = true,
                    recoveryEmailAddressPattern = "a***@example.com",
                    errorMessage = "PASSWORD_HASH_INVALID",
                )
            val (flow, authState) = createAuthFlow(this, initialWaitPassword)

            flow.requestPasswordRecovery()
            flow.clearAuthTimeoutSafeguard()
            flow.isAuthQueryInProgress = false
            authState.value = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")

            // Resending from WaitPasswordRecoveryCode must not overwrite the cached WaitPassword
            flow.requestPasswordRecovery()
            flow.clearAuthTimeoutSafeguard()
            flow.isAuthQueryInProgress = false

            flow.showPasswordLogin()

            val restored = authState.value as? AuthState.WaitPassword
            assertTrue("Expected AuthState.WaitPassword", restored != null)
            assertEquals("My pet", restored!!.hint)
            assertTrue(restored.hasRecoveryEmailAddress)
            assertEquals("a***@example.com", restored.recoveryEmailAddressPattern)
            assertNull("Restored WaitPassword should clear prior errorMessage", restored.errorMessage)
        }

    @Test
    fun showPasswordLoginFallsBackToRecoveryEmailPatternWhenUncached() =
        runTest {
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "u***@domain.org")
            val (flow, authState) = createAuthFlow(this, recoveryState)

            flow.showPasswordLogin()

            val fallback = authState.value as? AuthState.WaitPassword
            assertTrue("Expected fallback AuthState.WaitPassword", fallback != null)
            assertEquals("", fallback!!.hint)
            assertTrue(fallback.hasRecoveryEmailAddress)
            assertEquals("u***@domain.org", fallback.recoveryEmailAddressPattern)
            assertNull(fallback.errorMessage)
        }

    @Test
    fun showPasswordLoginIgnoredWhileAuthQueryInProgress() =
        runTest {
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) = createAuthFlow(this, recoveryState)
            flow.isAuthQueryInProgress = true

            flow.showPasswordLogin()

            assertEquals(recoveryState, authState.value)
        }

    @Test
    fun clientUnavailableInWaitPasswordRecoveryCodePreservesRecoveryState() =
        runTest {
            var failoverCount = 0
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) =
                createAuthFlow(
                    scope = this,
                    initialState = recoveryState,
                    client = null,
                    onFailover = { failoverCount++ },
                )

            flow.recoverPassword("123456")

            assertFalse(flow.isAuthQueryInProgress)
            val state = authState.value as? AuthState.WaitPasswordRecoveryCode
            assertTrue("Should stay in WaitPasswordRecoveryCode", state != null)
            assertEquals("a***@example.com", state!!.recoveryEmailPattern)
            assertTrue(state.errorMessage?.contains("unavailable") == true)
            assertEquals(1, failoverCount)
        }

    @Test
    fun requestPasswordRecoveryTimesOutAfter15SecondsOnWaitPasswordRecoveryCode() =
        runTest {
            var failoverCount = 0
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) =
                createAuthFlow(
                    scope = this,
                    initialState = recoveryState,
                    onFailover = { failoverCount++ },
                )

            flow.requestPasswordRecovery()
            assertTrue(flow.isAuthQueryInProgress)

            advanceTimeBy(14_999L)
            runCurrent()
            assertTrue("Should still be in progress before 15s", flow.isAuthQueryInProgress)

            advanceTimeBy(1L)
            runCurrent()

            assertFalse("Timeout should clear isAuthQueryInProgress", flow.isAuthQueryInProgress)
            val timedOut = authState.value as? AuthState.WaitPasswordRecoveryCode
            assertTrue("Should remain in WaitPasswordRecoveryCode on timeout", timedOut != null)
            assertEquals("a***@example.com", timedOut!!.recoveryEmailPattern)
            assertTrue(timedOut.errorMessage?.contains("timed out") == true)
            assertEquals(1, failoverCount)
        }

    @Test
    fun recoverPasswordTimesOutAfter15Seconds() =
        runTest {
            var failoverCount = 0
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) =
                createAuthFlow(
                    scope = this,
                    initialState = recoveryState,
                    onFailover = { failoverCount++ },
                )

            flow.recoverPassword("654321")
            assertTrue(flow.isAuthQueryInProgress)

            advanceTimeBy(15_000L)
            runCurrent()

            assertFalse(flow.isAuthQueryInProgress)
            val timedOut = authState.value as? AuthState.WaitPasswordRecoveryCode
            assertTrue(timedOut != null)
            assertTrue(timedOut!!.errorMessage?.contains("timed out") == true)
            assertEquals(1, failoverCount)
        }

    @Test
    fun resetAccountTimesOutAfter15Seconds() =
        runTest {
            var failoverCount = 0
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) =
                createAuthFlow(
                    scope = this,
                    initialState = recoveryState,
                    onFailover = { failoverCount++ },
                )

            flow.resetAccount()
            assertTrue(flow.isAuthQueryInProgress)

            advanceTimeBy(15_000L)
            runCurrent()

            assertFalse(flow.isAuthQueryInProgress)
            val timedOut = authState.value as? AuthState.WaitPasswordRecoveryCode
            assertTrue(timedOut != null)
            assertTrue(timedOut!!.errorMessage?.contains("timed out") == true)
            assertEquals(1, failoverCount)
        }

    @Test
    fun clearAuthTimeoutSafeguardPreventsLateTimeoutOnSubsequentRequest() =
        runTest {
            val recoveryState = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = "a***@example.com")
            val (flow, authState) = createAuthFlow(this, recoveryState)

            flow.requestPasswordRecovery()
            advanceTimeBy(10_000L)
            runCurrent()

            // Simulate EmailAddressAuthenticationCodeInfo arriving at t=10s
            flow.clearAuthTimeoutSafeguard()
            flow.isAuthQueryInProgress = false

            // Start a new request at t=10s
            flow.isAuthQueryInProgress = true
            advanceTimeBy(6_000L)
            runCurrent()

            assertTrue("Old timeout must not fire after clearAuthTimeoutSafeguard()", flow.isAuthQueryInProgress)
            assertNull((authState.value as AuthState.WaitPasswordRecoveryCode).errorMessage)
        }
}

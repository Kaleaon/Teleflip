package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class TelegramManager2FaTest {
    private lateinit var context: Context
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var prefsEditor: SharedPreferences.Editor
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        sharedPreferences = mock(SharedPreferences::class.java)
        prefsEditor = mock(SharedPreferences.Editor::class.java)

        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(sharedPreferences)
        `when`(sharedPreferences.edit()).thenReturn(prefsEditor)
        `when`(prefsEditor.putInt(anyString(), anyInt())).thenReturn(prefsEditor)
        `when`(prefsEditor.putString(anyString(), anyString())).thenReturn(prefsEditor)

        telegramManager = TelegramManager(context)
    }

    @Test
    fun testWaitPasswordStateMetadata() {
        val waitPass =
            AuthState.WaitPassword(
                hint = "Favorite color",
                hasRecoveryEmailAddress = true,
                recoveryEmailAddressPattern = "u***r@example.com",
            )

        assertEquals("Favorite color", waitPass.hint)
        assertTrue(waitPass.hasRecoveryEmailAddress)
        assertEquals("u***r@example.com", waitPass.recoveryEmailAddressPattern)
    }

    @Test
    fun testRequestPasswordRecoveryWhenClientUnavailable() {
        telegramManager.requestPasswordRecovery()

        assertFalse("isAuthQueryInProgress should remain false", telegramManager.isAuthQueryInProgress)
        val state = telegramManager.authState.value
        assertTrue("Auth state should reflect unavailable client", state is AuthState.WaitPhoneNumber)
        val phoneState = state as AuthState.WaitPhoneNumber
        assertTrue("Error message should mention unavailable", phoneState.errorMessage?.contains("unavailable") == true)
    }

    @Test
    fun testRecoverPasswordWhenClientUnavailable() {
        telegramManager.recoverPassword("123456")

        assertFalse("isAuthQueryInProgress should remain false", telegramManager.isAuthQueryInProgress)
        val state = telegramManager.authState.value
        assertTrue("Auth state should reflect unavailable client", state is AuthState.WaitPhoneNumber)
        val phoneState = state as AuthState.WaitPhoneNumber
        assertTrue("Error message should mention unavailable", phoneState.errorMessage?.contains("unavailable") == true)
    }

    @Test
    fun testResetAccountWhenClientUnavailable() {
        telegramManager.resetAccount()

        assertFalse("isAuthQueryInProgress should remain false", telegramManager.isAuthQueryInProgress)
        val state = telegramManager.authState.value
        assertTrue("Auth state should reflect unavailable client", state is AuthState.WaitPhoneNumber)
        val phoneState = state as AuthState.WaitPhoneNumber
        assertTrue("Error message should mention unavailable", phoneState.errorMessage?.contains("unavailable") == true)
    }

    @Test
    fun testEmailCodeInfoResultHandler() {
        val codeInfo =
            TdApi.EmailAddressAuthenticationCodeInfo().apply {
                emailAddressPattern = "a***b@test.com"
                length = 6
            }

        telegramManager.onResult(codeInfo)

        val state = telegramManager.authState.value
        assertTrue(state is AuthState.WaitPasswordRecoveryCode)
        val recoveryState = state as AuthState.WaitPasswordRecoveryCode
        assertEquals("a***b@test.com", recoveryState.recoveryEmailPattern)
    }

    @Test
    fun testErrorMappingForWaitPasswordRecoveryCode() {
        val codeInfo =
            TdApi.EmailAddressAuthenticationCodeInfo().apply {
                emailAddressPattern = "a***b@test.com"
            }
        telegramManager.onResult(codeInfo)

        val tdError = TdApi.Error(400, "PASSWORD_RECOVERY_EXPIRED")
        telegramManager.onResult(tdError)

        val state = telegramManager.authState.value
        assertTrue(state is AuthState.WaitPasswordRecoveryCode)
        val recoveryState = state as AuthState.WaitPasswordRecoveryCode
        assertEquals("Recovery code has expired. Request a new code.", recoveryState.errorMessage)
    }

    @Test
    fun testShowPasswordLoginRestoresFallbackWaitPasswordFromRecoveryCode() {
        val codeInfo =
            TdApi.EmailAddressAuthenticationCodeInfo().apply {
                emailAddressPattern = "a***b@test.com"
            }
        telegramManager.setAuthQueryInProgressForTesting(true)
        telegramManager.onResult(codeInfo)

        assertFalse("EmailAddressAuthenticationCodeInfo should clear in-flight flag", telegramManager.isAuthQueryInProgress)

        telegramManager.showPasswordLogin()

        val state = telegramManager.authState.value as? AuthState.WaitPassword
        assertTrue("Expected AuthState.WaitPassword after showPasswordLogin", state != null)
        assertTrue(state!!.hasRecoveryEmailAddress)
        assertEquals("a***b@test.com", state.recoveryEmailAddressPattern)
    }

    @Test
    fun testRecoverPasswordWhenClientUnavailableInRecoveryStateKeepsRecoveryState() {
        telegramManager.setAuthStateForTesting(AuthState.WaitPasswordRecoveryCode("a***b@test.com"))

        telegramManager.recoverPassword("123456")

        assertFalse("isAuthQueryInProgress should remain false", telegramManager.isAuthQueryInProgress)
        val state = telegramManager.authState.value as? AuthState.WaitPasswordRecoveryCode
        assertTrue("Auth state should remain WaitPasswordRecoveryCode", state != null)
        assertEquals("a***b@test.com", state!!.recoveryEmailPattern)
        assertTrue("Error message should mention unavailable", state.errorMessage?.contains("unavailable") == true)
    }
}

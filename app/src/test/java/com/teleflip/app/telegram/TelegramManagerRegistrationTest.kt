package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class TelegramManagerRegistrationTest {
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

    private fun attachMockClient(): Client {
        // tdClient is a custom accessor over activeTdClient (no
        // backing field), so reflection cannot set it; use the
        // VisibleForTesting seam other suites use.
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        return mockClient
    }

    @Test
    fun testAuthorizationStateWaitRegistrationTransitionsWithoutResettingToPhone() {
        val tos =
            TdApi.TermsOfService(
                TdApi.FormattedText("You must be at least 16 years old.", emptyArray()),
                16,
                true,
            )
        telegramManager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitRegistration(tos)))

        val state = telegramManager.authState.value
        assertTrue("Expected WaitRegistration state", state is AuthState.WaitRegistration)
        val reg = state as AuthState.WaitRegistration
        assertEquals("You must be at least 16 years old.", reg.termsOfServiceText)
        assertEquals(16, reg.minUserAge)
        assertTrue(reg.showTermsPopup)
        assertEquals(null, reg.errorMessage)
    }

    @Test
    fun testRegisterUserRejectsEmptyFirstNameWithoutSending() {
        val mockClient = attachMockClient()
        telegramManager.setAuthStateForTesting(AuthState.WaitRegistration(termsOfServiceText = "TOS"))

        telegramManager.registerUser("   ", "Smith")

        assertFalse("Query should not be marked in progress", telegramManager.isAuthQueryInProgress)
        verify(mockClient, never()).send(any(), any())
        val state = telegramManager.authState.value as AuthState.WaitRegistration
        assertTrue("Validation error should be populated", state.errorMessage?.contains("first name", ignoreCase = true) == true)
        assertEquals("TOS", state.termsOfServiceText)
    }

    @Test
    fun testRegisterUserDispatchesTdApiRegisterUserAndGuardsDuplicateSubmissions() {
        val mockClient = attachMockClient()
        telegramManager.setAuthStateForTesting(AuthState.WaitRegistration())

        telegramManager.registerUser("  Alice  ", "  Wonder  ")
        // Second call while query is in flight must be ignored
        telegramManager.registerUser("Bob", "Second")

        assertTrue("Query should be marked in progress", telegramManager.isAuthQueryInProgress)
        val queryCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, times(1)).send(queryCaptor.capture(), any())
        val sent = queryCaptor.value
        assertTrue("Expected TdApi.RegisterUser", sent is TdApi.RegisterUser)
        val regQuery = sent as TdApi.RegisterUser
        assertEquals("Alice", regQuery.firstName)
        assertEquals("Wonder", regQuery.lastName)
        assertFalse(regQuery.disableNotification)
    }

    @Test
    fun testRegisterUserPreservesWaitRegistrationWhenClientUnavailable() {
        telegramManager.setAuthStateForTesting(AuthState.WaitRegistration(termsOfServiceText = "Terms"))

        telegramManager.registerUser("Alice", "")

        assertFalse("Query should not be in progress", telegramManager.isAuthQueryInProgress)
        val state = telegramManager.authState.value
        assertTrue("Should remain in WaitRegistration", state is AuthState.WaitRegistration)
        val reg = state as AuthState.WaitRegistration
        assertEquals("Terms", reg.termsOfServiceText)
        assertTrue(reg.errorMessage?.contains("unavailable", ignoreCase = true) == true)
    }

    @Test
    fun testTdErrorPreservesWaitRegistrationStateAndMetadata() {
        val tos = TdApi.TermsOfService(TdApi.FormattedText("Telegram Terms", emptyArray()), 13, false)
        telegramManager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitRegistration(tos)))

        telegramManager.onResult(TdApi.Error(400, "FIRSTNAME_INVALID"))

        val state = telegramManager.authState.value
        assertTrue("Should remain in WaitRegistration on TDLib error", state is AuthState.WaitRegistration)
        val reg = state as AuthState.WaitRegistration
        assertEquals("First name is not valid. Enter a valid name and try again.", reg.errorMessage)
        assertEquals("Telegram Terms", reg.termsOfServiceText)
        assertEquals(13, reg.minUserAge)
    }

    @Test
    fun testSuccessfulRegistrationTransitionsToReady() {
        val mockClient = attachMockClient()
        telegramManager.setAuthStateForTesting(AuthState.WaitRegistration())

        telegramManager.registerUser("Alice", "")
        assertTrue(telegramManager.isAuthQueryInProgress)
        verify(mockClient, times(1)).send(any(TdApi.RegisterUser::class.java), any())

        telegramManager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))

        assertFalse(telegramManager.isAuthQueryInProgress)
        assertEquals(AuthState.Ready, telegramManager.authState.value)
    }
}

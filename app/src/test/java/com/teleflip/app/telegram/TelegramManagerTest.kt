package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class TelegramManagerTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
    }

    @Test
    fun testKeypadTimeoutMsDefaultValue() {
        `when`(mockPrefs.getLong(eq("keypad_timeout_ms"), anyLong())).thenReturn(500L)

        val manager = TelegramManager(mockContext)
        assertEquals(500L, manager.keypadTimeoutMs)
    }

    @Test
    fun testKeypadTimeoutMsInvalidFallback() {
        `when`(mockPrefs.getLong(eq("keypad_timeout_ms"), anyLong())).thenReturn(1200L)

        val manager = TelegramManager(mockContext)
        assertEquals(500L, manager.keypadTimeoutMs)
    }

    @Test
    fun testKeypadTimeoutMsValidSelections() {
        val manager = TelegramManager(mockContext)

        manager.keypadTimeoutMs = 300L
        verify(mockEditor).putLong("keypad_timeout_ms", 300L)

        manager.keypadTimeoutMs = 900L
        verify(mockEditor).putLong("keypad_timeout_ms", 900L)

        manager.keypadTimeoutMs = 750L // invalid value fallback
        verify(mockEditor).putLong("keypad_timeout_ms", 500L)
    }

    @Test
    fun testUninitializedClientSubmissionDoesNotLockInFlightState() {
        val manager = TelegramManager(mockContext)

        assertFalse("Initial in-flight query state should be false", manager.isAuthQueryInProgress)

        // Attempting to send phone number when native client is unavailable (not started or init error)
        manager.sendPhoneNumber("+15551234567")

        assertFalse("isAuthQueryInProgress must remain false when tdClient is unavailable", manager.isAuthQueryInProgress)

        val authState = manager.authState.value
        assertTrue("Auth state should be WaitPhoneNumber with error message", authState is AuthState.WaitPhoneNumber)
        val waitPhoneState = authState as AuthState.WaitPhoneNumber
        assertTrue(
            "Error message should inform user that client is unavailable",
            waitPhoneState.errorMessage?.contains("unavailable") == true,
        )
    }

    @Test
    fun testUninitializedCodeAndPasswordSubmissionDoNotLockInFlightState() {
        val manager = TelegramManager(mockContext)

        // Test checkCode when client is unavailable
        manager.checkCode("12345")
        assertFalse("isAuthQueryInProgress must remain false for code submission without active client", manager.isAuthQueryInProgress)

        // Test checkPassword when client is unavailable
        manager.checkPassword("secret")
        assertFalse("isAuthQueryInProgress must remain false for password submission without active client", manager.isAuthQueryInProgress)

        // Test resendAuthenticationCode when client is unavailable
        manager.resendAuthenticationCode()
        assertFalse("isAuthQueryInProgress must remain false for code resend without active client", manager.isAuthQueryInProgress)
    }

    @Test
    fun testAuthorizationStateWaitCodeMapsCodeInfoAndPreservesPhoneOnEdit() {
        val manager = TelegramManager(mockContext)
        val codeInfo =
            TdApi.AuthenticationCodeInfo(
                "+15551234567",
                TdApi.AuthenticationCodeTypeTelegramMessage(5),
                TdApi.AuthenticationCodeTypeSms(5),
                60,
            )

        manager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitCode(codeInfo)))

        val waitCode = manager.authState.value as? AuthState.WaitCode
        assertNotNull("Expected AuthState.WaitCode", waitCode)
        assertEquals("+15551234567", waitCode!!.phoneNumber)
        assertEquals("Telegram", waitCode.deliveryMethod)
        assertEquals("SMS", waitCode.nextDeliveryMethod)
        assertEquals(60, waitCode.timeoutSeconds)
        assertTrue("Resend deadline should be in the future", waitCode.resendAvailableAtMs > 0L)
        assertFalse("Telegram numeric code should not be alphanumeric", waitCode.isAlphanumeric)

        // Returning to phone login should preserve the phone number for editing
        manager.showPhoneNumberLogin()
        val waitPhone = manager.authState.value as? AuthState.WaitPhoneNumber
        assertNotNull("Expected AuthState.WaitPhoneNumber after showPhoneNumberLogin", waitPhone)
        assertEquals("+15551234567", waitPhone!!.initialPhoneNumber)
    }

    @Test
    fun testMapWaitCodeStateAlphanumericAndNullNextType() {
        val manager = TelegramManager(mockContext)
        val wordInfo =
            TdApi.AuthenticationCodeInfo(
                "+15559876543",
                TdApi.AuthenticationCodeTypeSmsWord("a"),
                null,
                0,
            )
        val wordState = manager.mapWaitCodeState(wordInfo, nowMs = 10_000L)
        assertEquals("SMS", wordState.deliveryMethod)
        assertEquals(null, wordState.nextDeliveryMethod)
        assertEquals(0L, wordState.resendAvailableAtMs)
        assertTrue("SmsWord code should enable alphanumeric input", wordState.isAlphanumeric)

        val phraseInfo =
            TdApi.AuthenticationCodeInfo(
                "+15559876543",
                TdApi.AuthenticationCodeTypeSmsPhrase("a"),
                TdApi.AuthenticationCodeTypeCall(5),
                30,
            )
        val phraseState = manager.mapWaitCodeState(phraseInfo, nowMs = 10_000L)
        assertEquals("SMS", phraseState.deliveryMethod)
        assertEquals("Phone Call", phraseState.nextDeliveryMethod)
        assertEquals(40_000L, phraseState.resendAvailableAtMs)
        assertTrue("SmsPhrase code should enable alphanumeric input", phraseState.isAlphanumeric)
    }

    @Test
    fun testShowPhoneNumberLoginBlockedDuringInFlightWaitCodeQuery() {
        val manager = TelegramManager(mockContext)
        val waitCode =
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "Telegram",
                nextDeliveryMethod = "SMS",
            )
        manager.setAuthStateForTesting(waitCode)
        manager.setAuthQueryInProgressForTesting(true)

        manager.showPhoneNumberLogin()
        assertTrue("WaitCode should remain active while auth query is in progress", manager.authState.value is AuthState.WaitCode)

        manager.setAuthQueryInProgressForTesting(false)
        manager.showPhoneNumberLogin()
        val waitPhone = manager.authState.value as? AuthState.WaitPhoneNumber
        assertNotNull("WaitPhoneNumber should be shown once query is no longer in progress", waitPhone)
        assertEquals("+15551234567", waitPhone!!.initialPhoneNumber)
    }

    @Test
    fun testTestingHooksAndStateFlows() {
        val manager = TelegramManager(mockContext)
        val chat = ChatModel(10L, "Test", "Msg", "12:00", 0, ChatType.DIRECT, "T")
        manager.setChatsForTesting(listOf(chat))
        assertEquals(1, manager.chats.value.size)
        assertEquals("Test", manager.chats.value[0].title)
        assertEquals("Test", manager.chatMap[10L]?.title)

        manager.setConnectionStateForTesting("Ready")
        assertEquals("Ready", manager.connectionState.value)

        manager.setAuthStateForTesting(AuthState.Ready)
        assertEquals(AuthState.Ready, manager.authState.value)
    }

    @Test
    fun testChatMapDirectLookupAndSynchronization() {
        val manager = TelegramManager(mockContext)
        val chat1 = ChatModel(101L, "Chat 1", "Hello", "10:00", 2, ChatType.DIRECT, "C1")
        val chat2 = ChatModel(102L, "Chat 2", "World", "10:05", 0, ChatType.GROUP, "C2")

        manager.setChatsForTesting(listOf(chat1, chat2))

        assertEquals(2, manager.chatMap.size)
        assertEquals("Chat 1", manager.chatMap[101L]?.title)
        assertEquals("Chat 2", manager.chatMap[102L]?.title)
        assertEquals(manager.chats.value, manager.chatMap.values.toList())
    }

    @Test
    fun testToggleChatPinSortsChatMap() {
        val manager = TelegramManager(mockContext)
        val chat1 = ChatModel(101L, "Chat 1", "Hello", "10:00", 0, ChatType.DIRECT, "C1", isPinned = false)
        val chat2 = ChatModel(102L, "Chat 2", "World", "10:05", 0, ChatType.GROUP, "C2", isPinned = false)

        manager.setChatsForTesting(listOf(chat1, chat2))

        manager.toggleChatPin(102L, false)
        manager.flushChatListNowForTesting()

        val chats = manager.chats.value
        assertEquals(102L, chats[0].id)
        assertTrue(chats[0].isPinned)
        assertEquals(102L, manager.chatMap.keys.first())
    }

    @Test
    fun testConcurrentChatMapUpdates() {
        val manager = TelegramManager(mockContext)
        val threadCount = 10
        val operationsPerThread = 100
        val threads = mutableListOf<Thread>()

        for (t in 0 until threadCount) {
            val thread =
                Thread {
                    for (i in 0 until operationsPerThread) {
                        val chatId = (t * operationsPerThread + i).toLong()
                        val chat = ChatModel(chatId, "Chat $chatId", "Message $i", "12:00", 0, ChatType.DIRECT, "C")
                        synchronized(manager.chatMap) {
                            manager.chatMap[chatId] = chat
                        }
                    }
                }
            threads.add(thread)
            thread.start()
        }

        threads.forEach { it.join() }

        assertEquals(threadCount * operationsPerThread, manager.chatMap.size)
        val foundChat = manager.chatMap[(operationsPerThread - 1).toLong()]
        assertNotNull(foundChat)
    }

    @Test
    fun testRetryConnectionResetsInFlightQueryState() {
        val manager = TelegramManager(mockContext)
        manager.retryConnection()

        assertFalse("retryConnection must reset isAuthQueryInProgress to false", manager.isAuthQueryInProgress)
    }

    @Test
    fun testSingletonGetInstanceReturnsSameInstance() {
        TelegramManager.resetInstance()
        val instance1 = TelegramManager.getInstance(mockContext)
        val instance2 = TelegramManager.getInstance(mockContext)

        assertEquals("getInstance must return the identical singleton instance", instance1, instance2)
        TelegramManager.resetInstance()
    }

    @Test
    fun testStopSetsConnectionStateToOffline() {
        val manager = TelegramManager(mockContext)
        manager.setConnectionStateForTesting("Connecting...")
        assertEquals("Connecting...", manager.connectionState.value)

        manager.stop()
        // Wait briefly for coroutine scope to set Offline
        Thread.sleep(100)
        assertEquals("Offline", manager.connectionState.value)
    }

    @Test
    fun testExtractStickerInfoNullOrNonStickerContent() {
        val manager = TelegramManager(mockContext)

        val nullResult = manager.extractStickerInfo(null)
        assertEquals("", nullResult.first)
        assertFalse(nullResult.second)

        val textContent = TdApi.MessageText()
        val textResult = manager.extractStickerInfo(textContent)
        assertEquals("", textResult.first)
        assertFalse(textResult.second)
    }

    @Test
    fun testExtractStickerInfoStandardSticker() {
        val manager = TelegramManager(mockContext)

        val sticker = TdApi.Sticker()
        sticker.emoji = "😀"
        sticker.fullType = TdApi.StickerFullTypeRegular()

        val content = TdApi.MessageSticker()
        content.sticker = sticker

        val result = manager.extractStickerInfo(content)
        assertEquals("😀", result.first)
        assertFalse("Standard sticker should not be premium", result.second)
    }

    @Test
    fun testExtractStickerInfoPremiumSticker() {
        val manager = TelegramManager(mockContext)

        // Slice 684: TDLib has no StickerFullTypePremium; a
        // premium sticker is StickerFullTypeRegular carrying a
        // premiumAnimation file.
        val sticker = TdApi.Sticker()
        sticker.emoji = "🔥"
        sticker.fullType =
            TdApi.StickerFullTypeRegular().apply {
                premiumAnimation = TdApi.File()
            }

        val content = TdApi.MessageSticker()
        content.sticker = sticker

        val result = manager.extractStickerInfo(content)
        assertEquals("🔥", result.first)
        assertTrue("Premium sticker should be detected as premium", result.second)
    }

    @Test
    fun testExtractStickerInfoNullEmojiAndFullType() {
        val manager = TelegramManager(mockContext)

        val sticker = TdApi.Sticker()
        sticker.emoji = null
        sticker.fullType = null

        val content = TdApi.MessageSticker()
        content.sticker = sticker

        val result = manager.extractStickerInfo(content)
        assertEquals("", result.first)
        assertFalse("Null fullType should safely evaluate isPremium to false", result.second)
    }

    @Test
    fun testTdErrorDoesNotForceLoginWhenInitialOrWaitParameters() {
        val manager = TelegramManager(mockContext)
        assertEquals(AuthState.Initial, manager.authState.value)

        // Error during initial startup/parameter exchange must not force WaitPhoneNumber
        manager.onResult(TdApi.Error(400, "Network timeout or transient init error"))
        assertEquals(
            "AuthState should remain Initial instead of forcing WaitPhoneNumber",
            AuthState.Initial,
            manager.authState.value,
        )

        manager.setAuthStateForTesting(AuthState.WaitParameters)
        manager.onResult(TdApi.Error(500, "Database busy"))
        assertEquals(
            "AuthState should remain WaitParameters instead of forcing WaitPhoneNumber",
            AuthState.WaitParameters,
            manager.authState.value,
        )
    }

    @Test
    fun testAuthStateClosingAndLoggingOutTransitions() {
        val manager = TelegramManager(mockContext)
        manager.setAuthStateForTesting(AuthState.Ready)

        manager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateClosing()))
        assertEquals("Ready state should be preserved during closing", AuthState.Ready, manager.authState.value)

        manager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateLoggingOut()))
        assertEquals("Logging out should transition to Initial state", AuthState.Initial, manager.authState.value)
    }

    @Test
    fun testAuthStateRegistrationAndEmailTransitions() {
        val manager = TelegramManager(mockContext)

        val tos =
            TdApi.TermsOfService(
                TdApi.FormattedText("Terms text", emptyArray()),
                16,
                true,
            )
        manager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitRegistration(tos)))
        assertTrue(manager.authState.value is AuthState.WaitRegistration)
        val regState = manager.authState.value as AuthState.WaitRegistration
        assertEquals("Terms text", regState.termsOfServiceText)
        assertEquals(16, regState.minUserAge)
        assertTrue(regState.showTermsPopup)

        manager.onResult(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitEmailAddress()))
        assertTrue(manager.authState.value is AuthState.WaitEmailAddress)

        val emailCodeInfo = TdApi.EmailAddressAuthenticationCodeInfo("u***@example.com", 6)
        manager.onResult(
            TdApi.UpdateAuthorizationState(
                TdApi.AuthorizationStateWaitEmailCode(false, false, emailCodeInfo, null),
            ),
        )
        assertTrue(manager.authState.value is AuthState.WaitEmailCode)
        val emailCodeState = manager.authState.value as AuthState.WaitEmailCode
        assertEquals("u***@example.com", emailCodeState.emailAddressPattern)
        assertEquals(6, emailCodeState.codeLength)
    }

    @Test
    fun testEmailAuthErrorsPreserveEmailStates() {
        val manager = TelegramManager(mockContext)

        manager.setAuthStateForTesting(AuthState.WaitEmailAddress())
        manager.onResult(TdApi.Error(400, "EMAIL_NOT_ALLOWED"))
        val emailAddrState = manager.authState.value
        assertTrue("WaitEmailAddress should be preserved on TDLib error", emailAddrState is AuthState.WaitEmailAddress)
        assertEquals(
            "Email address is not valid. Check it and try again.",
            (emailAddrState as AuthState.WaitEmailAddress).errorMessage,
        )

        manager.setAuthStateForTesting(AuthState.WaitEmailCode(emailAddressPattern = "u***@example.com", codeLength = 6))
        manager.onResult(TdApi.Error(400, "CODE_INVALID"))
        val emailCodeState = manager.authState.value
        assertTrue("WaitEmailCode should be preserved on TDLib error", emailCodeState is AuthState.WaitEmailCode)
        val typedCodeState = emailCodeState as AuthState.WaitEmailCode
        assertEquals("u***@example.com", typedCodeState.emailAddressPattern)
        assertEquals(6, typedCodeState.codeLength)
        assertEquals(
            "Verification code is not valid. Check the code and try again.",
            typedCodeState.errorMessage,
        )
    }

    @Test
    fun testEmailValidationAndClientUnavailablePreserveEmailStates() {
        val manager = TelegramManager(mockContext)
        manager.setAuthStateForTesting(AuthState.WaitEmailAddress())

        val invalidEmails = listOf("", "   ", "not-an-email", "user@", "@example.com", "user@domain", "user@domain..com", "a b@example.com")
        for (invalid in invalidEmails) {
            manager.setAuthenticationEmailAddress(invalid)
            assertFalse("isAuthQueryInProgress must remain false for invalid email: $invalid", manager.isAuthQueryInProgress)
            val state = manager.authState.value
            assertTrue("Auth state should stay WaitEmailAddress for invalid email", state is AuthState.WaitEmailAddress)
            val err = (state as AuthState.WaitEmailAddress).errorMessage
            assertNotNull(err)
            assertFalse("Validation error should occur before client-unavailable check", err?.contains("unavailable") == true)
        }

        manager.setAuthenticationEmailAddress("user@example.com")
        assertFalse(manager.isAuthQueryInProgress)
        val unavailableAddrState = manager.authState.value
        assertTrue("WaitEmailAddress should be preserved when client is unavailable", unavailableAddrState is AuthState.WaitEmailAddress)
        assertTrue((unavailableAddrState as AuthState.WaitEmailAddress).errorMessage?.contains("unavailable") == true)

        manager.setAuthStateForTesting(AuthState.WaitEmailCode(emailAddressPattern = "u***@example.com", codeLength = 6))
        manager.checkAuthenticationEmailCode("   ")
        assertFalse(manager.isAuthQueryInProgress)
        val blankCodeState = manager.authState.value as AuthState.WaitEmailCode
        assertNotNull(blankCodeState.errorMessage)
        assertFalse(blankCodeState.errorMessage?.contains("unavailable") == true)

        manager.checkAuthenticationEmailCode("123456")
        assertFalse(manager.isAuthQueryInProgress)
        val unavailableCodeState = manager.authState.value
        assertTrue("WaitEmailCode should be preserved when client is unavailable", unavailableCodeState is AuthState.WaitEmailCode)
        assertTrue((unavailableCodeState as AuthState.WaitEmailCode).errorMessage?.contains("unavailable") == true)

        manager.resendEmailAuthenticationCode()
        assertFalse(manager.isAuthQueryInProgress)
        val unavailableResendState = manager.authState.value
        assertTrue("WaitEmailCode should be preserved on resend when client is unavailable", unavailableResendState is AuthState.WaitEmailCode)
        assertTrue((unavailableResendState as AuthState.WaitEmailCode).errorMessage?.contains("unavailable") == true)
    }

    @Test
    fun testEmailCodeInfoUpdatesWaitEmailCodeWithoutMisroutingTo2Fa() {
        val manager = TelegramManager(mockContext)
        manager.setAuthStateForTesting(
            AuthState.WaitEmailCode(
                emailAddressPattern = "old***@example.com",
                codeLength = 6,
                errorMessage = "CODE_INVALID",
            ),
        )

        manager.onResult(TdApi.EmailAddressAuthenticationCodeInfo("new***@example.com", 5))
        val updatedState = manager.authState.value
        assertTrue("EmailAddressAuthenticationCodeInfo during WaitEmailCode must not misroute to 2FA", updatedState is AuthState.WaitEmailCode)
        val typed = updatedState as AuthState.WaitEmailCode
        assertEquals("new***@example.com", typed.emailAddressPattern)
        assertEquals(5, typed.codeLength)
        assertEquals(null, typed.errorMessage)

        manager.setAuthStateForTesting(AuthState.WaitEmailAddress())
        manager.onResult(TdApi.EmailAddressAuthenticationCodeInfo("u***@example.com", 6))
        val fromAddrState = manager.authState.value
        assertTrue("EmailAddressAuthenticationCodeInfo during WaitEmailAddress should advance to WaitEmailCode", fromAddrState is AuthState.WaitEmailCode)
        assertEquals("u***@example.com", (fromAddrState as AuthState.WaitEmailCode).emailAddressPattern)
    }

    @Test
    fun testSendPhoneNumberRejectsIncompleteOrCallingCodeOnlyInput() {
        val manager = TelegramManager(mockContext)

        manager.sendPhoneNumber("+1", defaultCallingCode = "1")
        assertFalse("isAuthQueryInProgress must remain false for calling-code-only input", manager.isAuthQueryInProgress)
        val state = manager.authState.value
        assertTrue("Auth state should be WaitPhoneNumber with validation error", state is AuthState.WaitPhoneNumber)
        assertNotNull((state as AuthState.WaitPhoneNumber).errorMessage)
        assertFalse(
            "Validation error should be raised before client-unavailable error",
            state.errorMessage?.contains("unavailable") == true,
        )
    }
}

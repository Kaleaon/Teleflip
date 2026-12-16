// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoStepFeaturesTest {
    private var request: TdApi.Function<*>? = null
    private var response: TdApi.Object = TdApi.Ok()
    private val api =
        TelegramFeatures { sent, done ->
            request = sent
            done(response)
        }

    @Test
    fun setPasswordWithRecoveryEmailSendsEmailAndFlag() {
        response = TdApi.PasswordState()
        api.setPasswordWithRecoveryEmail(
            oldPassword = "",
            newPassword = "new-password",
            newHint = "blue flip",
            setRecoveryEmailAddress = true,
            newRecoveryEmailAddress = "  user@example.com  ",
        ) { assertTrue(it.isSuccess) }

        val sent = request as TdApi.SetPassword
        assertEquals("", sent.oldPassword)
        assertEquals("new-password", sent.newPassword)
        assertEquals("blue flip", sent.newHint)
        assertTrue(sent.setRecoveryEmailAddress)
        assertEquals("user@example.com", sent.newRecoveryEmailAddress)
    }

    @Test
    fun setPasswordWithRecoveryEmailAllowsSkippingEmailWhenFlagFalse() {
        response = TdApi.PasswordState()
        api.setPasswordWithRecoveryEmail(
            oldPassword = "",
            newPassword = "new-password",
            newHint = "",
            setRecoveryEmailAddress = false,
            newRecoveryEmailAddress = "ignored@example.com",
        ) { assertTrue(it.isSuccess) }

        val sent = request as TdApi.SetPassword
        assertFalse(sent.setRecoveryEmailAddress)
        assertEquals("", sent.newRecoveryEmailAddress)
    }

    @Test
    fun setPasswordWithRecoveryEmailRejectsBlankPassword() {
        api.setPasswordWithRecoveryEmail(
            oldPassword = "",
            newPassword = "   ",
            newHint = "hint",
            setRecoveryEmailAddress = true,
            newRecoveryEmailAddress = "user@example.com",
        ) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test
    fun setPasswordWithRecoveryEmailRejectsBlankEmailWhenSettingEmail() {
        api.setPasswordWithRecoveryEmail(
            oldPassword = "",
            newPassword = "new-password",
            newHint = "hint",
            setRecoveryEmailAddress = true,
            newRecoveryEmailAddress = "   ",
        ) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test
    fun resendRecoveryEmailCodeSendsResendRequest() {
        response = TdApi.PasswordState()
        api.resendRecoveryEmailCode { assertTrue(it.isSuccess) }
        assertTrue(request is TdApi.ResendRecoveryEmailAddressCode)
    }

    @Test
    fun cancelRecoveryEmailCodeSendsCancelVerificationRequest() {
        response = TdApi.PasswordState()
        api.cancelRecoveryEmailCode { assertTrue(it.isSuccess) }
        assertTrue(request is TdApi.CancelRecoveryEmailAddressVerification)
    }

    @Test
    fun requestSettingsPasswordRecoverySendsRecoveryRequest() {
        response = TdApi.EmailAddressAuthenticationCodeInfo("j***@example.com", 6)
        api.requestSettingsPasswordRecovery { result ->
            assertTrue(result.isSuccess)
            assertEquals("j***@example.com", result.getOrNull()?.emailAddressPattern)
        }
        assertTrue(request is TdApi.RequestPasswordRecovery)
    }

    @Test
    fun recoverSettingsPasswordTrimsCodeAndRejectsBlankCode() {
        api.recoverSettingsPassword("   ", "new-pass", "hint") { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.PasswordState()
        api.recoverSettingsPassword(" 123456 ", "new-pass", "hint") { assertTrue(it.isSuccess) }
        val sent = request as TdApi.RecoverPassword
        assertEquals("123456", sent.recoveryCode)
        assertEquals("new-pass", sent.newPassword)
        assertEquals("hint", sent.newHint)
    }

    @Test
    fun serverErrorsPropagateAsFailure() {
        response = TdApi.Error(400, "CODE_INVALID")
        api.recoverSettingsPassword("123456", "new-pass", "") { result ->
            assertTrue(result.isFailure)
            assertEquals("CODE_INVALID", result.exceptionOrNull()?.message)
        }
    }
}

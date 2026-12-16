// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * TDLib two-step verification queries on [TelegramFeatures], kept in a dedicated
 * extension file so [TelegramFeatures] stays under Detekt's TooManyFunctions
 * threshold (same pattern as GiftCodeFeatures.kt).
 */
fun TelegramFeatures.setPasswordWithRecoveryEmail(
    oldPassword: String,
    newPassword: String,
    newHint: String,
    setRecoveryEmailAddress: Boolean,
    newRecoveryEmailAddress: String,
    done: (Result<TdApi.PasswordState>) -> Unit,
) {
    if (newPassword.isBlank()) {
        done(Result.failure(IllegalArgumentException("Password cannot be blank")))
        return
    }
    val trimmedEmail = newRecoveryEmailAddress.trim()
    if (setRecoveryEmailAddress && trimmedEmail.isEmpty()) {
        done(Result.failure(IllegalArgumentException("Enter a recovery email address")))
        return
    }
    val emailArgument = if (setRecoveryEmailAddress) trimmedEmail else ""
    query(
        TdApi.SetPassword(
            oldPassword,
            newPassword,
            newHint,
            setRecoveryEmailAddress,
            emailArgument,
        ),
        done,
    )
}

fun TelegramFeatures.resendRecoveryEmailCode(done: (Result<TdApi.PasswordState>) -> Unit) {
    query(TdApi.ResendRecoveryEmailAddressCode(), done)
}

fun TelegramFeatures.cancelRecoveryEmailCode(done: (Result<TdApi.PasswordState>) -> Unit) {
    query(TdApi.CancelRecoveryEmailAddressVerification(), done)
}

fun TelegramFeatures.requestSettingsPasswordRecovery(done: (Result<TdApi.EmailAddressAuthenticationCodeInfo>) -> Unit) {
    query(TdApi.RequestPasswordRecovery(), done)
}

fun TelegramFeatures.recoverSettingsPassword(
    recoveryCode: String,
    newPassword: String,
    newHint: String,
    done: (Result<TdApi.PasswordState>) -> Unit,
) {
    val normalizedCode = recoveryCode.trim()
    if (normalizedCode.isEmpty()) {
        done(Result.failure(IllegalArgumentException("Enter the recovery code")))
        return
    }
    query(TdApi.RecoverPassword(normalizedCode, newPassword, newHint), done)
}

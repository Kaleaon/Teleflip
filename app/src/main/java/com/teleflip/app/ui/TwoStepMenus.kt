// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.LoginEmailPatternLabel
import com.teleflip.app.model.PassportDataLabel
import com.teleflip.app.model.PendingPasswordResetLabel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.cancelRecoveryEmailCode
import com.teleflip.app.telegram.recoverSettingsPassword
import com.teleflip.app.telegram.requestSettingsPasswordRecovery
import com.teleflip.app.telegram.resendRecoveryEmailCode
import com.teleflip.app.telegram.setPasswordWithRecoveryEmail
import org.drinkless.tdlib.TdApi

/**
 * Keypad-first coordinator for Settings two-step verification flows:
 * unified initial setup (password, hint, recovery email with skip warning),
 * status display, pending email verification code entry/resend/cancel,
 * password changes that preserve verified recovery emails, and logged-in
 * password recovery.
 */
class TwoStepMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
) {
    fun open() {
        api().passwordState { result ->
            display(result) { state -> showMenu(state) }
        }
    }

    internal fun showMenu(state: TdApi.PasswordState) {
        menu(buildHeader(state).resolve(activity), buildOptions(state))
    }

    internal fun buildOptions(state: TdApi.PasswordState): List<MenuOption> {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (state.recoveryEmailAddressCodeInfo != null) {
            actions += "Enter verification code" to { promptVerificationCode() }
            actions += "Resend email code" to { resendPendingEmailCode() }
            actions += "Cancel pending email" to { confirmCancelPendingEmail() }
        }
        if (state.hasPassword) {
            actions += "Change password" to { startChangePassword() }
            if (state.recoveryEmailAddressCodeInfo == null) {
                val emailLabel =
                    if (state.hasRecoveryEmailAddress) "Change recovery email" else "Set recovery email"
                actions += emailLabel to { startRecoveryEmailSetup(true) }
            }
            if (state.hasRecoveryEmailAddress) {
                actions += "Forgot password" to { startForgotPassword() }
            }
            actions += "Disable two-step verification" to { startDisablePassword() }
        } else {
            actions += "Set password" to { startInitialPasswordSetup() }
        }
        return actions.mapIndexed { index, (title, action) -> MenuOption(index + 1, title, action) }
    }

    private fun startInitialPasswordSetup() {
        promptNewPassword { password, hint ->
            promptInitialRecoveryEmail(password, hint)
        }
    }

    private fun startChangePassword() {
        passwordOld(true) { old ->
            promptNewPassword { password, hint ->
                api().setPassword(old, password, hint) { result ->
                    display(result) { notify("Two-step password updated", false) }
                }
            }
        }
    }

    private fun promptNewPassword(onValidated: (password: String, hint: String) -> Unit) {
        input(
            "New two-step password",
            secret = true,
            autofillPurpose = AutofillPurpose.NEW_PASSWORD,
        ) { password ->
            if (password.isBlank()) {
                notify("Password cannot be blank", true)
            } else {
                promptRepeatPassword(password, onValidated)
            }
        }
    }

    private fun promptRepeatPassword(
        password: String,
        onValidated: (password: String, hint: String) -> Unit,
    ) {
        input(
            "Repeat new password",
            secret = true,
            autofillPurpose = AutofillPurpose.NEW_PASSWORD,
        ) { repeated ->
            if (password != repeated) {
                notify("Passwords do not match", true)
            } else {
                promptPasswordHint(password, onValidated)
            }
        }
    }

    private fun promptPasswordHint(
        password: String,
        onValidated: (password: String, hint: String) -> Unit,
    ) {
        input("Password hint (optional)") { hint ->
            if (hint == password) {
                notify("The hint must differ from your password", true)
            } else {
                onValidated(password, hint)
            }
        }
    }

    private fun promptInitialRecoveryEmail(
        password: String,
        hint: String,
    ) {
        input(
            "Recovery email (leave blank to skip)",
            initialMode = InputMode.LOWER,
            autofillPurpose = AutofillPurpose.EMAIL_ADDRESS,
        ) { email ->
            val trimmed = email.trim()
            if (trimmed.isEmpty()) {
                confirmSkipRecoveryEmail(password, hint)
            } else {
                submitInitialPassword(password, hint, setRecoveryEmail = true, email = trimmed)
            }
        }
    }

    private fun confirmSkipRecoveryEmail(
        password: String,
        hint: String,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        PromptDialog(
            activity,
            PromptSpec(
                title = "Skip recovery email?",
                message =
                    "Without a recovery email, forgetting your two-step password can " +
                        "permanently lock you out of your Telegram account.",
                positive =
                    PromptAction("Skip anyway") {
                        submitInitialPassword(password, hint, setRecoveryEmail = false, email = "")
                    },
                negative =
                    PromptAction("Add email") {
                        promptInitialRecoveryEmail(password, hint)
                    },
                destructive = true,
            ),
        ).show()
    }

    private fun submitInitialPassword(
        password: String,
        hint: String,
        setRecoveryEmail: Boolean,
        email: String,
    ) {
        api().setPasswordWithRecoveryEmail("", password, hint, setRecoveryEmail, email) { result ->
            display(result) { updated ->
                if (updated.recoveryEmailAddressCodeInfo != null) {
                    notify("Verification code sent", false)
                    showMenu(updated)
                } else {
                    notify("Two-step password updated", false)
                }
            }
        }
    }

    private fun startRecoveryEmailSetup(hasPassword: Boolean) {
        passwordOld(hasPassword) { password ->
            input(
                "Recovery email address",
                initialMode = InputMode.LOWER,
                autofillPurpose = AutofillPurpose.EMAIL_ADDRESS,
            ) { email ->
                val trimmed = email.trim()
                if (trimmed.isEmpty()) {
                    notify("Enter a recovery email address", true)
                } else {
                    api().recoveryEmail(password, trimmed) { result ->
                        display(result) { updated ->
                            if (updated.recoveryEmailAddressCodeInfo != null) {
                                notify("Verification code sent", false)
                                showMenu(updated)
                            } else {
                                notify("Recovery email updated", false)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun promptVerificationCode() {
        input(
            "Email verification code",
            numeric = true,
            autofillPurpose = AutofillPurpose.EMAIL_OTP,
        ) { code ->
            val trimmed = code.trim()
            if (trimmed.isEmpty()) {
                notify("Enter the verification code", true)
            } else {
                api().verifyRecoveryEmail(trimmed) { result ->
                    display(result) { notify("Recovery email verified", false) }
                }
            }
        }
    }

    private fun resendPendingEmailCode() {
        api().resendRecoveryEmailCode { result ->
            display(result) { updated ->
                notify("Verification code resent", false)
                showMenu(updated)
            }
        }
    }

    private fun confirmCancelPendingEmail() {
        confirm(
            "Cancel pending email?",
            "This removes the unverified recovery email address.",
        ) {
            api().cancelRecoveryEmailCode { result ->
                display(result) { notify("Pending recovery email canceled", false) }
            }
        }
    }

    private fun startForgotPassword() {
        confirm(
            "Forgot password?",
            "Send a password recovery code to your verified recovery email?",
        ) {
            api().requestSettingsPasswordRecovery { result ->
                display(result) { codeInfo -> promptRecoveryCode(codeInfo) }
            }
        }
    }

    private fun promptRecoveryCode(codeInfo: TdApi.EmailAddressAuthenticationCodeInfo) {
        val pattern = codeInfo.emailAddressPattern?.trim().orEmpty()
        val title = if (pattern.isNotEmpty()) "Recovery code ($pattern)" else "Password recovery code"
        input(
            title,
            numeric = true,
            autofillPurpose = AutofillPurpose.EMAIL_OTP,
        ) { code ->
            val trimmed = code.trim()
            if (trimmed.isEmpty()) {
                notify("Enter the recovery code", true)
            } else {
                promptRecoveredPassword(trimmed)
            }
        }
    }

    private fun promptRecoveredPassword(recoveryCode: String) {
        promptNewPassword { password, hint ->
            api().recoverSettingsPassword(recoveryCode, password, hint) { result ->
                display(result) { notify("Two-step password reset", false) }
            }
        }
    }

    private fun startDisablePassword() {
        confirm(
            "Disable two-step verification?",
            "Your account will lose this additional password protection",
        ) {
            passwordOld(true) { old ->
                api().setPassword(old, "", "") { result ->
                    display(result) { notify("Two-step verification disabled", false) }
                }
            }
        }
    }

    private fun passwordOld(
        required: Boolean,
        next: (String) -> Unit,
    ) {
        if (required) {
            input(
                "Current two-step password",
                secret = true,
                autofillPurpose = AutofillPurpose.PASSWORD,
                action = next,
            )
        } else {
            next("")
        }
    }

    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            result.fold(
                onSuccess = action,
                onFailure = { notify(it.message ?: "Telegram operation failed", true) },
            )
        }
    }

    private fun input(
        title: String,
        secret: Boolean = false,
        numeric: Boolean = false,
        initialMode: InputMode? = null,
        autofillPurpose: AutofillPurpose? = null,
        action: (String) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        KeypadTextDialog(
            activity,
            title,
            "",
            secret,
            manager.keypadTimeoutMs,
            numeric = numeric,
            initialMode = initialMode,
            autofillPurpose = autofillPurpose,
            onSubmit = action,
        ).showIfKeyNotShowing("twostep-input:$title")
    }

    companion object {
        internal fun buildHeader(state: TdApi.PasswordState): UiText {
            val lines = mutableListOf<UiText>()
            lines += UiText.of("Two-step verification: ${if (state.hasPassword) "On" else "Off"}")
            val hint = state.passwordHint?.trim().orEmpty()
            if (state.hasPassword && hint.isNotEmpty()) {
                lines += UiText.of("Hint: $hint")
            }
            lines += UiText.of("Recovery email: ${recoveryEmailStatus(state)}")
            LoginEmailPatternLabel.headerLine(state.loginEmailAddressPattern)?.let { lines += it }
            PassportDataLabel.headerLine(state.hasPassportData)?.let { lines += it }
            PendingPasswordResetLabel.headerLine(state.pendingResetDate)?.let { lines += it }
            return UiText.joined(lines, UiText.of("\n"))
        }

        private fun recoveryEmailStatus(state: TdApi.PasswordState): String {
            val pending = state.recoveryEmailAddressCodeInfo
            if (pending != null) {
                val pattern = pending.emailAddressPattern?.trim().orEmpty()
                return if (pattern.isNotEmpty()) "Pending ($pattern)" else "Pending"
            }
            return if (state.hasRecoveryEmailAddress) "Verified" else "Not set"
        }
    }
}

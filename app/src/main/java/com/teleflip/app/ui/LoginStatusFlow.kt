package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/**
 * Login connection/progress status: the retry-connection
 * button + init-error status line, the auth-state ownership
 * guard that keeps async connection/failover messages from
 * clobbering the status line, and the submit-button /
 * progress-spinner state. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 37); delegating stubs there
 * keep every call site (collectors, login render, WaitCode
 * progress callback) unchanged.
 */
class LoginStatusFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val loginFocusSoftkeys: LoginFocusSoftkeys,
    private val waitCodeFlow: WaitCodeFlow,
) {
    fun updateLoginConnectionState(status: String) {
        val btnRetry = activity.findViewById<Button>(R.id.btn_retry_connection) ?: return
        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status) ?: return
        val retryHadFocus = btnRetry.hasFocus()

        if (status == "Init error") {
            btnRetry.visibility = View.VISIBLE
            btnRetry.setOnClickListener { telegramManager.retryConnection() }
            if (!loginStatusOwnedByAuthState()) {
                val err = authStateErrorMessage(telegramManager.authState.value)
                tvStatus.text =
                    err?.let { com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, it) }
                        ?: "Could not connect to Telegram. Press Retry to try again."
                tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
            }
        } else {
            btnRetry.visibility = View.GONE
        }
        loginFocusSoftkeys.updateLoginFocusChain()
        if (retryHadFocus && btnRetry.visibility != View.VISIBLE) {
            loginFocusSoftkeys.collectLoginFocusControls().firstOrNull { loginFocusSoftkeys.isLoginControlVisible(it) }?.requestFocus()
        }
    }

    // The async connection/failover collectors must not clobber
    // the login status line once the auth state owns it (code
    // delivery info, registration prompt, password hint): a late
    // "Init error" or proxy-failover message landing after the
    // WaitCode render erased "Code sent via Telegram (...)" —
    // CI #928/#935 flake, real on-device too. The retry button
    // and connection-status line still surface those failures.
    fun loginStatusOwnedByAuthState(): Boolean =
        when (telegramManager.authState.value) {
            is AuthState.WaitCode,
            is AuthState.WaitEmailAddress,
            is AuthState.WaitEmailCode,
            is AuthState.WaitRegistration,
            is AuthState.WaitPassword,
            is AuthState.WaitPasswordRecoveryCode,
            is AuthState.WaitOtherDeviceConfirmation,
            -> true
            else -> false
        }

    private fun authStateErrorMessage(authState: AuthState): String? =
        when (authState) {
            is AuthState.WaitPhoneNumber -> authState.errorMessage
            is AuthState.WaitOtherDeviceConfirmation -> authState.errorMessage
            is AuthState.WaitCode -> authState.errorMessage
            is AuthState.WaitEmailAddress -> authState.errorMessage
            is AuthState.WaitEmailCode -> authState.errorMessage
            is AuthState.WaitPassword -> authState.errorMessage
            is AuthState.WaitPasswordRecoveryCode -> authState.errorMessage
            is AuthState.WaitRegistration -> authState.errorMessage
            is AuthState.Error -> authState.message
            else -> null
        }

    fun updateLoginProgressState(inProgress: Boolean) {
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit) ?: return
        val progressLogin = activity.findViewById<View>(R.id.progress_login) ?: return
        val btnResendCode = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)

        if (inProgress) {
            btnSubmit.isEnabled = false
            btnSubmit.setText(R.string.ui_loginrenderflow_sending)
            btnResendCode?.isEnabled = false
            btnEditPhone?.isEnabled = false
            progressLogin.visibility = View.VISIBLE
        } else {
            btnSubmit.isEnabled = true
            btnEditPhone?.isEnabled = true
            progressLogin.visibility = View.GONE
            val currentAuth = telegramManager.authState.value
            if (currentAuth is AuthState.WaitCode && btnResendCode != null && currentAuth.nextDeliveryMethod != null) {
                waitCodeFlow.updateResendButtonState(btnResendCode, currentAuth, currentAuth.nextDeliveryMethod)
            } else if (currentAuth is AuthState.WaitEmailCode && btnResendCode != null) {
                btnResendCode.isEnabled = true
                btnResendCode.setText(R.string.ui_loginrenderflow_resend_code)
            } else if (currentAuth is AuthState.WaitPasswordRecoveryCode && btnResendCode != null) {
                btnResendCode.isEnabled = true
            }
            btnSubmit.text = defaultSubmitButtonLabel(currentAuth)
        }
        loginFocusSoftkeys.updateLoginFocusChain()
    }

    private fun defaultSubmitButtonLabel(authState: AuthState): String =
        when (authState) {
            is AuthState.WaitCode, is AuthState.WaitEmailCode -> "Verify Code"
            is AuthState.WaitEmailAddress -> "Send Code"
            is AuthState.WaitPassword -> "Submit Password"
            is AuthState.WaitPasswordRecoveryCode -> "Submit Recovery Code"
            is AuthState.WaitRegistration -> "Register"
            is AuthState.WaitOtherDeviceConfirmation -> "Waiting for Scan..."
            else -> "Send Code"
        }
}

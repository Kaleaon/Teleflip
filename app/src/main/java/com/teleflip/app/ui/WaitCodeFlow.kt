package com.teleflip.app.ui

import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live login views for [WaitCodeFlow]; getters because
 * `MainActivity` rebinds the login input on every render.
 */
class WaitCodeViews(
    val etLoginInput: () -> EditText?,
    val loginInputEngine: () -> KeypadInputEngine?,
    val getResendCountdownJob: () -> Job? = { null },
    val setResendCountdownJob: (Job?) -> Unit = {},
)

/**
 * Verification-code step of login: WaitCode render (code
 * input mode, delivery status, edit-phone), resend button
 * state, the resend countdown, and the resend click.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 35);
 * the countdown job lives here behind a delegating property
 * in `MainActivity`, which still cancels it on destroy and
 * on login re-render.
 */
class WaitCodeFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String) -> Unit,
    private val setLoginProgress: (Boolean) -> Unit,
    private val clockMs: () -> Long,
    private val isOnLoginScreen: () -> Boolean,
    private val views: WaitCodeViews,
    private val updateLoginFocusChain: () -> Unit = {},
) {
    fun renderWaitCodeState(
        state: AuthState.WaitCode,
        livLoginInput: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
        btnResendCode: Button?,
        btnEditPhone: Button?,
    ) {
        val tf = views.etLoginInput()?.typeface
        livLoginInput?.setAutofillPurpose(AutofillPurpose.SMS_OTP)
        if (state.isAlphanumeric) {
            livLoginInput?.let { liv ->
                liv.visibility = View.VISIBLE
                liv.labelText = "Verification Code:"
                liv.modeView.visibility = View.VISIBLE
            }
            views.etLoginInput()?.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            views.loginInputEngine()?.isModeSwitchingEnabled = true
            views.loginInputEngine()?.isSymbolPickerEnabled = true
            views.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.LOWER)
            views.etLoginInput()?.hint = "Enter code word/phrase"
        } else {
            livLoginInput?.let { liv ->
                liv.visibility = View.VISIBLE
                liv.labelText = "Verification Code (numbers only):"
                liv.modeView.visibility = View.GONE
            }
            views.etLoginInput()?.inputType = InputType.TYPE_CLASS_NUMBER
            views.loginInputEngine()?.isModeSwitchingEnabled = false
            views.loginInputEngine()?.isSymbolPickerEnabled = false
            views.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
            views.etLoginInput()?.hint = "12345"
        }
        views.etLoginInput()?.typeface = tf
        btnSubmit.setText(R.string.ui_loginrenderflow_verify_code)

        if (state.errorMessage != null) {
            val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
            tvStatus.contentDescription = null
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
        } else {
            tvStatus.contentDescription = null
            tvStatus.text = formatWaitCodeStatus(state)
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
        }

        btnEditPhone?.visibility = View.VISIBLE
        btnEditPhone?.setOnClickListener {
            if (!telegramManager.isAuthQueryInProgress) {
                telegramManager.showPhoneNumberLogin()
            }
        }

        val nextMethod = state.nextDeliveryMethod
        if (nextMethod != null && btnResendCode != null) {
            btnResendCode.visibility = View.VISIBLE
            updateResendButtonState(btnResendCode, state, nextMethod)
            btnResendCode.setOnClickListener {
                handleResendCodeClick(state, nextMethod)
            }
            startResendCountdown(btnResendCode, state, nextMethod)
        } else {
            btnResendCode?.visibility = View.GONE
        }
    }

    fun formatWaitCodeStatus(state: AuthState.WaitCode): String {
        val method = state.deliveryMethod
        val phone = state.phoneNumber
        return when {
            method.isNotBlank() && phone.isNotBlank() -> "Code sent via $method ($phone)"
            method.isNotBlank() -> "Code sent via $method"
            phone.isNotBlank() -> "Enter code sent to $phone"
            else -> "Enter code sent via Telegram or SMS"
        }
    }

    fun remainingResendSeconds(state: AuthState.WaitCode): Long {
        if (state.resendAvailableAtMs <= 0L) return 0L
        val remainingMs = state.resendAvailableAtMs - clockMs()
        if (remainingMs <= 0L) return 0L
        return (remainingMs + 999L) / 1000L
    }

    fun updateResendButtonState(
        btnResendCode: Button,
        state: AuthState.WaitCode,
        nextMethod: String,
    ) {
        val wasEnabled = btnResendCode.isEnabled
        val remaining = remainingResendSeconds(state)
        if (remaining > 0L) {
            btnResendCode.text = btnResendCode.context.getString(R.string.ui_waitcodeflow_resend_via_s, nextMethod, remaining)
            btnResendCode.isEnabled = false
        } else {
            btnResendCode.text = btnResendCode.context.getString(R.string.ui_waitcodeflow_resend_via, nextMethod)
            btnResendCode.isEnabled = !telegramManager.isAuthQueryInProgress
        }
        if (btnResendCode.isEnabled != wasEnabled) {
            updateLoginFocusChain()
        }
    }

    fun startResendCountdown(
        btnResendCode: Button,
        state: AuthState.WaitCode,
        nextMethod: String,
    ) {
        views.getResendCountdownJob()?.cancel()
        views.setResendCountdownJob(null)
        if (remainingResendSeconds(state) <= 0L) return
        views.setResendCountdownJob(
            activity.lifecycleScope.launch {
                while (isOnLoginScreen() && isActive) {
                    updateResendButtonState(btnResendCode, state, nextMethod)
                    if (remainingResendSeconds(state) <= 0L) break
                    delay(1000L)
                }
            },
        )
    }

    fun handleResendCodeClick(
        state: AuthState.WaitCode,
        nextMethod: String,
    ) {
        if (telegramManager.isAuthQueryInProgress) return
        val remaining = remainingResendSeconds(state)
        if (remaining > 0L) {
            notify("Resend via $nextMethod available in ${remaining}s")
            return
        }
        notify("Requesting code via $nextMethod...")
        setLoginProgress(true)
        telegramManager.resendAuthenticationCode()
    }
}

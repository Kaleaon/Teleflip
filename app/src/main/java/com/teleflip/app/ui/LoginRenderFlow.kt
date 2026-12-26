package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.LoginPasteSanitizer
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.telegram.AuthFlow
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Session/screen state the login render reads/writes. */
class LoginRenderStateA(
    val telegramManager: () -> TelegramManager,
    val setCurrentScreen: (Screen) -> Unit,
    val mainContainer: () -> FrameLayout,
    val softkeyManager: () -> SoftkeyManager,
    val etLoginInput: () -> EditText?,
    val setEtLoginInput: (EditText?) -> Unit,
    val etRegisterFirstName: () -> EditText?,
    val setEtRegisterFirstName: (EditText?) -> Unit,
    val etRegisterLastName: () -> EditText?,
)

/** Registration/engine state the login render reads/writes. */
class LoginRenderStateB(
    val setEtRegisterLastName: (EditText?) -> Unit,
    val loginInputEngine: () -> KeypadInputEngine?,
    val setLoginInputEngine: (KeypadInputEngine?) -> Unit,
    val registerFirstNameEngine: () -> KeypadInputEngine?,
    val setRegisterFirstNameEngine: (KeypadInputEngine?) -> Unit,
    val registerLastNameEngine: () -> KeypadInputEngine?,
    val setRegisterLastNameEngine: (KeypadInputEngine?) -> Unit,
    val setPendingRegisterFirstName: (String) -> Unit,
    val setPendingRegisterLastName: (String) -> Unit,
)

/** Job/country state the login render reads/writes. */
class LoginRenderStateC(
    val qrGenerationJob: () -> Job?,
    val setQrGenerationJob: (Job?) -> Unit,
    val resendCountdownJob: () -> Job?,
    val loginCountryCatalog: () -> List<CountryEntry>,
    val selectedLoginCountry: () -> CountryEntry?,
    val swapScreenBinding: (LoginBinding) -> Unit = {},
)

/** MainActivity actions the login render calls (submit/dialogs). */
class LoginRenderActionsA(
    val commitActiveInputEngines: () -> Unit,
    val showSymbolsDialog: ((String) -> Unit) -> Unit,
    val setupLoginCountryPicker: (Button?, Button?, Button, TextView, AuthState.WaitPhoneNumber) -> Unit,
    val renderWaitCodeState: (AuthState.WaitCode, LabeledInputView?, TextView, Button, Button?, Button?) -> Unit,
    val configureRegistrationLoginViews: (View, AuthState.WaitRegistration) -> Unit,
    val handleRegistrationSubmit: (LabeledInputView?, LabeledInputView?, TextView, Button, View?) -> Unit,
    val showToast: (String, Boolean) -> Unit,
    val showAccountResetConfirmationDialog: () -> Unit,
    val updateLoginConnectionState: (String) -> Unit,
)

/** MainActivity actions the login render calls (status/softkeys). */
class LoginRenderActionsB(
    val updateLoginProgressState: (Boolean) -> Unit,
    val showSettingsScreen: () -> Unit,
    val showAccountsDialog: () -> Unit = {},
    val loginCenterSoftkeyForView: (View?, AuthState, () -> Unit) -> Pair<String, () -> Unit>,
    val collectLoginFocusControls: () -> List<View>,
    val isLoginControlVisible: (View) -> Boolean,
    val updateLoginFocusChain: () -> Unit = {},
    val requestSimPhonePrefill: () -> Unit = {},
)

/**
 * Login screen render (phone/QR/code/password/recovery/
 * registration states, paste, softkeys) verbatim. Extracted
 * from `MainActivity` (CODE-01 slice 67); the delegating stub
 * there keeps the call sites unchanged, and live state/actions
 * arrive as providers so constructing this holder forces
 * nothing early.
 */
@Suppress("LargeClass")
class LoginRenderFlow(
    private val activity: AppCompatActivity,
    private val stateA: LoginRenderStateA,
    private val stateB: LoginRenderStateB,
    private val stateC: LoginRenderStateC,
    private val actionsA: LoginRenderActionsA,
    private val actionsB: LoginRenderActionsB,
) {
    fun renderLoginScreen(state: AuthState) {
        val view = LayoutInflater.from(activity).inflate(R.layout.view_login, stateA.mainContainer(), false)
        val binding = LoginBinding(view)
        stateC.swapScreenBinding(binding)
        stateA.setCurrentScreen(Screen.LOGIN)
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE

        val livLoginInput = binding.livLoginInput
        val btnCountry = view.findViewById<Button>(R.id.btn_login_country)
        val layoutRegistrationContainer = view.findViewById<View>(R.id.layout_registration_container)
        val livRegisterFirstName = binding.livRegisterFirstName
        val livRegisterLastName = binding.livRegisterLastName
        val tvStatus = view.findViewById<TextView>(R.id.tv_login_status)
        val tvMode = livLoginInput?.modeView
        val btnSubmit = view.findViewById<Button>(R.id.btn_login_submit)
        val btnResendCode = view.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = view.findViewById<Button>(R.id.btn_edit_phone)

        if (state !is AuthState.WaitRegistration) {
            stateB.setPendingRegisterFirstName("")
            stateB.setPendingRegisterLastName("")
        }

        val layoutQrContainer = view.findViewById<View>(R.id.layout_qr_container)
        val ivQrCode = binding.ivQrCode
        val btnPhoneLogin = view.findViewById<Button>(R.id.btn_phone_login)
        val btnQrLogin = view.findViewById<Button>(R.id.btn_qr_login)

        val btnRetry = view.findViewById<Button>(R.id.btn_retry_connection)
        val btnForgotPassword = view.findViewById<Button>(R.id.btn_forgot_password)
        val btnResetAccount = view.findViewById<Button>(R.id.btn_reset_account)
        val btnUseSim = view.findViewById<Button>(R.id.btn_use_sim_number)
        configureSwitchAccountButton(activity, view) { actionsB.showAccountsDialog() }

        btnQrLogin?.setOnClickListener {
            stateA.telegramManager().requestQrCodeLogin()
        }
        btnPhoneLogin?.setOnClickListener {
            stateA.telegramManager().showPhoneNumberLogin()
        }

        stateB.setLoginInputEngine(
            KeypadInputEngine(
                editText = stateA.etLoginInput()!!,
                modeIndicator = tvMode,
                timeoutMs = stateA.telegramManager().keypadTimeoutMs,
            ) {
                actionsA.showSymbolsDialog { symbol -> stateB.loginInputEngine()?.insertSymbol(symbol) }
            },
        )

        stateB.setRegisterFirstNameEngine(
            stateA.etRegisterFirstName()?.let { firstField ->
                firstField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = firstField,
                    modeIndicator = livRegisterFirstName?.modeView,
                    timeoutMs = stateA.telegramManager().keypadTimeoutMs,
                ) {
                    actionsA.showSymbolsDialog { symbol -> stateB.registerFirstNameEngine()?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            },
        )
        stateB.setRegisterLastNameEngine(
            stateA.etRegisterLastName()?.let { lastField ->
                lastField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = lastField,
                    modeIndicator = livRegisterLastName?.modeView,
                    timeoutMs = stateA.telegramManager().keypadTimeoutMs,
                ) {
                    actionsA.showSymbolsDialog { symbol -> stateB.registerLastNameEngine()?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            },
        )
        layoutRegistrationContainer?.visibility = View.GONE

        btnRetry?.setOnClickListener {
            stateA.telegramManager().retryConnection()
        }
        btnCountry?.visibility = View.GONE
        btnResendCode?.visibility = View.GONE
        btnEditPhone?.visibility = View.GONE
        btnForgotPassword?.visibility = View.GONE
        btnResetAccount?.visibility = View.GONE
        stateB.loginInputEngine()?.isPhonePlusEnabled = false

        stateC.qrGenerationJob()?.cancel()
        stateC.resendCountdownJob()?.cancel()

        when (state) {
            is AuthState.WaitPhoneNumber -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Phone Number (with +country code):"
                    liv.modeView.visibility = View.GONE
                    liv.setAutofillPurpose(AutofillPurpose.PHONE)
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.VISIBLE
                val tf = stateA.etLoginInput()?.typeface
                stateA.etLoginInput()?.inputType = InputType.TYPE_CLASS_PHONE
                stateA.etLoginInput()?.typeface = tf
                stateB.loginInputEngine()?.isModeSwitchingEnabled = false
                stateB.loginInputEngine()?.isSymbolPickerEnabled = true
                stateB.loginInputEngine()?.isPhonePlusEnabled = true
                stateB.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnSubmit.setText(R.string.ui_loginrenderflow_send_code)
                actionsA.setupLoginCountryPicker(btnCountry, btnUseSim, btnSubmit, tvStatus, state)
            }
            is AuthState.WaitOtherDeviceConfirmation -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.GONE
                    liv.setAutofillPurpose(null)
                }
                layoutQrContainer?.visibility = View.VISIBLE
                btnSubmit.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                btnQrLogin?.visibility = View.GONE

                stateC.setQrGenerationJob(
                    activity.lifecycleScope.launch {
                        val qrBitmap = com.teleflip.app.ui.QrCodeGenerator.generateQrCodeBitmapAsync(state.link)
                        if (!binding.isUnbound && qrBitmap != null) {
                            ivQrCode?.setImageBitmap(qrBitmap)
                        }
                    },
                )

                if (state.errorMessage != null) {
                    val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    tvStatus.setText(R.string.ui_loginrenderflow_scan_qr_code_with_telegram_on_your_main_)
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
                }
            }
            is AuthState.WaitCode -> {
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                actionsA.renderWaitCodeState(state, livLoginInput, tvStatus, btnSubmit, btnResendCode, btnEditPhone)
            }
            is AuthState.WaitEmailAddress -> {
                renderWaitEmailAddressState(state, view, livLoginInput, tvStatus, btnSubmit)
            }
            is AuthState.WaitEmailCode -> {
                renderWaitEmailCodeState(state, view, livLoginInput, tvStatus, btnSubmit)
            }
            is AuthState.WaitPassword -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "2-Step Verification Password:"
                    liv.modeView.visibility = View.VISIBLE
                    liv.setAutofillPurpose(AutofillPurpose.PASSWORD)
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = stateA.etLoginInput()?.typeface
                stateA.etLoginInput()?.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                stateA.etLoginInput()?.typeface = tf
                stateB.loginInputEngine()?.isModeSwitchingEnabled = true
                stateB.loginInputEngine()?.isSymbolPickerEnabled = true
                stateB.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.LOWER)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.VISIBLE
                btnResetAccount?.visibility = View.VISIBLE

                btnForgotPassword?.setOnClickListener {
                    stateA.telegramManager().requestPasswordRecovery()
                }
                btnResetAccount?.setOnClickListener {
                    actionsA.showAccountResetConfirmationDialog()
                }
                stateA.etLoginInput()?.hint = "Cloud Password (letters, numbers, symbols)"
                btnSubmit.setText(R.string.ui_loginrenderflow_submit_password)
                if (state.errorMessage != null) {
                    val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    val statusText =
                        buildString {
                            if (state.hint.isNotBlank()) append("Hint: ${state.hint}") else append("Enter 2-Step Verification Password")
                            if (state.hasRecoveryEmailAddress && state.recoveryEmailAddressPattern.isNotBlank()) {
                                append(" • Email: ${state.recoveryEmailAddressPattern}")
                            }
                        }
                    tvStatus.text = statusText
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
                }
            }
            is AuthState.WaitPasswordRecoveryCode -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Email Recovery Code (numbers only):"
                    liv.modeView.visibility = View.GONE
                    liv.setAutofillPurpose(AutofillPurpose.EMAIL_OTP)
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = stateA.etLoginInput()?.typeface
                stateA.etLoginInput()?.inputType = InputType.TYPE_CLASS_NUMBER
                stateA.etLoginInput()?.typeface = tf
                stateB.loginInputEngine()?.isModeSwitchingEnabled = false
                stateB.loginInputEngine()?.isSymbolPickerEnabled = false
                stateB.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.GONE
                btnResendCode?.visibility = View.VISIBLE
                btnResendCode?.setText(R.string.ui_loginrenderflow_resend_recovery_code)
                btnResendCode?.isEnabled = true
                btnResendCode?.setOnClickListener {
                    stateA.telegramManager().requestPasswordRecovery()
                }
                btnResetAccount?.visibility = View.VISIBLE
                btnResetAccount?.setOnClickListener {
                    actionsA.showAccountResetConfirmationDialog()
                }

                stateA.etLoginInput()?.hint = "123456"
                stateA.etLoginInput()?.setText("")
                btnSubmit.setText(R.string.ui_loginrenderflow_submit_recovery_code)

                if (state.errorMessage != null) {
                    val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    tvStatus.text =
                        if (state.recoveryEmailPattern.isNotBlank()) {
                            "Code sent to ${state.recoveryEmailPattern}"
                        } else {
                            "Enter code sent to recovery email"
                        }
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
                }
            }
            is AuthState.WaitRegistration -> {
                actionsA.configureRegistrationLoginViews(view, state)
            }
            is AuthState.Error -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.setAutofillPurpose(null)
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.message)
                tvStatus.text = errorMessage
                tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                tvStatus.announceForAccessibility(errorMessage)
                com.teleflip.app.report.AdbReporter.reportError("Auth", state.message)
            }
            else -> {}
        }

        val progressLogin = view.findViewById<View>(R.id.progress_login)
        val doSubmit: () -> Unit = doSubmit@{
            stateB.loginInputEngine()?.commitCurrentChar()
            stateB.registerFirstNameEngine()?.commitCurrentChar()
            stateB.registerLastNameEngine()?.commitCurrentChar()
            if (stateA.telegramManager().authState.value is AuthState.WaitRegistration) {
                actionsA.handleRegistrationSubmit(
                    livRegisterFirstName,
                    livRegisterLastName,
                    tvStatus,
                    btnSubmit,
                    progressLogin,
                )
            } else if (stateA.telegramManager().isAuthQueryInProgress) {
                com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submit ignored: authorization query already in flight")
            } else {
                val text = stateA.etLoginInput()?.text?.toString()?.trim() ?: ""
                if (text.isNotEmpty()) {
                    val currentAuth = stateA.telegramManager().authState.value
                    var normalizedPhone: String? = null
                    if (currentAuth is AuthState.WaitPhoneNumber) {
                        val knownCodes = stateC.loginCountryCatalog().map { it.callingCode }.toSet()
                        when (
                            val result =
                                com.teleflip.app.input.PhoneNumberNormalizer.normalize(
                                    rawInput = text,
                                    defaultCallingCode = stateC.selectedLoginCountry()?.callingCode,
                                    knownCallingCodes = knownCodes,
                                )
                        ) {
                            is com.teleflip.app.input.PhoneNormalizationResult.Valid -> {
                                normalizedPhone = result.e164
                            }
                            is com.teleflip.app.input.PhoneNormalizationResult.Invalid -> {
                                val errMsg = "⚠️ ${result.reason}"
                                tvStatus.text = errMsg
                                tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                                tvStatus.announceForAccessibility(result.reason)
                                actionsA.showToast(result.reason, true)
                                stateA.etLoginInput()?.requestFocus()
                                return@doSubmit
                            }
                        }
                    }
                    if (currentAuth is AuthState.WaitEmailAddress && !AuthFlow.isValidEmailAddress(text)) {
                        val errMsg = "⚠️ ${AuthFlow.INVALID_EMAIL_MESSAGE}"
                        tvStatus.text = errMsg
                        tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                        tvStatus.announceForAccessibility(AuthFlow.INVALID_EMAIL_MESSAGE)
                        actionsA.showToast(AuthFlow.INVALID_EMAIL_MESSAGE, true)
                        stateA.etLoginInput()?.requestFocus()
                        return@doSubmit
                    }
                    btnSubmit.isEnabled = false
                    btnSubmit.setText(R.string.ui_loginrenderflow_sending)
                    tvStatus.setText(R.string.ui_loginrenderflow_contacting_telegram_servers)
                    tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfFocusGold))
                    progressLogin?.visibility = View.VISIBLE
                    val authStateName =
                        when (currentAuth) {
                            is AuthState.WaitPhoneNumber -> "phone"
                            is AuthState.WaitCode -> "code"
                            is AuthState.WaitEmailAddress -> "email-address"
                            is AuthState.WaitEmailCode -> "email-code"
                            is AuthState.WaitPassword -> "password"
                            is AuthState.WaitPasswordRecoveryCode -> "recovery-code"
                            else -> "other"
                        }
                    com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submitting credentials/code for $authStateName")
                    when (currentAuth) {
                        is AuthState.WaitPhoneNumber ->
                            stateA.telegramManager().sendPhoneNumber(
                                normalizedPhone ?: text,
                                stateC.selectedLoginCountry()?.callingCode,
                            )
                        is AuthState.WaitCode -> stateA.telegramManager().checkCode(text)
                        is AuthState.WaitEmailAddress -> stateA.telegramManager().setAuthenticationEmailAddress(text)
                        is AuthState.WaitEmailCode -> stateA.telegramManager().checkAuthenticationEmailCode(text)
                        is AuthState.WaitPassword -> stateA.telegramManager().checkPassword(text)
                        is AuthState.WaitPasswordRecoveryCode -> stateA.telegramManager().recoverPassword(text)
                        else -> {
                            btnSubmit.isEnabled = true
                            progressLogin?.visibility = View.GONE
                        }
                    }
                } else {
                    val hint =
                        when (stateA.telegramManager().authState.value) {
                            is AuthState.WaitCode -> "Please enter verification code"
                            is AuthState.WaitEmailAddress -> "Please enter an email address"
                            is AuthState.WaitEmailCode -> "Please enter email verification code"
                            is AuthState.WaitPassword -> "Please enter password"
                            is AuthState.WaitPasswordRecoveryCode -> "Please enter recovery code"
                            else -> "Please enter a phone number"
                        }
                    actionsA.showToast(hint, true)
                }
            }
        }

        btnSubmit.setOnClickListener { doSubmit() }

        // Paste for the login fields: keypad phones have no long-press, so a
        // copied phone number / verification code / password could not be
        // entered at all. The button only appears when the input is visible
        // and the clipboard holds text.
        val btnPaste = view.findViewById<Button>(R.id.btn_paste_login)
        val clipboardText =
            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(activity)
                ?.toString()
                .orEmpty()
        val inputVisible = livLoginInput?.visibility == View.VISIBLE
        btnPaste?.visibility = if (inputVisible && clipboardText.isNotBlank()) View.VISIBLE else View.GONE
        btnPaste?.setOnClickListener {
            val (digitsOnly, allowLeadingPlus) =
                when (val currentAuth = stateA.telegramManager().authState.value) {
                    is AuthState.WaitCode -> (!currentAuth.isAlphanumeric) to false
                    is AuthState.WaitEmailCode -> true to false
                    is AuthState.WaitPasswordRecoveryCode -> true to false
                    is AuthState.WaitPhoneNumber -> true to true
                    else -> false to false
                }
            val pasted = LoginPasteSanitizer.sanitize(clipboardText, digitsOnly, allowLeadingPlus)
            if (pasted.isEmpty()) {
                actionsA.showToast("Clipboard has nothing to paste here", true)
            } else {
                stateA.etLoginInput()?.requestFocus()
                stateB.loginInputEngine()?.insertText(pasted)
                actionsA.showToast("Pasted", false)
            }
        }

        actionsA.updateLoginConnectionState(stateA.telegramManager().connectionState.value)
        actionsB.updateLoginProgressState(stateA.telegramManager().isAuthQueryInProgress)

        val isPasswordScreen = state is AuthState.WaitPassword
        val isEmailAddressScreen = state is AuthState.WaitEmailAddress
        val isRegistrationScreen = state is AuthState.WaitRegistration
        val isBackToPhoneScreen =
            state is AuthState.WaitCode ||
                state is AuthState.WaitEmailAddress ||
                state is AuthState.WaitEmailCode
        val onLeftSoftkey: () -> Unit = {
            if (isPasswordScreen || isEmailAddressScreen) {
                actionsA.showSymbolsDialog { symbol -> stateB.loginInputEngine()?.insertSymbol(symbol) }
            } else if (isRegistrationScreen) {
                val activeEngine =
                    if (stateA.etRegisterLastName()?.hasFocus() == true) {
                        stateB.registerLastNameEngine()
                    } else {
                        stateB.registerFirstNameEngine()
                    }
                actionsA.showSymbolsDialog { symbol -> activeEngine?.insertSymbol(symbol) }
            } else {
                showLoginOptionsMenu()
            }
        }
        val updateLoginSoftkeysForView: (View?) -> Unit = { focusedView ->
            val (centerLabel, centerAction) = actionsB.loginCenterSoftkeyForView(focusedView, state, doSubmit)
            stateA.softkeyManager().update(
                left = if (isPasswordScreen || isEmailAddressScreen || isRegistrationScreen) "Symbols" else "Options",
                center = centerLabel,
                right = if (isBackToPhoneScreen || state is AuthState.WaitPasswordRecoveryCode) "Back" else "Exit",
                onLeft = onLeftSoftkey,
                onCenter = centerAction,
                onRight = {
                    when {
                        isBackToPhoneScreen -> {
                            if (!stateA.telegramManager().isAuthQueryInProgress) {
                                stateA.telegramManager().showPhoneNumberLogin()
                            }
                        }
                        state is AuthState.WaitPasswordRecoveryCode -> {
                            if (!stateA.telegramManager().isAuthQueryInProgress) {
                                stateA.telegramManager().showPasswordLogin()
                            }
                        }
                        else -> activity.finish()
                    }
                },
            )
        }

        actionsB.collectLoginFocusControls().forEach { control ->
            val existingListener = control.onFocusChangeListener
            control.setOnFocusChangeListener { v, hasFocus ->
                existingListener?.onFocusChange(v, hasFocus)
                if (hasFocus) {
                    updateLoginSoftkeysForView(v)
                }
            }
        }

        val initialFocus: View? =
            when {
                state is AuthState.WaitRegistration -> stateA.etRegisterFirstName()
                livLoginInput?.visibility == View.VISIBLE -> stateA.etLoginInput()
                state is AuthState.WaitOtherDeviceConfirmation -> btnPhoneLogin
                else -> actionsB.collectLoginFocusControls().firstOrNull { actionsB.isLoginControlVisible(it) }
            }
        // Every auth-state render rebuilds visibility; refresh
        // the focus chain now so no next-focus id still points
        // at a control this state hid (stale targets are what
        // TAB focus search throws on).
        actionsB.updateLoginFocusChain()
        updateLoginSoftkeysForView(initialFocus)
        initialFocus?.requestFocus()
    }

    private fun showLoginOptionsMenu() {
        val options =
            listOf(
                MenuOption(id = 1, title = UiText.resource(R.string.menu_login_use_sim_phone_number)) { actionsB.requestSimPhonePrefill() },
                MenuOption(id = 2, title = UiText.resource(R.string.menu_login_proxy_settings)) {
                    ProxySettingsDialog(activity, stateA.telegramManager(), stateA.telegramManager().keypadTimeoutMs) {
                        actionsA.updateLoginConnectionState(stateA.telegramManager().connectionState.value)
                    }.show()
                },
                MenuOption(id = 3, title = UiText.resource(R.string.menu_login_api_credentials_settings)) { actionsB.showSettingsScreen() },
            )
        OptionsMenuDialog(activity, "Login Options", options).show()
    }

    private fun renderWaitEmailAddressState(
        state: AuthState.WaitEmailAddress,
        view: View,
        livLoginInput: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
    ) {
        livLoginInput?.let { liv ->
            liv.visibility = View.VISIBLE
            liv.labelText = "Email Address:"
            liv.modeView.visibility = View.VISIBLE
            liv.setAutofillPurpose(AutofillPurpose.EMAIL_ADDRESS)
        }
        view.findViewById<View>(R.id.layout_qr_container)?.visibility = View.GONE
        btnSubmit.visibility = View.VISIBLE
        view.findViewById<Button>(R.id.btn_qr_login)?.visibility = View.GONE
        view.findViewById<Button>(R.id.btn_use_sim_number)?.visibility = View.GONE
        val tf = stateA.etLoginInput()?.typeface
        stateA.etLoginInput()?.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        stateA.etLoginInput()?.typeface = tf
        stateA.etLoginInput()?.hint = "name@example.com"
        stateB.loginInputEngine()?.isModeSwitchingEnabled = true
        stateB.loginInputEngine()?.isSymbolPickerEnabled = true
        stateB.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.LOWER)
        btnSubmit.setText(R.string.ui_loginrenderflow_send_code)

        if (state.errorMessage != null) {
            val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
            tvStatus.announceForAccessibility(errorMessage)
        } else {
            tvStatus.setText(R.string.ui_loginrenderflow_enter_your_email_address_to_receive_a_lo)
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
        }

        val btnEditPhone = view.findViewById<Button>(R.id.btn_edit_phone)
        btnEditPhone?.visibility = View.VISIBLE
        btnEditPhone?.setOnClickListener {
            if (!stateA.telegramManager().isAuthQueryInProgress) {
                stateA.telegramManager().showPhoneNumberLogin()
            }
        }
    }

    private fun renderWaitEmailCodeState(
        state: AuthState.WaitEmailCode,
        view: View,
        livLoginInput: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
    ) {
        livLoginInput?.let { liv ->
            liv.visibility = View.VISIBLE
            liv.labelText = "Email Verification Code (numbers only):"
            liv.modeView.visibility = View.GONE
            liv.setAutofillPurpose(AutofillPurpose.EMAIL_OTP)
        }
        view.findViewById<View>(R.id.layout_qr_container)?.visibility = View.GONE
        btnSubmit.visibility = View.VISIBLE
        view.findViewById<Button>(R.id.btn_qr_login)?.visibility = View.GONE
        view.findViewById<Button>(R.id.btn_use_sim_number)?.visibility = View.GONE
        val tf = stateA.etLoginInput()?.typeface
        stateA.etLoginInput()?.inputType = InputType.TYPE_CLASS_NUMBER
        stateA.etLoginInput()?.typeface = tf
        stateA.etLoginInput()?.hint =
            if (state.codeLength > 0) {
                (1..state.codeLength.coerceAtMost(8)).joinToString("")
            } else {
                "123456"
            }
        stateA.etLoginInput()?.setText("")
        stateB.loginInputEngine()?.isModeSwitchingEnabled = false
        stateB.loginInputEngine()?.isSymbolPickerEnabled = false
        stateB.loginInputEngine()?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
        btnSubmit.setText(R.string.ui_loginrenderflow_verify_code)

        if (state.errorMessage != null) {
            val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
            tvStatus.announceForAccessibility(errorMessage)
        } else {
            tvStatus.text =
                if (state.emailAddressPattern.isNotBlank()) {
                    "Code sent to ${state.emailAddressPattern}"
                } else {
                    "Enter code sent to your email"
                }
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
        }

        val btnResendCode = view.findViewById<Button>(R.id.btn_resend_code)
        btnResendCode?.visibility = View.VISIBLE
        btnResendCode?.setText(R.string.ui_loginrenderflow_resend_code)
        btnResendCode?.isEnabled = !stateA.telegramManager().isAuthQueryInProgress
        btnResendCode?.setOnClickListener {
            if (!stateA.telegramManager().isAuthQueryInProgress) {
                actionsA.showToast("Requesting new email code...", false)
                actionsB.updateLoginProgressState(true)
                stateA.telegramManager().resendEmailAuthenticationCode()
            }
        }

        bindEditPhoneButton(view, stateA.telegramManager())
    }
}

private fun bindEditPhoneButton(
    view: View,
    telegramManager: com.teleflip.app.telegram.TelegramManager,
) {
    val btnEditPhone = view.findViewById<Button>(R.id.btn_edit_phone)
    btnEditPhone?.visibility = View.VISIBLE
    btnEditPhone?.setOnClickListener {
        if (!telegramManager.isAuthQueryInProgress) {
            telegramManager.showPhoneNumberLogin()
        }
    }
}

private fun configureSwitchAccountButton(
    activity: AppCompatActivity,
    view: View,
    showAccountsDialog: () -> Unit,
) {
    val btnSwitchAccount = view.findViewById<Button>(R.id.btn_switch_account) ?: return
    val activeSlot = AccountSlots.activeSlot(activity)
    val occupiedSlots = AccountSlots.occupiedSlots(activity)
    val hasOtherOccupied = AccountSlotPolicy.hasOtherOccupiedSlot(activeSlot, occupiedSlots)
    btnSwitchAccount.visibility = if (hasOtherOccupied) View.VISIBLE else View.GONE
    btnSwitchAccount.setOnClickListener { showAccountsDialog() }
}

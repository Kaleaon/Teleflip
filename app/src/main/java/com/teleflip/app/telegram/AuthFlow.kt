package com.teleflip.app.telegram

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Authentication submissions (phone number, QR, code, password,
 * recovery, registration) plus the in-flight guard and its
 * 15-second timeout safeguard, extracted verbatim from
 * TelegramManager (CODE-01 slice 101). TelegramManager keeps
 * delegating stubs and properties; the coroutine scope, context,
 * TDLib client provider, auth/connection state flows, result
 * handler, proxy-failover hook, and log tag arrive as seams so
 * behaviour is unchanged. The in-flight flag, timeout job, and
 * last phone number live here now.
 */
class AuthFlow(
    private val scope: CoroutineScope,
    private val context: Context,
    private val tdClient: () -> Client?,
    private val authState: MutableStateFlow<AuthState>,
    private val connectionState: StateFlow<String>,
    private val resultHandler: Client.ResultHandler,
    private val runAutoProxyFailover: () -> Unit,
    private val tag: String,
) {
    private val _isAuthQueryInProgress = MutableStateFlow(false)
    val isAuthQueryInProgressFlow: StateFlow<Boolean> = _isAuthQueryInProgress.asStateFlow()

    var isAuthQueryInProgress: Boolean
        get() = _isAuthQueryInProgress.value
        set(value) {
            _isAuthQueryInProgress.value = value
        }

    private var authTimeoutJob: Job? = null
    private var lastWaitPassword: AuthState.WaitPassword? = null

    private fun startAuthTimeoutSafeguard() {
        authTimeoutJob?.cancel()
        authTimeoutJob =
            scope.launch {
                delay(15_000L)
                if (isAuthQueryInProgress) {
                    // Dec 26 2026 login wedge (1.2.3, F-03L): this
                    // timeout used to clear the in-flight guard, but
                    // TDLib still held the authorization query while
                    // the connection sat at Connecting, so every
                    // retry the UI invited was rejected with 400
                    // "Another authorization query has started" and
                    // filed its own bug report. The app cannot
                    // cancel a pending TDLib auth query, so keep
                    // the guard latched until TDLib actually
                    // answers: the result handler, an auth-state
                    // change, and the client lifecycle all clear
                    // it. Retries stay ignored (reportInfo only)
                    // instead of becoming guaranteed 400s.
                    com.teleflip.app.report.AdbReporter.reportWarning(
                        tag,
                        "Auth query still pending after 15 seconds; keeping in-flight guard latched until TDLib answers",
                    )
                    val timeoutMsg =
                        "Still waiting for Telegram (connection: ${connectionState.value}). " +
                            "Your earlier login request is still pending and retrying now would be rejected, " +
                            "so please wait. If it never finishes, close and reopen TeleFlip."
                    when (val curr = authState.value) {
                        is AuthState.WaitPhoneNumber -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitOtherDeviceConfirmation -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitCode -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitEmailAddress -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitEmailCode -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitPassword -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitPasswordRecoveryCode -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitRegistration -> authState.value = curr.copy(errorMessage = timeoutMsg)
                        else -> authState.value = AuthState.Error(timeoutMsg)
                    }
                    runAutoProxyFailover()
                }
            }
    }

    fun clearAuthTimeoutSafeguard() {
        authTimeoutJob?.cancel()
        authTimeoutJob = null
    }

    private fun isClientActive(): Boolean {
        return tdClient() != null && connectionState.value != "Init error"
    }

    private fun handleClientUnavailable() {
        // Slice 1010: warning only, no bug report. Every auth entry
        // point funnels here, so the old ERROR report queued a bug
        // report per login tap against a still-starting, init-error,
        // or locked client. The root cause is already reported at
        // client creation (ClientLifecycleFlow); the guidance text
        // below is what the user needs.
        com.teleflip.app.report.AdbReporter.reportWarning(
            tag,
            "Authorization submission attempted while TDLib client is unavailable",
        )
        val msg = "Telegram client unavailable. Please check connection or tap Retry Connection."
        when (val curr = authState.value) {
            is AuthState.WaitPhoneNumber -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitOtherDeviceConfirmation -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitCode -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitEmailAddress -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitEmailCode -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitPassword -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitPasswordRecoveryCode -> authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitRegistration -> authState.value = curr.copy(errorMessage = msg)
            else -> authState.value = AuthState.WaitPhoneNumber(errorMessage = msg)
        }
        runAutoProxyFailover()
    }

    var lastPhoneNumber: String = ""

    fun sendPhoneNumber(
        phone: String,
        defaultCallingCode: String? = null,
    ) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "sendPhoneNumber ignored: authorization query already in flight")
            return
        }
        val knownCodes =
            com.teleflip.app.ui.CountryCatalog
                .loadFromAssets(context)
                .map { it.callingCode }
                .toSet()
        val normalizedResult =
            com.teleflip.app.input.PhoneNumberNormalizer.normalize(
                rawInput = phone,
                defaultCallingCode = defaultCallingCode,
                knownCallingCodes = knownCodes,
            )
        val normalized =
            when (normalizedResult) {
                is com.teleflip.app.input.PhoneNormalizationResult.Valid -> normalizedResult.e164
                is com.teleflip.app.input.PhoneNormalizationResult.Invalid -> {
                    authState.value = AuthState.WaitPhoneNumber(errorMessage = normalizedResult.reason)
                    return
                }
            }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        lastPhoneNumber = normalized
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting phone number ending in ${normalized.takeLast(2)}")
        val settings =
            TdApi.PhoneNumberAuthenticationSettings().apply {
                allowFlashCall = false
                allowMissedCall = false
                isCurrentPhoneNumber = true
                allowSmsRetrieverApi = false
            }
        tdClient()?.send(TdApi.SetAuthenticationPhoneNumber(normalized, settings), resultHandler)
    }

    fun requestQrCodeLogin() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "requestQrCodeLogin ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Requesting QR code authentication")
        tdClient()?.send(TdApi.RequestQrCodeAuthentication(longArrayOf()), resultHandler)
    }

    fun showPhoneNumberLogin() {
        val currentState = authState.value
        val blockWhileInFlight =
            currentState is AuthState.WaitCode ||
                currentState is AuthState.WaitEmailAddress ||
                currentState is AuthState.WaitEmailCode
        if (isAuthQueryInProgress && blockWhileInFlight) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "showPhoneNumberLogin ignored: authorization query already in flight")
            return
        }
        val phoneToEdit =
            when (currentState) {
                is AuthState.WaitCode -> currentState.phoneNumber.ifBlank { lastPhoneNumber }
                else -> lastPhoneNumber
            }
        authState.value = AuthState.WaitPhoneNumber(initialPhoneNumber = phoneToEdit)
    }

    fun showPasswordLogin() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "showPasswordLogin ignored: authorization query already in flight")
            return
        }
        val currentState = authState.value
        val cached = lastWaitPassword
        authState.value =
            if (cached != null) {
                cached.copy(errorMessage = null)
            } else {
                val pattern = (currentState as? AuthState.WaitPasswordRecoveryCode)?.recoveryEmailPattern.orEmpty()
                AuthState.WaitPassword(
                    hasRecoveryEmailAddress = pattern.isNotBlank(),
                    recoveryEmailAddressPattern = pattern,
                    errorMessage = null,
                )
            }
    }

    fun checkCode(code: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "checkCode ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient()?.send(TdApi.CheckAuthenticationCode(code), resultHandler)
    }

    fun resendAuthenticationCode() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "resendAuthenticationCode ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Requesting authentication code resend")
        tdClient()?.send(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()), resultHandler)
    }

    fun setAuthenticationEmailAddress(email: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "setAuthenticationEmailAddress ignored: authorization query already in flight")
            return
        }
        val trimmed = email.trim()
        if (!isValidEmailAddress(trimmed)) {
            authState.value = AuthState.WaitEmailAddress(errorMessage = INVALID_EMAIL_MESSAGE)
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting authentication email address")
        tdClient()?.send(TdApi.SetAuthenticationEmailAddress(trimmed), resultHandler)
    }

    fun checkAuthenticationEmailCode(code: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "checkAuthenticationEmailCode ignored: authorization query already in flight")
            return
        }
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            val curr = authState.value
            if (curr is AuthState.WaitEmailCode) {
                authState.value = curr.copy(errorMessage = "Please enter email verification code.")
            }
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting email authentication code")
        tdClient()?.send(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(trimmed)), resultHandler)
    }

    fun resendEmailAuthenticationCode() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "resendEmailAuthenticationCode ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Requesting email authentication code resend")
        tdClient()?.send(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()), resultHandler)
    }

    fun checkPassword(password: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "checkPassword ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient()?.send(TdApi.CheckAuthenticationPassword(password), resultHandler)
    }

    fun requestPasswordRecovery() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "requestPasswordRecovery ignored: authorization query already in flight")
            return
        }
        val currentState = authState.value
        if (currentState is AuthState.WaitPassword) {
            lastWaitPassword = currentState
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient()?.send(TdApi.RequestAuthenticationPasswordRecovery(), resultHandler)
    }

    fun recoverPassword(code: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "recoverPassword ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient()?.send(TdApi.RecoverAuthenticationPassword(code, "", ""), resultHandler)
    }

    fun resetAccount() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "resetAccount ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient()?.send(TdApi.DeleteAccount("Account reset requested from login view", ""), resultHandler)
    }

    fun registerUser(
        firstName: String,
        lastName: String = "",
        disableNotification: Boolean = false,
    ) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "registerUser ignored: authorization query already in flight")
            return
        }
        val validation = com.teleflip.app.model.RegistrationPolicy.validate(firstName, lastName)
        if (validation is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Invalid) {
            val curr = authState.value
            if (curr is AuthState.WaitRegistration) {
                authState.value = curr.copy(errorMessage = validation.message)
            }
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        val valid = validation as com.teleflip.app.model.RegistrationPolicy.ValidationResult.Valid
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting user registration")
        tdClient()?.send(TdApi.RegisterUser(valid.firstName, valid.lastName, disableNotification), resultHandler)
    }

    companion object {
        const val INVALID_EMAIL_MESSAGE = "Please enter a valid email address."

        fun isValidEmailAddress(email: String): Boolean {
            val trimmed = email.trim()
            if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
            val atIndex = trimmed.indexOf('@')
            if (atIndex <= 0 || atIndex != trimmed.lastIndexOf('@')) return false
            val domain = trimmed.substring(atIndex + 1)
            if (domain.isEmpty() || !domain.contains('.')) return false
            return domain.split('.').all { it.isNotEmpty() }
        }
    }
}

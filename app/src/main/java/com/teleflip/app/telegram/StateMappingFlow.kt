package com.teleflip.app.telegram

import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi

/**
 * TDLib state mapping: authentication-code delivery mapping
 * (mapWaitCodeState / describeCodeDeliveryType) and connection
 * state labelling (handleConnectionState). Extracted verbatim
 * from TelegramManager (CODE-01 slice 126); TelegramManager
 * keeps delegating stubs with the original signatures (the
 * mapWaitCodeState stub is test-used, the handleConnectionState
 * stub is reflection-invoked by ProxyManagerTest).
 * lastPhoneNumber stays owned by AuthFlow and proxy state by
 * ProxyFlow, arriving as provider/setter seams.
 */
class StateMappingFlow(
    private val tag: String,
    private val connectionState: MutableStateFlow<String>,
    private val isProxyActive: () -> Boolean,
    private val lastPhoneNumber: () -> String,
    private val setLastPhoneNumber: (String) -> Unit,
    private val onConnectionReady: () -> Unit = {},
) {
    fun mapWaitCodeState(
        codeInfo: TdApi.AuthenticationCodeInfo?,
        nowMs: Long = System.currentTimeMillis(),
    ): AuthState.WaitCode {
        val phone = codeInfo?.phoneNumber?.trim().orEmpty().ifBlank { lastPhoneNumber() }
        if (phone.isNotBlank()) {
            setLastPhoneNumber(phone)
        }
        val delivery = describeCodeDeliveryType(codeInfo?.type)
        val nextDelivery = codeInfo?.nextType?.let { describeCodeDeliveryType(it).ifBlank { null } }
        val timeout = (codeInfo?.timeout ?: 0).coerceAtLeast(0)
        val resendAvailableAtMs = if (nextDelivery != null && timeout > 0) nowMs + (timeout * 1000L) else 0L
        val isAlphanumeric =
            codeInfo?.type is TdApi.AuthenticationCodeTypeSmsWord ||
                codeInfo?.type is TdApi.AuthenticationCodeTypeSmsPhrase
        return AuthState.WaitCode(
            info = delivery,
            phoneNumber = phone,
            deliveryMethod = delivery,
            nextDeliveryMethod = nextDelivery,
            timeoutSeconds = timeout,
            resendAvailableAtMs = resendAvailableAtMs,
            isAlphanumeric = isAlphanumeric,
        )
    }

    private fun describeCodeDeliveryType(type: TdApi.AuthenticationCodeType?): String =
        when (type) {
            is TdApi.AuthenticationCodeTypeTelegramMessage -> "Telegram"
            is TdApi.AuthenticationCodeTypeSms,
            is TdApi.AuthenticationCodeTypeSmsWord,
            is TdApi.AuthenticationCodeTypeSmsPhrase,
            is TdApi.AuthenticationCodeTypeFirebaseAndroid,
            is TdApi.AuthenticationCodeTypeFirebaseIos,
            -> "SMS"
            is TdApi.AuthenticationCodeTypeCall -> "Phone Call"
            is TdApi.AuthenticationCodeTypeFlashCall -> "Flash Call"
            is TdApi.AuthenticationCodeTypeMissedCall -> "Missed Call"
            is TdApi.AuthenticationCodeTypeFragment -> "Fragment"
            else -> ""
        }

    fun handleConnectionState(state: TdApi.ConnectionState) {
        val isProxyActive = isProxyActive()
        val label =
            when (state.constructor) {
                TdApi.ConnectionStateConnecting.CONSTRUCTOR -> if (isProxyActive) "Connecting via Proxy..." else "Connecting..."
                TdApi.ConnectionStateConnectingToProxy.CONSTRUCTOR -> "Proxy..."
                TdApi.ConnectionStateUpdating.CONSTRUCTOR -> "Updating..."
                TdApi.ConnectionStateReady.CONSTRUCTOR -> if (isProxyActive) "Online via Proxy" else "Online"
                else -> "Waiting for network"
            }
        connectionState.value = label
        if (state.constructor == TdApi.ConnectionStateReady.CONSTRUCTOR) {
            onConnectionReady()
        }
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Connection state: $label")
        // Crash-report port (P-04, spec §5.3): connection
        // transitions are trail points — a crash report then shows
        // the last connection state.
        com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "connection state: $label")
    }
}

package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.TdlibErrorPolicy
import org.drinkless.tdlib.TdApi

/**
 * Shared Telegram-layer boundary helper for uninitialized or disconnected
 * TDLib checks. Logs the raw technical state for diagnostics while returning
 * concise plain-language guidance to UI callbacks.
 */
internal object TelegramCallbackErrors {
    private const val TAG = "TeleFlip"
    private const val RAW_NOT_INITIALIZED = "TDLib is not initialized"
    private const val RAW_NOT_CONNECTED = "TDLib is not connected"

    fun notInitialized(source: String = TAG): String = formatAndLog(source, RAW_NOT_INITIALIZED)

    fun notConnected(source: String = TAG): String = formatAndLog(source, RAW_NOT_CONNECTED)

    fun notConnectedTdError(source: String = TAG): TdApi.Error = TdApi.Error(-1, formatAndLog(source, RAW_NOT_CONNECTED))

    private fun formatAndLog(
        source: String,
        rawMessage: String,
    ): String {
        runCatching { Log.e(TAG, "$source: $rawMessage") }
        return TdlibErrorPolicy.formatUserError(code = 0, message = rawMessage)
    }
}

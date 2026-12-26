package com.teleflip.app.model

import android.content.ActivityNotFoundException
import android.util.Log
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Shared plain-language error formatter for runtime exceptions and
 * TDLib operation callbacks. Always logs raw exception details via
 * [Log.e] while returning short, jargon-free guidance for users.
 */
object UserErrorFormatter {
    private const val DEFAULT_TAG = "TeleFlip"
    const val DEFAULT_FALLBACK = "Something went wrong. Please try again."

    fun formatException(
        error: Throwable?,
        fallback: String = DEFAULT_FALLBACK,
        tag: String = DEFAULT_TAG,
        logError: Boolean = true,
    ): String {
        if (logError && error != null) {
            runCatching {
                Log.e(tag, "$fallback (${error.javaClass.simpleName}: ${error.message})", error)
            }
        }
        return when (error) {
            is SecurityException ->
                "Permission is needed to complete this action."
            is FileNotFoundException ->
                "That file could not be found. Pick another file and try again."
            is IOException ->
                "Could not read or save that file. Check storage and try again."
            is OutOfMemoryError ->
                "Not enough memory to open that file. Try a smaller file."
            is ActivityNotFoundException ->
                "No compatible app is installed for this action."
            else -> fallback
        }
    }

    fun formatCallbackError(
        rawError: String?,
        fallback: String = DEFAULT_FALLBACK,
    ): String = TdlibErrorPolicy.formatUserError(code = 0, message = rawError, fallback = fallback)

    fun formatCallbackError(
        error: Throwable?,
        fallback: String = DEFAULT_FALLBACK,
        tag: String = DEFAULT_TAG,
    ): String {
        if (error != null) {
            runCatching {
                Log.e(tag, "$fallback (${error.javaClass.simpleName}: ${error.message})", error)
            }
        }
        val mappedException =
            when (error) {
                is SecurityException,
                is FileNotFoundException,
                is IOException,
                is OutOfMemoryError,
                is ActivityNotFoundException,
                -> formatException(error, fallback, tag, logError = false)
                else -> null
            }
        return mappedException ?: TdlibErrorPolicy.formatUserError(
            code = 0,
            message = error?.message,
            fallback = fallback,
        )
    }

    /**
     * Defensive alert-sink guard: only translates messages containing residual
     * technical markers (TDLib, TdApi, uppercase protocol tokens, etc.) so
     * legitimate plain-language validation prompts stay unchanged.
     */
    fun sanitizeErrorAlert(
        message: String,
        fallback: String = DEFAULT_FALLBACK,
    ): String {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return fallback
        return if (TdlibErrorPolicy.isRawTechnicalMessage(trimmed)) {
            TdlibErrorPolicy.formatUserError(code = 0, message = trimmed, fallback = fallback)
        } else {
            message
        }
    }
}

// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.io.IOException
import java.net.SocketTimeoutException

enum class ListLoadErrorReason(
    val title: String,
    val detail: String,
    private val stalePrefix: String,
) {
    NETWORK_UNAVAILABLE(
        title = "Couldn't reach Telegram",
        detail = "Check your connection and try again.",
        stalePrefix = "Couldn't refresh.",
    ),
    TIMEOUT(
        title = "Request timed out",
        detail = "Telegram took too long to respond. Try again.",
        stalePrefix = "Refresh timed out.",
    ),
    RATE_LIMITED(
        title = "Too many requests",
        detail = "Please wait a moment and try again.",
        stalePrefix = "Server busy.",
    ),
    NOT_CONNECTED(
        title = "Not connected to Telegram",
        detail = "Wait for connection and try again.",
        stalePrefix = "Not connected.",
    ),
    SERVER_ERROR(
        title = "Couldn't load data",
        detail = "Something went wrong. Please try again.",
        stalePrefix = "Couldn't refresh.",
    ),
    ;

    fun staleBannerFor(noun: String = "items"): String = "$stalePrefix Showing saved $noun."

    companion object {
        fun fromTdError(
            code: Int,
            message: String?,
        ): ListLoadErrorReason {
            val lower = message.orEmpty().lowercase()
            return when {
                isNotConnected(lower) -> NOT_CONNECTED
                code == 429 || lower.contains("flood_wait") || lower.contains("too many requests") ->
                    RATE_LIMITED
                code == 408 || lower.contains("timeout") || lower.contains("timed out") ->
                    TIMEOUT
                isNetworkError(code, lower) ->
                    NETWORK_UNAVAILABLE
                else -> SERVER_ERROR
            }
        }

        fun fromErrorMessage(message: String?): ListLoadErrorReason = fromTdError(code = 0, message = message)

        fun fromException(error: Throwable?): ListLoadErrorReason =
            when (error) {
                is SocketTimeoutException -> TIMEOUT
                is IOException -> NETWORK_UNAVAILABLE
                else -> fromTdError(code = 0, message = error?.message)
            }

        private fun isNotConnected(lowerMessage: String): Boolean = lowerMessage.contains("not connected") || lowerMessage.contains("not initialized")

        private fun isNetworkError(
            code: Int,
            lowerMessage: String,
        ): Boolean =
            code == 502 ||
                code == 503 ||
                code == 504 ||
                NETWORK_KEYWORDS.any { lowerMessage.contains(it) }

        private val NETWORK_KEYWORDS =
            listOf("network", "offline", "connect", "unreachable", "host", "internet")
    }
}

sealed class ListLoadOutcome<out T> {
    abstract val dataOrNull: T?
    abstract val errorOrNull: ListLoadErrorReason?

    data class Success<T>(
        val data: T,
    ) : ListLoadOutcome<T>() {
        override val dataOrNull: T = data
        override val errorOrNull: ListLoadErrorReason? = null
    }

    data class StaleWithError<T>(
        val data: T,
        val error: ListLoadErrorReason,
    ) : ListLoadOutcome<T>() {
        override val dataOrNull: T = data
        override val errorOrNull: ListLoadErrorReason = error
    }

    data class Failure(
        val error: ListLoadErrorReason,
    ) : ListLoadOutcome<Nothing>() {
        override val dataOrNull: Nothing? = null
        override val errorOrNull: ListLoadErrorReason = error
    }
}

fun <T> ListLoadOutcome<List<T>>.itemsOrEmpty(): List<T> = dataOrNull.orEmpty()

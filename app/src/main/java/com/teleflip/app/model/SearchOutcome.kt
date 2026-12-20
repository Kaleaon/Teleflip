// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

enum class SearchErrorReason(
    val title: String,
    val detail: String,
    val partialBannerText: String,
    val paginationRetryText: String,
) {
    NETWORK_UNAVAILABLE(
        title = "Couldn't reach Telegram servers",
        detail = "Check your connection and try again.",
        partialBannerText = "Showing local matches. Server search failed — Retry",
        paginationRetryText = "Couldn't load more messages. Retry",
    ),
    TIMEOUT(
        title = "Search timed out",
        detail = "Telegram took too long to respond. Try again.",
        partialBannerText = "Showing local matches. Server timed out — Retry",
        paginationRetryText = "Loading more timed out. Retry",
    ),
    RATE_LIMITED(
        title = "Too many searches",
        detail = "Please wait a moment and try again.",
        partialBannerText = "Showing local matches. Server busy — Retry",
        paginationRetryText = "Too many requests. Retry",
    ),
    SERVER_ERROR(
        title = "Search failed",
        detail = "Something went wrong on Telegram. Try again.",
        partialBannerText = "Showing local matches. Server search failed — Retry",
        paginationRetryText = "Couldn't load more messages. Retry",
    ),
    ;

    companion object {
        fun fromTdError(
            code: Int,
            message: String?,
        ): SearchErrorReason {
            val lower = message.orEmpty().lowercase()
            return when {
                code == 429 || lower.contains("flood_wait") || lower.contains("too many requests") ->
                    RATE_LIMITED
                code == 408 || lower.contains("timeout") || lower.contains("timed out") ->
                    TIMEOUT
                isNetworkError(code, lower) ->
                    NETWORK_UNAVAILABLE
                else -> SERVER_ERROR
            }
        }

        private fun isNetworkError(
            code: Int,
            lowerMessage: String,
        ): Boolean =
            code == 0 ||
                code == 502 ||
                code == 503 ||
                code == 504 ||
                NETWORK_KEYWORDS.any { lowerMessage.contains(it) }

        private val NETWORK_KEYWORDS =
            listOf("network", "offline", "connect", "unreachable", "host", "internet")
    }
}

sealed class SearchOutcome<out T> {
    abstract val items: List<T>
    abstract val totalCount: Int
    abstract val nextOffset: String
    abstract val nextFromMessageId: Long

    data class Success<T>(
        override val items: List<T>,
        override val totalCount: Int = items.size,
        override val nextOffset: String = "",
        override val nextFromMessageId: Long = 0L,
    ) : SearchOutcome<T>()

    data class Partial<T>(
        override val items: List<T>,
        val error: SearchErrorReason,
        override val totalCount: Int = items.size,
        override val nextOffset: String = "",
        override val nextFromMessageId: Long = 0L,
    ) : SearchOutcome<T>()

    data class Failure(
        val error: SearchErrorReason,
    ) : SearchOutcome<Nothing>() {
        override val items: List<Nothing> = emptyList()
        override val totalCount: Int = 0
        override val nextOffset: String = ""
        override val nextFromMessageId: Long = 0L
    }
}

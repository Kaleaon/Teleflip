// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchOutcomeTest {
    @Test
    fun fromTdErrorMapsRateLimitTimeoutNetworkAndServerErrors() {
        assertEquals(SearchErrorReason.RATE_LIMITED, SearchErrorReason.fromTdError(429, "Too Many Requests: retry after 5"))
        assertEquals(SearchErrorReason.RATE_LIMITED, SearchErrorReason.fromTdError(420, "FLOOD_WAIT_10"))
        assertEquals(SearchErrorReason.TIMEOUT, SearchErrorReason.fromTdError(408, "Request timeout"))
        assertEquals(SearchErrorReason.TIMEOUT, SearchErrorReason.fromTdError(500, "Connection timed out"))
        assertEquals(SearchErrorReason.NETWORK_UNAVAILABLE, SearchErrorReason.fromTdError(0, "offline"))
        assertEquals(SearchErrorReason.NETWORK_UNAVAILABLE, SearchErrorReason.fromTdError(503, "Service unavailable"))
        assertEquals(SearchErrorReason.NETWORK_UNAVAILABLE, SearchErrorReason.fromTdError(500, "Network unreachable"))
        assertEquals(SearchErrorReason.SERVER_ERROR, SearchErrorReason.fromTdError(500, "Internal error"))
    }

    @Test
    fun errorCopyAvoidsRawCodesAndInternalClassNames() {
        for (reason in SearchErrorReason.values()) {
            val allCopy = listOf(reason.title, reason.detail, reason.partialBannerText, reason.paginationRetryText)
            for (text in allCopy) {
                assertTrue("Copy should be non-blank", text.isNotBlank())
                assertFalse("Copy should not mention TdApi: $text", text.contains("TdApi"))
                assertFalse("Copy should not mention raw numeric error codes: $text", Regex("\\b[45]\\d\\d\\b").containsMatchIn(text))
            }
        }
    }

    @Test
    fun outcomeStatesExposeConsistentFields() {
        val success = SearchOutcome.Success(items = listOf("a"), totalCount = 5, nextOffset = "p2", nextFromMessageId = 99L)
        assertEquals(listOf("a"), success.items)
        assertEquals(5, success.totalCount)
        assertEquals("p2", success.nextOffset)
        assertEquals(99L, success.nextFromMessageId)

        val partial = SearchOutcome.Partial(items = listOf("b"), error = SearchErrorReason.TIMEOUT)
        assertEquals(listOf("b"), partial.items)
        assertEquals(SearchErrorReason.TIMEOUT, partial.error)

        val failure = SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE)
        assertTrue(failure.items.isEmpty())
        assertEquals(0, failure.totalCount)
        assertEquals("", failure.nextOffset)
        assertEquals(0L, failure.nextFromMessageId)
    }
}

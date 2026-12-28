package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class ListLoadOutcomeTest {
    @Test
    fun fromTdError_classifiesRateLimitTimeoutNetworkNotConnectedAndServer() {
        assertEquals(ListLoadErrorReason.RATE_LIMITED, ListLoadErrorReason.fromTdError(429, "FLOOD_WAIT_30"))
        assertEquals(ListLoadErrorReason.TIMEOUT, ListLoadErrorReason.fromTdError(408, "Request timeout"))
        assertEquals(ListLoadErrorReason.NETWORK_UNAVAILABLE, ListLoadErrorReason.fromTdError(503, "Service unavailable"))
        assertEquals(ListLoadErrorReason.NETWORK_UNAVAILABLE, ListLoadErrorReason.fromTdError(0, "Network unreachable"))
        assertEquals(ListLoadErrorReason.NOT_CONNECTED, ListLoadErrorReason.fromTdError(0, "Not connected to Telegram"))
        assertEquals(ListLoadErrorReason.SERVER_ERROR, ListLoadErrorReason.fromTdError(500, "INTERNAL_SERVER_ERROR"))
    }

    @Test
    fun fromException_classifiesTimeoutIoAndFallback() {
        assertEquals(ListLoadErrorReason.TIMEOUT, ListLoadErrorReason.fromException(SocketTimeoutException("read timed out")))
        assertEquals(ListLoadErrorReason.NETWORK_UNAVAILABLE, ListLoadErrorReason.fromException(IOException("host unreachable")))
        assertEquals(ListLoadErrorReason.SERVER_ERROR, ListLoadErrorReason.fromException(IllegalStateException("boom")))
    }

    @Test
    fun userFacingCopy_isPlainLanguageWithoutTdlibClassNamesOrCodes() {
        for (reason in ListLoadErrorReason.values()) {
            val combined = "${reason.title} ${reason.detail} ${reason.staleBannerFor("contacts")}"
            assertFalse("Must not expose TdApi: $combined", combined.contains("TdApi", ignoreCase = true))
            assertFalse("Must not expose TDLib: $combined", combined.contains("TDLib", ignoreCase = true))
            assertFalse("Must not expose numeric HTTP/TDLib codes: $combined", Regex("\\b(400|403|408|429|500|502|503|504)\\b").containsMatchIn(combined))
            assertTrue(reason.title.isNotBlank())
            assertTrue(reason.detail.isNotBlank())
        }
        assertEquals(
            "Couldn't refresh. Showing saved contacts.",
            ListLoadErrorReason.NETWORK_UNAVAILABLE.staleBannerFor("contacts"),
        )
    }

    @Test
    fun outcomeHelpers_exposeDataAndErrorCleanly() {
        val success: ListLoadOutcome<List<String>> = ListLoadOutcome.Success(listOf("a", "b"))
        assertEquals(listOf("a", "b"), success.itemsOrEmpty())
        assertNull(success.errorOrNull)

        val stale: ListLoadOutcome<List<String>> =
            ListLoadOutcome.StaleWithError(listOf("cached"), ListLoadErrorReason.NETWORK_UNAVAILABLE)
        assertEquals(listOf("cached"), stale.itemsOrEmpty())
        assertEquals(ListLoadErrorReason.NETWORK_UNAVAILABLE, stale.errorOrNull)

        val failure: ListLoadOutcome<List<String>> = ListLoadOutcome.Failure(ListLoadErrorReason.TIMEOUT)
        assertTrue(failure.itemsOrEmpty().isEmpty())
        assertNull(failure.dataOrNull)
        assertEquals(ListLoadErrorReason.TIMEOUT, failure.errorOrNull)
    }
}

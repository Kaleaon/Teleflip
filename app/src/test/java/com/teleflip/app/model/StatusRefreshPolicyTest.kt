package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusRefreshPolicyTest {
    @Test
    fun noAttemptWithoutClient() {
        assertFalse(StatusRefreshPolicy.shouldAttempt(clientPresent = false))
        assertTrue(StatusRefreshPolicy.shouldAttempt(clientPresent = true))
    }

    @Test
    fun nullClientRaceIsClassifiedAndNotReported() {
        val failure = StatusRefreshPolicy.classifyError("TDLib client is null")
        assertEquals(StatusRefreshPolicy.Failure.CLIENT_UNAVAILABLE, failure)
        assertFalse(StatusRefreshPolicy.shouldReport(failure))
    }

    @Test
    fun queryFailuresAreNotReported() {
        assertEquals(
            StatusRefreshPolicy.Failure.QUERY_FAILED,
            StatusRefreshPolicy.classifyError("TDLib Error [400]: User not found"),
        )
        assertEquals(
            StatusRefreshPolicy.Failure.QUERY_FAILED,
            StatusRefreshPolicy.classifyError(null),
        )
        assertFalse(StatusRefreshPolicy.shouldReport(StatusRefreshPolicy.Failure.QUERY_FAILED))
    }
}

package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TdlibErrorPolicyTest {
    @Test
    fun administratorRightsIsExpectedAndNotReported() {
        val kind = TdlibErrorPolicy.classify(400, "Need administrator rights in the channel chat")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_USER, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
    }

    @Test
    fun noWriteAccessAndStaleTargetsAreExpected() {
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Have no write access to the chat"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Chat not found"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(403, "Message not found"),
        )
        // Dec 13 2026 regression: x8 reports from 1.1.8 in two minutes.
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Can't access the chat"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "CHANNEL_PRIVATE"),
        )
    }

    @Test
    fun rateLimitsAreExpected() {
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(420, "FLOOD_WAIT_30"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "SLOWMODE_WAIT_10"),
        )
    }

    @Test
    fun unexpectedErrorsStillReport() {
        val kind = TdlibErrorPolicy.classify(500, "Internal Server Error")
        assertEquals(TdlibErrorPolicy.Kind.UNEXPECTED, kind)
        assertTrue(TdlibErrorPolicy.shouldReport(kind))
        // A familiar phrase on a server-fault code is still a fault.
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "Chat not found"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, null),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, "Something entirely new"),
        )
    }
}

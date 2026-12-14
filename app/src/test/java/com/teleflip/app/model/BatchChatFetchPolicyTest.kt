package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchChatFetchPolicyTest {
    @Test
    fun chatNotFoundIsClassifiedAndNotReported() {
        val failure = BatchChatFetchPolicy.classifyError("TDLib Error [400]: Chat not found")
        assertEquals(BatchChatFetchPolicy.Failure.CHAT_NOT_FOUND, failure)
        assertFalse(BatchChatFetchPolicy.shouldReport(failure))
    }

    @Test
    fun expectedTdlibErrorsAreNotReported() {
        assertEquals(
            BatchChatFetchPolicy.Failure.EXPECTED,
            BatchChatFetchPolicy.classifyError("TDLib Error [400]: Have no write access to the chat"),
        )
        assertEquals(
            BatchChatFetchPolicy.Failure.EXPECTED,
            BatchChatFetchPolicy.classifyError("Need administrator rights in the channel chat"),
        )
        assertEquals(
            BatchChatFetchPolicy.Failure.EXPECTED,
            BatchChatFetchPolicy.classifyError("TDLib Error [400]: Can't access the chat"),
        )
        assertFalse(BatchChatFetchPolicy.shouldReport(BatchChatFetchPolicy.Failure.EXPECTED))
        assertFalse(BatchChatFetchPolicy.shouldReport(BatchChatFetchPolicy.Failure.TIMEOUT))
    }

    @Test
    fun unknownAndMissingMessagesAreUnexpected() {
        assertEquals(
            BatchChatFetchPolicy.Failure.UNEXPECTED,
            BatchChatFetchPolicy.classifyError("TDLib Error [500]: Internal"),
        )
        assertEquals(
            BatchChatFetchPolicy.Failure.UNEXPECTED,
            BatchChatFetchPolicy.classifyError(null),
        )
        assertTrue(BatchChatFetchPolicy.shouldReport(BatchChatFetchPolicy.Failure.UNEXPECTED))
    }

    @Test
    fun summaryOnlyWhenSomethingUnexpectedHappened() {
        assertNull(BatchChatFetchPolicy.summaryReport(31, 12, 0, null))
        val summary = BatchChatFetchPolicy.summaryReport(31, 12, 2, "boom")
        assertTrue(summary!!.contains("2 unexpected"))
        assertTrue(summary.contains("31 timeout"))
        assertTrue(summary.contains("boom"))
    }

    @Test
    fun deadIdMemoryIsCapped() {
        assertTrue(BatchChatFetchPolicy.shouldRememberDead(0))
        assertFalse(
            BatchChatFetchPolicy.shouldRememberDead(BatchChatFetchPolicy.MAX_DEAD_CHAT_IDS),
        )
    }
}

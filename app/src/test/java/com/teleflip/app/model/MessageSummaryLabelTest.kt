package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageSummaryLabelTest {
    @Test
    fun noSummaryRendersNothing() {
        assertNull(MessageSummaryLabel.metaSuffix("").resolveForTest())
        assertNull(MessageSummaryLabel.contentDescription("").resolveForTest())
        assertNull(MessageSummaryLabel.metaSuffix("  ").resolveForTest())
    }

    @Test
    fun summaryLanguageIsNamed() {
        assertEquals(
            " · summary available (en)",
            MessageSummaryLabel.metaSuffix("en").resolveForTest(),
        )
        assertEquals(
            "summary available in en",
            MessageSummaryLabel.contentDescription("en").resolveForTest(),
        )
    }

    @Test
    fun regionalTagIsKeptAndTrimmed() {
        assertEquals(
            " · summary available (pt-BR)",
            MessageSummaryLabel.metaSuffix(" pt-BR ").resolveForTest(),
        )
    }
}

package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageSummaryLabelTest {
    @Test
    fun noSummaryRendersNothing() {
        assertNull(MessageSummaryLabel.metaSuffix(""))
        assertNull(MessageSummaryLabel.contentDescription(""))
        assertNull(MessageSummaryLabel.metaSuffix("  "))
    }

    @Test
    fun summaryLanguageIsNamed() {
        assertEquals(
            " · summary available (en)",
            MessageSummaryLabel.metaSuffix("en"),
        )
        assertEquals(
            "summary available in en",
            MessageSummaryLabel.contentDescription("en"),
        )
    }

    @Test
    fun regionalTagIsKeptAndTrimmed() {
        assertEquals(
            " · summary available (pt-BR)",
            MessageSummaryLabel.metaSuffix(" pt-BR "),
        )
    }
}

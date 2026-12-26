package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryVisibilityLabelTest {
    @Test
    fun visibleShowsSuffixAndSpokenForm() {
        assertEquals(" · history visible to new members", HistoryVisibilityLabel.metaSuffix(true).resolveForTest())
        assertEquals("history visible to new members", HistoryVisibilityLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun hiddenRendersNothing() {
        assertNull(HistoryVisibilityLabel.metaSuffix(false).resolveForTest())
        assertNull(HistoryVisibilityLabel.contentDescription(false).resolveForTest())
    }
}

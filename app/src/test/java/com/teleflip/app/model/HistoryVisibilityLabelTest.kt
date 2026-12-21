package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryVisibilityLabelTest {
    @Test
    fun visibleShowsSuffixAndSpokenForm() {
        assertEquals(" · history visible to new members", HistoryVisibilityLabel.metaSuffix(true))
        assertEquals("history visible to new members", HistoryVisibilityLabel.contentDescription(true))
    }

    @Test
    fun hiddenRendersNothing() {
        assertNull(HistoryVisibilityLabel.metaSuffix(false))
        assertNull(HistoryVisibilityLabel.contentDescription(false))
    }
}
